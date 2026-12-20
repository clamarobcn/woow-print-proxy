// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.printer

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import es.woow.eposproxy.core.PrinterConnection
import es.woow.eposproxy.core.PrinterDevice
import java.io.IOException
import java.util.UUID

/**
 * Impresora Bluetooth clásica (perfil SPP), emparejada antes en los ajustes de
 * Android. Desde Android 12 la app necesita el permiso BLUETOOTH_CONNECT; sin
 * él las llamadas fallan y la cola lo comunica como error de impresora.
 */
@SuppressLint("MissingPermission")
class BluetoothPrinter(context: Context, private val config: PrinterConfig.Bluetooth) : PrinterDevice {
    private val adapter = adapter(context)

    override val name = config.describe()

    override fun open(): PrinterConnection {
        val bluetooth = adapter ?: throw IOException("this terminal has no Bluetooth")
        if (!bluetooth.isEnabled) throw IOException("Bluetooth is off")
        val device = try {
            bluetooth.getRemoteDevice(config.address)
        } catch (e: IllegalArgumentException) {
            throw IOException("invalid Bluetooth address ${config.address}", e)
        }
        // Algunas impresoras baratas solo aceptan el canal sin autenticar.
        val socket = try {
            connect(device.createRfcommSocketToServiceRecord(SPP))
        } catch (_: IOException) {
            connect(device.createInsecureRfcommSocketToServiceRecord(SPP))
        }
        return StreamConnection(socket.outputStream, socket, DRAIN_MS)
    }

    private fun connect(socket: BluetoothSocket): BluetoothSocket {
        try {
            socket.connect()
            return socket
        } catch (e: IOException) {
            socket.close()
            throw IOException("cannot connect to ${config.address}: ${e.message}", e)
        }
    }

    class PairedDevice(val name: String, val address: String)

    companion object {
        private val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

        /** Android descarta lo que no se haya transmitido al cerrar el socket. */
        private const val DRAIN_MS = 500L

        private fun adapter(context: Context): BluetoothAdapter? =
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

        /** Dispositivos emparejados, de cualquier tipo: elige el usuario. */
        fun pairedDevices(context: Context): List<PairedDevice> = try {
            adapter(context)?.bondedDevices.orEmpty()
                .map { PairedDevice(it.name.orEmpty(), it.address) }
                .sortedBy { it.name }
        } catch (_: SecurityException) {
            emptyList()
        }
    }
}
