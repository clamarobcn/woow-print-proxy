// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.printer

import es.woow.eposproxy.core.PrinterStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbPrinterRulesTest {
    private fun info(index: Int, cls: Int, protocol: Int = 0, vararg bulkOut: Int) =
        UsbInterfaceInfo(index, cls, protocol, bulkOut.toList())

    private fun select(vararg interfaces: UsbInterfaceInfo) = UsbPrinterRules.selectTarget(interfaces.toList())

    @Test
    fun prefersThePrinterClassOverVendorInterfaces() {
        assertEquals(UsbTarget(1, 1, true), select(info(0, 0xFF, 0, 0), info(1, 7, 2, 1)))
    }

    @Test
    fun acceptsVendorSpecificInterfaces() {
        assertEquals(UsbTarget(1, 0, false), select(info(0, 0xFF), info(1, 0xFF, 0, 0, 2)))
    }

    @Test
    fun skipsIppOverUsb() {
        assertEquals(UsbTarget(1, 0, true), select(info(0, 7, 4, 0), info(1, 7, 2, 0)))
        assertNull(select(info(0, 7, 4, 0)))
    }

    @Test
    fun ignoresDevicesThatCannotPrint() {
        assertNull(select())
        assertNull(select(info(0, 7, 2)))
        listOf(0x01, 0x03, 0x08, 0x09, 0x0B, 0x0E, 0xE0).forEach { assertNull(select(info(0, it, 0, 0))) }
    }

    @Test
    fun portStatusBits() {
        assertEquals(PrinterStatus(), UsbPrinterRules.parsePortStatus(0x18))
        assertEquals(PrinterStatus(paperOut = true), UsbPrinterRules.parsePortStatus(0x30))
        assertEquals(PrinterStatus(coverOpen = true), UsbPrinterRules.parsePortStatus(0x10))
    }

    @Test
    fun knownPrinters() {
        assertTrue(KnownPrinters.contains(0x1fc9, 0x2016))
        assertTrue(KnownPrinters.contains(0x04b8, 0x0202))
        assertFalse(KnownPrinters.contains(0x1234, 0x5678))
        assertEquals("00ab:0001", usbId(0xab, 1))
    }
}
