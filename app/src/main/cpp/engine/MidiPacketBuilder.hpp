#pragma once

#include <cstdint>
#include <algorithm>
#include <cmath>

namespace geoshred {

struct MidiPacketBuilder {
    static inline int writeNoteOn(uint8_t* out, uint8_t ch, uint8_t note, uint8_t vel) {
        out[0] = static_cast<uint8_t>(0x90 | (ch & 0x0F));
        out[1] = static_cast<uint8_t>(note & 0x7F);
        out[2] = static_cast<uint8_t>(vel & 0x7F);
        return 3;
    }

    static inline int writeNoteOff(uint8_t* out, uint8_t ch, uint8_t note, uint8_t vel = 0) {
        out[0] = static_cast<uint8_t>(0x80 | (ch & 0x0F));
        out[1] = static_cast<uint8_t>(note & 0x7F);
        out[2] = static_cast<uint8_t>(vel & 0x7F);
        return 3;
    }

    static inline int writePitchBend(uint8_t* out, uint8_t ch, uint16_t pb14) {
        out[0] = static_cast<uint8_t>(0xE0 | (ch & 0x0F));
        out[1] = static_cast<uint8_t>(pb14 & 0x7F);
        out[2] = static_cast<uint8_t>((pb14 >> 7) & 0x7F);
        return 3;
    }

    static inline int writeCC(uint8_t* out, uint8_t ch, uint8_t cc, uint8_t val) {
        out[0] = static_cast<uint8_t>(0xB0 | (ch & 0x0F));
        out[1] = static_cast<uint8_t>(cc & 0x7F);
        out[2] = static_cast<uint8_t>(val & 0x7F);
        return 3;
    }

    static inline int writeChannelPressure(uint8_t* out, uint8_t ch, uint8_t val) {
        out[0] = static_cast<uint8_t>(0xD0 | (ch & 0x0F));
        out[1] = static_cast<uint8_t>(val & 0x7F);
        return 2;
    }

    static inline int writeRpn(uint8_t* out, uint8_t ch, uint8_t rpnMsb, uint8_t rpnLsb, uint8_t dataMsb, uint8_t dataLsb) {
        int n = 0;
        n += writeCC(out + n, ch, 101, rpnMsb);
        n += writeCC(out + n, ch, 100, rpnLsb);
        n += writeCC(out + n, ch, 6, dataMsb);
        n += writeCC(out + n, ch, 38, dataLsb);
        return n;
    }

    static inline int writeMpeInit(uint8_t* out, uint8_t memberChannels, uint8_t masterBendSemis, uint8_t memberBendSemis) {
        int n = 0;
        // MPE Configuration Message (Lower Zone: Master = Ch 1 (0), Member Count = memberChannels)
        n += writeRpn(out + n, 0, 0x00, 0x06, memberChannels & 0x0F, 0x00);
        // Pitch bend sensitivity for Master Ch 1
        n += writeRpn(out + n, 0, 0x00, 0x00, masterBendSemis & 0x7F, 0x00);
        // Pitch bend sensitivity for Member Ch 2 (applies across Lower Zone per MPE spec)
        n += writeRpn(out + n, 1, 0x00, 0x00, memberBendSemis & 0x7F, 0x00);
        return n;
    }

    static inline int writeAllChannelReset(uint8_t* out) {
        int n = 0;
        for (uint8_t ch = 0; ch < 16; ++ch) {
            n += writeCC(out + n, ch, 64, 0);    // Sustain Off
            n += writeCC(out + n, ch, 123, 0);   // All Notes Off
            n += writeCC(out + n, ch, 120, 0);   // All Sound Off
            n += writeCC(out + n, ch, 121, 0);   // Reset All Controllers
            n += writePitchBend(out + n, ch, 8192);
        }
        return n;
    }

    static inline uint16_t semitonesToPitchBend14(float deltaSemis, float bendRangeSemis) {
        if (bendRangeSemis <= 0.01f) return 8192;
        float norm = deltaSemis / bendRangeSemis;
        if (norm > 1.0f) norm = 1.0f;
        if (norm < -1.0f) norm = -1.0f;
        int pb = static_cast<int>(std::lround(8192.0f + norm * 8192.0f));
        if (pb < 0) pb = 0;
        if (pb > 16383) pb = 16383;
        return static_cast<uint16_t>(pb);
    }
};

} // namespace geoshred
