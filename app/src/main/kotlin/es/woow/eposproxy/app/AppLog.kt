// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.app

import android.util.Log
import es.woow.eposproxy.server.ServerLog
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Registra en logcat y, si está activado el registro detallado, en un fichero. */
class AppLog(val directory: File) : ServerLog {
    @Volatile
    var detailed = false

    private val file = File(directory, "epos-proxy.log")
    private val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)

    override fun log(level: ServerLog.Level, message: String, error: Throwable?) {
        if (level == ServerLog.Level.DEBUG && !detailed) return
        val priority = when (level) {
            ServerLog.Level.DEBUG -> Log.DEBUG
            ServerLog.Level.INFO -> Log.INFO
            ServerLog.Level.WARNING -> Log.WARN
            ServerLog.Level.ERROR -> Log.ERROR
        }
        val text = if (error == null) message else "$message: $error"
        Log.println(priority, TAG, text)
        if (detailed) append("$level $text")
    }

    /** Guarda como mucho dos ficheros de [MAX_BYTES]. */
    @Synchronized
    private fun append(line: String) {
        try {
            directory.mkdirs()
            if (file.length() > MAX_BYTES) file.renameTo(File(directory, "epos-proxy.1.log"))
            file.appendText("${timestamp.format(Date())} $line\n")
        } catch (e: IOException) {
            Log.w(TAG, "cannot write the log file: ${e.message}")
        }
    }

    private companion object {
        const val TAG = "EposProxy"
        const val MAX_BYTES = 1024 * 1024L
    }
}
