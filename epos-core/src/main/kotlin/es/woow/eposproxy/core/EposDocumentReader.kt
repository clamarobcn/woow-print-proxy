// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.core

import java.io.IOException
import java.io.StringReader
import javax.xml.parsers.ParserConfigurationException
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

/** Un elemento hijo directo de `<epos-print>`, con los nombres en minúsculas. */
internal class EposElement(val name: String, private val attributes: Map<String, String>, val text: String) {
    operator fun get(attribute: String): String? = attributes[attribute]
}

/**
 * Extrae los hijos directos de `<epos-print>`.
 *
 * Odoo envuelve el documento en un sobre SOAP. En lugar de interpretarlo se
 * recorta el texto entre la primera apertura y el último cierre de
 * `epos-print`. El recorte deja fuera cualquier `<!DOCTYPE>`, que dentro de un
 * elemento es un error de sintaxis: no hay entidades externas que resolver.
 */
internal object EposDocumentReader {
    private const val ROOT = "epos-print"
    private const val OPENING = "<$ROOT"
    private const val CLOSING = "</$ROOT>"

    fun read(body: String): List<EposElement> {
        val start = body.indexOf(OPENING, ignoreCase = true)
        val end = body.lastIndexOf(CLOSING, ignoreCase = true)
        if (start < 0 || end < start) throw EposSchemaException("missing <$ROOT> element")

        val handler = ChildCollector()
        try {
            // Sin espacios de nombres: los prefijos pueden estar declarados en
            // el sobre SOAP, que ya no forma parte del fragmento.
            val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = false }
            val fragment = body.substring(start, end + CLOSING.length)
            factory.newSAXParser().parse(InputSource(StringReader(fragment)), handler)
        } catch (e: SAXException) {
            throw EposSchemaException("malformed XML: ${e.message}", e)
        } catch (e: IOException) {
            throw EposSchemaException("malformed XML: ${e.message}", e)
        } catch (e: ParserConfigurationException) {
            throw IllegalStateException("no XML parser available", e)
        }
        return handler.children
    }

    private class ChildCollector : DefaultHandler() {
        val children = mutableListOf<EposElement>()
        private var depth = 0
        private var name = ""
        private var attributes = emptyMap<String, String>()
        private val text = StringBuilder()

        override fun startElement(uri: String?, localName: String?, qName: String?, atts: Attributes) {
            val elementName = normalize(localName, qName)
            when (depth) {
                0 -> if (elementName != ROOT) throw SAXException("unexpected root <$elementName>")
                1 -> {
                    name = elementName
                    attributes = (0 until atts.length).associate { i ->
                        normalize(atts.getLocalName(i), atts.getQName(i)) to atts.getValue(i)
                    }
                    text.setLength(0)
                }
            }
            depth++
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (depth == 2) text.append(ch, start, length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            depth--
            if (depth == 1) children += EposElement(name, attributes, text.toString())
        }

        /** El analizador de Android y el de la JVM no rellenan los mismos campos. */
        private fun normalize(localName: String?, qName: String?): String {
            val raw = if (qName.isNullOrEmpty()) localName.orEmpty() else qName
            return raw.substringAfterLast(':').lowercase()
        }
    }
}
