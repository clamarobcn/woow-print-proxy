// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.printer.sunmi

import android.content.Context
import android.os.Build
import android.os.RemoteException
import android.util.Log
import com.sunmi.peripheral.printer.InnerPrinterCallback
import com.sunmi.peripheral.printer.InnerPrinterException
import com.sunmi.peripheral.printer.InnerPrinterManager
import com.sunmi.peripheral.printer.InnerResultCallback
import com.sunmi.peripheral.printer.SunmiPrinterService
import es.woow.eposproxy.core.PrinterConnection
import es.woow.eposproxy.core.PrinterDevice
import es.woow.eposproxy.core.PrinterStatus
import es.woow.eposproxy.printer.PrinterConfig
import es.woow.eposproxy.printer.VendorPrinterProvider
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** Ofrece la impresora integrada cuando el terminal es un Sunmi. */
object SunmiPrinterProvider : VendorPrinterProvider {
    override val vendor = PrinterConfig.Vendor.SUNMI

    override fun isAvailable() = listOf(Build.MANUFACTURER, Build.BRAND).any { it.contains("sunmi", ignoreCase = true) }

    override fun create(context: Context): PrinterDevice = SunmiPrinter(context)
}

/**
 * Impresora integrada de Sunmi a través de su servicio del sistema. El ticket
 * ya viene en ESC/POS, así que se envía sin tocar con `sendRAWData`.
 *
 * Pendiente de validar en un terminal Sunmi real.
 */
internal class SunmiPrinter(private val context: Context) : PrinterDevice {
    override val name = "Sunmi ${Build.MODEL}"

    override fun open(): PrinterConnection {
        val bound = ArrayBlockingQueue<SunmiPrinterService>(1)
        val callback = object : InnerPrinterCallback() {
            override fun onConnected(service: SunmiPrinterService) {
                bound.offer(service)
            }

            override fun onDisconnected() {
                Log.w(TAG, "printer service disconnected")
            }
        }
        val accepted = try {
            InnerPrinterManager.getInstance().bindService(context, callback)
        } catch (e: InnerPrinterException) {
            throw IOException("cannot bind the Sunmi printer service: ${e.message}", e)
        }
        if (!accepted) throw IOException("the Sunmi printer service is not available")
        val service = bound.poll(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        if (service == null) {
            unbind(callback)
            throw IOException("the Sunmi printer service does not answer")
        }
        return Connection(service) { unbind(callback) }
    }

    private fun unbind(callback: InnerPrinterCallback) {
        try {
            InnerPrinterManager.getInstance().unBindService(context, callback)
        } catch (e: InnerPrinterException) {
            Log.w(TAG, "unbinding failed", e)
        }
    }

    private class Connection(private val service: SunmiPrinterService, private val onClose: () -> Unit) :
        PrinterConnection {

        override fun write(data: ByteArray, offset: Int, length: Int) {
            // Cadena vacía = correcto. Capacidad 1: solo cuenta el primer aviso.
            val outcome = ArrayBlockingQueue<String>(1)
            val callback = object : InnerResultCallback() {
                override fun onRunResult(isSuccess: Boolean) {
                    outcome.offer(if (isSuccess) "" else "sendRAWData failed")
                }

                override fun onRaiseException(code: Int, message: String?) {
                    outcome.offer("Sunmi error $code: $message")
                }

                override fun onReturnString(result: String?) = Unit

                override fun onPrintResult(code: Int, message: String?) = Unit
            }
            try {
                service.sendRAWData(data.copyOfRange(offset, offset + length), callback)
            } catch (e: RemoteException) {
                throw IOException("the Sunmi printer service failed: ${e.message}", e)
            }
            // Hay firmwares que no avisan nunca: sin noticias se da por bueno.
            val error = outcome.poll(RESULT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            if (!error.isNullOrEmpty()) throw IOException(error)
        }

        override fun status(): PrinterStatus? = try {
            when (service.updatePrinterState()) {
                STATE_NORMAL, STATE_PREPARING -> PrinterStatus()
                STATE_OUT_OF_PAPER -> PrinterStatus(paperOut = true)
                STATE_COVER_OPEN -> PrinterStatus(coverOpen = true)
                else -> null
            }
        } catch (_: RemoteException) {
            null
        }

        override fun close() = onClose()
    }

    private companion object {
        const val TAG = "SunmiPrinter"
        const val BIND_TIMEOUT_MS = 5_000L

        /** Menor que el plazo de la cola (5 s por bloque). */
        const val RESULT_TIMEOUT_MS = 4_000L

        // Valores de updatePrinterState() según la documentación de Sunmi.
        const val STATE_NORMAL = 1
        const val STATE_PREPARING = 2
        const val STATE_OUT_OF_PAPER = 4
        const val STATE_COVER_OPEN = 6
    }
}
