#pragma once

#include <cstdint>
#include <array>

namespace geoshred {

enum ScaleId : int32_t {
    SCALE_MAJOR = 0,
    SCALE_NATURAL_MINOR = 1,
    SCALE_HARMONIC_MINOR = 2,
    SCALE_MELODIC_MINOR = 3,
    SCALE_DORIAN = 4,
    SCALE_PHRYGIAN = 5,
    SCALE_LYDIAN = 6,
    SCALE_MIXOLYDIAN = 7,
    SCALE_LOCRIAN = 8,
    SCALE_PENTATONIC_MAJOR = 9,
    SCALE_PENTATONIC_MINOR = 10,
    SCALE_BLUES = 11,
    SCALE_WHOLE_TONE = 12,
    SCALE_DIMINISHED_HW = 13,
    SCALE_CHROMATIC = 14,
    // Indian Ragas (Thaat / Raga pitch sets)
    SCALE_RAGA_BILAWAL = 15,
    SCALE_RAGA_KHAMAJ = 16,
    SCALE_RAGA_KAFI = 17,
    SCALE_RAGA_ASAVARI = 18,
    SCALE_RAGA_BHAIRAVI = 19,
    SCALE_RAGA_BHAIRAV = 20,
    SCALE_RAGA_YAMAN = 21,
    SCALE_RAGA_TODI = 22,
    SCALE_RAGA_MARWA = 23,
    SCALE_CUSTOM = 24,
    SCALE_COUNT = 25
};

class ScaleEngine {
public:
    ScaleEngine();

    void configure(int32_t rootPitchClass, int32_t scaleId, bool scaleLock, uint16_t customMask);
    void setMicrotonalCents(const float cents[12]);

    bool isNoteInScale(int32_t midiNote) const;
    bool isRootNote(int32_t midiNote) const;
    int32_t getRootPitchClass() const { return root_; }
    bool isScaleLock() const { return scaleLock_; }

    float getMicrotonalOffsetSemis(int32_t midiNote) const;

    // Finds nearest permitted integer MIDI pitch using hysteresis around prevTarget.
    // Returns integer MIDI note (0..127).
    int32_t selectTargetNote(float continuousPitch, int32_t prevTarget, float hysteresisSemis) const;

    // Immediate snap without hysteresis (for initial attack when Scale Lock is ON).
    int32_t snapImmediate(float continuousPitch) const;

    uint16_t getActiveMask() const { return activeMask_; }

private:
    int32_t root_ = 0;
    int32_t scaleId_ = SCALE_MAJOR;
    bool scaleLock_ = true;
    uint16_t customMask_ = 0x0FFF;
    uint16_t activeMask_ = 0x0FFF;
    std::array<bool, 12> pitchClassAllowed_{};
    std::array<float, 12> microtonalSemis_{};

    void rebuildLookup();
    static uint16_t presetMask(int32_t scaleId);
};

} // namespace geoshred
