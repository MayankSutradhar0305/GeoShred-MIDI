#pragma once

#include "ScaleEngine.hpp"
#include <cstdint>

namespace geoshred {

enum ArticulationMode : int32_t {
    ARTICULATION_SNAP = 0,   // Piano: quantized pitch + optional vibrato
    ARTICULATION_ROUND = 1,  // Guitar: rest-only time-rate pitch rounding + unconstrained slow/fast slides
    ARTICULATION_SLIDE = 2   // Slide: One-Euro filtered continuous fretless pitch glide
};

struct PitchProcessorConfig {
    ArticulationMode articulation = ARTICULATION_SLIDE;
    bool vibratoEnabled = true;
    float vibratoDepth = 1.0f;       // 0.0..2.0 multiplier
    float snapThreshold = 0.38f;     // Semitones radius for rest rounding
    float snapStrength = 0.88f;      // 0.0..1.0 pull strength when settled
    float hysteresisSemis = 0.14f;   // Target switch hysteresis
    float slideSmoothnessMs = 24.0f; // One-Euro + glide smoothness (0..70 ms)
    float roundRateHz = 7.0f;        // Rest-only rounding catch-up rate (2..20 Hz)
};

struct PointerPitchState {
    bool initialized = false;
    int32_t anchorMidiNote = 60;
    int32_t currentTargetNote = 60;
    float downX = 0.0f;
    float downY = 0.0f;
    float lastX = 0.0f;
    float lastY = 0.0f;
    int64_t lastTimeNs = 0;
    float landingErrorSemis = 0.0f;
    float maxTravelPx = 0.0f;
    float prevContPitch = 60.0f;
    float filtContPitch = 60.0f;
    float dPitchEma = 0.0f;
    float slowCenterPitch = 60.0f;
    float slowCenterY = 0.0f;
    float vxSmooth = 0.0f;       // Cell widths per second
    float restHoldSec = 0.0f;
    float restTrimSemis = 0.0f;
    float lastOutputPitch = 60.0f;
    float lastVibratoOsc = 0.0f;
};

class PitchRounding {
public:
    static void initPointer(
        PointerPitchState& st,
        float rawAbsPitch,
        float x,
        float y,
        int64_t timeNs,
        const ScaleEngine& scale
    );

    // Updates state and returns smoothed target MIDI pitch in semitones.
    static float updatePointer(
        PointerPitchState& st,
        float rawAbsPitch,
        float x,
        float y,
        float cellWidthPx,
        float rowHeightPx,
        int64_t timeNs,
        const ScaleEngine& scale,
        const PitchProcessorConfig& cfg
    );
};

} // namespace geoshred
