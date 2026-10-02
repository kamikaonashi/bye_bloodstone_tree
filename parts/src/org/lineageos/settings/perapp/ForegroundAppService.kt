/*
 * Copyright (C) 2025 KamiKaonashi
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

package org.lineageos.settings.perapp

import android.app.ActivityTaskManager
import android.app.IActivityTaskManager
import android.app.Service
import android.app.TaskStackListener
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.IBinder
import android.os.RemoteException
import android.util.Log

/** Service that reports the foreground app whenever the focused task changes. */
abstract class ForegroundAppService : Service() {
    private var previousApp: String? = null
    private var activityTaskManager: IActivityTaskManager? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Re-apply the settings for the current app after the screen toggled
            previousApp = ""
        }
    }

    private val taskListener = object : TaskStackListener() {
        override fun onTaskStackChanged() {
            try {
                val packageName = activityTaskManager?.focusedRootTaskInfo
                    ?.topActivity?.packageName ?: return
                onForegroundApp(packageName, changed = packageName != previousApp)
                previousApp = packageName
            } catch (e: Exception) {
                Log.e(tag, "Failed to handle task stack change", e)
            }
        }
    }

    protected abstract val tag: String

    /** Called on every task stack change, [changed] tells if the app differs from last time. */
    protected abstract fun onForegroundApp(packageName: String, changed: Boolean)

    protected open fun onServiceDestroyed() {}

    override fun onCreate() {
        super.onCreate()
        try {
            activityTaskManager = ActivityTaskManager.getService().also {
                it.registerTaskStackListener(taskListener)
            }
        } catch (e: RemoteException) {
            Log.e(tag, "Failed to register task stack listener", e)
        }
        registerReceiver(
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        try {
            activityTaskManager?.unregisterTaskStackListener(taskListener)
        } catch (e: RemoteException) {
            Log.e(tag, "Failed to unregister task stack listener", e)
        }
        unregisterReceiver(screenReceiver)
        onServiceDestroyed()
        super.onDestroy()
    }
}
