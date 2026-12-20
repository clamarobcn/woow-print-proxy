// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings as SystemSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableIntStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import es.woow.eposproxy.app.ui.AppTheme
import es.woow.eposproxy.app.ui.MainScreen
import es.woow.eposproxy.app.ui.PlatformActions
import kotlinx.coroutines.launch

class MainActivity :
    ComponentActivity(),
    PlatformActions {
    private lateinit var app: ProxyApp

    /** Cambia cuando hay que volver a leer permisos o dispositivos conectados. */
    private val revision = mutableIntStateOf(0)

    private val askPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { revision.intValue++ }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            revision.intValue++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        app = ProxyApp.from(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !isGranted(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        lifecycleScope.launch {
            if (app.settings.current().serverEnabled) ProxyService.start(this@MainActivity)
        }
        // Los avisos de conexión los manda el sistema y el de permiso, esta misma app.
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(ACTION_USB_PERMISSION)
        }
        ContextCompat.registerReceiver(this, usbReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        setContent {
            AppTheme { MainScreen(app.settings, app.controller, app.printers, revision.intValue, this) }
        }
    }

    override fun onResume() {
        super.onResume()
        revision.intValue++
    }

    override fun onDestroy() {
        unregisterReceiver(usbReceiver)
        super.onDestroy()
    }

    private fun isGranted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    override fun setServiceRunning(running: Boolean) =
        if (running) ProxyService.start(this) else ProxyService.stop(this)

    override fun requestUsbPermission(device: UsbDevice) {
        // Android añade el resultado al intent, por eso tiene que ser modificable.
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(packageName)
        val manager = getSystemService(Context.USB_SERVICE) as UsbManager
        manager.requestPermission(device, PendingIntent.getBroadcast(this, 0, intent, flags))
    }

    override fun hasBluetoothPermission() =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || isGranted(Manifest.permission.BLUETOOTH_CONNECT)

    override fun requestBluetoothPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) askPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
    }

    override fun isExemptFromBatteryOptimization(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        return (getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)
    }

    @SuppressLint("BatteryLife")
    override fun requestBatteryExemption() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val direct =
            Intent(SystemSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
        // Algunos fabricantes quitan el diálogo directo y solo dejan la lista general.
        listOf(direct, Intent(SystemSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            .any { runCatching { startActivity(it) }.isSuccess }
    }

    private companion object {
        const val ACTION_USB_PERMISSION = "es.woow.eposproxy.USB_PERMISSION"
    }
}
