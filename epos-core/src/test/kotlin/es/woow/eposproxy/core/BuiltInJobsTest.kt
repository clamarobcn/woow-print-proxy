// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltInJobsTest {
    private fun latin1(width: Int, name: String = "USB Printer-80") =
        String(BuiltInJobs.testTicket(width, name), Charsets.ISO_8859_1)

    @Test
    fun testTicketUsesTheFullPaperWidth() {
        assertTrue(latin1(80).contains("\u001dv0\u0000\u0048\u0000\u0060\u0000"))
        assertTrue(latin1(58).contains("\u001dv0\u0000\u0030\u0000\u0060\u0000"))
    }

    @Test
    fun testTicketStartsWithInitAndEndsWithCut() {
        assertTrue(latin1(80).startsWith("\u001b@"))
        assertTrue(latin1(80).endsWith("\u001dVA\n"))
        assertTrue(latin1(80, "Impressió").contains("Impressi?"))
        assertFalse(latin1(80, "a\u001bb").contains("a\u001bb"))
    }

    @Test
    fun checkerboardFrameTouchesEveryEdge() {
        val image = BuiltInJobs.framedCheckerboard(64, 64)
        assertEquals(0xFF.toByte(), image.data.first())
        assertEquals(0xFF.toByte(), image.data.last())
        assertTrue(image.data[20 * 8].toInt() and 0x80 != 0)
        assertTrue(image.data[20 * 8 + 7].toInt() and 0x01 != 0)
    }
}
