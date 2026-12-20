// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.app.ui

import android.hardware.usb.UsbDevice

/** Lo que la interfaz necesita de la actividad. */
interface PlatformActions {
    fun setServiceRunning(running: Boolean)

    fun requestUsbPermission(device: UsbDevice)

    fun hasBluetoothPermission(): Boolean

    fun requestBluetoothPermission()

    fun isExemptFromBatteryOptimization(): Boolean

    fun requestBatteryExemption()
}
