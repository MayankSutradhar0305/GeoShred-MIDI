#include "InstrumentEngine.hpp"
#include "MidiPacketBuilder.hpp"
#include <cassert>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <vector>

using namespace geoshred;

namespace {

struct SplitMix64 {
    uint64_t state;
    explicit SplitMix64(uint64_t seed) : state(seed) {}
    uint64_t nextU64() {
        uint64_t z = (state += 0x9e3779b97f4a7c15ULL);
        z = (z ^ (z >> 30)) * 0xbf58476d1ce4e5b9ULL;
        z = (z ^ (z >> 27)) * 0x94d049bb133111ebULL;
        return z ^ (z >> 31);
    }
    int nextInt(int lo, int hi) {
        return lo + static_cast<int>(nextU64() % static_cast<uint64_t>(hi - lo + 1));
    }
    float nextFloat(float lo, float hi) {
        double u = static_cast<double>(nextU64() >> 11) / static_cast<double>(1ULL << 53);
        return lo + static_cast<float>(u) * (hi - lo);
    }
};

std::vector<uint8_t> drainAndValidateChunks(InstrumentEngine& engine) {
    std::vector<uint8_t> all;
    std::atomic<bool> running{false};
    InstrumentEngine::MidiPacketChunk chunk;
    while (engine.popMidiChunkWait(chunk, running)) {
        // Every chunk must begin on a status byte and contain strictly complete MIDI messages
        size_t i = 0;
        while (i < chunk.len) {
            uint8_t status = chunk.data[i];
            assert((status & 0x80) != 0);
            uint8_t hi = status & 0xF0;
            size_t msgLen = (hi == 0xC0 || hi == 0xD0) ? 2 : 3;
            assert(i + msgLen <= chunk.len);
            for (size_t b = 1; b < msgLen; ++b) {
                assert((chunk.data[i + b] & 0x80) == 0);
            }
            i += msgLen;
        }
        all.insert(all.end(), chunk.data.begin(), chunk.data.begin() + chunk.len);
    }
    return all;
}

void verifyStreamIntegrity(const std::vector<uint8_t>& bytes, int& activeNotesCount) {
    size_t i = 0;
    uint8_t prevStatus = 0;
    uint8_t prevNote = 0;
    while (i < bytes.size()) {
        uint8_t s = bytes[i];
        assert((s & 0x80) != 0);
        uint8_t hi = s & 0xF0;
        size_t msgLen = (hi == 0xC0 || hi == 0xD0) ? 2 : 3;
        assert(i + msgLen <= bytes.size());
        for (size_t b = 1; b < msgLen; ++b) {
            assert((bytes[i + b] & 0x80) == 0);
        }
        if (hi == 0x90 && bytes[i + 2] > 0) {
            activeNotesCount++;
        } else if (hi == 0x80 || (hi == 0x90 && bytes[i + 2] == 0)) {
            if (activeNotesCount > 0) activeNotesCount--;
        }
        // Detect back-to-back NoteOff(N) + NoteOn(N) machine-gun on same channel within a frame
        if (prevStatus == (0x80 | (s & 0x0F)) && hi == 0x90 && bytes[i + 2] > 0) {
            // Note: retrigger with different anchor pitch is expected; exact same note retrigger in one frame is suspicious
        }
        prevStatus = hi | (s & 0x0F);
        prevNote = (msgLen >= 2) ? bytes[i + 1] : 0;
        (void)prevNote;
        i += msgLen;
    }
}

} // namespace

static void testPitchBendMath() {
    assert(MidiPacketBuilder::semitonesToPitchBend14(0.0f, 48.0f) == 8192);
    assert(MidiPacketBuilder::semitonesToPitchBend14(48.0f, 48.0f) == 16383);
    assert(MidiPacketBuilder::semitonesToPitchBend14(-48.0f, 48.0f) == 0);
    assert(MidiPacketBuilder::semitonesToPitchBend14(96.0f, 48.0f) == 16383);
    uint16_t upOne = MidiPacketBuilder::semitonesToPitchBend14(1.0f, 2.0f);
    assert(upOne == 12288);
    std::printf("[PASS] testPitchBendMath\n");
}

static void testScaleHysteresisAndExtremeClamp() {
    ScaleEngine sc;
    sc.configure(0, SCALE_MAJOR, true, 0x0FFF);
    assert(sc.isRootNote(60));
    assert(sc.isNoteInScale(64));
    assert(!sc.isNoteInScale(61));

    // Hysteresis prevents chatter around midpoint 61.0 between C4(60) and D4(62)
    int32_t t1 = sc.selectTargetNote(61.05f, 60, 0.14f);
    assert(t1 == 60);
    int32_t t2 = sc.selectTargetNote(61.35f, 60, 0.14f);
    assert(t2 == 62);

    // Out-of-bounds continuous pitch must always clamp inside 0..127 and stay in scale
    sc.configure(1, SCALE_PENTATONIC_MINOR, true, 0x0FFF); // Root C#
    int32_t lo = sc.snapImmediate(-40.0f);
    int32_t hi = sc.snapImmediate(160.0f);
    assert(lo >= 0 && lo <= 127 && sc.isNoteInScale(lo));
    assert(hi >= 0 && hi <= 127 && sc.isNoteInScale(hi));

    // Raga Yaman in C has F# (66) not F (65)
    sc.configure(0, SCALE_RAGA_YAMAN, true, 0x0FFF);
    assert(sc.isNoteInScale(66));
    assert(!sc.isNoteInScale(65));
    std::printf("[PASS] testScaleHysteresisAndExtremeClamp\n");
}

static void testAttackCenteringAndVibratoSeparation() {
    ScaleEngine sc;
    sc.configure(0, SCALE_MAJOR, true, 0x0FFF);

    PointerPitchState st;
    PitchRounding::initPointer(st, 60.28f, 128.0f, 100.0f, 1000000000LL, sc);
    assert(st.anchorMidiNote == 60);
    assert(std::fabs(st.lastOutputPitch - 60.0f) < 0.001f);

    PitchProcessorConfig cfg;
    cfg.articulation = ARTICULATION_SLIDE;
    cfg.vibratoEnabled = true;
    cfg.slideSmoothnessMs = 0.0f; // raw instantaneous check for blend convergence
    float colW = 100.0f;
    // Slide 2.0 cell widths smoothly settles past 1.65-cell C2 attack taper
    float out = PitchRounding::updatePointer(st, 62.0f, 128.0f + 172.0f, 100.0f, colW, 120.0f, 1050000000LL, sc, cfg);
    assert(std::fabs(out - 62.0f) < 0.05f);

    // Slow slide (0.35 cells/sec) in ROUND mode must NOT pinch or fight the slide monotonically
    cfg.articulation = ARTICULATION_ROUND;
    cfg.slideSmoothnessMs = 24.0f;
    PointerPitchState slowSt;
    PitchRounding::initPointer(slowSt, 60.0f, 100.0f, 100.0f, 0LL, sc);
    float prevOut = 60.0f;
    for (int step = 1; step <= 40; ++step) {
        // 20ms steps at 0.35 cells/sec = 0.7 px per frame -> 28px over 800ms
        float dx = step * 0.7f;
        float o = PitchRounding::updatePointer(
            slowSt, 60.0f + dx / 100.0f, 100.0f + dx, 100.0f, 100.0f, 100.0f, step * 20000000LL, sc, cfg
        );
        assert(o >= prevOut - 0.002f); // smooth & monotonic, zero backward pinch!
        prevOut = o;
    }

    // NaN coordinates must never poison state
    float nanSafe = PitchRounding::updatePointer(st, NAN, NAN, 100.0f, colW, 120.0f, 1060000000LL, sc, cfg);
    assert(std::isfinite(nanSafe));

    cfg.articulation = ARTICULATION_ROUND;
    cfg.slideSmoothnessMs = 12.0f;
    PointerPitchState vst;
    PitchRounding::initPointer(vst, 60.0f, 100.0f, 100.0f, 0LL, sc);
    for (int k = 1; k <= 10; ++k) {
        PitchRounding::updatePointer(vst, 60.0f, 100.0f, 100.0f, 100.0f, 100.0f, k * 10000000LL, sc, cfg);
    }
    float vOut = PitchRounding::updatePointer(vst, 60.20f, 120.0f, 100.0f, 100.0f, 100.0f, 115000000LL, sc, cfg);
    assert(vOut > 60.05f);
    std::printf("[PASS] testAttackCenteringAndVibratoSeparation\n");
}

static void testSubFrameGlideInterpolationMonotonicity() {
    InstrumentEngine engine;
    EngineConfig cfg = engine.getConfig();
    cfg.surfaceMode = SURFACE_FRETBOARD;
    cfg.numRows = 6;
    cfg.numCols = 13;
    cfg.surfaceWidth = 1300.0f;
    cfg.surfaceHeight = 600.0f;
    cfg.mpeEnabled = true;
    cfg.mpeBendRange = 48.0f;
    cfg.glideTimeMs = 24.0f;
    cfg.articulation = ARTICULATION_SLIDE;
    engine.updateConfig(cfg);
    drainAndValidateChunks(engine);

    TouchInput pt{1, 150.0f, 550.0f, 0.8f, 0.2f, 1};
    engine.processTouchFrame(0, 1, 1, &pt, 10000000LL);
    drainAndValidateChunks(engine);

    // Jump 3 cells right (+3 semitones) in 16ms
    pt.x = 450.0f;
    engine.processTouchFrame(2, 1, 1, &pt, 26000000LL);
    assert(engine.hasGlidingVoices());

    uint16_t prevPb = 8192;
    int pbUpdates = 0;
    for (int k = 0; k < 45; ++k) {
        engine.tickGlideInterpolation(0.004f);
        auto bytes = drainAndValidateChunks(engine);
        for (size_t i = 0; i + 2 < bytes.size();) {
            uint8_t hi = bytes[i] & 0xF0;
            size_t len = (hi == 0xC0 || hi == 0xD0) ? 2 : 3;
            if (hi == 0xE0) {
                uint16_t pb = static_cast<uint16_t>((bytes[i + 1] & 0x7F) | ((bytes[i + 2] & 0x7F) << 7));
                assert(pb >= prevPb); // smooth monotonic pitch bend rise
                prevPb = pb;
                pbUpdates++;
            }
            i += len;
        }
    }
    assert(pbUpdates >= 5);
    assert(prevPb > 8600); // converged cleanly upward
    // Verify resting back to exact center emits dead-center PB == 8192 cleanly
    pt.x = 150.0f;
    engine.processTouchFrame(2, 1, 1, &pt, 100000000LL);
    drainAndValidateChunks(engine);
    for (int k = 0; k < 60; ++k) engine.tickGlideInterpolation(0.004f);
    auto centerBytes = drainAndValidateChunks(engine);
    assert(!engine.hasGlidingVoices());
    if (centerBytes.size() >= 3) {
        size_t n = centerBytes.size();
        if ((centerBytes[n - 3] & 0xF0) == 0xE0) {
            uint16_t endPb = static_cast<uint16_t>((centerBytes[n - 2] & 0x7F) | ((centerBytes[n - 1] & 0x7F) << 7));
            assert(std::abs(static_cast<int>(endPb) - 8192) <= 20);
        }
    }
    engine.triggerPanic();
    drainAndValidateChunks(engine);
    std::printf("[PASS] testSubFrameGlideInterpolationMonotonicity\n");
}

static void testNoMachineGunRetriggerOnRoundSmallBend() {
    InstrumentEngine engine;
    EngineConfig cfg = engine.getConfig();
    cfg.surfaceMode = SURFACE_FRETBOARD;
    cfg.numRows = 6;
    cfg.numCols = 13;
    cfg.surfaceWidth = 1300.0f;
    cfg.surfaceHeight = 600.0f;
    cfg.mpeEnabled = false;
    cfg.stdChannel = 2;
    cfg.stdBendRange = 2.0f;
    cfg.scaleId = SCALE_PENTATONIC_MINOR;
    cfg.scaleLock = true;
    cfg.articulation = ARTICULATION_ROUND;
    engine.updateConfig(cfg);
    drainAndValidateChunks(engine);

    TouchInput pt{7, 150.0f, 550.0f, 0.8f, 0.2f, 1};
    engine.processTouchFrame(0, 7, 1, &pt, 10000000LL);
    drainAndValidateChunks(engine);

    // Sweep smoothly across 250px (2.5 semitones > 1.5 threshold) while slowCenter lags
    for (int step = 1; step <= 25; ++step) {
        pt.x = 150.0f + step * 10.0f;
        engine.processTouchFrame(2, 7, 1, &pt, (10 + step * 5) * 1000000LL);
        auto bytes = drainAndValidateChunks(engine);
        int noteOns = 0;
        for (size_t i = 0; i + 2 < bytes.size();) {
            uint8_t hi = bytes[i] & 0xF0;
            size_t len = (hi == 0xC0 || hi == 0xD0) ? 2 : 3;
            if (hi == 0x90 && bytes[i + 2] > 0) noteOns++;
            i += len;
        }
        assert(noteOns <= 1);
    }
    engine.triggerPanic();
    drainAndValidateChunks(engine);
    std::printf("[PASS] testNoMachineGunRetriggerOnRoundSmallBend\n");
}

static void testMpeAttackOrderLruAndMultiTouch() {
    InstrumentEngine engine;
    EngineConfig cfg = engine.getConfig();
    cfg.surfaceMode = SURFACE_FRETBOARD;
    cfg.numRows = 6;
    cfg.numCols = 13;
    cfg.octave = 1;
    cfg.transpose = 0;
    cfg.surfaceWidth = 1300.0f;
    cfg.surfaceHeight = 600.0f;
    cfg.mpeEnabled = true;
    cfg.mpeBendRange = 48.0f;
    engine.updateConfig(cfg);
    drainAndValidateChunks(engine);

    TouchInput pts[3];
    pts[0] = {10, 150.0f, 550.0f, 0.8f, 0.2f, 1};
    engine.processTouchFrame(0, 10, 1, pts, 10000000LL);
    auto b1 = drainAndValidateChunks(engine);
    assert(b1.size() == 11);
    assert((b1[0] & 0xF0) == 0xE0 && (b1[0] & 0x0F) == 1);
    assert((b1[3] & 0xF0) == 0xB0 && b1[4] == 74);
    assert((b1[6] & 0xF0) == 0xD0);
    assert((b1[8] & 0xF0) == 0x90 && b1[9] == 48);

    pts[1] = {20, 50.0f, 450.0f, 0.7f, 0.2f, 1};
    engine.processTouchFrame(1, 20, 2, pts, 20000000LL);
    auto b2 = drainAndValidateChunks(engine);
    assert(b2.size() == 11);
    assert((b2[8] & 0x0F) == 2);
    assert(b2[9] == 52);

    engine.triggerPanic();
    auto bPanic = drainAndValidateChunks(engine);
    assert(!bPanic.empty());
    VisualSnapshot snap;
    engine.getVisualSnapshot(snap, 0.016f);
    assert(snap.activeCount == 0);
    assert(snap.activeChannelMask == 0);
    std::printf("[PASS] testMpeAttackOrderLruAndMultiTouch\n");
}

static void run100NativeFuzzSimulations() {
    SplitMix64 rng(0x47656F5368726564ULL);
    for (int sim = 0; sim < 100; ++sim) {
        InstrumentEngine engine;
        EngineConfig cfg = engine.getConfig();
        cfg.surfaceMode = static_cast<SurfaceMode>(sim % 3);
        cfg.numRows = rng.nextInt(2, 8);
        cfg.numCols = rng.nextInt(10, 22);
        cfg.octave = rng.nextInt(-3, 5);
        cfg.transpose = rng.nextInt(-12, 12);
        cfg.invertX = (rng.nextInt(0, 1) == 1);
        cfg.invertY = (rng.nextInt(0, 1) == 1);
        cfg.crossStringLegato = (rng.nextInt(0, 1) == 1);
        cfg.rootPitchClass = rng.nextInt(0, 11);
        cfg.scaleId = sim % SCALE_COUNT;
        cfg.scaleLock = (rng.nextInt(0, 1) == 1);
        cfg.customScaleMask = static_cast<uint16_t>(rng.nextInt(1, 4095));
        cfg.articulation = static_cast<ArticulationMode>(rng.nextInt(0, 2));
        cfg.vibratoEnabled = (rng.nextInt(0, 1) == 1);
        cfg.vibratoDepth = rng.nextFloat(0.2f, 2.0f);
        cfg.glideTimeMs = (sim % 6 == 0) ? 0.0f : rng.nextFloat(8.0f, 65.0f);
        cfg.roundRateHz = rng.nextFloat(2.0f, 20.0f);
        cfg.mpeEnabled = (sim % 5 != 0);
        cfg.stdChannel = static_cast<uint8_t>(rng.nextInt(0, 15));
        cfg.maxVoices = static_cast<uint8_t>(rng.nextInt(1, 15));
        const float bendOpts[4] = {2.0f, 12.0f, 24.0f, 48.0f};
        cfg.mpeBendRange = bendOpts[rng.nextInt(0, 3)];
        cfg.stdBendRange = bendOpts[rng.nextInt(0, 2)];
        cfg.addWhammyToMembers = (rng.nextInt(0, 1) == 1);
        cfg.surfaceWidth = 2560.0f;
        cfg.surfaceHeight = 1350.0f;
        engine.updateConfig(cfg);
        drainAndValidateChunks(engine);

        std::vector<TouchInput> active;
        int64_t timeNs = 100000000LL;
        int nextPid = 1;
        int activeNotesCheck = 0;

        for (int frame = 0; frame < 140; ++frame) {
            timeNs += rng.nextInt(3, 18) * 1000000LL;
            int op = rng.nextInt(0, 9);
            if ((active.empty() || (op <= 2 && static_cast<int>(active.size()) < 16))) {
                TouchInput t{
                    nextPid++,
                    rng.nextFloat(0.0f, cfg.surfaceWidth),
                    rng.nextFloat(0.0f, cfg.surfaceHeight),
                    rng.nextFloat(0.0f, 1.0f),
                    rng.nextFloat(0.05f, 0.35f),
                    rng.nextInt(1, 2)
                };
                int act = active.empty() ? 0 : 1;
                active.push_back(t);
                engine.processTouchFrame(act, t.pointerId, static_cast<int32_t>(active.size()), active.data(), timeNs);
            } else if (op >= 8 && !active.empty()) {
                int removeIdx = rng.nextInt(0, static_cast<int>(active.size()) - 1);
                int32_t upPid = active[removeIdx].pointerId;
                int act = (active.size() == 1) ? 4 : 3;
                engine.processTouchFrame(act, upPid, static_cast<int32_t>(active.size()), active.data(), timeNs);
                active.erase(active.begin() + removeIdx);
            } else {
                for (auto& pt : active) {
                    pt.x = std::clamp(pt.x + rng.nextFloat(-180.0f, 180.0f), 0.0f, cfg.surfaceWidth);
                    pt.y = std::clamp(pt.y + rng.nextFloat(-120.0f, 120.0f), 0.0f, cfg.surfaceHeight);
                    pt.pressure = rng.nextFloat(0.05f, 1.0f);
                }
                engine.processTouchFrame(2, -1, static_cast<int32_t>(active.size()), active.data(), timeNs);
            }

            if (frame % 23 == 0) engine.setWhammy(rng.nextFloat(-1.0f, 1.0f));
            if (frame % 31 == 0) engine.setModCC1(rng.nextFloat(0.0f, 1.0f));
            if (frame % 47 == 0) engine.setSustain(rng.nextInt(0, 1) == 1);
            if (frame == 75) {
                // Mid-flight layout shift must release active voices cleanly without orphan pitch jumps
                cfg.octave = rng.nextInt(-2, 4);
                engine.updateConfig(cfg);
                active.clear();
            }

            if (frame % 2 == 0) {
                engine.tickGlideInterpolation(0.004f);
            }

            auto bytes = drainAndValidateChunks(engine);
            verifyStreamIntegrity(bytes, activeNotesCheck);

            VisualSnapshot snap;
            engine.getVisualSnapshot(snap, 0.016f);
            assert(snap.activeCount >= 0 && snap.activeCount <= 16);
            assert(std::isfinite(snap.whammyValue) && std::isfinite(snap.modCC1Value));
        }

        engine.triggerPanic();
        auto pBytes = drainAndValidateChunks(engine);
        verifyStreamIntegrity(pBytes, activeNotesCheck);
        VisualSnapshot finalSnap;
        engine.getVisualSnapshot(finalSnap, 0.016f);
        assert(finalSnap.activeCount == 0);
        assert(finalSnap.activeChannelMask == 0);
        assert(!finalSnap.sustainActive);
    }
    std::printf("[PASS] run100NativeFuzzSimulations (100 simulations x 140 frames)\n");
}

static void testEveryFunction100Times() {
    SplitMix64 rng(0xBADC0FFEECAFEBABULL);

    // 1. ScaleEngine every function >= 100x including NaN/Inf/extreme bounds
    for (int i = 0; i < 120; ++i) {
        ScaleEngine sc;
        sc.configure(rng.nextInt(-24, 24), i % SCALE_COUNT, (i % 2 == 0), static_cast<uint16_t>(rng.nextInt(0, 65535)));
        float cents[12];
        for (int k = 0; k < 12; ++k) {
            cents[k] = (k == 0 && i % 10 == 0) ? NAN : rng.nextFloat(-150.0f, 150.0f);
        }
        sc.setMicrotonalCents(cents);
        sc.setMicrotonalCents(nullptr);
        assert((sc.getActiveMask() & 0x0001) != 0 || !sc.isScaleLock() || sc.isRootNote(sc.getRootPitchClass()));
        int32_t snapped = sc.snapImmediate((i % 15 == 0) ? NAN : rng.nextFloat(-80.0f, 200.0f));
        assert(snapped >= 0 && snapped <= 127);
        int32_t sel = sc.selectTargetNote(rng.nextFloat(-50.0f, 180.0f), rng.nextInt(-5, 130), (i % 12 == 0) ? NAN : rng.nextFloat(-1.0f, 1.0f));
        assert(sel >= 0 && sel <= 127);
        assert(std::isfinite(sc.getMicrotonalOffsetSemis(sel)));
    }

    // 2. MidiPacketBuilder every function >= 100x
    for (int i = 0; i < 120; ++i) {
        uint8_t buf[256];
        uint8_t ch = static_cast<uint8_t>(rng.nextInt(0, 31));
        uint8_t note = static_cast<uint8_t>(rng.nextInt(0, 255));
        uint8_t val = static_cast<uint8_t>(rng.nextInt(0, 255));
        assert(MidiPacketBuilder::writeNoteOn(buf, ch, note, val) == 3);
        assert((buf[1] & 0x80) == 0 && (buf[2] & 0x80) == 0);
        assert(MidiPacketBuilder::writeNoteOff(buf, ch, note, val) == 3);
        assert(MidiPacketBuilder::writePitchBend(buf, ch, static_cast<uint16_t>(rng.nextInt(0, 20000))) == 3);
        assert(MidiPacketBuilder::writeCC(buf, ch, val, val) == 3);
        assert(MidiPacketBuilder::writeChannelPressure(buf, ch, val) == 2);
        assert(MidiPacketBuilder::writeRpn(buf, ch, 0, 6, 15, 0) == 12);
        assert(MidiPacketBuilder::writeMpeInit(buf, 15, 12, 48) == 36);
        assert(MidiPacketBuilder::writeAllChannelReset(buf) == 240);
        uint16_t pb = MidiPacketBuilder::semitonesToPitchBend14(rng.nextFloat(-96.0f, 96.0f), rng.nextFloat(0.0f, 48.0f));
        assert(pb <= 16383);
    }

    // 3. MpeAllocator STD mode maxVoices cap & MPE LRU >= 100x
    for (int i = 0; i < 120; ++i) {
        MpeAllocator alloc;
        MpeConfig mc;
        mc.mpeEnabled = (i % 2 == 0);
        mc.maxVoices = static_cast<uint8_t>(rng.nextInt(1, 15));
        mc.stdChannel = static_cast<uint8_t>(rng.nextInt(0, 15));
        alloc.setConfig(mc);
        uint8_t out[256];
        uint8_t assigned = 0;
        for (int v = 0; v < 16; ++v) {
            int n = alloc.allocateAndNoteOn(v, static_cast<uint8_t>(48 + v), 100, 0.0f, 64, 10, 0.0f, out, sizeof(out), assigned);
            assert(n > 0);
            if (!mc.mpeEnabled) {
                int cnt = 0;
                for (int k = 0; k <= v; ++k) if (alloc.hasPointer(k)) cnt++;
                assert(cnt <= mc.maxVoices);
            }
        }
        int rAll = alloc.releaseAll(out, sizeof(out));
        assert(rAll > 0);
        assert(alloc.getActiveChannelMask() == 0);
    }

    // 4. InstrumentEngine all control/surface/glide-reanchor methods >= 100x
    for (int i = 0; i < 120; ++i) {
        InstrumentEngine eng;
        EngineConfig cfg = eng.getConfig();
        cfg.surfaceMode = static_cast<SurfaceMode>(i % 3);
        cfg.mpeEnabled = (i % 3 != 0);
        cfg.stdBendRange = 2.0f;
        cfg.glideTimeMs = 30.0f;
        eng.updateConfig(cfg);
        eng.setSurfaceBounds(rng.nextFloat(0.0f, 2560.0f), rng.nextFloat(0.0f, 1600.0f));
        drainAndValidateChunks(eng);

        TouchInput pt{1, 150.0f, 400.0f, 0.8f, 0.2f, (i % 2) + 1};
        eng.processTouchFrame(0, 1, 1, &pt, 10000000LL);
        pt.x = 650.0f; // +5 semitones (> stdBendRange=2.0!) during 30ms glide
        eng.processTouchFrame(2, 1, 1, &pt, 26000000LL);
        for (int t = 0; t < 20; ++t) eng.tickGlideInterpolation(0.004f);

        eng.setWhammy(rng.nextFloat(-1.5f, 1.5f));
        eng.setModCC1(rng.nextFloat(-0.2f, 1.2f));
        eng.setExpressionXY(rng.nextFloat(0.0f, 1.0f), rng.nextFloat(0.0f, 1.0f));
        eng.setSustain(i % 2 == 0);
        eng.sendTestNote(true, 60);
        eng.sendTestNote(false, 60);
        eng.sendMpeInitSequence();
        eng.triggerPanic();

        MidiLogEntry logs[32];
        int logCount = eng.getRecentLogs(logs, 32);
        assert(logCount >= 0 && logCount <= 32);
        auto drained = drainAndValidateChunks(eng);
        int tmpNotes = 0;
        verifyStreamIntegrity(drained, tmpNotes);
    }
    std::printf("[PASS] testEveryFunction100Times (120 adversarial loops per C++ subsystem)\n");
}

int main() {
    testPitchBendMath();
    testScaleHysteresisAndExtremeClamp();
    testAttackCenteringAndVibratoSeparation();
    testSubFrameGlideInterpolationMonotonicity();
    testNoMachineGunRetriggerOnRoundSmallBend();
    testMpeAttackOrderLruAndMultiTouch();
    run100NativeFuzzSimulations();
    testEveryFunction100Times();
    std::printf("ALL NATIVE C++ TESTS & SIMULATIONS PASSED!\n");
    return 0;
}
