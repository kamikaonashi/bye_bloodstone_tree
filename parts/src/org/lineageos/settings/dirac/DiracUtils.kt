/*
 * Copyright (C) 2018,2020 The LineageOS Project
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

import android.content.Context
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.UserHandle
import android.view.KeyEvent

class DiracUtils private constructor(context: Context) {
    private val context = context.applicationContext
    private val mediaSessionManager = this.context.getSystemService(MediaSessionManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var diracSound: DiracSound? = DiracSound(0, 0)

    val isDiracEnabled: Boolean
        get() = diracSound?.music == 1

    val hifiMode: Boolean
        get() = context.getSystemService(AudioManager::class.java)
            .getParameters("hifi_mode").contains("true")

    fun release() {
        diracSound?.release()
        diracSound = null
        instance = null
    }

    private fun triggerPlayPause(controller: MediaController) {
        val now = SystemClock.uptimeMillis()
        val downPause = KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0)
        val upPause = KeyEvent.changeAction(downPause, KeyEvent.ACTION_UP)
        val downPlay = KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0)
        val upPlay = KeyEvent.changeAction(downPlay, KeyEvent.ACTION_UP)
        handler.post { controller.dispatchMediaButtonEvent(downPause) }
        handler.postDelayed({ controller.dispatchMediaButtonEvent(upPause) }, 20)
        handler.postDelayed({ controller.dispatchMediaButtonEvent(downPlay) }, 1000)
        handler.postDelayed({ controller.dispatchMediaButtonEvent(upPlay) }, 1020)
    }

    private fun refreshPlaybackIfNecessary() {
        val sessions = mediaSessionManager?.getActiveSessionsForUser(null, UserHandle.ALL)
            ?: return
        sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?.let { triggerPlayPause(it) }
    }

    fun setEnabled(enable: Boolean) {
        diracSound?.apply {
            setEnabled(enable)
            music = if (enable) 1 else 0
        }
        if (enable) {
            refreshPlaybackIfNecessary()
        }
    }

    fun setLevel(preset: String) {
        preset.split(Regex("\\s*,\\s*")).forEachIndexed { band, level ->
            diracSound?.setLevel(band, level.toFloat())
        }
    }

    fun setHeadsetType(type: Int) {
        diracSound?.setHeadsetType(type)
    }

    fun setHifiMode(mode: Int) {
        context.getSystemService(AudioManager::class.java)
            .setParameters("hifi_mode=${mode == 1}")
        diracSound?.setHifiMode(mode)
    }

    fun setScenario(scene: Int) {
        diracSound?.setScenario(scene)
    }

    companion object {
        private var instance: DiracUtils? = null

        @Synchronized
        fun getInstance(context: Context): DiracUtils =
            instance ?: DiracUtils(context).also { instance = it }
    }
}
