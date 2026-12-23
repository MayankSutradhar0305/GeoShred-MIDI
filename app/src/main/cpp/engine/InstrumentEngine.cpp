#include "InstrumentEngine.hpp"
#include "MidiPacketBuilder.hpp"
#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstring>

namespace geoshred {

namespace {
constexpr int32_t kWhiteOffsets[7] = {0, 2, 4, 5, 7, 9, 11};
constexpr bool kHasBlackAfter[7] = {true, true, false, true, true, true, false};

int64_t steadyNowNs() {
    return std::chrono::duration_cast<std::chrono::nanoseconds>(
        std::chrono::steady_clock::now().time_since_epoch()
    ).count();
}
} // namespace

InstrumentEngine::InstrumentEngine() {
    updateConfig(cfg_);
}

void InstrumentEngine::updateConfig(const EngineConfig& newCfg) {
    std::lock_guard<std::mutex> lock(stateMtx_);

    bool modeOrMpeChanged = (newCfg.mpeEnabled != cfg_.mpeEnabled) ||
                            (newCfg.stdChannel != cfg_.stdChannel) ||
                            (newCfg.mpeBendRange != cfg_.mpeBendRange) ||
                            (newCfg.masterWhammyRange != cfg_.masterWhammyRange) ||
                            (newCfg.surfaceMode != cfg_.surfaceMode);

    bool pitchLayoutChanged = (newCfg.numRows != cfg_.numRows) ||
                              (newCfg.numCols != cfg_.numCols) ||
                              (newCfg.baseOriginMidi != cfg_.baseOriginMidi) ||
                              (newCfg.octave != cfg_.octave) ||
                              (newCfg.transpose != cfg_.transpose) ||
                              (newCfg.rowIntervals != cfg_.rowIntervals) ||
                              (newCfg.gridHorizStep != cfg_.gridHorizStep) ||
                              (newCfg.gridVertStep != cfg_.gridVertStep) ||
                              (newCfg.invertX != cfg_.invertX) ||
                              (newCfg.invertY != cfg_.invertY);

    cfg_ = newCfg;
    cfg_.numRows = std::clamp(cfg_.numRows, 2, 10);
    cfg_.numCols = std::clamp(cfg_.numCols, 6, 25);
    cfg_.octave = std::clamp(cfg_.octave, -3, 5);
    cfg_.transpose = std::clamp(cfg_.transpose, -12, 12);

    scale_.configure(cfg_.rootPitchClass, cfg_.scaleId, cfg_.scaleLock, cfg_.customScaleMask);

    MpeConfig mcfg;
    mcfg.mpeEnabled = cfg_.mpeEnabled;
    mcfg.stdChannel = cfg_.stdChannel;
    mcfg.maxVoices = cfg_.maxVoices;
    mcfg.mpeBendRangeSemis = cfg_.mpeBendRange;
    mcfg.stdBendRangeSemis = cfg_.stdBendRange;
    mcfg.addGlobalWhammyToMembers = cfg_.addWhammyToMembers;
    allocator_.setConfig(mcfg);

    if (modeOrMpeChanged || pitchLayoutChanged) {
        uint8_t tx[256];
        int len = allocator_.releaseAll(tx, sizeof(tx));
        for (auto& s : slots_) s = PointerSlot{};
        hasGlidingVoices_.store(false, std::memory_order_release);
        if (modeOrMpeChanged && cfg_.mpeEnabled) {
            len += MidiPacketBuilder::writeMpeInit(
                tx + len,
                15,
                static_cast<uint8_t>(std::clamp(static_cast<int>(cfg_.masterWhammyRange), 1, 96)),
                static_cast<uint8_t>(std::clamp(static_cast<int>(cfg_.mpeBendRange), 1, 96))
            );
        }
        if (len > 0) enqueueBytes(tx, len);
    }
}

void InstrumentEngine::setMicrotonalCents(const float cents[12]) {
    std::lock_guard<std::mutex> lock(stateMtx_);
    scale_.setMicrotonalCents(cents);
}

void InstrumentEngine::setSurfaceBounds(float width, float height) {
    std::lock_guard<std::mutex> lock(stateMtx_);
    if (width > 16.0f) cfg_.surfaceWidth = width;
    if (height > 16.0f) cfg_.surfaceHeight = height;
}

int32_t InstrumentEngine::getRowBaseMidi(int32_t row) const {
    int32_t base = cfg_.baseOriginMidi + cfg_.octave * 12 + cfg_.transpose;
    if (cfg_.surfaceMode == SURFACE_ISOMORPHIC_GRID) {
        return base + row * cfg_.gridVertStep;
    }
    int rClamped = std::clamp(row, 0, 9);
    for (int r = 0; r < rClamped; ++r) {
        base += cfg_.rowIntervals[std::min(r, 7)];
    }
    return base;
}

int InstrumentEngine::findSlot(int32_t pointerId) const {
    for (int i = 0; i < kMaxPointers; ++i) {
        if (slots_[i].active && slots_[i].pointerId == pointerId) return i;
    }
    return -1;
}

int InstrumentEngine::allocSlot(int32_t pointerId) {
    int idx = findSlot(pointerId);
    if (idx >= 0) return idx;
    for (int i = 0; i < kMaxPointers; ++i) {
        if (!slots_[i].active) {
            slots_[i] = PointerSlot{};
            slots_[i].active = true;
            slots_[i].pointerId = pointerId;
            return i;
        }
    }
    return -1;
}

void InstrumentEngine::releaseSlot(int idx, uint8_t* txBuf, int& txLen, int maxTx) {
    if (idx < 0 || idx >= kMaxPointers || !slots_[idx].active) return;
    txLen += allocator_.releasePointer(slots_[idx].pointerId, txBuf + txLen, maxTx - txLen);
    slots_[idx].active = false;
    slots_[idx].pointerId = -1;
}

void InstrumentEngine::mapCoordinateToSurface(
    float x,
    float y,
    int32_t fixedRow,
    bool isDown,
    int32_t& outRow,
    float& outRawAbsPitch,
    float& outPianoCenterX,
    int32_t& outPianoMidi,
    float& outRowNormY
) const {
    float w = std::max(cfg_.surfaceWidth, 64.0f);
    float h = std::max(cfg_.surfaceHeight, 64.0f);
    float cx = std::clamp(x, 0.0f, w);
    float cy = std::clamp(y, 0.0f, h);

    if (cfg_.surfaceMode == SURFACE_PIANO) {
        int numWhite = std::clamp(cfg_.numCols, 10, 22);
        float whiteW = w / static_cast<float>(numWhite);
        int32_t baseC = 36 + cfg_.octave * 12 + cfg_.transpose;
        outRow = 0;
        outRowNormY = 1.0f - (cy / h);

        if (isDown) {
            int hitNote = -1;
            float hitCenterX = 0.0f;
            if (cy < h * 0.62f) {
                int approxW = std::clamp(static_cast<int>(std::floor(cx / whiteW)), 0, numWhite - 1);
                for (int b = std::max(0, approxW - 1); b <= std::min(numWhite - 2, approxW); ++b) {
                    int deg = b % 7;
                    if (!kHasBlackAfter[deg]) continue;
                    float bCenter = (b + 1) * whiteW;
                    if (std::fabs(cx - bCenter) <= whiteW * 0.30f) {
                        hitNote = baseC + (b / 7) * 12 + kWhiteOffsets[deg] + 1;
                        hitCenterX = bCenter;
                        break;
                    }
                }
            }
            if (hitNote < 0) {
                int wIdx = std::clamp(static_cast<int>(std::floor(cx / whiteW)), 0, numWhite - 1);
                hitNote = baseC + (wIdx / 7) * 12 + kWhiteOffsets[wIdx % 7];
                hitCenterX = (wIdx + 0.5f) * whiteW;
            }
            outPianoMidi = std::clamp(hitNote, 0, 127);
            outPianoCenterX = hitCenterX;
            outRawAbsPitch = static_cast<float>(outPianoMidi);
        } else {
            // Continuous glide relative to touched piano key
            float semiWidth = std::max(whiteW * 0.62f, 12.0f);
            outRawAbsPitch = static_cast<float>(outPianoMidi) + (cx - outPianoCenterX) / semiWidth;
        }
        return;
    }

    // Fretboard or Custom Isomorphic Grid
    int rows = cfg_.numRows;
    int cols = cfg_.numCols;
    float rowH = h / static_cast<float>(rows);
    float colW = w / static_cast<float>(cols);

    float normX = cfg_.invertX ? (w - cx) : cx;
    float colPos = normX / colW;

    int32_t computedRow = fixedRow;
    if (isDown || fixedRow < 0) {
        int rawR = std::clamp(static_cast<int>(std::floor(cy / rowH)), 0, rows - 1);
        computedRow = cfg_.invertY ? rawR : (rows - 1 - rawR);
    } else if (cfg_.crossStringLegato) {
        int visualRow = cfg_.invertY ? fixedRow : (rows - 1 - fixedRow);
        float rowTop = visualRow * rowH;
        float rowBot = (visualRow + 1) * rowH;
        float hyst = rowH * 0.18f;
        if (cy < rowTop - hyst || cy > rowBot + hyst) {
            int rawR = std::clamp(static_cast<int>(std::floor(cy / rowH)), 0, rows - 1);
            computedRow = cfg_.invertY ? rawR : (rows - 1 - rawR);
        }
    }

    outRow = computedRow;
    int visualRow = cfg_.invertY ? outRow : (rows - 1 - outRow);
    float yInRow = cy - visualRow * rowH;
    outRowNormY = 1.0f - std::clamp(yInRow / rowH, 0.0f, 1.0f);

    float step = (cfg_.surfaceMode == SURFACE_ISOMORPHIC_GRID)
                 ? static_cast<float>(cfg_.gridHorizStep)
                 : 1.0f;
    outRawAbsPitch = static_cast<float>(getRowBaseMidi(outRow)) + (colPos - 0.5f) * step;
}

uint8_t InstrumentEngine::computeVelocity(const TouchInput& pt, float rowNormY) const {
    if (cfg_.velocityMode == VELOCITY_FIXED) {
        return std::clamp<uint8_t>(cfg_.fixedVelocity, 1, 127);
    }
    if (cfg_.velocityMode == VELOCITY_VERTICAL_Y) {
        int v = static_cast<int>(std::lround(45.0f + rowNormY * 82.0f));
        return static_cast<uint8_t>(std::clamp(v, 1, 127));
    }
    // VELOCITY_HYBRID: Stylus uses full pressure; capacitive finger blends pressure + size with solid floor
    if (pt.toolType == 2) {
        float p = std::clamp(pt.pressure, 0.0f, 1.0f);
        int v = static_cast<int>(std::lround(35.0f + std::pow(p, 0.7f) * 92.0f));
        return static_cast<uint8_t>(std::clamp(v, 1, 127));
    }
    float pFactor = std::clamp(pt.pressure, 0.15f, 1.0f);
    float sFactor = std::clamp(pt.size * 6.5f, 0.25f, 1.0f);
    float combined = std::clamp(pFactor * 0.55f + sFactor * 0.45f, 0.0f, 1.0f);
    int v = static_cast<int>(std::lround(68.0f + combined * 59.0f));
    return static_cast<uint8_t>(std::clamp(v, 1, 127));
}

uint8_t InstrumentEngine::computeCC74(const PointerSlot& slot, float y, float rowNormY) const {
    if (cfg_.cc74Mode == CC74_RELATIVE) {
        float rowH = std::max(cfg_.surfaceHeight / static_cast<float>(cfg_.numRows), 32.0f);
        float delta = (slot.pitchState.downY - y) / (rowH * 0.85f);
        int val = static_cast<int>(std::lround(64.0f + delta * 63.0f));
        return static_cast<uint8_t>(std::clamp(val, 0, 127));
    }
    int val = static_cast<int>(std::lround(rowNormY * 127.0f));
    return static_cast<uint8_t>(std::clamp(val, 0, 127));
}

uint8_t InstrumentEngine::computePressure(const TouchInput& pt) const {
    if (pt.toolType == 2) {
        if (!cfg_.sPenAftertouchEnabled) return 0;
        float p = std::clamp(pt.pressure, 0.0f, 1.0f);
        return static_cast<uint8_t>(std::clamp(static_cast<int>(std::lround(p * 127.0f)), 0, 127));
    }
    if (!cfg_.fingerAftertouchEnabled) return 0;
    float combined = std::clamp(pt.pressure * 0.6f + pt.size * 3.0f, 0.0f, 1.0f);
    return static_cast<uint8_t>(std::clamp(static_cast<int>(std::lround(combined * 127.0f)), 0, 127));
}

void InstrumentEngine::processTouchFrame(
    int32_t actionType,
    int32_t actionPointerId,
    int32_t pointerCount,
    const TouchInput* pointers,
    int64_t eventTimeNs
) {
    std::lock_guard<std::mutex> lock(stateMtx_);

    uint8_t txBuf[256];
    int txLen = 0;
    constexpr int kMaxTx = sizeof(txBuf);

    if (actionType == 5) { // ACTION_CANCEL -> kill all active pointers safely
        txLen += allocator_.releaseAll(txBuf, kMaxTx);
        for (auto& s : slots_) s = PointerSlot{};
        hasGlidingVoices_.store(false, std::memory_order_release);
        if (txLen > 0) enqueueBytes(txBuf, txLen);
        return;
    }

    // Reconcile orphaned pointers (e.g., missed pointer up)
    for (int i = 0; i < kMaxPointers; ++i) {
        if (!slots_[i].active) continue;
        bool stillPresent = false;
        for (int p = 0; p < pointerCount; ++p) {
            if (pointers[p].pointerId == slots_[i].pointerId) {
                if (!((actionType == 3 || actionType == 4) && pointers[p].pointerId == actionPointerId)) {
                    stillPresent = true;
                }
                break;
            }
        }
        if (!stillPresent) {
            releaseSlot(i, txBuf, txLen, kMaxTx);
        }
    }

    if (actionType == 3 || actionType == 4) { // POINTER_UP / UP
        int idx = findSlot(actionPointerId);
        if (idx >= 0) {
            releaseSlot(idx, txBuf, txLen, kMaxTx);
        }
        updateHasGlidingVoicesLocked();
        if (txLen > 0) enqueueBytes(txBuf, txLen);
        return;
    }

    float colW = std::max(cfg_.surfaceWidth / static_cast<float>(cfg_.numCols), 16.0f);
    float rowH = std::max(cfg_.surfaceHeight / static_cast<float>(cfg_.numRows), 24.0f);
    float bendLimit = cfg_.mpeEnabled ? cfg_.mpeBendRange : cfg_.stdBendRange;

    PitchProcessorConfig pcfg;
    pcfg.articulation = cfg_.articulation;
    pcfg.vibratoEnabled = cfg_.vibratoEnabled;
    pcfg.vibratoDepth = cfg_.vibratoDepth;
    pcfg.snapThreshold = cfg_.snapThreshold;
    pcfg.snapStrength = cfg_.snapStrength;
    pcfg.hysteresisSemis = cfg_.hysteresisSemis;
    pcfg.slideSmoothnessMs = cfg_.glideTimeMs;
    pcfg.roundRateHz = cfg_.roundRateHz;

    for (int p = 0; p < pointerCount; ++p) {
        const TouchInput& pt = pointers[p];
        bool isNewTouch = ((actionType == 0 || actionType == 1) && pt.pointerId == actionPointerId) ||
                          (findSlot(pt.pointerId) < 0);

        if (isNewTouch) {
            int idx = allocSlot(pt.pointerId);
            if (idx < 0) continue;
            PointerSlot& slot = slots_[idx];

            int32_t row = 0;
            float rawAbs = 60.0f;
            float pianoCX = pt.x;
            int32_t pianoMidi = 60;
            float rowNormY = 0.5f;
            mapCoordinateToSurface(pt.x, pt.y, -1, true, row, rawAbs, pianoCX, pianoMidi, rowNormY);

            slot.row = row;
            slot.downKeyCenterX = pianoCX;
            slot.downKeyMidi = pianoMidi;
            PitchRounding::initPointer(slot.pitchState, rawAbs, pt.x, pt.y, eventTimeNs, scale_);

            uint8_t vel = computeVelocity(pt, rowNormY);
            uint8_t cc74 = computeCC74(slot, pt.y, rowNormY);
            uint8_t press = computePressure(pt);
            slot.initialCC74 = cc74;
            slot.targetOutPitch = slot.pitchState.lastOutputPitch;
            slot.renderedPitch = slot.targetOutPitch;
            slot.lastRenderNs = eventTimeNs;
            slot.targetCC74 = cc74;
            slot.renderedCC74 = static_cast<float>(cc74);
            slot.targetPressure = press;
            slot.lastCC74 = cc74;
            slot.lastPressure = press;
            slot.lastVelocity = vel;
            slot.lastY = pt.y;

            int32_t anchor = std::clamp(slot.pitchState.anchorMidiNote, 0, 127);
            float initialDelta = scale_.getMicrotonalOffsetSemis(anchor);
            uint8_t assignedCh = 0;
            txLen += allocator_.allocateAndNoteOn(
                pt.pointerId,
                static_cast<uint8_t>(anchor),
                vel,
                initialDelta,
                cc74,
                press,
                whammySemis_,
                txBuf + txLen,
                kMaxTx - txLen,
                assignedCh
            );
            if (row >= 0 && row < 8) {
                stringEnergy_[row] = 1.0f;
            }
        } else {
            int idx = findSlot(pt.pointerId);
            if (idx < 0) continue;
            PointerSlot& slot = slots_[idx];

            int32_t prevRow = slot.row;
            int32_t row = prevRow;
            float rawAbs = 60.0f;
            float pianoCX = slot.downKeyCenterX;
            int32_t pianoMidi = slot.downKeyMidi;
            float rowNormY = 0.5f;

            mapCoordinateToSurface(pt.x, pt.y, prevRow, false, row, rawAbs, pianoCX, pianoMidi, rowNormY);
            slot.row = row;

            float outPitch = PitchRounding::updatePointer(
                slot.pitchState, rawAbs, pt.x, pt.y, colW, rowH, eventTimeNs, scale_, pcfg
            );
            uint8_t cc74 = computeCC74(slot, pt.y, rowNormY);
            uint8_t press = computePressure(pt);
            slot.targetOutPitch = outPitch;
            slot.targetCC74 = cc74;
            slot.targetPressure = press;
            slot.lastPressure = press;
            slot.lastY = pt.y;

            float dtTouch = 0.008f;
            if (eventTimeNs > slot.lastRenderNs && slot.lastRenderNs > 0) {
                dtTouch = std::clamp(static_cast<float>(eventTimeNs - slot.lastRenderNs) * 1e-9f, 0.001f, 0.05f);
            }
            slot.lastRenderNs = eventTimeNs;

            if (cfg_.glideTimeMs <= 0.5f || cfg_.articulation == ARTICULATION_SNAP) {
                slot.renderedPitch = outPitch;
                slot.renderedCC74 = static_cast<float>(cc74);
            } else {
                float glideTau = std::max(cfg_.glideTimeMs * 0.001f, 0.001f);
                float alphaPitch = 1.0f - std::exp(-dtTouch / glideTau);
                slot.renderedPitch += alphaPitch * (outPitch - slot.renderedPitch);
                float ccTau = std::min(glideTau, 0.018f);
                float alphaCC = 1.0f - std::exp(-dtTouch / ccTau);
                slot.renderedCC74 += alphaCC * (static_cast<float>(cc74) - slot.renderedCC74);
            }
            uint8_t emitCC74 = static_cast<uint8_t>(std::clamp(static_cast<int>(std::lround(slot.renderedCC74)), 0, 127));
            slot.lastCC74 = emitCC74;

            uint8_t currentAnchor = allocator_.getAnchorNote(pt.pointerId);
            float bendDelta = slot.renderedPitch - static_cast<float>(currentAnchor);

            bool crossRowChanged = (cfg_.crossStringLegato && row != prevRow);
            int32_t targetCandidate = std::clamp(slot.pitchState.currentTargetNote, 0, 127);
            bool snapChanged = (cfg_.articulation == ARTICULATION_SNAP &&
                                targetCandidate != static_cast<int32_t>(currentAnchor));
            bool exceededBendRange = (std::fabs(bendDelta) > std::max(bendLimit - 0.5f, 1.0f));
            bool bendReanchor = false;

            if (!crossRowChanged && !snapChanged && exceededBendRange) {
                int32_t fastTarget = std::clamp(scale_.snapImmediate(slot.renderedPitch), 0, 127);
                if (fastTarget != static_cast<int32_t>(currentAnchor)) {
                    targetCandidate = fastTarget;
                    slot.pitchState.currentTargetNote = fastTarget;
                    bendReanchor = true;
                }
            }

            if (crossRowChanged || snapChanged || bendReanchor) {
                int32_t newAnchor = targetCandidate;
                if (crossRowChanged && cfg_.articulation != ARTICULATION_SNAP) {
                    newAnchor = std::clamp(scale_.snapImmediate(outPitch), 0, 127);
                    slot.pitchState.currentTargetNote = newAnchor;
                    slot.renderedPitch = outPitch;
                }
                float newDelta = slot.renderedPitch - static_cast<float>(newAnchor);
                if (cfg_.articulation == ARTICULATION_SNAP) {
                    newDelta = scale_.getMicrotonalOffsetSemis(newAnchor) + slot.pitchState.lastVibratoOsc;
                    slot.renderedPitch = static_cast<float>(newAnchor) + newDelta;
                }
                slot.renderedCC74 = static_cast<float>(cc74);
                slot.lastCC74 = cc74;
                uint8_t vel = computeVelocity(pt, rowNormY);
                slot.lastVelocity = vel;
                txLen += allocator_.retriggerOnPointer(
                    pt.pointerId,
                    static_cast<uint8_t>(newAnchor),
                    vel,
                    newDelta,
                    cc74,
                    press,
                    whammySemis_,
                    txBuf + txLen,
                    kMaxTx - txLen
                );
                if (row >= 0 && row < 8) {
                    stringEnergy_[row] = 0.85f;
                }
            } else {
                txLen += allocator_.updateExpression(
                    pt.pointerId,
                    bendDelta,
                    emitCC74,
                    press,
                    whammySemis_,
                    txBuf + txLen,
                    kMaxTx - txLen
                );
                if (row >= 0 && row < 8 && std::fabs(slot.pitchState.vxSmooth) > 1.5f) {
                    stringEnergy_[row] = std::max(stringEnergy_[row], 0.55f);
                }
            }
        }

        if (txLen > kMaxTx - 24) {
            enqueueBytes(txBuf, txLen);
            txLen = 0;
        }
    }

    bool prevGliding = hasGlidingVoices_.load(std::memory_order_relaxed);
    updateHasGlidingVoicesLocked();
    if (txLen > 0) {
        enqueueBytes(txBuf, txLen);
    } else if (!prevGliding && hasGlidingVoices_.load(std::memory_order_acquire)) {
        queueCv_.notify_one();
    }
}

void InstrumentEngine::setWhammy(float normalizedMinus1To1) {
    std::lock_guard<std::mutex> lock(stateMtx_);
    whammyNorm_ = std::clamp(normalizedMinus1To1, -1.0f, 1.0f);
    whammySemis_ = whammyNorm_ * cfg_.masterWhammyRange;

    uint8_t tx[256];
    int len = 0;
    if (cfg_.mpeEnabled) {
        uint16_t pb = MidiPacketBuilder::semitonesToPitchBend14(whammySemis_, cfg_.masterWhammyRange);
        len += MidiPacketBuilder::writePitchBend(tx + len, 0, pb);
    }

    if (cfg_.addWhammyToMembers) {
        bool anyActive = false;
        for (const auto& s : slots_) {
            if (!s.active) continue;
            anyActive = true;
            uint8_t anchor = allocator_.getAnchorNote(s.pointerId);
            float bendDelta = s.renderedPitch - static_cast<float>(anchor);
            len += allocator_.updateExpression(
                s.pointerId,
                bendDelta,
                s.lastCC74,
                s.lastPressure,
                whammySemis_,
                tx + len,
                static_cast<int>(sizeof(tx)) - len
            );
        }
        if (!cfg_.mpeEnabled && !anyActive) {
            uint16_t pb = MidiPacketBuilder::semitonesToPitchBend14(whammySemis_, cfg_.masterWhammyRange);
            len += MidiPacketBuilder::writePitchBend(tx + len, cfg_.stdChannel, pb);
        }
    } else if (!cfg_.mpeEnabled) {
        uint16_t pb = MidiPacketBuilder::semitonesToPitchBend14(whammySemis_, cfg_.masterWhammyRange);
        len += MidiPacketBuilder::writePitchBend(tx + len, cfg_.stdChannel, pb);
    }
    if (len > 0) enqueueBytes(tx, len);
}

void InstrumentEngine::setModCC1(float normalized0To1) {
    std::lock_guard<std::mutex> lock(stateMtx_);
    modCC1Norm_ = std::clamp(normalized0To1, 0.0f, 1.0f);
    uint8_t val = static_cast<uint8_t>(std::clamp(static_cast<int>(std::lround(modCC1Norm_ * 127.0f)), 0, 127));
    if (val != lastModCC1_) {
        lastModCC1_ = val;
        uint8_t tx[8];
        int len = MidiPacketBuilder::writeCC(tx, cfg_.mpeEnabled ? 0 : cfg_.stdChannel, 1, val);
        enqueueBytes(tx, len);
    }
}

void InstrumentEngine::setExpressionXY(float normX0To1, float normY0To1) {
    std::lock_guard<std::mutex> lock(stateMtx_);
    uint8_t vx = static_cast<uint8_t>(std::clamp(static_cast<int>(std::lround(normX0To1 * 127.0f)), 0, 127));
    uint8_t vy = static_cast<uint8_t>(std::clamp(static_cast<int>(std::lround(normY0To1 * 127.0f)), 0, 127));
    uint8_t ch = cfg_.mpeEnabled ? 0 : cfg_.stdChannel;
    uint8_t tx[16];
    int len = 0;
    if (vx != lastExprX_) {
        lastExprX_ = vx;
        len += MidiPacketBuilder::writeCC(tx + len, ch, 1, vx);
    }
    if (vy != lastExprY_) {
        lastExprY_ = vy;
        len += MidiPacketBuilder::writeCC(tx + len, ch, 74, vy);
    }
    if (len > 0) enqueueBytes(tx, len);
}

void InstrumentEngine::setSustain(bool down) {
    std::lock_guard<std::mutex> lock(stateMtx_);
    sustainOn_ = down;
    uint8_t tx[8];
    uint8_t ch = cfg_.mpeEnabled ? 0 : cfg_.stdChannel;
    int len = MidiPacketBuilder::writeCC(tx, ch, 64, down ? 127 : 0);
    enqueueBytes(tx, len);
}

void InstrumentEngine::sendTestNote(bool down, int32_t midiNote) {
    std::lock_guard<std::mutex> lock(stateMtx_);
    uint8_t note = static_cast<uint8_t>(std::clamp(midiNote, 0, 127));
    uint8_t ch = cfg_.mpeEnabled ? 1 : cfg_.stdChannel;
    uint8_t tx[16];
    int len = 0;
    if (down) {
        len += MidiPacketBuilder::writePitchBend(tx + len, ch, 8192);
        len += MidiPacketBuilder::writeCC(tx + len, ch, 74, 64);
        len += MidiPacketBuilder::writeNoteOn(tx + len, ch, note, 108);
    } else {
        len += MidiPacketBuilder::writeNoteOff(tx + len, ch, note, 0);
    }
    enqueueBytes(tx, len);
}

void InstrumentEngine::sendMpeInitSequence() {
    std::lock_guard<std::mutex> lock(stateMtx_);
    if (!cfg_.mpeEnabled) return;
    uint8_t tx[64];
    int len = MidiPacketBuilder::writeMpeInit(
        tx,
        15,
        static_cast<uint8_t>(std::clamp(static_cast<int>(cfg_.masterWhammyRange), 1, 96)),
        static_cast<uint8_t>(std::clamp(static_cast<int>(cfg_.mpeBendRange), 1, 96))
    );
    enqueueBytes(tx, len);
}

void InstrumentEngine::triggerPanic() {
    std::lock_guard<std::mutex> lock(stateMtx_);
    uint8_t tx[256];
    int len = allocator_.releaseAll(tx, sizeof(tx));
    for (auto& s : slots_) s = PointerSlot{};
    hasGlidingVoices_.store(false, std::memory_order_release);
    for (auto& e : stringEnergy_) e = 0.0f;
    sustainOn_ = false;
    whammyNorm_ = 0.0f;
    whammySemis_ = 0.0f;
    if (len > 0) {
        enqueueBytes(tx, len);
    }
    uint8_t resetBuf[256];
    int rLen = MidiPacketBuilder::writeAllChannelReset(resetBuf);
    if (rLen > 0) {
        enqueueBytes(resetBuf, rLen);
    }
}

void InstrumentEngine::getVisualSnapshot(VisualSnapshot& out, float dtSec) {
    std::lock_guard<std::mutex> lock(stateMtx_);
    out.activeCount = 0;
    float colW = std::max(cfg_.surfaceWidth / static_cast<float>(cfg_.numCols), 16.0f);

    float vibSum = 0.0f;
    float bendSum = 0.0f;
    float cc74Sum = 0.0f;

    for (int i = 0; i < kMaxPointers; ++i) {
        if (!slots_[i].active || !allocator_.hasPointer(slots_[i].pointerId)) continue;
        const auto& s = slots_[i];
        int mIdx = out.activeCount++;
        auto& m = out.markers[mIdx];
        m.pointerId = s.pointerId;
        m.row = s.row;
        m.targetNote = s.pitchState.currentTargetNote;
        m.channel = allocator_.getChannelForPointer(s.pointerId);
        m.cc74 = s.lastCC74;
        m.pressure = s.lastPressure;
        m.x = s.pitchState.lastX;
        m.y = s.pitchState.lastY;
        m.vibratoOsc = s.pitchState.lastVibratoOsc;

        float anchor = static_cast<float>(allocator_.getAnchorNote(s.pointerId));
        m.bendSemis = s.renderedPitch - anchor;
        if (cfg_.surfaceMode == SURFACE_FRETBOARD) {
            m.continuousCol = (s.renderedPitch - static_cast<float>(getRowBaseMidi(s.row))) + 0.5f;
        } else if (cfg_.surfaceMode == SURFACE_ISOMORPHIC_GRID) {
            float step = std::max(static_cast<float>(cfg_.gridHorizStep), 1.0f);
            m.continuousCol = (s.renderedPitch - static_cast<float>(getRowBaseMidi(s.row))) / step + 0.5f;
        } else {
            m.continuousCol = s.pitchState.lastX / colW;
        }

        vibSum += std::fabs(m.vibratoOsc);
        bendSum += std::clamp(m.bendSemis / 2.0f, -1.0f, 1.0f);
        cc74Sum += static_cast<float>(m.cc74) / 127.0f;
    }

    float decay = std::exp(-dtSec * 6.5f);
    for (int r = 0; r < 8; ++r) {
        stringEnergy_[r] *= decay;
        if (stringEnergy_[r] < 0.01f) stringEnergy_[r] = 0.0f;
        out.stringEnergy[r] = stringEnergy_[r];
    }

    if (out.activeCount > 0) {
        float cnt = static_cast<float>(out.activeCount);
        out.vibratoActivity = std::clamp(vibSum / cnt, 0.0f, 1.0f);
        out.meanBendNorm = std::clamp(bendSum / cnt, -1.0f, 1.0f);
        out.meanCC74Norm = std::clamp(cc74Sum / cnt, 0.0f, 1.0f);
    } else {
        out.vibratoActivity = 0.0f;
        out.meanBendNorm = whammyNorm_;
        out.meanCC74Norm = modCC1Norm_;
    }
    out.activeChannelMask = allocator_.getActiveChannelMask();
    out.whammyValue = whammyNorm_;
    out.modCC1Value = modCC1Norm_;
    out.sustainActive = sustainOn_;
}

void InstrumentEngine::enqueueBytes(const uint8_t* data, int len) {
    if (!data || len <= 0) return;
    recordLogMessages(data, len);

    {
        std::lock_guard<std::mutex> qlock(queueMtx_);
        int offset = 0;
        while (offset < len) {
            int maxEnd = std::min(len, offset + kMaxPacketBytes);
            int end = offset;
            if (maxEnd == len) {
                end = len;
            } else {
                // Split strictly on complete MIDI message boundaries
                int cursor = offset;
                while (cursor < maxEnd) {
                    uint8_t status = data[cursor];
                    if ((status & 0x80) == 0) {
                        ++cursor;
                        continue;
                    }
                    uint8_t hi = status & 0xF0;
                    int msgLen = (hi == 0xC0 || hi == 0xD0) ? 2 : 3;
                    if (cursor + msgLen <= maxEnd) {
                        cursor += msgLen;
                        end = cursor;
                    } else {
                        break;
                    }
                }
                if (end <= offset) {
                    end = maxEnd;
                }
            }

            int chunkLen = end - offset;
            if (ringCount_ >= kRingCapacity) {
                // Drop oldest slot to stay ultra-low-latency rather than blocking touch thread
                ringHead_ = (ringHead_ + 1) % kRingCapacity;
                --ringCount_;
            }
            auto& slot = ring_[ringTail_];
            slot.len = static_cast<uint16_t>(chunkLen);
            std::memcpy(slot.data.data(), data + offset, static_cast<size_t>(chunkLen));
            ringTail_ = (ringTail_ + 1) % kRingCapacity;
            ++ringCount_;
            offset = end;
        }
    }
    queueCv_.notify_one();
}

void InstrumentEngine::recordLogMessages(const uint8_t* data, int len) {
    std::lock_guard<std::mutex> lock(logMtx_);
    int i = 0;
    uint64_t ts = static_cast<uint64_t>(steadyNowNs());
    while (i < len) {
        uint8_t status = data[i];
        if ((status & 0x80) == 0) { ++i; continue; }
        int msgLen = 3;
        uint8_t hi = status & 0xF0;
        if (hi == 0xC0 || hi == 0xD0) msgLen = 2;
        if (i + msgLen > len) break;

        MidiLogEntry& entry = logs_[logHead_];
        entry.timestampNs = ts;
        entry.len = static_cast<uint8_t>(msgLen);
        for (int b = 0; b < msgLen; ++b) entry.bytes[b] = data[i + b];
        logHead_ = (logHead_ + 1) % kLogCapacity;
        if (logCount_ < kLogCapacity) ++logCount_;
        i += msgLen;
    }
}

int InstrumentEngine::getRecentLogs(MidiLogEntry* outEntries, int maxEntries) {
    std::lock_guard<std::mutex> lock(logMtx_);
    int n = std::min(logCount_, maxEntries);
    int start = (logHead_ - n + kLogCapacity) % kLogCapacity;
    for (int i = 0; i < n; ++i) {
        outEntries[i] = logs_[(start + i) % kLogCapacity];
    }
    return n;
}

bool InstrumentEngine::popMidiChunkWait(MidiPacketChunk& out, const std::atomic<bool>& running) {
    std::unique_lock<std::mutex> lock(queueMtx_);
    queueCv_.wait(lock, [&] { return ringCount_ > 0 || !running.load(std::memory_order_acquire); });
    if (ringCount_ <= 0) return false;
    out = ring_[ringHead_];
    ringHead_ = (ringHead_ + 1) % kRingCapacity;
    --ringCount_;
    return true;
}

InstrumentEngine::PopResult InstrumentEngine::popNextOrGlideTick(
    MidiPacketChunk& out,
    const std::atomic<bool>& running
) {
    std::unique_lock<std::mutex> lock(queueMtx_);
    while (true) {
        if (ringCount_ > 0) {
            out = ring_[ringHead_];
            ringHead_ = (ringHead_ + 1) % kRingCapacity;
            --ringCount_;
            return PopResult::CHUNK;
        }
        if (!running.load(std::memory_order_acquire)) {
            return PopResult::STOP;
        }
        if (hasGlidingVoices_.load(std::memory_order_acquire)) {
            bool woken = queueCv_.wait_for(
                lock,
                std::chrono::milliseconds(4),
                [&] { return ringCount_ > 0 || !running.load(std::memory_order_acquire); }
            );
            if (!woken && ringCount_ == 0 && running.load(std::memory_order_acquire)) {
                return PopResult::TICK_GLIDE;
            }
        } else {
            queueCv_.wait(
                lock,
                [&] {
                    return ringCount_ > 0 ||
                           !running.load(std::memory_order_acquire) ||
                           hasGlidingVoices_.load(std::memory_order_acquire);
                }
            );
        }
    }
}

void InstrumentEngine::updateHasGlidingVoicesLocked() {
    if (cfg_.glideTimeMs <= 0.5f || cfg_.articulation == ARTICULATION_SNAP) {
        hasGlidingVoices_.store(false, std::memory_order_release);
        return;
    }
    bool gliding = false;
    for (const auto& s : slots_) {
        if (!s.active) continue;
        if (std::fabs(s.targetOutPitch - s.renderedPitch) > 0.002f ||
            std::fabs(static_cast<float>(s.targetCC74) - s.renderedCC74) > 0.35f) {
            gliding = true;
            break;
        }
    }
    hasGlidingVoices_.store(gliding, std::memory_order_release);
}

void InstrumentEngine::tickGlideInterpolation(float dtSec) {
    if (!hasGlidingVoices_.load(std::memory_order_acquire)) return;
    std::lock_guard<std::mutex> lock(stateMtx_);

    if (cfg_.glideTimeMs <= 0.5f || cfg_.articulation == ARTICULATION_SNAP) {
        hasGlidingVoices_.store(false, std::memory_order_release);
        return;
    }

    float dt = std::clamp(dtSec, 0.001f, 0.05f);
    float glideTau = std::max(cfg_.glideTimeMs * 0.001f, 0.001f);
    float alphaPitch = 1.0f - std::exp(-dt / glideTau);
    float ccTau = std::min(glideTau, 0.018f);
    float alphaCC = 1.0f - std::exp(-dt / ccTau);
    float bendLimit = cfg_.mpeEnabled ? cfg_.mpeBendRange : cfg_.stdBendRange;

    uint8_t txBuf[256];
    int txLen = 0;
    constexpr int kMaxTx = sizeof(txBuf);
    bool stillGliding = false;

    for (auto& s : slots_) {
        if (!s.active || !allocator_.hasPointer(s.pointerId)) continue;
        float dp = std::fabs(s.targetOutPitch - s.renderedPitch);
        float dc = std::fabs(static_cast<float>(s.targetCC74) - s.renderedCC74);
        if (dp < 1e-5f && dc < 1e-4f) {
            continue;
        }

        if (dp <= 0.002f) {
            s.renderedPitch = s.targetOutPitch;
        } else {
            s.renderedPitch += alphaPitch * (s.targetOutPitch - s.renderedPitch);
            if (std::fabs(s.targetOutPitch - s.renderedPitch) > 0.002f) {
                stillGliding = true;
            } else {
                s.renderedPitch = s.targetOutPitch;
            }
        }

        if (dc <= 0.35f) {
            s.renderedCC74 = static_cast<float>(s.targetCC74);
        } else {
            s.renderedCC74 += alphaCC * (static_cast<float>(s.targetCC74) - s.renderedCC74);
            if (std::fabs(static_cast<float>(s.targetCC74) - s.renderedCC74) > 0.35f) {
                stillGliding = true;
            } else {
                s.renderedCC74 = static_cast<float>(s.targetCC74);
            }
        }

        uint8_t emitCC = static_cast<uint8_t>(std::clamp(static_cast<int>(std::lround(s.renderedCC74)), 0, 127));
        s.lastCC74 = emitCC;
        uint8_t anchor = allocator_.getAnchorNote(s.pointerId);
        float bendDelta = s.renderedPitch - static_cast<float>(anchor);

        if (std::fabs(bendDelta) > std::max(bendLimit - 0.5f, 1.0f)) {
            int32_t fastTarget = std::clamp(scale_.snapImmediate(s.renderedPitch), 0, 127);
            if (fastTarget != static_cast<int32_t>(anchor)) {
                s.pitchState.currentTargetNote = fastTarget;
                float newDelta = s.renderedPitch - static_cast<float>(fastTarget);
                txLen += allocator_.retriggerOnPointer(
                    s.pointerId,
                    static_cast<uint8_t>(fastTarget),
                    s.lastVelocity,
                    newDelta,
                    emitCC,
                    s.targetPressure,
                    whammySemis_,
                    txBuf + txLen,
                    kMaxTx - txLen
                );
                if (txLen > kMaxTx - 24) {
                    enqueueBytes(txBuf, txLen);
                    txLen = 0;
                }
                continue;
            }
        }

        txLen += allocator_.updateExpression(
            s.pointerId,
            bendDelta,
            emitCC,
            s.targetPressure,
            whammySemis_,
            txBuf + txLen,
            kMaxTx - txLen
        );
        if (txLen > kMaxTx - 24) {
            enqueueBytes(txBuf, txLen);
            txLen = 0;
        }
    }

    hasGlidingVoices_.store(stillGliding, std::memory_order_release);
    if (txLen > 0) {
        enqueueBytes(txBuf, txLen);
    }
}

void InstrumentEngine::wakeConsumer() {
    queueCv_.notify_all();
}

} // namespace geoshred
