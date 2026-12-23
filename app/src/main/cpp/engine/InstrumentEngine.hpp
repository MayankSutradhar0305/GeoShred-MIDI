#pragma once

#include "ScaleEngine.hpp"
#include "PitchRounding.hpp"
#include "MpeAllocator.hpp"
#include <array>
#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <mutex>

namespace geoshred {

enum SurfaceMode : int32_t {
    SURFACE_FRETBOARD = 0,
    SURFACE_PIANO = 1,
    SURFACE_ISOMORPHIC_GRID = 2
};

enum VelocityMode : int32_t {
    VELOCITY_HYBRID = 0,
    VELOCITY_VERTICAL_Y = 1,
    VELOCITY_FIXED = 2
};

enum Cc74Mode : int32_t {
    CC74_ROW_POSITION = 0,
    CC74_RELATIVE = 1
};

struct EngineConfig {
    SurfaceMode surfaceMode = SURFACE_FRETBOARD;
    int32_t numRows = 6;
    int32_t numCols = 13;
    int32_t baseOriginMidi = 35;     // B1 at octave 0 -> B2 (47) at octave 1, C3 (48) at col 1
    int32_t octave = 1;
    int32_t transpose = 0;
    std::array<int32_t, 8> rowIntervals = {5, 5, 5, 5, 5, 5, 5, 5};
    int32_t gridHorizStep = 1;
    int32_t gridVertStep = 5;
    bool invertX = false;
    bool invertY = false;
    bool crossStringLegato = false;

    int32_t rootPitchClass = 0;      // C
    int32_t scaleId = SCALE_MAJOR;
    bool scaleLock = true;
    uint16_t customScaleMask = 0x0FFF;

    ArticulationMode articulation = ARTICULATION_SLIDE;
    bool vibratoEnabled = true;
    float vibratoDepth = 1.0f;
    float snapThreshold = 0.38f;
    float snapStrength = 0.88f;
    float hysteresisSemis = 0.14f;
    float glideTimeMs = 24.0f;       // One-Euro + 250Hz slide smoothness (0..70 ms)
    float roundRateHz = 7.0f;        // Rest-only Round Mode intonation settle speed (2..20 Hz)

    VelocityMode velocityMode = VELOCITY_HYBRID;
    uint8_t fixedVelocity = 105;
    Cc74Mode cc74Mode = CC74_ROW_POSITION;
    bool fingerAftertouchEnabled = false;
    bool sPenAftertouchEnabled = true;

    bool mpeEnabled = true;
    uint8_t stdChannel = 0;
    uint8_t maxVoices = 15;
    float mpeBendRange = 48.0f;
    float stdBendRange = 2.0f;
    float masterWhammyRange = 12.0f;
    bool addWhammyToMembers = false;

    float surfaceWidth = 2400.0f;
    float surfaceHeight = 1300.0f;
};

struct TouchInput {
    int32_t pointerId;
    float x;
    float y;
    float pressure;
    float size;
    int32_t toolType; // 1 = finger, 2 = stylus (S Pen)
};

struct ActiveVisualMarker {
    int32_t pointerId;
    int32_t row;
    int32_t targetNote;
    uint8_t channel;
    uint8_t cc74;
    uint8_t pressure;
    float continuousCol;
    float bendSemis;
    float x;
    float y;
    float vibratoOsc;
};

struct VisualSnapshot {
    int32_t activeCount = 0;
    std::array<ActiveVisualMarker, 16> markers{};
    std::array<float, 8> stringEnergy{};
    float vibratoActivity = 0.0f;
    float meanBendNorm = 0.0f;
    float meanCC74Norm = 0.5f;
    uint16_t activeChannelMask = 0;
    float whammyValue = 0.0f;
    float modCC1Value = 0.0f;
    bool sustainActive = false;
};

struct MidiLogEntry {
    uint64_t timestampNs = 0;
    uint8_t len = 0;
    std::array<uint8_t, 12> bytes{};
};

class InstrumentEngine {
public:
    static constexpr int kMaxPointers = 16;
    static constexpr int kRingCapacity = 256;
    static constexpr int kMaxPacketBytes = 256;

    struct MidiPacketChunk {
        uint16_t len = 0;
        std::array<uint8_t, kMaxPacketBytes> data{};
    };

    InstrumentEngine();

    void updateConfig(const EngineConfig& cfg);
    void setMicrotonalCents(const float cents[12]);
    void setSurfaceBounds(float width, float height);

    // Hot path from UI MotionEvent (zero heap allocations)
    // actionType: 0=DOWN, 1=POINTER_DOWN, 2=MOVE, 3=POINTER_UP, 4=UP, 5=CANCEL
    void processTouchFrame(
        int32_t actionType,
        int32_t actionPointerId,
        int32_t pointerCount,
        const TouchInput* pointers,
        int64_t eventTimeNs
    );

    // Top-bar real-time controls
    void setWhammy(float normalizedMinus1To1);
    void setModCC1(float normalized0To1);
    void setExpressionXY(float normX0To1, float normY0To1);
    void setSustain(bool down);
    void sendTestNote(bool down, int32_t midiNote);
    void sendMpeInitSequence();
    void triggerPanic();

    // Decoupled visual queries (called at <= display Hz)
    void getVisualSnapshot(VisualSnapshot& out, float dtSec);
    int getRecentLogs(MidiLogEntry* outEntries, int maxEntries);

    // Consumer queue API (called from URGENT_AUDIO sender thread)
    enum class PopResult : int32_t {
        CHUNK = 0,
        TICK_GLIDE = 1,
        STOP = 2
    };
    bool popMidiChunkWait(MidiPacketChunk& out, const std::atomic<bool>& running);
    PopResult popNextOrGlideTick(MidiPacketChunk& out, const std::atomic<bool>& running);
    void tickGlideInterpolation(float dtSec);
    bool hasGlidingVoices() const { return hasGlidingVoices_.load(std::memory_order_acquire); }
    void wakeConsumer();

    const ScaleEngine& getScaleEngine() const { return scale_; }
    const EngineConfig& getConfig() const { return cfg_; }
    int32_t getRowBaseMidi(int32_t row) const;

private:
    struct PointerSlot {
        bool active = false;
        int32_t pointerId = -1;
        int32_t row = 0;
        float downKeyCenterX = 0.0f;
        int32_t downKeyMidi = 60;
        uint8_t initialCC74 = 64;
        PointerPitchState pitchState{};
        float targetOutPitch = 60.0f;
        float renderedPitch = 60.0f;
        int64_t lastRenderNs = 0;
        uint8_t targetCC74 = 64;
        float renderedCC74 = 64.0f;
        uint8_t targetPressure = 0;
        float lastY = 0.0f;
        uint8_t lastCC74 = 64;
        uint8_t lastPressure = 0;
        uint8_t lastVelocity = 105;
    };

    std::atomic<bool> hasGlidingVoices_{false};
    void updateHasGlidingVoicesLocked();

    EngineConfig cfg_;
    ScaleEngine scale_;
    MpeAllocator allocator_;
    std::array<PointerSlot, kMaxPointers> slots_{};

    float whammyNorm_ = 0.0f;
    float whammySemis_ = 0.0f;
    float modCC1Norm_ = 0.0f;
    uint8_t lastModCC1_ = 0;
    uint8_t lastExprX_ = 64;
    uint8_t lastExprY_ = 64;
    bool sustainOn_ = false;
    std::array<float, 8> stringEnergy_{};

    // Synchronization for state vs render vs MIDI queue
    std::mutex stateMtx_;
    std::mutex queueMtx_;
    std::condition_variable queueCv_;
    std::array<MidiPacketChunk, kRingCapacity> ring_{};
    int ringHead_ = 0;
    int ringTail_ = 0;
    int ringCount_ = 0;

    static constexpr int kLogCapacity = 64;
    std::mutex logMtx_;
    std::array<MidiLogEntry, kLogCapacity> logs_{};
    int logHead_ = 0;
    int logCount_ = 0;

    void enqueueBytes(const uint8_t* data, int len);
    void recordLogMessages(const uint8_t* data, int len);

    int findSlot(int32_t pointerId) const;
    int allocSlot(int32_t pointerId);
    void releaseSlot(int idx, uint8_t* txBuf, int& txLen, int maxTx);

    void mapCoordinateToSurface(
        float x,
        float y,
        int32_t fixedRow,
        bool isDown,
        int32_t& outRow,
        float& outRawAbsPitch,
        float& outPianoCenterX,
        int32_t& outPianoMidi,
        float& outRowNormY
    ) const;

    uint8_t computeVelocity(const TouchInput& pt, float rowNormY) const;
    uint8_t computeCC74(const PointerSlot& slot, float y, float rowNormY) const;
    uint8_t computePressure(const TouchInput& pt) const;
};

} // namespace geoshred
