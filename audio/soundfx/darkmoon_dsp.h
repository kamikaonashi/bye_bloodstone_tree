/*
 * Copyright (C) 2026 KamiKaonashi
 *
 * SPDX-License-Identifier: Apache-2.0
 */

// Darkmoon SoundEngine: the signal processing, with no Android dependencies so it can be
// tested on the host. Stereo, interleaved float.
//
// Chain: preamp -> 10 band EQ -> bass -> clarity -> stereo width -> crossfeed
//        -> compressor -> look-ahead limiter

#ifndef DARKMOON_DSP_H
#define DARKMOON_DSP_H

#include <stddef.h>
#include <stdint.h>

#include <vector>

namespace darkmoon {

constexpr int kEqBands = 10;
constexpr float kEqFreqHz[kEqBands] = {31.f,  62.f,  125.f,  250.f,  500.f,
                                       1000.f, 2000.f, 4000.f, 8000.f, 16000.f};

enum Flags : uint32_t {
    kFlagEq = 1u << 0,
    kFlagBass = 1u << 1,
    kFlagClarity = 1u << 2,
    kFlagWidth = 1u << 3,
    kFlagCrossfeed = 1u << 4,
    kFlagCompressor = 1u << 5,
    kFlagLimiter = 1u << 6,
};

// Wire format of one profile. The app writes exactly these 72 bytes, little endian.
struct Params {
    uint32_t flags = kFlagLimiter;
    float preampDb = 0.f;          // -12 .. +12
    float eqDb[kEqBands] = {};     // -12 .. +12 per band
    float bass = 0.f;              // 0 .. 1
    float clarity = 0.f;           // 0 .. 1
    float width = 1.f;             // 0 .. 2, 1 leaves the stereo image alone
    float crossfeed = 0.f;         // 0 .. 1, for headphones
    float compressor = 0.f;        // 0 .. 1, how hard the dynamic range is squeezed
    float ceilingDb = -1.f;        // -12 .. 0, limiter ceiling
};
static_assert(sizeof(Params) == 72, "Params is a wire format");

struct Biquad {
    float b0 = 1.f, b1 = 0.f, b2 = 0.f, a1 = 0.f, a2 = 0.f;
    float z1 = 0.f, z2 = 0.f;

    float process(float x) {
        const float y = b0 * x + z1;
        z1 = b1 * x - a1 * y + z2;
        z2 = b2 * x - a2 * y;
        // Keep denormals out of the state, they are very slow on ARM.
        if (z1 > -1e-20f && z1 < 1e-20f) z1 = 0.f;
        if (z2 > -1e-20f && z2 < 1e-20f) z2 = 0.f;
        return y;
    }
    void reset() { z1 = z2 = 0.f; }

    void setPeaking(float fs, float f0, float q, float gainDb);
    void setLowShelf(float fs, float f0, float gainDb);
    void setLowpass(float fs, float f0, float q);
    void setHighpass(float fs, float f0, float q);
};

class Engine {
  public:
    Engine();

    void configure(float sampleRate);
    void setParams(const Params& p);
    const Params& params() const { return params_; }
    void reset();

    // In and out are interleaved stereo, they may alias. With accumulate the result is added to
    // out, which is how AudioFlinger mixes into a shared buffer.
    void process(const float* in, float* out, size_t frames, bool accumulate);

  private:
    void updateFilters();

    struct Channel {
        Biquad eq[kEqBands];
        Biquad bassLp, bassHp, bassShelf;
        Biquad clarityHp1, clarityHp2;
        Biquad crossLp;
    };

    float fs_ = 48000.f;
    Params params_;
    Channel ch_[2];

    float preamp_ = 1.f;
    bool eqActive_[kEqBands] = {};

    // crossfeed: the opposite channel, delayed by the head width and darkened
    std::vector<float> xfDelay_[2];
    size_t xfPos_ = 0;
    size_t xfLen_ = 1;

    // compressor
    float env_ = 0.f;
    float compAttack_ = 0.f, compRelease_ = 0.f;
    float compThresholdDb_ = 0.f, compRatio_ = 1.f, compMakeupDb_ = 0.f;

    // limiter
    std::vector<float> limDelay_[2];
    std::vector<float> limPeak_;
    size_t limPos_ = 0;
    size_t limLen_ = 1;
    float limGain_ = 1.f;
    float limAttack_ = 0.f, limRelease_ = 0.f;
};

}  // namespace darkmoon

#endif  // DARKMOON_DSP_H
