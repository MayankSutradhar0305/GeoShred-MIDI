#include "MpeAllocator.hpp"
#include "MidiPacketBuilder.hpp"
#include <algorithm>
#include <cstdlib>

namespace geoshred {

MpeAllocator::MpeAllocator() {
    reset();
}

void MpeAllocator::reset() {
    for (int i = 0; i < kMemberCount; ++i) {
        mpeVoices_[i] = MpeChannelVoice{};
        lruQueue_[i] = static_cast<uint8_t>(i + 1); // channels 1..15 (MIDI 2..16)
    }
    lruHead_ = 0;
    lruTail_ = 0;
    lruCount_ = kMemberCount;

    for (auto& s : stdSlots_) {
        s = StdVoiceSlot{};
    }
    stdPrimaryPointer_ = -1;
    stdLastPB_ = 8192;
    stdLastCC74_ = 64;
    stdLastPress_ = 0;
    seqCounter_ = 0;
}

void MpeAllocator::setConfig(const MpeConfig& cfg) {
    cfg_ = cfg;
    if (cfg_.maxVoices < 1) cfg_.maxVoices = 1;
    if (cfg_.maxVoices > kMemberCount) cfg_.maxVoices = kMemberCount;
    cfg_.stdChannel &= 0x0F;
}

uint8_t MpeAllocator::popLruChannel() {
    if (lruCount_ <= 0) return 1;
    uint8_t ch = lruQueue_[lruHead_];
    lruHead_ = (lruHead_ + 1) % kMemberCount;
    --lruCount_;
    return ch;
}

void MpeAllocator::pushLruChannel(uint8_t ch) {
    if (ch < 1 || ch > 15 || lruCount_ >= kMemberCount) return;
    lruQueue_[lruTail_] = ch;
    lruTail_ = (lruTail_ + 1) % kMemberCount;
    ++lruCount_;
}

int MpeAllocator::findMpeIndexByPointer(int32_t pointerId) const {
    for (int i = 0; i < kMemberCount; ++i) {
        if (mpeVoices_[i].active && mpeVoices_[i].pointerId == pointerId) return i;
    }
    return -1;
}

int MpeAllocator::findStdSlotByPointer(int32_t pointerId) const {
    for (int i = 0; i < kMaxStdSlots; ++i) {
        if (stdSlots_[i].active && stdSlots_[i].pointerId == pointerId) return i;
    }
    return -1;
}

int MpeAllocator::countActiveMpeVoices() const {
    int c = 0;
    for (int i = 0; i < kMemberCount; ++i) {
        if (mpeVoices_[i].active) ++c;
    }
    return c;
}

int MpeAllocator::allocateAndNoteOn(
    int32_t pointerId,
    uint8_t anchorNote,
    uint8_t velocity,
    float bendDeltaSemis,
    uint8_t cc74,
    uint8_t pressure,
    float globalWhammySemis,
    uint8_t* outBuf,
    int maxOutBytes,
    uint8_t& outAssignedChannel
) {
    int n = 0;
    uint8_t vel = std::clamp<uint8_t>(velocity, 1, 127);

    if (!cfg_.mpeEnabled) {
        // Standard MIDI single-channel mode
        int slotIdx = findStdSlotByPointer(pointerId);
        if (slotIdx >= 0 && n + 3 <= maxOutBytes) {
            n += MidiPacketBuilder::writeNoteOff(outBuf + n, cfg_.stdChannel, stdSlots_[slotIdx].midiNote, 0);
            stdSlots_[slotIdx].active = false;
        }
        // Enforce configured polyphony cap (1 = Mono, 2..15 = polyphonic steal oldest)
        int activeStdCount = 0;
        for (const auto& s : stdSlots_) {
            if (s.active) activeStdCount++;
        }
        while (activeStdCount >= cfg_.maxVoices) {
            int stealIdx = -1;
            uint64_t oldestSeq = UINT64_MAX;
            for (int i = 0; i < kMaxStdSlots; ++i) {
                if (stdSlots_[i].active && stdSlots_[i].touchSeq < oldestSeq) {
                    oldestSeq = stdSlots_[i].touchSeq;
                    stealIdx = i;
                }
            }
            if (stealIdx < 0) break;
            if (n + 3 <= maxOutBytes) {
                n += MidiPacketBuilder::writeNoteOff(outBuf + n, cfg_.stdChannel, stdSlots_[stealIdx].midiNote, 0);
            }
            stdSlots_[stealIdx].active = false;
            stdSlots_[stealIdx].pointerId = -1;
            activeStdCount--;
        }
        int freeSlot = -1;
        int oldestSlot = 0;
        uint64_t minSeq = UINT64_MAX;
        for (int i = 0; i < kMaxStdSlots; ++i) {
            if (!stdSlots_[i].active) { freeSlot = i; break; }
            if (stdSlots_[i].touchSeq < minSeq) { minSeq = stdSlots_[i].touchSeq; oldestSlot = i; }
        }
        if (freeSlot < 0) {
            freeSlot = oldestSlot;
            if (n + 3 <= maxOutBytes) {
                n += MidiPacketBuilder::writeNoteOff(outBuf + n, cfg_.stdChannel, stdSlots_[freeSlot].midiNote, 0);
            }
        }
        auto& slot = stdSlots_[freeSlot];
        slot.active = true;
        slot.pointerId = pointerId;
        slot.midiNote = anchorNote & 0x7F;
        slot.touchSeq = ++seqCounter_;
        stdPrimaryPointer_ = pointerId;

        float totalBend = bendDeltaSemis + (cfg_.addGlobalWhammyToMembers ? globalWhammySemis : 0.0f);
        uint16_t pb = MidiPacketBuilder::semitonesToPitchBend14(totalBend, cfg_.stdBendRangeSemis);
        if (n + 11 <= maxOutBytes) {
            n += MidiPacketBuilder::writePitchBend(outBuf + n, cfg_.stdChannel, pb);
            n += MidiPacketBuilder::writeCC(outBuf + n, cfg_.stdChannel, 74, cc74);
            n += MidiPacketBuilder::writeChannelPressure(outBuf + n, cfg_.stdChannel, pressure);
            n += MidiPacketBuilder::writeNoteOn(outBuf + n, cfg_.stdChannel, slot.midiNote, vel);
        }
        stdLastPB_ = pb;
        stdLastCC74_ = cc74;
        stdLastPress_ = pressure;
        outAssignedChannel = cfg_.stdChannel;
        return n;
    }

    // MPE Mode: release existing voice if same pointerId recycled unexpectedly
    int existingIdx = findMpeIndexByPointer(pointerId);
    if (existingIdx >= 0) {
        n += releasePointer(pointerId, outBuf + n, maxOutBytes - n);
    }

    uint8_t ch = 0;
    int activeVoices = countActiveMpeVoices();
    if (lruCount_ > 0 && activeVoices < cfg_.maxVoices) {
        ch = popLruChannel();
    } else {
        // Steal oldest active voice
        int oldestIdx = 0;
        uint64_t oldestSeq = UINT64_MAX;
        for (int i = 0; i < kMemberCount; ++i) {
            if (mpeVoices_[i].active && mpeVoices_[i].touchSeq < oldestSeq) {
                oldestSeq = mpeVoices_[i].touchSeq;
                oldestIdx = i;
            }
        }
        if (mpeVoices_[oldestIdx].active && n + 3 <= maxOutBytes) {
            n += MidiPacketBuilder::writeNoteOff(outBuf + n, static_cast<uint8_t>(oldestIdx + 1), mpeVoices_[oldestIdx].midiNote, 0);
            mpeVoices_[oldestIdx].active = false;
        }
        ch = static_cast<uint8_t>(oldestIdx + 1);
    }

    int idx = ch - 1;
    MpeChannelVoice& v = mpeVoices_[idx];
    v.active = true;
    v.pointerId = pointerId;
    v.midiNote = anchorNote & 0x7F;
    v.touchSeq = ++seqCounter_;

    float totalBend = bendDeltaSemis + (cfg_.addGlobalWhammyToMembers ? globalWhammySemis : 0.0f);
    uint16_t pb = MidiPacketBuilder::semitonesToPitchBend14(totalBend, cfg_.mpeBendRangeSemis);
    v.lastPB = pb;
    v.lastCC74 = cc74 & 0x7F;
    v.lastPressure = pressure & 0x7F;

    // Strict MPE spec attack order: PitchBend -> CC74 -> ChannelPressure -> NoteOn
    if (n + 11 <= maxOutBytes) {
        n += MidiPacketBuilder::writePitchBend(outBuf + n, ch, v.lastPB);
        n += MidiPacketBuilder::writeCC(outBuf + n, ch, 74, v.lastCC74);
        n += MidiPacketBuilder::writeChannelPressure(outBuf + n, ch, v.lastPressure);
        n += MidiPacketBuilder::writeNoteOn(outBuf + n, ch, v.midiNote, vel);
    }

    outAssignedChannel = ch;
    return n;
}

int MpeAllocator::updateExpression(
    int32_t pointerId,
    float bendDeltaSemis,
    uint8_t cc74,
    uint8_t pressure,
    float globalWhammySemis,
    uint8_t* outBuf,
    int maxOutBytes
) {
    int n = 0;
    uint8_t c74 = cc74 & 0x7F;
    uint8_t prs = pressure & 0x7F;

    if (!cfg_.mpeEnabled) {
        if (pointerId != stdPrimaryPointer_) return 0;
        float totalBend = bendDeltaSemis + (cfg_.addGlobalWhammyToMembers ? globalWhammySemis : 0.0f);
        uint16_t pb = MidiPacketBuilder::semitonesToPitchBend14(totalBend, cfg_.stdBendRangeSemis);

        bool sendPb = (std::abs(static_cast<int>(pb) - static_cast<int>(stdLastPB_)) >= 2) ||
                      (pb == 8192 && stdLastPB_ != 8192) ||
                      ((pb == 0 || pb == 16383) && stdLastPB_ != pb);
        if (sendPb && n + 3 <= maxOutBytes) {
            n += MidiPacketBuilder::writePitchBend(outBuf + n, cfg_.stdChannel, pb);
            stdLastPB_ = pb;
        }
        if (c74 != stdLastCC74_ && n + 3 <= maxOutBytes) {
            n += MidiPacketBuilder::writeCC(outBuf + n, cfg_.stdChannel, 74, c74);
            stdLastCC74_ = c74;
        }
        bool sendPrs = (std::abs(static_cast<int>(prs) - static_cast<int>(stdLastPress_)) >= 2) ||
                       (prs == 0 && stdLastPress_ != 0);
        if (sendPrs && n + 2 <= maxOutBytes) {
            n += MidiPacketBuilder::writeChannelPressure(outBuf + n, cfg_.stdChannel, prs);
            stdLastPress_ = prs;
        }
        return n;
    }

    int idx = findMpeIndexByPointer(pointerId);
    if (idx < 0) return 0;

    uint8_t ch = static_cast<uint8_t>(idx + 1);
    MpeChannelVoice& v = mpeVoices_[idx];

    float totalBend = bendDeltaSemis + (cfg_.addGlobalWhammyToMembers ? globalWhammySemis : 0.0f);
    uint16_t pb = MidiPacketBuilder::semitonesToPitchBend14(totalBend, cfg_.mpeBendRangeSemis);

    bool sendPb = (std::abs(static_cast<int>(pb) - static_cast<int>(v.lastPB)) >= 2) ||
                  (pb == 8192 && v.lastPB != 8192) ||
                  ((pb == 0 || pb == 16383) && v.lastPB != pb);

    if (sendPb && n + 3 <= maxOutBytes) {
        n += MidiPacketBuilder::writePitchBend(outBuf + n, ch, pb);
        v.lastPB = pb;
    }
    if (c74 != v.lastCC74 && n + 3 <= maxOutBytes) {
        n += MidiPacketBuilder::writeCC(outBuf + n, ch, 74, c74);
        v.lastCC74 = c74;
    }
    bool sendPrs = (std::abs(static_cast<int>(prs) - static_cast<int>(v.lastPressure)) >= 2) ||
                   (prs == 0 && v.lastPressure != 0);
    if (sendPrs && n + 2 <= maxOutBytes) {
        n += MidiPacketBuilder::writeChannelPressure(outBuf + n, ch, prs);
        v.lastPressure = prs;
    }
    return n;
}

int MpeAllocator::retriggerOnPointer(
    int32_t pointerId,
    uint8_t newNote,
    uint8_t velocity,
    float bendDeltaSemis,
    uint8_t cc74,
    uint8_t pressure,
    float globalWhammySemis,
    uint8_t* outBuf,
    int maxOutBytes
) {
    int n = releasePointer(pointerId, outBuf, maxOutBytes);
    uint8_t dummyCh = 0;
    n += allocateAndNoteOn(
        pointerId, newNote, velocity, bendDeltaSemis, cc74, pressure,
        globalWhammySemis, outBuf + n, maxOutBytes - n, dummyCh
    );
    return n;
}

int MpeAllocator::releasePointer(int32_t pointerId, uint8_t* outBuf, int maxOutBytes) {
    int n = 0;
    if (!cfg_.mpeEnabled) {
        int slotIdx = findStdSlotByPointer(pointerId);
        if (slotIdx >= 0) {
            if (n + 3 <= maxOutBytes) {
                n += MidiPacketBuilder::writeNoteOff(outBuf + n, cfg_.stdChannel, stdSlots_[slotIdx].midiNote, 0);
            }
            stdSlots_[slotIdx].active = false;
            if (stdPrimaryPointer_ == pointerId) {
                // Reassign primary pointer to newest remaining held finger if any
                int32_t nextPrimary = -1;
                uint64_t bestSeq = 0;
                for (const auto& s : stdSlots_) {
                    if (s.active && s.touchSeq > bestSeq) {
                        bestSeq = s.touchSeq;
                        nextPrimary = s.pointerId;
                    }
                }
                stdPrimaryPointer_ = nextPrimary;
            }
        }
        return n;
    }

    int idx = findMpeIndexByPointer(pointerId);
    if (idx >= 0) {
        uint8_t ch = static_cast<uint8_t>(idx + 1);
        if (n + 3 <= maxOutBytes) {
            n += MidiPacketBuilder::writeNoteOff(outBuf + n, ch, mpeVoices_[idx].midiNote, 0);
        }
        mpeVoices_[idx].active = false;
        mpeVoices_[idx].pointerId = -1;
        pushLruChannel(ch);
    }
    return n;
}

int MpeAllocator::releaseAll(uint8_t* outBuf, int maxOutBytes) {
    int n = 0;
    for (int i = 0; i < kMemberCount; ++i) {
        if (mpeVoices_[i].active && n + 3 <= maxOutBytes) {
            n += MidiPacketBuilder::writeNoteOff(outBuf + n, static_cast<uint8_t>(i + 1), mpeVoices_[i].midiNote, 0);
            mpeVoices_[i].active = false;
            mpeVoices_[i].pointerId = -1;
        }
    }
    for (auto& s : stdSlots_) {
        if (s.active && n + 3 <= maxOutBytes) {
            n += MidiPacketBuilder::writeNoteOff(outBuf + n, cfg_.stdChannel, s.midiNote, 0);
            s.active = false;
        }
    }
    reset();
    return n;
}

bool MpeAllocator::hasPointer(int32_t pointerId) const {
    if (!cfg_.mpeEnabled) return findStdSlotByPointer(pointerId) >= 0;
    return findMpeIndexByPointer(pointerId) >= 0;
}

uint8_t MpeAllocator::getAnchorNote(int32_t pointerId) const {
    if (!cfg_.mpeEnabled) {
        int idx = findStdSlotByPointer(pointerId);
        return idx >= 0 ? stdSlots_[idx].midiNote : 60;
    }
    int idx = findMpeIndexByPointer(pointerId);
    return idx >= 0 ? mpeVoices_[idx].midiNote : 60;
}

uint8_t MpeAllocator::getChannelForPointer(int32_t pointerId) const {
    if (!cfg_.mpeEnabled) return cfg_.stdChannel;
    int idx = findMpeIndexByPointer(pointerId);
    return idx >= 0 ? static_cast<uint8_t>(idx + 1) : cfg_.stdChannel;
}

uint16_t MpeAllocator::getActiveChannelMask() const {
    uint16_t mask = 0;
    if (!cfg_.mpeEnabled) {
        for (const auto& s : stdSlots_) {
            if (s.active) { mask |= static_cast<uint16_t>(1u << cfg_.stdChannel); break; }
        }
        return mask;
    }
    for (int i = 0; i < kMemberCount; ++i) {
        if (mpeVoices_[i].active) mask |= static_cast<uint16_t>(1u << (i + 1));
    }
    return mask;
}

} // namespace geoshred
