package org.lineageos.settings.display

import android.app.KeyguardManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import androidx.preference.PreferenceManager
import org.lineageos.settings.utils.FileUtils
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class AutoHBMService : Service() {
    private lateinit var executor: ExecutorService
    private var sensorManager: SensorManager? = null

    private var storedBrightness = -1

    private fun activateLightSensorRead() {
        executor.submit {
            val manager = getSystemService(SensorManager::class.java)
            sensorManager = manager
            manager.registerListener(
                sensorEventListener,
                manager.getDefaultSensor(Sensor.TYPE_LIGHT),
                SensorManager.SENSOR_DELAY_NORMAL
            )
        }
    }

    private fun deactivateLightSensorRead() {
        executor.submit {
            sensorManager?.unregisterListener(sensorEventListener)
            autoHbmActive = false
            enableHBM(false)
        }
    }

    private fun enableHBM(enable: Boolean) {
        if (enable) {
            // Store current brightness before enabling HBM
            if (storedBrightness == -1) {
                storedBrightness = Settings.System.getInt(
                    contentResolver, Settings.System.SCREEN_BRIGHTNESS, 255
                )
            }
            FileUtils.writeLine(Hbm.NODE, "1")
            FileUtils.writeLine(Hbm.BACKLIGHT_NODE, "2047")
            Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 255)
        } else {
            FileUtils.writeLine(Hbm.NODE, "0")
            // Restore brightness when disabling HBM
            if (storedBrightness != -1) {
                FileUtils.writeLine(Hbm.BACKLIGHT_NODE, storedBrightness.toString())
                Settings.System.putInt(
                    contentResolver, Settings.System.SCREEN_BRIGHTNESS, storedBrightness
                )
                storedBrightness = -1
            }
        }
    }

    private fun isCurrentlyEnabled() = FileUtils.getFileValueAsBoolean(Hbm.NODE, false)

    private val sensorEventListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val lux = event.values[0]
            val prefs = PreferenceManager.getDefaultSharedPreferences(applicationContext)
            val keyguardShowing = getSystemService(KeyguardManager::class.java)
                .inKeyguardRestrictedInputMode()
            val luxThreshold = prefs
                .getString(HBMFragment.KEY_AUTO_HBM_THRESHOLD, null)?.toFloatOrNull()
                ?: HBMFragment.DEFAULT_THRESHOLD.toFloat()
            val timeToDisableHBM = prefs
                .getString(HBMFragment.KEY_HBM_DISABLE_TIME, null)?.toLongOrNull()
                ?: HBMFragment.DEFAULT_DISABLE_TIME.toLong()

            if (lux > luxThreshold) {
                if ((!autoHbmActive || !isCurrentlyEnabled()) && !keyguardShowing &&
                    !DcDimming.isEnabled(applicationContext)
                ) {
                    autoHbmActive = true
                    enableHBM(true)
                }
            }
            if (lux < luxThreshold && autoHbmActive) {
                executor.submit {
                    try {
                        Thread.sleep(timeToDisableHBM * 1000)
                    } catch (ignored: InterruptedException) {
                    }
                    if (lux < luxThreshold) {
                        autoHbmActive = false
                        enableHBM(false)
                    }
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
            // do nothing
        }
    }

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> activateLightSensorRead()
                Intent.ACTION_SCREEN_OFF -> deactivateLightSensorRead()
            }
        }
    }

    override fun onCreate() {
        executor = Executors.newSingleThreadExecutor()
        val screenStateFilter = IntentFilter(Intent.ACTION_SCREEN_ON).apply {
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        registerReceiver(screenStateReceiver, screenStateFilter)
        if (getSystemService(PowerManager::class.java).isInteractive) {
            activateLightSensorRead()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(screenStateReceiver)
        executor.shutdownNow()
        sensorManager?.unregisterListener(sensorEventListener)
        autoHbmActive = false
        enableHBM(false)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private companion object {
        @Volatile
        var autoHbmActive = false
    }
}
