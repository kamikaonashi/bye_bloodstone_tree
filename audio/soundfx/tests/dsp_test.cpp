// Host test for the DSP core: g++ -O2 -std=c++17 -I.. dsp_test.cpp ../darkmoon_dsp.cpp && ./a.out
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <time.h>

#include <vector>

#include "darkmoon_dsp.h"

using namespace darkmoon;

static const float kFs = 48000.f;
static int failures = 0;

#define CHECK(cond, ...)                         \
    do {                                         \
        if (!(cond)) {                           \
            failures++;                          \
            printf("FAIL: " __VA_ARGS__);        \
            printf("\n");                        \
        } else {                                 \
            printf("ok:   " __VA_ARGS__);        \
            printf("\n");                        \
        }                                        \
    } while (0)

// Stereo sine, optionally in one channel only.
static std::vector<float> sine(float hz, float amp, size_t frames, bool left = true, bool right = true) {
    std::vector<float> v(frames * 2);
    for (size_t n = 0; n < frames; n++) {
        const float x = amp * sinf(2.f * M_PI * hz * n / kFs);
        v[2 * n] = left ? x : 0.f;
        v[2 * n + 1] = right ? x : 0.f;
    }
    return v;
}

static float rms(const std::vector<float>& v, int ch, size_t from) {
    double acc = 0;
    size_t cnt = 0;
    for (size_t n = from; n < v.size() / 2; n++, cnt++) acc += v[2 * n + ch] * v[2 * n + ch];
    return sqrtf(acc / cnt);
}

static float peak(const std::vector<float>& v, size_t from) {
    float m = 0;
    for (size_t n = from * 2; n < v.size(); n++) m = fmaxf(m, fabsf(v[n]));
    return m;
}

static std::vector<float> run(const Params& p, const std::vector<float>& in) {
    Engine e;
    e.configure(kFs);
    e.setParams(p);
    std::vector<float> out(in.size());
    e.process(in.data(), out.data(), in.size() / 2, false);
    return out;
}

static float gainDb(const Params& p, float hz) {
    const auto in = sine(hz, 0.1f, 48000);
    const auto out = run(p, in);
    return 20.f * log10f(rms(out, 0, 24000) / rms(in, 0, 24000));
}

int main() {
    Params flat;
    flat.flags = 0;

    // Everything off is bit exact.
    {
        const auto in = sine(440.f, 0.5f, 4800);
        const auto out = run(flat, in);
        float maxDiff = 0;
        for (size_t i = 0; i < in.size(); i++) maxDiff = fmaxf(maxDiff, fabsf(in[i] - out[i]));
        CHECK(maxDiff == 0.f, "bypass is exact (diff %g)", maxDiff);
    }

    // Preamp
    {
        Params p = flat;
        p.preampDb = 6.f;
        const float g = gainDb(p, 1000.f);
        CHECK(fabsf(g - 6.f) < 0.05f, "preamp +6 dB measures %.2f dB", g);
    }

    // EQ: one band up, the others untouched.
    {
        Params p = flat;
        p.flags = kFlagEq;
        p.eqDb[5] = 6.f;  // 1 kHz
        const float at1k = gainDb(p, 1000.f);
        const float at100 = gainDb(p, 100.f);
        const float at10k = gainDb(p, 10000.f);
        CHECK(fabsf(at1k - 6.f) < 0.3f, "EQ 1 kHz +6 dB measures %.2f dB", at1k);
        CHECK(fabsf(at100) < 0.3f, "EQ leaves 100 Hz alone (%.2f dB)", at100);
        CHECK(fabsf(at10k) < 0.3f, "EQ leaves 10 kHz alone (%.2f dB)", at10k);
        p.eqDb[5] = -12.f;
        CHECK(gainDb(p, 1000.f) < -11.5f, "EQ 1 kHz -12 dB cuts");
    }

    // Bass boosts the lows, not the highs.
    {
        Params p = flat;
        p.flags = kFlagBass;
        p.bass = 1.f;
        const float low = gainDb(p, 60.f);
        const float high = gainDb(p, 3000.f);
        CHECK(low > 4.f, "bass adds %.1f dB at 60 Hz", low);
        CHECK(fabsf(high) < 0.5f, "bass leaves 3 kHz alone (%.2f dB)", high);
    }

    // Clarity adds energy only up high.
    {
        Params p = flat;
        p.flags = kFlagClarity;
        p.clarity = 1.f;
        const float low = gainDb(p, 200.f);
        const float high = gainDb(p, 8000.f);
        CHECK(fabsf(low) < 0.3f, "clarity leaves 200 Hz alone (%.2f dB)", low);
        CHECK(high > 0.5f, "clarity lifts 8 kHz by %.1f dB", high);
    }

    // Width 0 collapses to mono, 1 is transparent, 2 widens.
    {
        Params p = flat;
        p.flags = kFlagWidth;
        p.width = 0.f;
        const auto in = sine(500.f, 0.3f, 9600, true, false);
        const auto mono = run(p, in);
        CHECK(fabsf(rms(mono, 0, 4800) - rms(mono, 1, 4800)) < 1e-4f, "width 0 is mono");
        p.width = 1.f;
        const auto same = run(p, in);
        CHECK(fabsf(rms(same, 1, 4800)) < 1e-6f, "width 1 keeps a hard left signal hard left");
        p.width = 2.f;
        const auto wide = run(p, in);
        CHECK(rms(wide, 1, 4800) > 0.05f, "width 2 spreads it (R rms %.3f)", rms(wide, 1, 4800));
    }

    // Crossfeed: left only input shows up quietly in the right, level stays sane.
    {
        Params p = flat;
        p.flags = kFlagCrossfeed;
        p.crossfeed = 1.f;
        const auto in = sine(200.f, 0.3f, 48000, true, false);
        const auto out = run(p, in);
        const float l = rms(out, 0, 24000), r = rms(out, 1, 24000);
        CHECK(r > 0.2f * l && r < 0.8f * l, "crossfeed bleeds %.1f dB into the far ear", 20 * log10f(r / l));
        const auto hi = run(p, sine(5000.f, 0.3f, 48000, true, false));
        CHECK(rms(hi, 1, 24000) < 0.1f * rms(hi, 0, 24000), "crossfeed is dark, 5 kHz barely crosses");
        const auto center = run(p, sine(200.f, 0.3f, 48000));
        const float cg = 20 * log10f(rms(center, 0, 24000) / rms(sine(200.f, 0.3f, 48000), 0, 24000));
        CHECK(fabsf(cg) < 3.f, "centered 200 Hz stays within 3 dB (%.2f dB)", cg);
    }

    // Compressor reduces the level difference between loud and quiet.
    {
        Params p = flat;
        p.flags = kFlagCompressor;
        p.compressor = 1.f;
        const auto loudIn = sine(1000.f, 0.8f, 48000);
        const auto quietIn = sine(1000.f, 0.02f, 48000);
        const float inDiff = 20 * log10f(rms(loudIn, 0, 24000) / rms(quietIn, 0, 24000));
        const float outDiff = 20 * log10f(rms(run(p, loudIn), 0, 24000) / rms(run(p, quietIn), 0, 24000));
        CHECK(outDiff < inDiff - 6.f, "compressor narrows the range %.1f -> %.1f dB", inDiff, outDiff);
    }

    // Limiter never exceeds the ceiling, even on a hot sine and a click.
    {
        Params p = flat;
        p.flags = kFlagLimiter;
        p.ceilingDb = -3.f;
        const float ceil = powf(10.f, -3.f / 20.f);
        auto in = sine(100.f, 2.5f, 48000);
        auto out = run(p, in);
        CHECK(peak(out, 0) <= ceil + 1e-6f, "limiter holds %.4f <= %.4f on a hot sine", peak(out, 0), ceil);
        std::vector<float> click(48000 * 2, 0.f);
        for (int i = 0; i < 2; i++) click[2 * 24000 + i] = 4.f;
        out = run(p, click);
        CHECK(peak(out, 0) <= ceil + 1e-6f, "limiter holds on a click (%.4f)", peak(out, 0));
        const auto quiet = run(p, sine(440.f, 0.2f, 48000));
        CHECK(fabsf(rms(quiet, 0, 24000) - 0.2f / sqrtf(2.f)) < 0.005f, "limiter leaves quiet audio alone");
    }

    // Full chain: finite, bounded, and fast enough.
    {
        Params p;
        p.flags = 0x7f;
        p.preampDb = 3.f;
        for (int b = 0; b < kEqBands; b++) p.eqDb[b] = (b % 2 ? 4.f : -3.f);
        p.bass = 0.8f;
        p.clarity = 0.6f;
        p.width = 1.4f;
        p.crossfeed = 0.5f;
        p.compressor = 0.6f;
        p.ceilingDb = -1.f;
        std::vector<float> noise(48000 * 10 * 2);
        srand(1);
        for (auto& v : noise) v = ((rand() / (float)RAND_MAX) * 2 - 1) * 0.6f;
        Engine e;
        e.configure(kFs);
        e.setParams(p);
        std::vector<float> out(noise.size());
        const clock_t t0 = clock();
        e.process(noise.data(), out.data(), noise.size() / 2, false);
        const double sec = (double)(clock() - t0) / CLOCKS_PER_SEC;
        bool finite = true;
        for (float v : out) finite = finite && isfinite(v);
        CHECK(finite, "full chain output is finite");
        CHECK(peak(out, 0) <= powf(10.f, -1.f / 20.f) + 1e-6f, "full chain stays under the ceiling");
        printf("      10 s of stereo audio took %.1f ms (%.2f%% of one core on this host)\n", sec * 1000, sec * 10);
        CHECK(sec < 1.0, "full chain runs well faster than real time");
    }

    // 44.1 kHz and block splitting give the same result as one pass.
    {
        Params p;
        p.flags = 0x7f;
        p.eqDb[3] = 5.f;
        p.bass = 0.5f;
        p.crossfeed = 0.4f;
        p.compressor = 0.4f;
        const auto in = sine(300.f, 0.5f, 20000);
        Engine a, b;
        a.configure(44100.f);
        b.configure(44100.f);
        a.setParams(p);
        b.setParams(p);
        std::vector<float> oa(in.size()), ob(in.size());
        a.process(in.data(), oa.data(), in.size() / 2, false);
        for (size_t off = 0; off < in.size() / 2; off += 480) {
            const size_t n = std::min<size_t>(480, in.size() / 2 - off);
            b.process(in.data() + 2 * off, ob.data() + 2 * off, n, false);
        }
        float md = 0;
        for (size_t i = 0; i < oa.size(); i++) md = fmaxf(md, fabsf(oa[i] - ob[i]));
        CHECK(md < 1e-6f, "block size does not change the result (%g)", md);
    }

    printf("\n%s\n", failures ? "FAILED" : "ALL PASSED");
    return failures ? 1 : 0;
}
