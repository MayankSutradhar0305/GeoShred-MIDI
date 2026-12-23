#pragma once

#include <cstdint>
#include <array>

namespace geoshred {

struct MpeChannelVoice {
    bool active = false;
    int32_t pointerId = -1;
    uint8_t midiNote = 60;
    uint16_t lastPB = 8192;
    uint8_t lastCC74 = 64;
    uint8_t lastPressure = 0;
    uint64_t touchSeq = 0;
};

struct MpeConfig {
    bool mpeEnabled = true;
    uint8_t stdChannel = 0;        // 0..15 for standard single-channel mode
    uint8_t maxVoices = 15;        // 1..15 (1 = mono)
    float mpeBendRangeSemis = 48.0f;
    float stdBendRangeSemis = 2.0f;
    bool addGlobalWhammyToMembers = false;
};

class MpeAllocator {
public:
    MpeAllocator();

    void reset();
    void setConfig(const MpeConfig& cfg);
    const MpeConfig& getConfig() const { return cfg_; }

    // Allocates an MPE channel (1..15) or standard channel, writing NoteOn bundle into outBuf.
    // Returns bytes written to outBuf.
    int allocateAndNoteOn(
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
    );

    // Updates pitch bend, CC74, and channel pressure for an active pointer.
    int updateExpression(
        int32_t pointerId,
        float bendDeltaSemis,
        uint8_t cc74,
        uint8_t pressure,
        float globalWhammySemis,
        uint8_t* outBuf,
        int maxOutBytes
    );

    // Retriggers note on same channel (used for Cross-String Legato or Snap stepping).
    int retriggerOnPointer(
        int32_t pointerId,
        uint8_t newNote,
        uint8_t velocity,
        float bendDeltaSemis,
        uint8_t cc74,
        uint8_t pressure,
        float globalWhammySemis,
        uint8_t* outBuf,
        int maxOutBytes
    );

    // Releases voice associated with pointerId.
    int releasePointer(int32_t pointerId, uint8_t* outBuf, int maxOutBytes);

    // Releases all currently sounding notes cleanly.
    int releaseAll(uint8_t* outBuf, int maxOutBytes);

    bool hasPointer(int32_t pointerId) const;
    uint8_t getAnchorNote(int32_t pointerId) const;
    uint8_t getChannelForPointer(int32_t pointerId) const;
    uint16_t getActiveChannelMask() const;

private:
    static constexpr int kMemberCount = 15; // Ch 2..16 (zero-indexed 1..15)
    static constexpr int kMaxStdSlots = 16;

    MpeConfig cfg_;
    std::array<MpeChannelVoice, kMemberCount> mpeVoices_{};
    std::array<uint8_t, kMemberCount> lruQueue_{}; // stores zero-indexed channel 1..15
    int lruHead_ = 0;
    int lruTail_ = 0;
    int lruCount_ = 0;
    uint64_t seqCounter_ = 0;

    // Standard single-channel tracking
    struct StdVoiceSlot {
        bool active = false;
        int32_t pointerId = -1;
        uint8_t midiNote = 60;
        uint64_t touchSeq = 0;
    };
    std::array<StdVoiceSlot, kMaxStdSlots> stdSlots_{};
    int32_t stdPrimaryPointer_ = -1;
    uint16_t stdLastPB_ = 8192;
    uint8_t stdLastCC74_ = 64;
    uint8_t stdLastPress_ = 0;

    int findMpeIndexByPointer(int32_t pointerId) const;
    int findStdSlotByPointer(int32_t pointerId) const;
    int countActiveMpeVoices() const;
    uint8_t popLruChannel();
    void pushLruChannel(uint8_t ch);
};

} // namespace geoshred
