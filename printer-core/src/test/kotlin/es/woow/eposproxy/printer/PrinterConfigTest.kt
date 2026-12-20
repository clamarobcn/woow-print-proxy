// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.printer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrinterConfigTest {
    @Test
    fun jsonRoundTrip() {
        val configs = listOf(
            PrinterConfig.None,
            PrinterConfig.Tcp("192.168.1.50", 9101),
            PrinterConfig.Usb(0x04b8, 0x0202, "SN123", "Epson TM-T88"),
            PrinterConfig.Usb(0x1fc9, 0x2016),
            PrinterConfig.Bluetooth("00:11:22:33:44:55", "BT-58"),
            PrinterConfig.Serial("/dev/ttyS1"),
            PrinterConfig.Internal(PrinterConfig.Vendor.SUNMI)
        )
        configs.forEach { assertEquals(it, PrinterConfig.fromJson(it.toJson())) }
    }

    /** Textos tal como los guardaba la versión 0.1.1 instalada en los terminales. */
    @Test
    fun readsSettingsSavedByPreviousVersions() {
        val usb = """{"kind":"USB","vid":8137,"pid":8214,"serial":"","label":"Printer-80"}"""
        assertEquals(PrinterConfig.Usb(0x1fc9, 0x2016, null, "Printer-80"), PrinterConfig.fromJson(usb))
        val serial = """{"kind":"SERIAL","path":"\/dev\/ttyS1","baud":9600}"""
        assertEquals(PrinterConfig.Serial("/dev/ttyS1"), PrinterConfig.fromJson(serial))
    }

    @Test
    fun unreadableJsonMeansNoPrinter() {
        val invalid = listOf(
            null,
            "",
            "{oops",
            "[]",
            "{}",
            """{"kind":"USB"}""",
            """{"kind":"FAX"}""",
            """{"kind":"INTERNAL","vendor":"X"}"""
        )
        invalid.forEach { assertEquals("$it", PrinterConfig.None, PrinterConfig.fromJson(it)) }
    }

    @Test
    fun descriptions() {
        assertEquals("USB 04b8:0202", PrinterConfig.Usb(0x04b8, 0x0202).describe())
        assertEquals("USB Printer-80", PrinterConfig.Usb(1, 2, label = "Printer-80").describe())
        assertEquals("BT 00:11", PrinterConfig.Bluetooth("00:11").describe())
        assertEquals("Sunmi", PrinterConfig.Internal(PrinterConfig.Vendor.SUNMI).describe())
    }

    @Test
    fun serialPortNames() {
        listOf("ttyS0", "ttyUSB1", "ttyMT2").forEach { assertTrue(it, SerialPrinter.isSerialPortName(it)) }
        listOf("tty", "tty1", "ttyS", "random").forEach { assertFalse(it, SerialPrinter.isSerialPortName(it)) }
    }
}
