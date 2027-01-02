package com.eko.ace

import android.app.Application
import android.content.ContentValues
import android.os.Build
import android.provider.MediaStore

/** Simpan penyebab crash ke Download/ace-crash-<waktu>.txt (Android 10+). */
class CrashApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                if (Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, "ace-crash-${System.currentTimeMillis()}.txt")
                        put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    }
                    contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)?.let { uri ->
                        contentResolver.openOutputStream(uri)?.use { it.write(error.stackTraceToString().toByteArray()) }
                    }
                }
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
