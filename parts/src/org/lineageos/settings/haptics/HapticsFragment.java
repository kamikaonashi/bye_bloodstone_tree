/*
 * Copyright (C) 2026 KamiKaonashi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.lineageos.settings.haptics;

import android.os.Bundle;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import androidx.preference.Preference;
import androidx.preference.TwoStatePreference;

import com.android.settingslib.widget.SettingsBasePreferenceFragment;

import org.lineageos.settings.R;

public class HapticsFragment extends SettingsBasePreferenceFragment implements
        Preference.OnPreferenceChangeListener {

    private static final String TAG = "HapticsSettings";
    private static final String PREF_ORIGINAL_HAPTICS = "original_haptics_pref";
    private static final String SYSFS_HEAVY_MODE = "/sys/class/leds/vibrator/heavy_mode";

    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private TwoStatePreference mHapticsPref;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.haptics_settings, rootKey);

        mHapticsPref = findPreference(PREF_ORIGINAL_HAPTICS);
        if (mHapticsPref == null) {
            Log.e(TAG, "Preference not found: " + PREF_ORIGINAL_HAPTICS);
            return;
        }

        mHapticsPref.setChecked(isHeavyModeEnabled());
        mHapticsPref.setOnPreferenceChangeListener(this);
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        if (preference != mHapticsPref) return false;

        final boolean enableHeavyHaptics = (Boolean) newValue;

        mExecutor.execute(() -> {
            try (FileOutputStream fos = new FileOutputStream(SYSFS_HEAVY_MODE)) {
                fos.write((enableHeavyHaptics ? "1" : "0").getBytes());
            } catch (IOException e) {
                Log.e(TAG, "Failed to write to heavy_mode sysfs node", e);
            }
        });

        return true;
    }

    private boolean isHeavyModeEnabled() {
        File file = new File(SYSFS_HEAVY_MODE);
        if (!file.exists()) {
            Log.w(TAG, "sysfs node does not exist: " + SYSFS_HEAVY_MODE);
            return false;
        }

        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line = reader.readLine();
            if (line != null) {
                return "1".equals(line.trim());
            }
        } catch (IOException e) {
            Log.e(TAG, "Failed to read heavy_mode sysfs node", e);
        }
        return false;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        mExecutor.shutdown();
    }
}
