/*
 * Copyright (C) 2026 KamiKaonashi
 *
 * SPDX-License-Identifier: Apache-2.0
 */

// Darkmoon SoundEngine as an audio effect library. It is meant to be attached to the music
// output mix (session 0) by the XiaomiParts app, which also sends the profiles.
//
// Parameters, all keys are one int32:
//   kParamProfileSpeaker (0)    set/get the 72 byte darkmoon::Params used on the speaker
//   kParamProfileHeadphones (1) set/get the 72 byte darkmoon::Params used on headphones
//   kParamActiveProfile (2)     get 0 or 1, the profile of the current output device
// The profile is chosen here from the output device, so it follows the routing without
// the app having to be alive.

#define LOG_TAG "DarkmoonFx"

#include <errno.h>
#include <string.h>

#include <vector>

#include <hardware/audio_effect.h>
#include <log/log.h>
#include <system/audio.h>

#include "darkmoon_dsp.h"

namespace {

constexpr uint32_t kParamProfileSpeaker = 0;
constexpr uint32_t kParamProfileHeadphones = 1;
constexpr uint32_t kParamActiveProfile = 2;

// Generated for this engine, not shared with any other effect.
const effect_uuid_t kTypeUuid = {
        0xcfd60820, 0x0f99, 0x4eca, 0x94fc, {0x83, 0x72, 0x2c, 0xc4, 0xdc, 0x5a}};
const effect_uuid_t kImplUuid = {
        0x485241d2, 0xf9c8, 0x4793, 0x89a0, {0x57, 0xce, 0x3b, 0xbf, 0xbd, 0xa9}};

const effect_descriptor_t kDescriptor = {
        kTypeUuid,
        kImplUuid,
        EFFECT_CONTROL_API_VERSION,
        // Not eligible for suspend: AudioFlinger otherwise suspends every global effect while any
        // app session has an effect enabled, and the volume listener on each music session is one.
        EFFECT_FLAG_TYPE_INSERT | EFFECT_FLAG_INSERT_LAST | EFFECT_FLAG_DEVICE_IND |
                EFFECT_FLAG_VOLUME_NONE | EFFECT_FLAG_NOT_ELIGIBLE_SUSPEND,
        0,
        1,
        "Darkmoon SoundEngine",
        "KamiKaonashi",
};

enum State { kUninitialized, kInitialized, kActive };

struct Context {
    const struct effect_interface_s* itfe;
    effect_config_t config;
    State state;
    darkmoon::Engine engine;
    darkmoon::Params profiles[2];
    int activeProfile;  // 0 speaker, 1 headphones
    std::vector<float> scratch;
};

bool isHeadphoneDevice(uint32_t device) {
    // Sound that also goes to the speaker is handled as speaker.
    if (device & AUDIO_DEVICE_OUT_SPEAKER) return false;
    const uint32_t phones = AUDIO_DEVICE_OUT_WIRED_HEADSET | AUDIO_DEVICE_OUT_WIRED_HEADPHONE |
                            AUDIO_DEVICE_OUT_BLUETOOTH_A2DP |
                            AUDIO_DEVICE_OUT_BLUETOOTH_A2DP_HEADPHONES |
                            AUDIO_DEVICE_OUT_BLUETOOTH_SCO_HEADSET | AUDIO_DEVICE_OUT_USB_HEADSET |
                            AUDIO_DEVICE_OUT_USB_DEVICE | AUDIO_DEVICE_OUT_HEARING_AID |
                            AUDIO_DEVICE_OUT_BLE_HEADSET;
    return (device & phones) != 0;
}

void applyProfile(Context* c) { c->engine.setParams(c->profiles[c->activeProfile]); }

int setConfig(Context* c, const effect_config_t* cfg) {
    if (cfg->inputCfg.samplingRate != cfg->outputCfg.samplingRate) return -EINVAL;
    if (cfg->inputCfg.channels != cfg->outputCfg.channels) return -EINVAL;
    if (cfg->inputCfg.format != cfg->outputCfg.format) return -EINVAL;
    if (cfg->inputCfg.format != AUDIO_FORMAT_PCM_FLOAT &&
        cfg->inputCfg.format != AUDIO_FORMAT_PCM_16_BIT) {
        return -EINVAL;
    }
    if (cfg->outputCfg.accessMode != EFFECT_BUFFER_ACCESS_WRITE &&
        cfg->outputCfg.accessMode != EFFECT_BUFFER_ACCESS_ACCUMULATE) {
        return -EINVAL;
    }
    if (cfg->inputCfg.samplingRate < 8000 || cfg->inputCfg.samplingRate > 384000) return -EINVAL;

    c->config = *cfg;
    c->engine.configure(static_cast<float>(cfg->inputCfg.samplingRate));
    applyProfile(c);
    return 0;
}

int init(Context* c) {
    c->config.inputCfg.accessMode = EFFECT_BUFFER_ACCESS_READ;
    c->config.inputCfg.channels = AUDIO_CHANNEL_OUT_STEREO;
    c->config.inputCfg.format = AUDIO_FORMAT_PCM_FLOAT;
    c->config.inputCfg.samplingRate = 48000;
    c->config.inputCfg.bufferProvider.getBuffer = nullptr;
    c->config.inputCfg.bufferProvider.releaseBuffer = nullptr;
    c->config.inputCfg.bufferProvider.cookie = nullptr;
    c->config.inputCfg.mask = EFFECT_CONFIG_ALL;
    c->config.outputCfg = c->config.inputCfg;
    c->config.outputCfg.accessMode = EFFECT_BUFFER_ACCESS_ACCUMULATE;
    return setConfig(c, &c->config);
}

// ---- Library interface ------------------------------------------------------------------

int libCreate(const effect_uuid_t* uuid, int32_t, int32_t, effect_handle_t* handle);
int libRelease(effect_handle_t handle);
int libGetDescriptor(const effect_uuid_t* uuid, effect_descriptor_t* desc);

extern const struct effect_interface_s kInterface;

int libCreate(const effect_uuid_t* uuid, int32_t, int32_t, effect_handle_t* handle) {
    if (handle == nullptr || uuid == nullptr) return -EINVAL;
    if (memcmp(uuid, &kImplUuid, sizeof(effect_uuid_t)) != 0) return -EINVAL;

    Context* c = new (std::nothrow) Context();
    if (c == nullptr) return -ENOMEM;
    c->itfe = &kInterface;
    c->state = kUninitialized;
    c->activeProfile = 0;
    if (init(c) < 0) {
        delete c;
        return -EINVAL;
    }
    c->state = kInitialized;
    *handle = reinterpret_cast<effect_handle_t>(c);
    return 0;
}

int libRelease(effect_handle_t handle) {
    Context* c = reinterpret_cast<Context*>(handle);
    if (c == nullptr) return -EINVAL;
    c->state = kUninitialized;
    delete c;
    return 0;
}

int libGetDescriptor(const effect_uuid_t* uuid, effect_descriptor_t* desc) {
    if (uuid == nullptr || desc == nullptr) return -EINVAL;
    if (memcmp(uuid, &kImplUuid, sizeof(effect_uuid_t)) != 0) return -EINVAL;
    *desc = kDescriptor;
    return 0;
}

// ---- Control interface ------------------------------------------------------------------

int process(effect_handle_t self, audio_buffer_t* in, audio_buffer_t* out) {
    Context* c = reinterpret_cast<Context*>(self);
    if (c == nullptr || in == nullptr || in->raw == nullptr || out == nullptr ||
        out->raw == nullptr || in->frameCount != out->frameCount || in->frameCount == 0) {
        return -EINVAL;
    }

    const size_t frames = in->frameCount;
    const bool accumulate = c->config.outputCfg.accessMode == EFFECT_BUFFER_ACCESS_ACCUMULATE;
    const size_t channels = audio_channel_count_from_out_mask(c->config.inputCfg.channels);
    const bool isFloat = c->config.inputCfg.format == AUDIO_FORMAT_PCM_FLOAT;

    if (channels != 2) {
        // Only stereo is processed, anything else goes through untouched.
        const size_t samples = frames * channels;
        if (in->raw != out->raw) {
            if (isFloat) {
                for (size_t i = 0; i < samples; i++) {
                    out->f32[i] = accumulate ? out->f32[i] + in->f32[i] : in->f32[i];
                }
            } else {
                for (size_t i = 0; i < samples; i++) {
                    const int32_t v = accumulate ? out->s16[i] + in->s16[i] : in->s16[i];
                    out->s16[i] = v > 32767 ? 32767 : (v < -32768 ? -32768 : v);
                }
            }
        }
    } else if (isFloat) {
        c->engine.process(in->f32, out->f32, frames, accumulate);
    } else {
        constexpr float kScale = 1.f / 32768.f;
        if (c->scratch.size() < frames * 4) c->scratch.resize(frames * 4);
        float* src = c->scratch.data();
        float* dst = src + frames * 2;
        for (size_t i = 0; i < frames * 2; i++) src[i] = in->s16[i] * kScale;
        c->engine.process(src, dst, frames, false);
        for (size_t i = 0; i < frames * 2; i++) {
            float v = dst[i] * 32768.f;
            if (accumulate) v += out->s16[i];
            out->s16[i] = v > 32767.f ? 32767 : (v < -32768.f ? -32768 : static_cast<int16_t>(v));
        }
    }

    return c->state == kActive ? 0 : -ENODATA;
}

int command(effect_handle_t self, uint32_t cmdCode, uint32_t cmdSize, void* cmdData,
            uint32_t* replySize, void* replyData) {
    Context* c = reinterpret_cast<Context*>(self);
    if (c == nullptr || c->state == kUninitialized) return -EINVAL;

    switch (cmdCode) {
        case EFFECT_CMD_INIT:
            if (replyData == nullptr || replySize == nullptr || *replySize != sizeof(int)) {
                return -EINVAL;
            }
            *static_cast<int*>(replyData) = init(c);
            break;

        case EFFECT_CMD_SET_CONFIG:
            if (cmdData == nullptr || cmdSize != sizeof(effect_config_t) || replyData == nullptr ||
                replySize == nullptr || *replySize != sizeof(int)) {
                return -EINVAL;
            }
            *static_cast<int*>(replyData) = setConfig(c, static_cast<effect_config_t*>(cmdData));
            break;

        case EFFECT_CMD_GET_CONFIG:
            if (replyData == nullptr || replySize == nullptr ||
                *replySize != sizeof(effect_config_t)) {
                return -EINVAL;
            }
            *static_cast<effect_config_t*>(replyData) = c->config;
            break;

        case EFFECT_CMD_RESET:
            c->engine.reset();
            break;

        case EFFECT_CMD_ENABLE:
            if (replyData == nullptr || replySize == nullptr || *replySize != sizeof(int)) {
                return -EINVAL;
            }
            if (c->state != kInitialized) return -ENOSYS;
            c->engine.reset();
            c->state = kActive;
            *static_cast<int*>(replyData) = 0;
            break;

        case EFFECT_CMD_DISABLE:
            if (replyData == nullptr || replySize == nullptr || *replySize != sizeof(int)) {
                return -EINVAL;
            }
            if (c->state != kActive) return -ENOSYS;
            c->state = kInitialized;
            *static_cast<int*>(replyData) = 0;
            break;

        case EFFECT_CMD_SET_DEVICE: {
            if (cmdData == nullptr || cmdSize < sizeof(uint32_t)) return -EINVAL;
            const int profile = isHeadphoneDevice(*static_cast<uint32_t*>(cmdData)) ? 1 : 0;
            if (profile != c->activeProfile) {
                c->activeProfile = profile;
                applyProfile(c);
            }
        } break;

        case EFFECT_CMD_SET_PARAM: {
            if (cmdData == nullptr || cmdSize < sizeof(effect_param_t) + sizeof(uint32_t) ||
                replyData == nullptr || replySize == nullptr || *replySize != sizeof(int32_t)) {
                return -EINVAL;
            }
            const effect_param_t* p = static_cast<effect_param_t*>(cmdData);
            int32_t status = 0;
            const uint32_t key = *reinterpret_cast<const uint32_t*>(p->data);
            if (p->psize != sizeof(uint32_t) ||
                cmdSize < sizeof(effect_param_t) + sizeof(uint32_t) + p->vsize) {
                status = -EINVAL;
            } else if ((key == kParamProfileSpeaker || key == kParamProfileHeadphones) &&
                       p->vsize == sizeof(darkmoon::Params)) {
                const int slot = key == kParamProfileHeadphones ? 1 : 0;
                memcpy(&c->profiles[slot], p->data + sizeof(uint32_t), sizeof(darkmoon::Params));
                if (slot == c->activeProfile) applyProfile(c);
            } else {
                status = -EINVAL;
            }
            *static_cast<int32_t*>(replyData) = status;
        } break;

        case EFFECT_CMD_GET_PARAM: {
            if (cmdData == nullptr || cmdSize != sizeof(effect_param_t) + sizeof(uint32_t) ||
                replyData == nullptr || replySize == nullptr ||
                *replySize < sizeof(effect_param_t) + sizeof(uint32_t)) {
                return -EINVAL;
            }
            memcpy(replyData, cmdData, sizeof(effect_param_t) + sizeof(uint32_t));
            effect_param_t* p = static_cast<effect_param_t*>(replyData);
            const uint32_t key = *reinterpret_cast<const uint32_t*>(p->data);
            p->status = 0;
            p->vsize = 0;
            char* value = p->data + sizeof(uint32_t);
            const uint32_t room = *replySize - sizeof(effect_param_t) - sizeof(uint32_t);
            if (p->psize != sizeof(uint32_t)) {
                p->status = -EINVAL;
            } else if ((key == kParamProfileSpeaker || key == kParamProfileHeadphones) &&
                       room >= sizeof(darkmoon::Params)) {
                memcpy(value, &c->profiles[key == kParamProfileHeadphones ? 1 : 0],
                       sizeof(darkmoon::Params));
                p->vsize = sizeof(darkmoon::Params);
            } else if (key == kParamActiveProfile && room >= sizeof(int32_t)) {
                *reinterpret_cast<int32_t*>(value) = c->activeProfile;
                p->vsize = sizeof(int32_t);
            } else {
                p->status = -EINVAL;
            }
            *replySize = sizeof(effect_param_t) + sizeof(uint32_t) + p->vsize;
        } break;

        case EFFECT_CMD_SET_VOLUME:
        case EFFECT_CMD_SET_AUDIO_MODE:
        case EFFECT_CMD_SET_INPUT_DEVICE:
            break;

        default:
            return -EINVAL;
    }
    return 0;
}

int getDescriptor(effect_handle_t self, effect_descriptor_t* desc) {
    if (self == nullptr || desc == nullptr) return -EINVAL;
    *desc = kDescriptor;
    return 0;
}

const struct effect_interface_s kInterface = {process, command, getDescriptor, nullptr};

}  // namespace

extern "C" {
__attribute__((visibility("default"))) audio_effect_library_t AUDIO_EFFECT_LIBRARY_INFO_SYM = {
        .tag = AUDIO_EFFECT_LIBRARY_TAG,
        .version = EFFECT_LIBRARY_API_VERSION,
        .name = "Darkmoon SoundEngine Library",
        .implementor = "KamiKaonashi",
        .create_effect = libCreate,
        .release_effect = libRelease,
        .get_descriptor = libGetDescriptor,
};
}
