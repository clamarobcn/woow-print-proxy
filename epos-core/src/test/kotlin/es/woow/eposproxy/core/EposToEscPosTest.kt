// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class EposToEscPosTest {
    private fun convert(content: String) = hex(EposToEscPos.convert("<epos-print>$content</epos-print>"))

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    private fun assertRejected(body: String) {
        assertThrows(body.take(80), EposSchemaException::class.java) { EposToEscPos.convert(body) }
    }

    @Test
    fun emptyDocumentOnlyInitializes() = assertEquals("1b40", convert(""))

    @Test
    fun namesIgnoreCaseAndWhitespaceBetweenElementsIsDropped() {
        assertEquals("1b401b610141", convert("\n  <TEXT Align=\"center\">A</TEXT>\n"))
        assertEquals("1b4041", hex(EposToEscPos.convert("<ePOS-Print><text>A</text></ePOS-Print>")))
    }

    @Test
    fun unknownAttributeValuesAreIgnored() =
        assertEquals("1b4041", convert("<text align='top' font='font_z' em='yes' ul='' dw='no' x='1'>A</text>"))

    @Test
    fun falseSizesEmitNothingButFalseStylesDo() =
        assertEquals("1b401b45001b2d0041", convert("<text dw='false' dh='0' em='0' ul='false'>A</text>"))

    @Test
    fun textKeepsSpacesEntitiesAndUtf8() {
        assertEquals("1b40" + "203c20e282ac200a", convert("<text> &lt; €&#32;&#10;</text>"))
        assertEquals("1b40" + "613c62", convert("<text><![CDATA[a<b]]></text>"))
    }

    @Test
    fun onlyDirectChildrenAreConverted() = assertEquals("1b404142", convert("loose<text>A<barcode>x</barcode>B</text>"))

    @Test
    fun feedIsClamped() {
        val cases = mapOf("3" to 3, "0" to 1, "-5" to 1, "256" to 255, "x" to 1, "" to 1)
        for ((value, lines) in cases) {
            assertEquals(value, "1b40" + "0a".repeat(lines), convert("<feed line='$value'/>"))
        }
        assertEquals("1b400a", convert("<feed/>"))
    }

    @Test
    fun cutIgnoresType() {
        assertEquals("1b401d56410a", convert("<cut/>"))
        assertEquals("1b401d56410a", convert("<cut type='no_feed'/>"))
    }

    @Test
    fun imageWidthIsRoundedUpToBytesAndExtraDataDropped() {
        // 9 puntos → 2 bytes por fila; sobra el último byte.
        assertEquals("1b40" + "1d76300002000200" + "00010203", convert("<image width='9' height='2'>AAECAwQ=</image>"))
    }

    @Test
    fun imageAcceptsMissingPaddingAndLineBreaks() =
        assertEquals("1b40" + "1d76300001000100" + "ff", convert("<image width='8' height='1'>\n /w \n</image>"))

    @Test
    fun imageAlignment() {
        fun image(align: String) = convert("<image width='8' height='1' align='$align'>/w==</image>")
        assertEquals("1b401d76300001000100ff", image("left"))
        assertEquals("1b401b61011d76300001000100ff", image("center"))
        assertEquals("1b401b61021d76300001000100ff", image("right"))
    }

    @Test
    fun invalidImagesAreRejected() {
        val invalid = listOf(
            "<image width='8' height='2'>/w==</image>",
            "<image width='8' height='1'>***</image>",
            "<image width='8' height='1'></image>",
            "<image height='1'>/w==</image>",
            "<image width='0' height='1'>/w==</image>",
            "<image width='8' height='-1'>/w==</image>",
            "<image width='2147483647' height='2147483647'>/w==</image>"
        )
        invalid.forEach { assertRejected("<epos-print>$it</epos-print>") }
    }

    @Test
    fun invalidDocumentsAreRejected() {
        val invalid = listOf(
            "",
            "<epos-print>",
            "</epos-print><epos-print>",
            "<epos-print><text></epos-print>",
            "<epos-print><text>&nope;</text></epos-print>",
            "<epos-printer><text>A</text></epos-print>",
            "<epos-print><!DOCTYPE x [<!ENTITY e SYSTEM 'file:///etc/passwd'>]><text>&e;</text></epos-print>"
        )
        invalid.forEach(::assertRejected)
    }

    @Test
    fun undeclaredNamespacePrefixesAreAccepted() = assertEquals("1b4041", convert("<e:text e:lang='es'>A</e:text>"))

    @Test
    fun drawerJobMatchesPulse() =
        assertArrayEquals(EposToEscPos.convert("<epos-print><pulse/></epos-print>"), BuiltInJobs.openDrawer())
}
