#include "ScaleEngine.hpp"
#include <algorithm>
#include <cmath>
#include <initializer_list>

namespace geoshred {

ScaleEngine::ScaleEngine() {
    microtonalSemis_.fill(0.0f);
    rebuildLookup();
}

uint16_t ScaleEngine::presetMask(int32_t scaleId) {
    // Bit i = semitone offset i (0 = root, 11 = major 7th)
    auto maskFrom = [](std::initializer_list<int> steps) -> uint16_t {
        uint16_t m = 0;
        for (int s : steps) m |= static_cast<uint16_t>(1u << (s % 12));
        return m;
    };

    switch (scaleId) {
        case SCALE_MAJOR:             return maskFrom({0,2,4,5,7,9,11});
        case SCALE_NATURAL_MINOR:     return maskFrom({0,2,3,5,7,8,10});
        case SCALE_HARMONIC_MINOR:    return maskFrom({0,2,3,5,7,8,11});
        case SCALE_MELODIC_MINOR:     return maskFrom({0,2,3,5,7,9,11});
        case SCALE_DORIAN:            return maskFrom({0,2,3,5,7,9,10});
        case SCALE_PHRYGIAN:          return maskFrom({0,1,3,5,7,8,10});
        case SCALE_LYDIAN:            return maskFrom({0,2,4,6,7,9,11});
        case SCALE_MIXOLYDIAN:        return maskFrom({0,2,4,5,7,9,10});
        case SCALE_LOCRIAN:           return maskFrom({0,1,3,5,6,8,10});
        case SCALE_PENTATONIC_MAJOR:  return maskFrom({0,2,4,7,9});
        case SCALE_PENTATONIC_MINOR:  return maskFrom({0,3,5,7,10});
        case SCALE_BLUES:             return maskFrom({0,3,5,6,7,10});
        case SCALE_WHOLE_TONE:        return maskFrom({0,2,4,6,8,10});
        case SCALE_DIMINISHED_HW:     return maskFrom({0,1,3,4,6,7,9,10});
        case SCALE_CHROMATIC:         return 0x0FFF;
        // Indian Ragas
        case SCALE_RAGA_BILAWAL:      return maskFrom({0,2,4,5,7,9,11});
        case SCALE_RAGA_KHAMAJ:       return maskFrom({0,2,4,5,7,9,10,11});
        case SCALE_RAGA_KAFI:         return maskFrom({0,2,3,5,7,9,10});
        case SCALE_RAGA_ASAVARI:      return maskFrom({0,2,3,5,7,8,10});
        case SCALE_RAGA_BHAIRAVI:     return maskFrom({0,1,3,5,7,8,10});
        case SCALE_RAGA_BHAIRAV:      return maskFrom({0,1,4,5,7,8,11});
        case SCALE_RAGA_YAMAN:        return maskFrom({0,2,4,6,7,9,11});
        case SCALE_RAGA_TODI:         return maskFrom({0,1,3,6,7,8,11});
        case SCALE_RAGA_MARWA:        return maskFrom({0,1,4,6,7,9,11});
        default:                      return 0x0FFF;
    }
}

void ScaleEngine::configure(int32_t rootPitchClass, int32_t scaleId, bool scaleLock, uint16_t customMask) {
    root_ = ((rootPitchClass % 12) + 12) % 12;
    scaleId_ = scaleId;
    scaleLock_ = scaleLock;
    customMask_ = (customMask & 0x0FFF) | 0x0001; // Always ensure root bit is active
    rebuildLookup();
}

void ScaleEngine::setMicrotonalCents(const float cents[12]) {
    if (!cents) return;
    for (int i = 0; i < 12; ++i) {
        float c = std::isfinite(cents[i]) ? cents[i] : 0.0f;
        if (c < -100.0f) c = -100.0f;
        if (c > 100.0f) c = 100.0f;
        microtonalSemis_[i] = c / 100.0f;
    }
}

void ScaleEngine::rebuildLookup() {
    activeMask_ = (scaleId_ == SCALE_CUSTOM) ? customMask_ : presetMask(scaleId_);
    if (activeMask_ == 0) activeMask_ = 0x0FFF;
    pitchClassAllowed_.fill(false);
    for (int step = 0; step < 12; ++step) {
        if ((activeMask_ & (1u << step)) != 0) {
            int pc = (root_ + step) % 12;
            pitchClassAllowed_[pc] = true;
        }
    }
}

bool ScaleEngine::isNoteInScale(int32_t midiNote) const {
    int pc = ((midiNote % 12) + 12) % 12;
    return pitchClassAllowed_[pc];
}

bool ScaleEngine::isRootNote(int32_t midiNote) const {
    int pc = ((midiNote % 12) + 12) % 12;
    return pc == root_;
}

float ScaleEngine::getMicrotonalOffsetSemis(int32_t midiNote) const {
    int pc = ((midiNote % 12) + 12) % 12;
    int degree = ((pc - root_) % 12 + 12) % 12;
    return microtonalSemis_[degree];
}

int32_t ScaleEngine::snapImmediate(float continuousPitch) const {
    return selectTargetNote(continuousPitch, -1, 0.0f);
}

int32_t ScaleEngine::selectTargetNote(float continuousPitch, int32_t prevTarget, float hysteresisSemis) const {
    float safePitch = std::isfinite(continuousPitch) ? continuousPitch : 60.0f;
    float safeHyst = std::isfinite(hysteresisSemis) ? std::max(0.0f, hysteresisSemis) : 0.0f;
    int center = std::clamp(static_cast<int>(std::lround(safePitch)), 0, 127);
    int low = std::max(0, center - 12);
    int high = std::min(127, center + 12);

    int bestNote = center;
    float bestDist = 1e9f;

    for (int n = low; n <= high; ++n) {
        if (scaleLock_ && !isNoteInScale(n)) continue;
        float targetPitch = static_cast<float>(n) + getMicrotonalOffsetSemis(n);
        float d = std::fabs(safePitch - targetPitch);
        if (d < bestDist) {
            bestDist = d;
            bestNote = n;
        }
    }

    if (prevTarget >= 0 && prevTarget <= 127 && (!scaleLock_ || isNoteInScale(prevTarget))) {
        float prevPitch = static_cast<float>(prevTarget) + getMicrotonalOffsetSemis(prevTarget);
        float prevDist = std::fabs(safePitch - prevPitch);
        if (bestNote != prevTarget && bestDist >= prevDist - safeHyst) {
            return prevTarget;
        }
    }

    return bestNote;
}

} // namespace geoshred
