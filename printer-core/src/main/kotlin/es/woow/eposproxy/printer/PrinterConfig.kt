// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.printer

import org.json.JSONException
import org.json.JSONObject

/**
 * Impresora elegida en la app. Se guarda como JSON en los ajustes; el formato
 * es el mismo que el de las versiones 0.1.x para que al actualizar un terminal
 * se conserve la impresora.
 */
sealed class PrinterConfig {
    /** Fabricantes con SDK propio para la impresora integrada. */
    enum class Vendor { SUNMI, IMIN, PAX, TELPO }

    data object None : PrinterConfig()

    /** Impresora de red en modo directo (puerto 9100). */
    data class Tcp(val host: String, val port: Int = 9100) : PrinterConfig()

    /**
     * Impresora USB. Se busca por VID:PID y, si se conoce, por número de
     * serie: el nombre de dispositivo de Android cambia al reconectarla.
     */
    data class Usb(val vendorId: Int, val productId: Int, val serial: String? = null, val label: String = "") :
        PrinterConfig()

    /** Impresora Bluetooth clásica (perfil SPP) ya emparejada. */
    data class Bluetooth(val address: String, val label: String = "") : PrinterConfig()

    /** Impresora interna que el terminal expone como puerto serie. */
    data class Serial(val path: String) : PrinterConfig()

    /** Impresora integrada a través del SDK del fabricante. */
    data class Internal(val vendor: Vendor) : PrinterConfig()

    fun toJson(): String {
        val json = JSONObject()
        when (this) {
            None -> json.put("kind", "NONE")
            is Tcp -> json.put("kind", "TCP").put("host", host).put("port", port)
            is Usb ->
                json.put("kind", "USB").put("vid", vendorId).put("pid", productId)
                    .put("serial", serial.orEmpty()).put("label", label)
            is Bluetooth -> json.put("kind", "BLUETOOTH").put("address", address).put("label", label)
            is Serial -> json.put("kind", "SERIAL").put("path", path)
            is Internal -> json.put("kind", "INTERNAL").put("vendor", vendor.name)
        }
        return json.toString()
    }

    /** Texto corto para la pantalla y la notificación. */
    fun describe(): String = when (this) {
        None -> ""
        is Tcp -> "TCP $host:$port"
        is Usb -> "USB " + label.ifBlank { usbId(vendorId, productId) }
        is Bluetooth -> "BT " + label.ifBlank { address }
        is Serial -> "Serial $path"
        is Internal -> vendor.name.lowercase().replaceFirstChar(Char::uppercase)
    }

    companion object {
        /** Un valor ausente o ilegible equivale a no tener impresora. */
        fun fromJson(text: String?): PrinterConfig {
            if (text.isNullOrBlank()) return None
            return try {
                val json = JSONObject(text)
                when (json.optString("kind")) {
                    "TCP" -> Tcp(json.getString("host"), json.optInt("port", 9100))
                    "USB" -> Usb(
                        json.getInt("vid"),
                        json.getInt("pid"),
                        json.optString("serial").ifBlank { null },
                        json.optString("label")
                    )
                    "BLUETOOTH" -> Bluetooth(json.getString("address"), json.optString("label"))
                    "SERIAL" -> Serial(json.getString("path"))
                    "INTERNAL" -> Internal(Vendor.valueOf(json.getString("vendor")))
                    else -> None
                }
            } catch (_: JSONException) {
                None
            } catch (_: IllegalArgumentException) {
                None
            }
        }
    }
}
