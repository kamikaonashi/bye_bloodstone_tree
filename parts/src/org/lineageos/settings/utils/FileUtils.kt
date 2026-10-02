/*
 * Copyright (C) 2016 The CyanogenMod Project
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

package org.lineageos.settings.utils

import android.content.Context
import android.content.Intent
import android.os.UserHandle
import android.util.Log
import org.lineageos.settings.display.AutoHBMService
import org.lineageos.settings.display.HBMFragment
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

object FileUtils {
    private const val TAG = "FileUtils"

    private var serviceEnabled = false

    /**
     * Reads the first line of text from the given file.
     *
     * @return the read line contents, or null on failure
     */
    @JvmStatic
    fun readOneLine(fileName: String): String? = try {
        File(fileName).bufferedReader(bufferSize = 512).use { it.readLine() }
    } catch (e: FileNotFoundException) {
        Log.w(TAG, "No such file $fileName for reading", e)
        null
    } catch (e: IOException) {
        Log.e(TAG, "Could not read from file $fileName", e)
        null
    }

    /**
     * Writes the given value into the given file
     *
     * @return true on success, false on failure
     */
    @JvmStatic
    fun writeLine(fileName: String, value: String): Boolean = try {
        File(fileName).bufferedWriter().use { it.write(value) }
        true
    } catch (e: FileNotFoundException) {
        Log.w(TAG, "No such file $fileName for writing", e)
        false
    } catch (e: IOException) {
        Log.e(TAG, "Could not write to file $fileName", e)
        false
    }

    @JvmStatic
    fun fileExists(fileName: String): Boolean = File(fileName).exists()

    @JvmStatic
    fun isFileWritable(fileName: String): Boolean =
        File(fileName).let { it.exists() && it.canWrite() }

    @JvmStatic
    fun getFileValueAsBoolean(fileName: String, defValue: Boolean): Boolean =
        readOneLine(fileName)?.let { it != "0" } ?: defValue

    @JvmStatic
    fun enableService(context: Context) {
        val autoHbm = HBMFragment.isAUTOHBMEnabled(context)
        if (autoHbm && !serviceEnabled) {
            context.startServiceAsUser(
                Intent(context, AutoHBMService::class.java), UserHandle.CURRENT
            )
            serviceEnabled = true
        } else if (!autoHbm && serviceEnabled) {
            serviceEnabled = false
            context.stopServiceAsUser(
                Intent(context, AutoHBMService::class.java), UserHandle.CURRENT
            )
        }
    }
}
