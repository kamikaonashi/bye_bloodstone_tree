/*
 * Copyright (C) 2018 The LineageOS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.lineageos.settings.dirac

import android.media.audiofx.AudioEffect
import java.util.UUID

class DiracSound(priority: Int, audioSession: Int) :
    AudioEffect(EFFECT_TYPE_NULL, EFFECT_TYPE_DIRACSOUND, priority, audioSession) {

    var music: Int
        get() {
            val value = IntArray(1)
            checkStatus(getParameter(PARAM_MUSIC, value))
            return value[0]
        }
        set(enable) {
            checkStatus(setParameter(PARAM_MUSIC, enable))
        }

    fun setHeadsetType(type: Int) {
        checkStatus(setParameter(PARAM_HEADSET_TYPE, type))
    }

    fun setLevel(band: Int, level: Float) {
        checkStatus(setParameter(intArrayOf(PARAM_EQ_LEVEL, band), level.toString().toByteArray()))
    }

    fun setHifiMode(mode: Int) {
        checkStatus(setParameter(PARAM_HIFI, mode))
    }

    fun setScenario(scene: Int) {
        checkStatus(setParameter(PARAM_SCENE, scene))
    }

    private companion object {
        const val PARAM_HEADSET_TYPE = 1
        const val PARAM_EQ_LEVEL = 2
        const val PARAM_MUSIC = 4
        const val PARAM_HIFI = 8
        const val PARAM_SCENE = 15

        val EFFECT_TYPE_DIRACSOUND: UUID = UUID.fromString("5b8e36a5-144a-4c38-b1d7-0002a5d5c51b")
    }
}
