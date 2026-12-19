package com.example

import android.app.Application
import android.os.Build
import com.example.data.AppCaptureSaveCoordinator
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class StuDOApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        installGlobalCrashLogger()
        AppCaptureSaveCoordinator.init(this)
    }

    private fun installGlobalCrashLogger() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                writeCrashLog(thread, throwable)
            } catch (_: Throwable) {
                // Never let crash logging interfere with the system crash handler
            } finally {
                defaultHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    private fun writeCrashLog(thread: Thread, throwable: Throwable) {
        val externalDir = getExternalFilesDir(null) ?: return
        if (!externalDir.exists()) {
            externalDir.mkdirs()
        }
        val crashFile = File(externalDir, CRASH_LOG_FILE_NAME)
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())
        val stackTrace = StringWriter().use { sw ->
            PrintWriter(sw).use { pw ->
                throwable.printStackTrace(pw)
            }
            sw.toString()
        }
        val report = buildString {
            appendLine("Time: $timestamp")
            appendLine("App: ${BuildConfig.APPLICATION_ID} ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) [${BuildConfig.BUILD_TYPE}]")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
            appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("Thread: ${thread.name} (id=${thread.id})")
            appendLine()
            append(stackTrace)
        }
        crashFile.writeText(report)
    }

    companion object {
        const val CRASH_LOG_FILE_NAME = "last_crash.txt"
    }
}
