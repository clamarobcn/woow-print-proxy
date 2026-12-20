// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.server

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream

/** La petición no se puede atender; [status] es el código HTTP de la respuesta. */
class HttpException(val status: Int, message: String) : Exception(message)

/**
 * Petición HTTP con la cabecera ya leída. El cuerpo se lee con [readBody] para
 * que cada ruta decida qué contestar si es demasiado grande.
 */
class HttpRequest internal constructor(
    val method: String,
    val path: String,
    val remoteAddress: String,
    private val headers: Map<String, String>,
    private val body: () -> ByteArray
) {
    fun header(name: String): String? = headers[name.lowercase()]

    /** @throws HttpException 413 si supera el límite, 400 si está mal formado. */
    fun readBody(): ByteArray = body()
}

class HttpResponse(
    val status: Int,
    val contentType: String? = null,
    val body: ByteArray = ByteArray(0),
    val headers: Map<String, String> = emptyMap()
) {
    companion object {
        fun text(status: Int, text: String) =
            HttpResponse(status, "text/plain; charset=utf-8", text.toByteArray(Charsets.UTF_8))
    }
}

/** Lectura y escritura del subconjunto de HTTP/1.1 que usan los navegadores. */
internal object HttpCodec {
    private const val MAX_HEAD_BYTES = 16 * 1024
    private const val MAX_CHUNK_LINE_BYTES = 1024

    /** Devuelve `null` si el cliente cierra sin enviar nada (preconexión de Chrome). */
    fun readRequest(input: InputStream, output: OutputStream, remoteAddress: String, maxBody: Int): HttpRequest? {
        val head = LineReader(input, MAX_HEAD_BYTES)
        val requestLine = head.next() ?: return null
        val parts = requestLine.split(' ')
        if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) throw HttpException(400, "bad request line")

        val headers = HashMap<String, String>()
        while (true) {
            val line = head.next() ?: throw HttpException(400, "truncated headers")
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon <= 0 || line.any { it < ' ' && it != '\t' }) throw HttpException(400, "bad header")
            headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
        }
        val path = parts[1].substringBefore('?').substringBefore('#')
        return HttpRequest(parts[0], path, remoteAddress, headers) {
            readBody(headers, input, output, maxBody)
        }
    }

    private fun readBody(headers: Map<String, String>, input: InputStream, output: OutputStream, max: Int): ByteArray {
        val encoding = headers["transfer-encoding"]
        val length = headers["content-length"]?.let {
            it.toLongOrNull()?.takeIf { n -> n >= 0 } ?: throw HttpException(400, "bad content-length")
        }
        if (encoding != null && (!encoding.equals("chunked", ignoreCase = true) || length != null)) {
            throw HttpException(400, "unsupported transfer-encoding")
        }
        if (length != null && length > max) throw HttpException(413, "body larger than $max bytes")
        if (headers["expect"].equals("100-continue", ignoreCase = true)) {
            output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
            output.flush()
        }
        val body = ByteArrayOutputStream()
        if (encoding == null) input.copyExactly(length ?: 0, body) else readChunks(input, body, max)
        return body.toByteArray()
    }

    private fun readChunks(input: InputStream, body: ByteArrayOutputStream, max: Int) {
        while (true) {
            val line = LineReader(input, MAX_CHUNK_LINE_BYTES).next()
            val size = line?.substringBefore(';')?.trim()?.toLongOrNull(16)?.takeIf { it >= 0 }
                ?: throw HttpException(400, "bad chunk")
            if (body.size() + size > max) throw HttpException(413, "body larger than $max bytes")
            if (size == 0L) break
            input.copyExactly(size, body)
            if (LineReader(input, 2).next() != "") throw HttpException(400, "bad chunk")
        }
        val trailers = LineReader(input, MAX_HEAD_BYTES)
        while (!trailers.next().isNullOrEmpty()) Unit
    }

    private fun InputStream.copyExactly(count: Long, out: ByteArrayOutputStream) {
        val buffer = ByteArray(16 * 1024)
        var left = count
        while (left > 0) {
            val read = read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (read < 0) throw EOFException("truncated body")
            out.write(buffer, 0, read)
            left -= read
        }
    }

    fun writeResponse(output: OutputStream, response: HttpResponse, includeBody: Boolean) {
        val head = StringBuilder("HTTP/1.1 ${response.status} ${reason(response.status)}\r\n")
        response.contentType?.let { head.append("Content-Type: $it\r\n") }
        if (response.status != 204) head.append("Content-Length: ${response.body.size}\r\n")
        response.headers.forEach { (name, value) -> head.append("$name: $value\r\n") }
        head.append("Access-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n")
        output.write(head.toString().toByteArray(Charsets.ISO_8859_1))
        if (includeBody) output.write(response.body)
        output.flush()
    }

    private fun reason(status: Int) = when (status) {
        200 -> "OK"
        204 -> "No Content"
        400 -> "Bad Request"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        413 -> "Payload Too Large"
        429 -> "Too Many Requests"
        503 -> "Service Unavailable"
        else -> "Internal Server Error"
    }

    /** Lee líneas terminadas en LF o CRLF sin pasar de [maxBytes] en total. */
    private class LineReader(private val input: InputStream, private val maxBytes: Int) {
        private var total = 0

        /** La siguiente línea sin su final, o `null` si no queda nada por leer. */
        fun next(): String? {
            val line = ByteArrayOutputStream()
            while (true) {
                val byte = input.read()
                if (byte < 0) {
                    if (line.size() == 0) return null
                    throw EOFException("truncated line")
                }
                if (++total > maxBytes) throw HttpException(400, "header too large")
                if (byte == '\n'.code) break
                line.write(byte)
            }
            return String(line.toByteArray(), Charsets.ISO_8859_1).removeSuffix("\r")
        }
    }
}
