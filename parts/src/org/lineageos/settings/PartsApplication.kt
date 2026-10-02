/*
 * Copyright (C) 2026 KamiKaonashi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package org.lineageos.settings

import android.app.Application
import org.lineageos.settings.sound.SoundEngine

/** Runs at boot (the app is persistent) so the sound engine is up before any app plays music. */
class PartsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        SoundEngine.start(this)
    }
}
