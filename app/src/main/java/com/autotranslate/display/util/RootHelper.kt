package com.autotranslate.display.util

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.autotranslate.display.accessibility.ScreenTranslateAccessibilityService
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Root helper for checking su availability and auto-enabling Accessibility / permissions.
 */
object RootHelper {

    data class SuResult(val success: Boolean, val output: String)

    fun runSu(command: String, timeoutSeconds: Long = 5): SuResult {
        return try {
            val process = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
            val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return SuResult(false, "Timed out waiting for su")
            }
            val out = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText().trim() }
            SuResult(process.exitValue() == 0, out)
        } catch (e: Exception) {
            SuResult(false, e.message ?: "su failed")
        }
    }

    fun isRootAvailable(): Boolean {
        val res = runSu("id", timeoutSeconds = 3)
        return res.success && res.output.contains("uid=0")
    }

    fun enableAccessibilityViaRoot(context: Context): SuResult {
        val component = ComponentName(context, ScreenTranslateAccessibilityService::class.java)
            .flattenToString()
        val current = runSu("settings get secure enabled_accessibility_services")
        val existing = if (current.success && current.output != "null" && current.output.isNotBlank()) {
            current.output.split(":").filter { it.isNotBlank() }.toMutableSet()
        } else {
            mutableSetOf()
        }
        existing.add(component)
        val joined = existing.joinToString(":")
        val putServices = runSu("settings put secure enabled_accessibility_services \"$joined\"")
        if (!putServices.success) return putServices
        return runSu("settings put secure accessibility_enabled 1")
    }

    fun grantNotificationPermissionViaRoot(context: Context): SuResult {
        return runSu("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
    }

    fun grantOverlayPermissionViaRoot(context: Context): SuResult {
        return runSu("appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow")
    }

    fun captureScreenBitmapViaRoot(): Bitmap? {
        var process: Process? = null
        return try {
            process = ProcessBuilder("su", "-c", "screencap -p").start()
            val bytesRef = AtomicReference<ByteArray?>()
            val readerThread = Thread {
                try {
                    bytesRef.set(process.inputStream.readBytes())
                } catch (_: Throwable) {
                }
            }.apply { start() }
            val finished = process.waitFor(6, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return null
            }
            readerThread.join(1000)
            val bytes = bytesRef.get() ?: return null
            if (bytes.isEmpty()) return null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            process?.destroyForcibly()
            null
        }
    }
}
