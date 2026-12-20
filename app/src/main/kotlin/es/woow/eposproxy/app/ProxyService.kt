// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.app

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Servicio en primer plano: evita que Android mate el proceso mientras el TPV
 * está en uso. El trabajo lo hace [ProxyController]; aquí solo se le avisa de
 * que puede abrir los puertos y se mantiene al día la notificación.
 */
class ProxyService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var app: ProxyApp

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) =
            app.controller.onNetworkChanged()

        override fun onLost(network: Network) = app.controller.onNetworkChanged()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        app = ProxyApp.from(this)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(getString(R.string.notification_starting)),
            type
        )
        app.controller.setServiceActive(true)
        connectivity().registerNetworkCallback(NetworkRequest.Builder().build(), networkCallback)
        scope.launch {
            app.controller.state.map(::describe).distinctUntilChanged().collect(::updateNotification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            app.scope.launch { app.settings.update { it.copy(serverEnabled = false) } }
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        app.controller.setServiceActive(false)
        connectivity().unregisterNetworkCallback(networkCallback)
        scope.cancel()
        super.onDestroy()
    }

    private fun connectivity() = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private fun describe(state: ProxyState): String {
        val printer = state.printer.describe()
        return when {
            !state.running -> getString(R.string.notification_stopped)
            printer.isEmpty() -> getString(R.string.notification_no_printer, state.port)
            else -> getString(R.string.notification_running, state.port, printer)
        }
    }

    // Sin permiso (Android 13) notify() no hace nada; el servicio funciona igual.
    @SuppressLint("MissingPermission")
    private fun updateNotification(text: String) =
        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification(text))

    private fun notification(text: String): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val stop = PendingIntent.getService(this, 1, intent(this).setAction(ACTION_STOP), flags)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_print)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(open)
            .addAction(0, getString(R.string.notification_stop), stop)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "eposproxy.server"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "cat.woow.printproxy.action.STOP"

        private fun intent(context: Context) = Intent(context, ProxyService::class.java)

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, intent(context))
            } catch (e: IllegalStateException) {
                // Android 12+ lo prohíbe desde segundo plano salvo excepciones.
                Log.e("EposProxy", "cannot start the service", e)
            }
        }

        fun stop(context: Context) {
            context.stopService(intent(context))
        }

        fun createNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val name = context.getString(R.string.notification_channel)
            val channel = NotificationChannel(CHANNEL_ID, name, NotificationManager.IMPORTANCE_LOW).apply {
                description = context.getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
}
