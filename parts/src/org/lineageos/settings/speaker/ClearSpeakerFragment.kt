/*
 * Copyright (C) 2020 Paranoid Android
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

package org.lineageos.settings.speaker

import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.preference.Preference
import androidx.preference.TwoStatePreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import org.lineageos.settings.R
import java.io.IOException

class ClearSpeakerFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private lateinit var audioManager: AudioManager
    private lateinit var clearSpeakerPref: TwoStatePreference
    private val handler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.clear_speaker_settings, rootKey)

        clearSpeakerPref = findPreference(PREF_CLEAR_SPEAKER)!!
        clearSpeakerPref.onPreferenceChangeListener = this

        audioManager = requireContext().getSystemService(AudioManager::class.java)
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
        if (preference === clearSpeakerPref && newValue as Boolean && startPlaying()) {
            handler.removeCallbacksAndMessages(null)
            handler.postDelayed({ stopPlaying() }, PLAY_DURATION_MS)
            return true
        }
        return false
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacksAndMessages(null)
        stopPlaying()
    }

    private fun startPlaying(): Boolean {
        audioManager.setParameters("status_earpiece_clean=on")
        val player = MediaPlayer().also { mediaPlayer = it }
        requireActivity().volumeControlStream = AudioManager.STREAM_MUSIC
        player.setAudioStreamType(AudioManager.STREAM_MUSIC)
        player.isLooping = true
        try {
            resources.openRawResourceFd(R.raw.clear_speaker_sound).use { file ->
                player.setDataSource(file.fileDescriptor, file.startOffset, file.length)
            }
            clearSpeakerPref.isEnabled = false
            player.setVolume(1.0f, 1.0f)
            player.prepare()
            player.start()
        } catch (e: IOException) {
            Log.e(TAG, "Failed to play speaker clean sound!", e)
            return false
        }
        return true
    }

    private fun stopPlaying() {
        mediaPlayer?.let {
            if (it.isPlaying) {
                it.stop()
                it.reset()
                it.release()
                mediaPlayer = null
            }
        }
        audioManager.setParameters("status_earpiece_clean=off")
        clearSpeakerPref.isEnabled = true
        clearSpeakerPref.isChecked = false
    }

    private companion object {
        val TAG: String = ClearSpeakerFragment::class.java.simpleName
        const val PREF_CLEAR_SPEAKER = "clear_speaker_pref"
        const val PLAY_DURATION_MS = 30_000L
    }
}
