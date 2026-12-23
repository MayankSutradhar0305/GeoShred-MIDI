#include "PitchRounding.hpp"
#include <cmath>
#include <algorithm>

namespace geoshred {

namespace {
constexpr float kTwoPi = 6.2831853f;
}

void PitchRounding::initPointer(
    PointerPitchState& st,
    float rawAbsPitch,
    float x,
    float y,
    int64_t timeNs,
    const ScaleEngine& scale
) {
    float safePitch = std::isfinite(rawAbsPitch) ? rawAbsPitch : 60.0f;
    float safeX = std::isfinite(x) ? x : 0.0f;
    float safeY = std::isfinite(y) ? y : 0.0f;

    int32_t target = scale.snapImmediate(safePitch);
    float targetExact = static_cast<float>(target) + scale.getMicrotonalOffsetSemis(target);

    st.initialized = true;
    st.anchorMidiNote = target;
    st.currentTargetNote = target;
    st.downX = safeX;
    st.downY = safeY;
    st.lastX = safeX;
    st.lastY = safeY;
    st.lastTimeNs = timeNs;
    st.landingErrorSemis = safePitch - targetExact;
    st.maxTravelPx = 0.0f;
    st.prevContPitch = targetExact;
    st.filtContPitch = targetExact;
    st.dPitchEma = 0.0f;
    st.slowCenterPitch = targetExact;
    st.slowCenterY = safeY;
    st.vxSmooth = 0.0f;
    st.restHoldSec = 0.0f;
    st.restTrimSemis = 0.0f;
    st.lastOutputPitch = targetExact;
    st.lastVibratoOsc = 0.0f;
}

float PitchRounding::updatePointer(
    PointerPitchState& st,
    float rawAbsPitch,
    float x,
    float y,
    float cellWidthPx,
    float rowHeightPx,
    int64_t timeNs,
    const ScaleEngine& scale,
    const PitchProcessorConfig& cfg
) {
    if (!std::isfinite(rawAbsPitch) || !std::isfinite(x) || !std::isfinite(y)) {
        return st.lastOutputPitch;
    }
    if (!st.initialized) {
        initPointer(st, rawAbsPitch, x, y, timeNs, scale);
        return st.lastOutputPitch;
    }

    float dtSec = 0.008f;
    if (timeNs > st.lastTimeNs && st.lastTimeNs > 0) {
        dtSec = static_cast<float>(timeNs - st.lastTimeNs) * 1e-9f;
        dtSec = std::clamp(dtSec, 0.001f, 0.1f);
    }

    float dxFromDown = std::fabs(x - st.downX);
    if (dxFromDown > st.maxTravelPx) {
        st.maxTravelPx = dxFromDown;
    }

    // Wide C2 quintic smootherstep attack taper (~1.65 pad widths) eliminates initial speed bursts
    float safeCellW = std::max(cellWidthPx, 16.0f);
    float deadPx = std::min(5.0f, safeCellW * 0.05f);
    float blendPx = safeCellW * 1.65f;
    float u = std::clamp((st.maxTravelPx - deadPx) / blendPx, 0.0f, 1.0f);
    float w = u * u * u * (u * (u * 6.0f - 15.0f) + 10.0f);
    float unfiltCont = rawAbsPitch - (1.0f - w) * st.landingErrorSemis;

    // Velocity-adaptive One-Euro pitch filter: silences slow-slide stairsteps while staying fast on sweeps
    float dRaw = (unfiltCont - st.prevContPitch) / dtSec;
    st.prevContPitch = unfiltCont;
    float tauD = 1.0f / (kTwoPi * 1.2f);
    float alphaD = dtSec / (tauD + dtSec);
    st.dPitchEma += alphaD * (dRaw - st.dPitchEma);

    float contPitch = unfiltCont;
    if (cfg.slideSmoothnessMs > 0.5f) {
        float s = std::clamp(cfg.slideSmoothnessMs, 1.0f, 70.0f);
        float minCutoff = std::clamp(155.0f / (s + 1.0f), 2.2f, 45.0f);
        float beta = (s <= 28.0f) ? 1.85f : std::max(0.25f, 1.85f * (1.0f - (s - 28.0f) / 52.0f));
        float fc = minCutoff + beta * std::fabs(st.dPitchEma);
        float tau = 1.0f / (kTwoPi * std::min(fc, 90.0f));
        float alpha = dtSec / (tau + dtSec);
        st.filtContPitch += alpha * (unfiltCont - st.filtContPitch);
        contPitch = st.filtContPitch;
    } else {
        st.filtContPitch = unfiltCont;
    }

    // Track normalized finger speed in cell widths/sec
    float dp = (x - st.lastX) / safeCellW;
    float instVx = dp / dtSec;
    st.vxSmooth = st.vxSmooth * 0.72f + instVx * 0.28f;

    // Separate slow glide center (EMA tau ~140ms) from high-frequency vibrato oscillation
    float alphaSlow = dtSec / (0.14f + dtSec);
    st.slowCenterPitch += alphaSlow * (contPitch - st.slowCenterPitch);
    st.slowCenterY += alphaSlow * (y - st.slowCenterY);

    float horizOsc = contPitch - st.slowCenterPitch;
    float safeRowH = std::max(rowHeightPx, 24.0f);
    float vertOsc = ((st.slowCenterY - y) / safeRowH) * 0.22f;
    float rawOsc = horizOsc + vertOsc;

    float osc = 0.0f;
    if (cfg.vibratoEnabled) {
        float absOsc = std::fabs(rawOsc);
        if (absOsc > 0.022f) {
            float signedMag = absOsc - 0.022f;
            osc = (rawOsc >= 0.0f ? signedMag : -signedMag);
            osc = std::clamp(osc, -1.5f, 1.5f);
        }
    }
    st.lastVibratoOsc = osc * cfg.vibratoDepth;

    // Update hysteresis target cleanly
    int32_t newTarget = scale.selectTargetNote(
        (cfg.articulation == ARTICULATION_ROUND) ? st.slowCenterPitch : contPitch,
        st.currentTargetNote,
        cfg.hysteresisSemis
    );
    st.currentTargetNote = newTarget;
    float targetExact = static_cast<float>(newTarget) + scale.getMicrotonalOffsetSemis(newTarget);

    float outPitch = contPitch;
    if (cfg.articulation == ARTICULATION_SNAP) {
        // Piano discrete pitch + expressive vibrato
        outPitch = targetExact + osc * cfg.vibratoDepth;
    } else if (cfg.articulation == ARTICULATION_ROUND) {
        // GeoShred / Haken rest-only asymptotic pitch rounding:
        // Never pinches or fights active slides (even ultra-slow 0.15 cell/s vocal/raga slides);
        // only nudges pitch cleanly into tune once the finger settles/pauses.
        float speed = std::fabs(st.vxSmooth);
        float pitchRate = std::fabs(st.dPitchEma);
        if (speed < 0.12f && pitchRate < 0.14f) {
            st.restHoldSec = std::min(st.restHoldSec + dtSec, 0.40f);
        } else {
            st.restHoldSec = std::max(st.restHoldSec - dtSec * 5.0f, 0.0f);
        }

        float restWeight = std::clamp((st.restHoldSec - 0.08f) / 0.14f, 0.0f, 1.0f);
        float delta = st.slowCenterPitch - targetExact;
        float absDelta = std::fabs(delta);

        float desiredTrim = 0.0f;
        if (restWeight > 0.0f && absDelta < cfg.snapThreshold && cfg.snapThreshold > 0.01f) {
            float n = absDelta / cfg.snapThreshold;
            float falloff = (1.0f - n * n);
            falloff = falloff * falloff;
            desiredTrim = -delta * cfg.snapStrength * restWeight * falloff;
        }

        float rateHz = (desiredTrim != 0.0f) ? std::clamp(cfg.roundRateHz, 1.0f, 30.0f) : 18.0f;
        float trimTau = 1.0f / rateHz;
        float alphaTrim = dtSec / (trimTau + dtSec);
        st.restTrimSemis += alphaTrim * (desiredTrim - st.restTrimSemis);

        float vibAdj = cfg.vibratoEnabled
            ? (osc * (cfg.vibratoDepth - 1.0f))
            : (std::fabs(horizOsc) < 0.35f ? -horizOsc : 0.0f);
        outPitch = contPitch + st.restTrimSemis + vibAdj;
    } else {
        // ARTICULATION_SLIDE: One-Euro filtered pure continuous glide
        float vibAdj = cfg.vibratoEnabled
            ? (osc * (cfg.vibratoDepth - 1.0f))
            : (std::fabs(horizOsc) < 0.35f ? -horizOsc : 0.0f);
        outPitch = contPitch + vibAdj;
    }

    st.lastX = x;
    st.lastY = y;
    st.lastTimeNs = timeNs;
    st.lastOutputPitch = outPitch;
    return outPitch;
}

} // namespace geoshred
