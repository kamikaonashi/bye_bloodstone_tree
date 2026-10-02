/*
 * Copyright (C) 2026 KamiKaonashi
 *
 * SPDX-License-Identifier: Apache-2.0
 */

#include "darkmoon_dsp.h"

#include <math.h>
#include <string.h>

#include <algorithm>

namespace darkmoon {

namespace {

constexpr float kPi = 3.14159265358979f;

inline float dbToLin(float db) { return powf(10.f, db / 20.f); }

// One pole smoothing coefficient for a time constant in seconds.
inline float timeCoef(float seconds, float fs) { return 1.f - expf(-1.f / (seconds * fs)); }

}  // namespace

// RBJ audio EQ cookbook.
void Biquad::setPeaking(float fs, float f0, float q, float gainDb) {
    const float a = powf(10.f, gainDb / 40.f);
    const float w0 = 2.f * kPi * f0 / fs;
    const float alpha = sinf(w0) / (2.f * q);
    const float cw = cosf(w0);
    const float a0 = 1.f + alpha / a;
    b0 = (1.f + alpha * a) / a0;
    b1 = (-2.f * cw) / a0;
    b2 = (1.f - alpha * a) / a0;
    a1 = (-2.f * cw) / a0;
    a2 = (1.f - alpha / a) / a0;
}

void Biquad::setLowShelf(float fs, float f0, float gainDb) {
    const float a = powf(10.f, gainDb / 40.f);
    const float w0 = 2.f * kPi * f0 / fs;
    const float cw = cosf(w0);
    const float alpha = sinf(w0) / 2.f * sqrtf(2.f);  // shelf slope 1
    const float sq = 2.f * sqrtf(a) * alpha;
    const float a0 = (a + 1.f) + (a - 1.f) * cw + sq;
    b0 = a * ((a + 1.f) - (a - 1.f) * cw + sq) / a0;
    b1 = 2.f * a * ((a - 1.f) - (a + 1.f) * cw) / a0;
    b2 = a * ((a + 1.f) - (a - 1.f) * cw - sq) / a0;
    a1 = -2.f * ((a - 1.f) + (a + 1.f) * cw) / a0;
    a2 = ((a + 1.f) + (a - 1.f) * cw - sq) / a0;
}

void Biquad::setLowpass(float fs, float f0, float q) {
    const float w0 = 2.f * kPi * f0 / fs;
    const float alpha = sinf(w0) / (2.f * q);
    const float cw = cosf(w0);
    const float a0 = 1.f + alpha;
    b0 = (1.f - cw) / 2.f / a0;
    b1 = (1.f - cw) / a0;
    b2 = b0;
    a1 = -2.f * cw / a0;
    a2 = (1.f - alpha) / a0;
}

void Biquad::setHighpass(float fs, float f0, float q) {
    const float w0 = 2.f * kPi * f0 / fs;
    const float alpha = sinf(w0) / (2.f * q);
    const float cw = cosf(w0);
    const float a0 = 1.f + alpha;
    b0 = (1.f + cw) / 2.f / a0;
    b1 = -(1.f + cw) / a0;
    b2 = b0;
    a1 = -2.f * cw / a0;
    a2 = (1.f - alpha) / a0;
}

Engine::Engine() { configure(48000.f); }

void Engine::configure(float sampleRate) {
    fs_ = sampleRate;

    // About 0.3 ms: the extra path length to the far ear.
    xfLen_ = std::max<size_t>(1, static_cast<size_t>(0.0003f * fs_ + 0.5f));
    // 1.5 ms of look-ahead, so the limiter can come down before the peak arrives.
    limLen_ = std::max<size_t>(2, static_cast<size_t>(0.0015f * fs_ + 0.5f));
    for (int c = 0; c < 2; c++) {
        xfDelay_[c].assign(xfLen_, 0.f);
        limDelay_[c].assign(limLen_, 0.f);
    }
    limPeak_.assign(limLen_, 0.f);

    compAttack_ = timeCoef(0.010f, fs_);
    compRelease_ = timeCoef(0.150f, fs_);
    limAttack_ = timeCoef(0.0005f, fs_);
    limRelease_ = timeCoef(0.100f, fs_);

    updateFilters();
    reset();
}

void Engine::reset() {
    for (auto& c : ch_) {
        for (auto& b : c.eq) b.reset();
        c.bassLp.reset();
        c.bassHp.reset();
        c.bassShelf.reset();
        c.clarityHp1.reset();
        c.clarityHp2.reset();
        c.crossLp.reset();
    }
    for (int c = 0; c < 2; c++) {
        std::fill(xfDelay_[c].begin(), xfDelay_[c].end(), 0.f);
        std::fill(limDelay_[c].begin(), limDelay_[c].end(), 0.f);
    }
    std::fill(limPeak_.begin(), limPeak_.end(), 0.f);
    xfPos_ = limPos_ = 0;
    env_ = 0.f;
    limGain_ = 1.f;
}

void Engine::setParams(const Params& in) {
    Params p = in;
    p.preampDb = std::clamp(p.preampDb, -12.f, 12.f);
    for (float& g : p.eqDb) g = std::clamp(g, -12.f, 12.f);
    p.bass = std::clamp(p.bass, 0.f, 1.f);
    p.clarity = std::clamp(p.clarity, 0.f, 1.f);
    p.width = std::clamp(p.width, 0.f, 2.f);
    p.crossfeed = std::clamp(p.crossfeed, 0.f, 1.f);
    p.compressor = std::clamp(p.compressor, 0.f, 1.f);
    p.ceilingDb = std::clamp(p.ceilingDb, -12.f, 0.f);
    params_ = p;
    updateFilters();
}

void Engine::updateFilters() {
    const Params& p = params_;
    preamp_ = dbToLin(p.preampDb);

    for (int c = 0; c < 2; c++) {
        Channel& ch = ch_[c];
        for (int b = 0; b < kEqBands; b++) {
            ch.eq[b].setPeaking(fs_, kEqFreqHz[b], 1.41f, p.eqDb[b]);
        }
        ch.bassShelf.setLowShelf(fs_, 100.f, p.bass * 7.f);
        ch.bassLp.setLowpass(fs_, 110.f, 0.707f);
        ch.bassHp.setHighpass(fs_, 55.f, 0.707f);
        ch.clarityHp1.setHighpass(fs_, 3500.f, 0.707f);
        ch.clarityHp2.setHighpass(fs_, 5000.f, 0.707f);
        ch.crossLp.setLowpass(fs_, 700.f, 0.6f);
    }
    for (int b = 0; b < kEqBands; b++) eqActive_[b] = fabsf(p.eqDb[b]) >= 0.05f;

    // One knob drives threshold, ratio and make-up gain together.
    const float c = p.compressor;
    compThresholdDb_ = -4.f - 20.f * c;
    compRatio_ = 1.3f + 2.7f * c;
    compMakeupDb_ = 0.4f * -compThresholdDb_ * (1.f - 1.f / compRatio_);
}

void Engine::process(const float* in, float* out, size_t frames, bool accumulate) {
    const Params& p = params_;
    const bool eq = (p.flags & kFlagEq) != 0;
    const bool bass = (p.flags & kFlagBass) != 0 && p.bass > 0.001f;
    const bool clarity = (p.flags & kFlagClarity) != 0 && p.clarity > 0.001f;
    const bool width = (p.flags & kFlagWidth) != 0 && fabsf(p.width - 1.f) > 0.001f;
    const bool cross = (p.flags & kFlagCrossfeed) != 0 && p.crossfeed > 0.001f;
    const bool comp = (p.flags & kFlagCompressor) != 0 && p.compressor > 0.001f;
    const bool limiter = (p.flags & kFlagLimiter) != 0;

    const float ceiling = dbToLin(p.ceilingDb);
    const float compMakeup = dbToLin(compMakeupDb_);
    const float crossK = p.crossfeed * 0.45f;
    const float crossNorm = 1.f / (1.f + crossK * 0.6f);

    for (size_t n = 0; n < frames; n++) {
        float s[2] = {in[2 * n] * preamp_, in[2 * n + 1] * preamp_};

        if (eq) {
            for (int c = 0; c < 2; c++) {
                for (int b = 0; b < kEqBands; b++) {
                    if (eqActive_[b]) s[c] = ch_[c].eq[b].process(s[c]);
                }
            }
        }

        if (bass) {
            // Shelf for real low end, plus harmonics of the lows so small speakers can suggest
            // bass they cannot reproduce.
            s[0] = ch_[0].bassShelf.process(s[0]);
            s[1] = ch_[1].bassShelf.process(s[1]);
            const float mono = 0.5f * (s[0] + s[1]);
            const float low = ch_[0].bassLp.process(mono);
            const float harm = ch_[0].bassHp.process(tanhf(3.f * low));
            const float add = p.bass * 0.35f * harm;
            s[0] += add;
            s[1] += add;
        }

        if (clarity) {
            for (int c = 0; c < 2; c++) {
                const float hp = ch_[c].clarityHp1.process(s[c]);
                const float exc = ch_[c].clarityHp2.process(tanhf(4.f * hp));
                s[c] += p.clarity * 0.30f * exc;
            }
        }

        if (width) {
            const float m = 0.5f * (s[0] + s[1]);
            const float side = 0.5f * (s[0] - s[1]) * p.width;
            s[0] = m + side;
            s[1] = m - side;
        }

        if (cross) {
            // Each ear also hears the other channel, later and darker, like speakers in a room.
            const float dl = xfDelay_[0][xfPos_];
            const float dr = xfDelay_[1][xfPos_];
            xfDelay_[0][xfPos_] = s[0];
            xfDelay_[1][xfPos_] = s[1];
            xfPos_ = (xfPos_ + 1) % xfLen_;
            const float fromR = ch_[0].crossLp.process(dr);
            const float fromL = ch_[1].crossLp.process(dl);
            s[0] = (s[0] + crossK * fromR) * crossNorm;
            s[1] = (s[1] + crossK * fromL) * crossNorm;
        }

        if (comp) {
            const float level = std::max(fabsf(s[0]), fabsf(s[1]));
            env_ += (level > env_ ? compAttack_ : compRelease_) * (level - env_);
            const float envDb = 20.f * log10f(env_ + 1e-9f);
            const float over = envDb - compThresholdDb_;
            float reductionDb = 0.f;
            constexpr float kKnee = 6.f;
            if (over > kKnee / 2.f) {
                reductionDb = over * (1.f - 1.f / compRatio_);
            } else if (over > -kKnee / 2.f) {
                const float t = over + kKnee / 2.f;
                reductionDb = (1.f - 1.f / compRatio_) * t * t / (2.f * kKnee);
            }
            const float g = dbToLin(-reductionDb) * compMakeup;
            s[0] *= g;
            s[1] *= g;
        }

        if (limiter) {
            // Delay the audio and look ahead for the largest peak in the delayed window.
            const float inPeak = std::max(fabsf(s[0]), fabsf(s[1]));
            const float d0 = limDelay_[0][limPos_];
            const float d1 = limDelay_[1][limPos_];
            limDelay_[0][limPos_] = s[0];
            limDelay_[1][limPos_] = s[1];
            limPeak_[limPos_] = inPeak;
            limPos_ = (limPos_ + 1) % limLen_;

            float peak = 0.f;
            for (float v : limPeak_) peak = std::max(peak, v);
            const float target = peak > ceiling ? ceiling / peak : 1.f;
            limGain_ += (target < limGain_ ? limAttack_ : limRelease_) * (target - limGain_);

            // The smoothed gain can lag a very fast peak by a hair, the clamp catches that.
            s[0] = std::clamp(d0 * limGain_, -ceiling, ceiling);
            s[1] = std::clamp(d1 * limGain_, -ceiling, ceiling);
        }

        if (accumulate) {
            out[2 * n] += s[0];
            out[2 * n + 1] += s[1];
        } else {
            out[2 * n] = s[0];
            out[2 * n + 1] = s[1];
        }
    }
}

}  // namespace darkmoon
