// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.core

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Criterio de aceptación del conversor: cada `testdata/fixtures/X.xml` debe
 * dar exactamente los bytes de `testdata/golden/X.bin`, o fallar si lo que
 * existe es `X.error.txt`.
 */
class GoldenTest {
    private val root = File(System.getProperty("testdata"))

    @Test
    fun everyFixtureMatchesItsGoldenFile() {
        val fixtures = File(root, "fixtures").listFiles { f -> f.extension == "xml" }.orEmpty()
        assertTrue("no fixtures in $root", fixtures.size >= 7)
        for (fixture in fixtures) {
            val name = fixture.nameWithoutExtension
            val expected = File(root, "golden/$name.bin")
            if (expected.exists()) {
                assertArrayEquals(name, expected.readBytes(), EposToEscPos.convert(fixture.readBytes()))
            } else {
                val message = File(root, "golden/$name.error.txt").readText().trim()
                val error = assertThrows(name, EposSchemaException::class.java) {
                    EposToEscPos.convert(fixture.readBytes())
                }
                assertEquals(name, message, error.message)
            }
        }
    }
}
