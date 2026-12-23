#include <jni.h>
#include <dlfcn.h>
#include <sys/prctl.h>
#include <sys/resource.h>
#include <unistd.h>
#include <android/log.h>
#include <algorithm>
#include <atomic>
#include <chrono>
#include <mutex>
#include <thread>
#include <vector>

#include "engine/InstrumentEngine.hpp"

#define LOG_TAG "GeoShredNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

namespace {

using namespace geoshred;

// Opaque NDK AMidi types (loaded dynamically via dlopen on Android 10 / API 29+)
struct AMidiDevice;
struct AMidiInputPort;
using FnAMidiDeviceFromJava = int32_t (*)(JNIEnv*, jobject, AMidiDevice**);
using FnAMidiDeviceRelease = int32_t (*)(AMidiDevice*);
using FnAMidiInputPortOpen = int32_t (*)(const AMidiDevice*, int32_t, AMidiInputPort**);
using FnAMidiInputPortSend = ssize_t (*)(const AMidiInputPort*, const uint8_t*, size_t);
using FnAMidiInputPortClose = void (*)(const AMidiInputPort*);

struct AmidiApi {
    void* handle = nullptr;
    FnAMidiDeviceFromJava deviceFromJava = nullptr;
    FnAMidiDeviceRelease deviceRelease = nullptr;
    FnAMidiInputPortOpen inputPortOpen = nullptr;
    FnAMidiInputPortSend inputPortSend = nullptr;
    FnAMidiInputPortClose inputPortClose = nullptr;
    bool loaded = false;

    void initOnce() {
        if (handle || loaded) return;
        handle = dlopen("libamidi.so", RTLD_NOW);
        if (!handle) {
            LOGI("libamidi.so unavailable (likely API < 29); using URGENT_AUDIO JNI MidiInputPort fallback.");
            return;
        }
        deviceFromJava = reinterpret_cast<FnAMidiDeviceFromJava>(dlsym(handle, "AMidiDevice_fromJava"));
        deviceRelease = reinterpret_cast<FnAMidiDeviceRelease>(dlsym(handle, "AMidiDevice_release"));
        inputPortOpen = reinterpret_cast<FnAMidiInputPortOpen>(dlsym(handle, "AMidiInputPort_open"));
        inputPortSend = reinterpret_cast<FnAMidiInputPortSend>(dlsym(handle, "AMidiInputPort_send"));
        inputPortClose = reinterpret_cast<FnAMidiInputPortClose>(dlsym(handle, "AMidiInputPort_close"));
        loaded = (deviceFromJava && deviceRelease && inputPortOpen && inputPortSend && inputPortClose);
        if (loaded) {
            LOGI("libamidi.so dynamically loaded: direct C++ AMidi path enabled.");
        }
    }
};

JavaVM* gJvm = nullptr;
InstrumentEngine gEngine;
AmidiApi gAmidi;

std::mutex gTransportMtx;
AMidiDevice* gAmidiDev = nullptr;
AMidiInputPort* gAmidiPort = nullptr;
jobject gJavaUsbPort = nullptr;
jmethodID gJavaSendMethod = nullptr;
jobject gFallbackBridgeObj = nullptr;
jmethodID gFallbackBytesMethod = nullptr;
bool gSecondaryTransportActive = false;

std::atomic<bool> gSenderRunning{false};
std::atomic<bool> gUsbWriteFailed{false};
std::thread gSenderThread;

void detachUsbLocked() {
    if (gAmidiPort && gAmidi.inputPortClose) {
        gAmidi.inputPortClose(gAmidiPort);
        gAmidiPort = nullptr;
    }
    if (gAmidiDev && gAmidi.deviceRelease) {
        gAmidi.deviceRelease(gAmidiDev);
        gAmidiDev = nullptr;
    }
}

void senderLoop() {
    // Elevate thread priority to URGENT_AUDIO (-19) and minimize kernel timer slack
    setpriority(PRIO_PROCESS, 0, -19);
    prctl(PR_SET_TIMERSLACK, 1, 0, 0, 0);

    JNIEnv* env = nullptr;
    bool attached = false;
    if (gJvm && gJvm->AttachCurrentThread(&env, nullptr) == JNI_OK) {
        attached = true;
    }

    jbyteArray jBuf = nullptr;
    if (env) {
        jbyteArray localArr = env->NewByteArray(InstrumentEngine::kMaxPacketBytes);
        if (localArr) {
            jBuf = reinterpret_cast<jbyteArray>(env->NewGlobalRef(localArr));
            env->DeleteLocalRef(localArr);
        }
    }

    int64_t lastGlideNs = 0;
    InstrumentEngine::MidiPacketChunk chunk;
    while (true) {
        auto popRes = gEngine.popNextOrGlideTick(chunk, gSenderRunning);
        if (popRes == InstrumentEngine::PopResult::STOP) {
            break;
        }
        if (popRes == InstrumentEngine::PopResult::TICK_GLIDE) {
            int64_t nowNs = std::chrono::duration_cast<std::chrono::nanoseconds>(
                std::chrono::steady_clock::now().time_since_epoch()
            ).count();
            float dtSec = (lastGlideNs > 0 && nowNs > lastGlideNs)
                ? static_cast<float>(nowNs - lastGlideNs) * 1e-9f
                : 0.004f;
            lastGlideNs = nowNs;
            gEngine.tickGlideInterpolation(dtSec);
            continue;
        }
        lastGlideNs = std::chrono::duration_cast<std::chrono::nanoseconds>(
            std::chrono::steady_clock::now().time_since_epoch()
        ).count();
        if (chunk.len == 0) continue;

        bool sentViaAmidi = false;
        {
            std::lock_guard<std::mutex> lock(gTransportMtx);
            if (gAmidiPort && gAmidi.inputPortSend) {
                ssize_t res = gAmidi.inputPortSend(gAmidiPort, chunk.data.data(), chunk.len);
                sentViaAmidi = (res >= 0);
                if (res < 0) {
                    gUsbWriteFailed.store(true, std::memory_order_release);
                }
            } else if (!sentViaAmidi && gJavaUsbPort && gJavaSendMethod && env && jBuf) {
                env->SetByteArrayRegion(jBuf, 0, chunk.len, reinterpret_cast<const jbyte*>(chunk.data.data()));
                env->CallVoidMethod(gJavaUsbPort, gJavaSendMethod, jBuf, 0, static_cast<jint>(chunk.len));
                if (env->ExceptionCheck()) {
                    env->ExceptionClear();
                    gUsbWriteFailed.store(true, std::memory_order_release);
                }
            }

            // Secondary wireless transports (RTP-MIDI / BLE) only invoked when active
            if (gSecondaryTransportActive && gFallbackBridgeObj && gFallbackBytesMethod && env && jBuf) {
                env->SetByteArrayRegion(jBuf, 0, chunk.len, reinterpret_cast<const jbyte*>(chunk.data.data()));
                env->CallVoidMethod(gFallbackBridgeObj, gFallbackBytesMethod, jBuf, static_cast<jint>(chunk.len));
                if (env->ExceptionCheck()) {
                    env->ExceptionClear();
                }
            }
        }
    }

    if (env && jBuf) {
        env->DeleteGlobalRef(jBuf);
    }
    if (attached && gJvm) {
        gJvm->DetachCurrentThread();
    }
}

} // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    gJvm = vm;
    gAmidi.initOnce();
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT void JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeStart(JNIEnv* env, jobject thiz) {
    {
        std::lock_guard<std::mutex> lock(gTransportMtx);
        if (!gFallbackBridgeObj) {
            gFallbackBridgeObj = env->NewGlobalRef(thiz);
            jclass cls = env->GetObjectClass(thiz);
            gFallbackBytesMethod = env->GetMethodID(cls, "onNativeMidiPacket", "([BI)V");
            env->DeleteLocalRef(cls);
        }
    }
    if (!gSenderRunning.exchange(true)) {
        gSenderThread = std::thread(senderLoop);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeStop(JNIEnv* env, jobject) {
    gEngine.triggerPanic();
    gSenderRunning.store(false, std::memory_order_release);
    gEngine.wakeConsumer();
    if (gSenderThread.joinable()) {
        gSenderThread.join();
    }
    std::lock_guard<std::mutex> lock(gTransportMtx);
    detachUsbLocked();
    if (gJavaUsbPort) {
        env->DeleteGlobalRef(gJavaUsbPort);
        gJavaUsbPort = nullptr;
        gJavaSendMethod = nullptr;
    }
    if (gFallbackBridgeObj) {
        env->DeleteGlobalRef(gFallbackBridgeObj);
        gFallbackBridgeObj = nullptr;
        gFallbackBytesMethod = nullptr;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeIsAmidiAvailable(JNIEnv*, jobject) {
    return gAmidi.loaded ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeConsumeUsbWriteError(JNIEnv*, jobject) {
    return gUsbWriteFailed.exchange(false, std::memory_order_acq_rel) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeSendMpeInit(JNIEnv*, jobject) {
    gEngine.sendMpeInitSequence();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeAttachUsbDevice(
    JNIEnv* env,
    jobject,
    jobject midiDeviceObj,
    jint portNumber,
    jobject javaInputPortObj
) {
    bool amidiOk = false;
    bool attachedAny = false;
    {
        std::lock_guard<std::mutex> lock(gTransportMtx);
        detachUsbLocked();
        if (gJavaUsbPort) {
            env->DeleteGlobalRef(gJavaUsbPort);
            gJavaUsbPort = nullptr;
            gJavaSendMethod = nullptr;
        }

        if (gAmidi.loaded && midiDeviceObj) {
            AMidiDevice* dev = nullptr;
            if (gAmidi.deviceFromJava(env, midiDeviceObj, &dev) == 0 && dev != nullptr) {
                AMidiInputPort* port = nullptr;
                if (gAmidi.inputPortOpen(dev, portNumber, &port) == 0 && port != nullptr) {
                    gAmidiDev = dev;
                    gAmidiPort = port;
                    amidiOk = true;
                    LOGI("Attached USB MIDI port %d via native C++ AMidi.", portNumber);
                } else {
                    gAmidi.deviceRelease(dev);
                }
            }
        }

        if (!amidiOk && javaInputPortObj) {
            gJavaUsbPort = env->NewGlobalRef(javaInputPortObj);
            jclass cls = env->GetObjectClass(javaInputPortObj);
            gJavaSendMethod = env->GetMethodID(cls, "send", "([BII)V");
            env->DeleteLocalRef(cls);
            LOGI("Attached USB MIDI port %d via URGENT_AUDIO JNI MidiInputPort.", portNumber);
        }
        attachedAny = (amidiOk || gJavaUsbPort != nullptr);
    }

    if (attachedAny) {
        gUsbWriteFailed.store(false, std::memory_order_release);
        gEngine.sendMpeInitSequence();
    }
    return amidiOk ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeDetachUsbDevice(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(gTransportMtx);
    detachUsbLocked();
    if (gJavaUsbPort) {
        env->DeleteGlobalRef(gJavaUsbPort);
        gJavaUsbPort = nullptr;
        gJavaSendMethod = nullptr;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeSetSecondaryTransportActive(JNIEnv*, jobject, jboolean active) {
    std::lock_guard<std::mutex> lock(gTransportMtx);
    gSecondaryTransportActive = (active == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeSetSurfaceBounds(JNIEnv*, jobject, jfloat width, jfloat height) {
    gEngine.setSurfaceBounds(width, height);
}

extern "C" JNIEXPORT void JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeConfigure(
    JNIEnv* env,
    jobject,
    jint surfaceMode,
    jint numRows,
    jint numCols,
    jint baseOriginMidi,
    jint octave,
    jint transpose,
    jintArray rowIntervalsArr,
    jint gridHorizStep,
    jint gridVertStep,
    jboolean invertX,
    jboolean invertY,
    jboolean crossStringLegato,
    jint rootPitchClass,
    jint scaleId,
    jboolean scaleLock,
    jint customScaleMask,
    jint articulation,
    jboolean vibratoEnabled,
    jfloat vibratoDepth,
    jfloat snapThreshold,
    jfloat snapStrength,
    jfloat hysteresisSemis,
    jfloat glideTimeMs,
    jfloat roundRateHz,
    jint velocityMode,
    jint fixedVelocity,
    jint cc74Mode,
    jboolean fingerAftertouch,
    jboolean sPenAftertouch,
    jboolean mpeEnabled,
    jint stdChannel,
    jint maxVoices,
    jfloat mpeBendRange,
    jfloat stdBendRange,
    jfloat masterWhammyRange,
    jboolean addWhammyToMembers
) {
    EngineConfig cfg = gEngine.getConfig();
    cfg.surfaceMode = static_cast<SurfaceMode>(surfaceMode);
    cfg.numRows = numRows;
    cfg.numCols = numCols;
    cfg.baseOriginMidi = baseOriginMidi;
    cfg.octave = octave;
    cfg.transpose = transpose;

    if (rowIntervalsArr) {
        jsize len = env->GetArrayLength(rowIntervalsArr);
        jint buf[8] = {5,5,5,5,5,5,5,5};
        env->GetIntArrayRegion(rowIntervalsArr, 0, len < 8 ? len : 8, buf);
        for (int i = 0; i < 8; ++i) cfg.rowIntervals[i] = buf[i];
    }

    cfg.gridHorizStep = gridHorizStep;
    cfg.gridVertStep = gridVertStep;
    cfg.invertX = (invertX == JNI_TRUE);
    cfg.invertY = (invertY == JNI_TRUE);
    cfg.crossStringLegato = (crossStringLegato == JNI_TRUE);
    cfg.rootPitchClass = rootPitchClass;
    cfg.scaleId = scaleId;
    cfg.scaleLock = (scaleLock == JNI_TRUE);
    cfg.customScaleMask = static_cast<uint16_t>(customScaleMask & 0x0FFF);
    cfg.articulation = static_cast<ArticulationMode>(articulation);
    cfg.vibratoEnabled = (vibratoEnabled == JNI_TRUE);
    cfg.vibratoDepth = vibratoDepth;
    cfg.snapThreshold = snapThreshold;
    cfg.snapStrength = snapStrength;
    cfg.hysteresisSemis = hysteresisSemis;
    cfg.glideTimeMs = glideTimeMs;
    cfg.roundRateHz = roundRateHz;
    cfg.velocityMode = static_cast<VelocityMode>(velocityMode);
    cfg.fixedVelocity = static_cast<uint8_t>(std::clamp(fixedVelocity, 1, 127));
    cfg.cc74Mode = static_cast<Cc74Mode>(cc74Mode);
    cfg.fingerAftertouchEnabled = (fingerAftertouch == JNI_TRUE);
    cfg.sPenAftertouchEnabled = (sPenAftertouch == JNI_TRUE);
    cfg.mpeEnabled = (mpeEnabled == JNI_TRUE);
    cfg.stdChannel = static_cast<uint8_t>(stdChannel & 0x0F);
    cfg.maxVoices = static_cast<uint8_t>(std::clamp(maxVoices, 1, 15));
    cfg.mpeBendRange = mpeBendRange;
    cfg.stdBendRange = stdBendRange;
    cfg.masterWhammyRange = masterWhammyRange;
    cfg.addWhammyToMembers = (addWhammyToMembers == JNI_TRUE);

    gEngine.updateConfig(cfg);
}

extern "C" JNIEXPORT void JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeSetMicrotonalCents(JNIEnv* env, jobject, jfloatArray centsArr) {
    if (!centsArr) return;
    float cents[12] = {};
    jsize len = env->GetArrayLength(centsArr);
    env->GetFloatArrayRegion(centsArr, 0, len < 12 ? len : 12, cents);
    gEngine.setMicrotonalCents(cents);
}

extern "C" JNIEXPORT void JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeProcessTouchFrame(
    JNIEnv* env,
    jobject,
    jint actionType,
    jint actionPointerId,
    jint pointerCount,
    jintArray pointerIds,
    jfloatArray xs,
    jfloatArray ys,
    jfloatArray pressures,
    jfloatArray sizes,
    jintArray toolTypes,
    jlong eventTimeNs
) {
    int count = std::min<int>(pointerCount, InstrumentEngine::kMaxPointers);
    if (count < 0) count = 0;

    jint ids[InstrumentEngine::kMaxPointers];
    jfloat fx[InstrumentEngine::kMaxPointers];
    jfloat fy[InstrumentEngine::kMaxPointers];
    jfloat fp[InstrumentEngine::kMaxPointers];
    jfloat fs[InstrumentEngine::kMaxPointers];
    jint tt[InstrumentEngine::kMaxPointers];

    if (count > 0) {
        env->GetIntArrayRegion(pointerIds, 0, count, ids);
        env->GetFloatArrayRegion(xs, 0, count, fx);
        env->GetFloatArrayRegion(ys, 0, count, fy);
        env->GetFloatArrayRegion(pressures, 0, count, fp);
        env->GetFloatArrayRegion(sizes, 0, count, fs);
        env->GetIntArrayRegion(toolTypes, 0, count, tt);
    }

    TouchInput inputs[InstrumentEngine::kMaxPointers];
    for (int i = 0; i < count; ++i) {
        inputs[i].pointerId = ids[i];
        inputs[i].x = fx[i];
        inputs[i].y = fy[i];
        inputs[i].pressure = fp[i];
        inputs[i].size = fs[i];
        inputs[i].toolType = tt[i];
    }

    gEngine.processTouchFrame(actionType, actionPointerId, count, inputs, static_cast<int64_t>(eventTimeNs));
}

extern "C" JNIEXPORT void JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeSetWhammy(JNIEnv*, jobject, jfloat norm) {
    gEngine.setWhammy(norm);
}

extern "C" JNIEXPORT void JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeSetModCC1(JNIEnv*, jobject, jfloat norm) {
    gEngine.setModCC1(norm);
}

extern "C" JNIEXPORT void JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeSetExpressionXY(JNIEnv*, jobject, jfloat x, jfloat y) {
    gEngine.setExpressionXY(x, y);
}

extern "C" JNIEXPORT void JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeSetSustain(JNIEnv*, jobject, jboolean down) {
    gEngine.setSustain(down == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeSendTestNote(JNIEnv*, jobject, jboolean down, jint midiNote) {
    gEngine.sendTestNote(down == JNI_TRUE, midiNote);
}

extern "C" JNIEXPORT void JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativeTriggerPanic(JNIEnv*, jobject) {
    gEngine.triggerPanic();
}

// Writes visual snapshot directly into pre-allocated primitive arrays (zero allocations on render loop):
// outInts: [0]=activeCount, [1]=activeChannelMask, [2]=sustainActive(0/1), followed by 16*4 ints (pointerId, row, targetNote, ch|(cc74<<8)|(press<<16))
// outFloats: [0..7]=stringEnergy, [8]=vibActivity, [9]=meanBend, [10]=meanCC74, [11]=whammy, [12]=modCC1, followed by 16*5 floats (contCol, bendSemis, x, y, vibOsc)
extern "C" JNIEXPORT void JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativePollVisualSnapshot(
    JNIEnv* env,
    jobject,
    jfloat dtSec,
    jintArray outInts,
    jfloatArray outFloats
) {
    VisualSnapshot snap;
    gEngine.getVisualSnapshot(snap, dtSec);

    jint iBuf[3 + 16 * 4] = {};
    jfloat fBuf[13 + 16 * 5] = {};

    iBuf[0] = snap.activeCount;
    iBuf[1] = static_cast<jint>(snap.activeChannelMask);
    iBuf[2] = snap.sustainActive ? 1 : 0;

    for (int i = 0; i < snap.activeCount; ++i) {
        const auto& m = snap.markers[i];
        int base = 3 + i * 4;
        iBuf[base + 0] = m.pointerId;
        iBuf[base + 1] = m.row;
        iBuf[base + 2] = m.targetNote;
        iBuf[base + 3] = static_cast<jint>(m.channel) |
                         (static_cast<jint>(m.cc74) << 8) |
                         (static_cast<jint>(m.pressure) << 16);

        int fBase = 13 + i * 5;
        fBuf[fBase + 0] = m.continuousCol;
        fBuf[fBase + 1] = m.bendSemis;
        fBuf[fBase + 2] = m.x;
        fBuf[fBase + 3] = m.y;
        fBuf[fBase + 4] = m.vibratoOsc;
    }

    for (int r = 0; r < 8; ++r) fBuf[r] = snap.stringEnergy[r];
    fBuf[8] = snap.vibratoActivity;
    fBuf[9] = snap.meanBendNorm;
    fBuf[10] = snap.meanCC74Norm;
    fBuf[11] = snap.whammyValue;
    fBuf[12] = snap.modCC1Value;

    env->SetIntArrayRegion(outInts, 0, 3 + 16 * 4, iBuf);
    env->SetFloatArrayRegion(outFloats, 0, 13 + 16 * 5, fBuf);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_geoshred_midi_engine_NativeEngine_nativePollMidiLogs(JNIEnv* env, jobject, jbyteArray outPacked) {
    MidiLogEntry entries[32];
    int count = gEngine.getRecentLogs(entries, 32);
    // Pack each entry as 4 bytes: [len, b0, b1, b2]
    jbyte packed[32 * 4] = {};
    for (int i = 0; i < count; ++i) {
        packed[i * 4 + 0] = static_cast<jbyte>(entries[i].len);
        packed[i * 4 + 1] = static_cast<jbyte>(entries[i].bytes[0]);
        packed[i * 4 + 2] = static_cast<jbyte>(entries[i].bytes[1]);
        packed[i * 4 + 3] = static_cast<jbyte>(entries[i].bytes[2]);
    }
    if (count > 0) {
        env->SetByteArrayRegion(outPacked, 0, count * 4, packed);
    }
    return count;
}
