// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.server

import es.woow.eposproxy.core.EposSchemaException
import es.woow.eposproxy.core.EposToEscPos

/**
 * Rutas del proxy: el servicio ePOS que usa Odoo, la impresión en crudo y el
 * permiso CORS que Chrome pide antes de hablar con la red local.
 */
class EposRouter(
    private val printer: JobPrinter,
    private val journal: RequestJournal = RequestJournal(),
    private val log: ServerLog = ServerLog.NONE,
    private val clock: () -> Long = System::currentTimeMillis
) : (HttpRequest) -> HttpResponse {

    override fun invoke(request: HttpRequest): HttpResponse {
        log.debug("${request.method} ${request.path} from ${request.remoteAddress}")
        if (request.method == "OPTIONS") return preflight(request)
        return when (route(request.path)) {
            Route.GREETING -> when (request.method) {
                "GET", "HEAD" -> HttpResponse.text(200, "Hello from ePOS proxy")
                else -> methodNotAllowed("GET, HEAD, OPTIONS")
            }
            Route.EPOS -> if (request.method == "POST") epos(request) else methodNotAllowed("POST, OPTIONS")
            Route.RAW -> if (request.method == "POST") raw(request) else methodNotAllowed("POST, OPTIONS")
            null -> HttpResponse.text(404, "not found")
        }
    }

    private enum class Route { GREETING, EPOS, RAW }

    /** Solo hay una impresora configurada, así que el identificador no importa. */
    private fun route(path: String): Route? = when {
        path == "/" -> Route.GREETING
        path == EPOS_PATH || PREFIXED_EPOS.matches(path) -> Route.EPOS
        RAW_PATH.matches(path) -> Route.RAW
        else -> null
    }

    private fun preflight(request: HttpRequest): HttpResponse {
        val headers = linkedMapOf("Access-Control-Allow-Methods" to "GET,POST,HEAD,PUT,DELETE,PATCH")
        request.header("Access-Control-Request-Headers")?.let { headers["Access-Control-Allow-Headers"] = it }
        if (request.header("Access-Control-Request-Private-Network").equals("true", ignoreCase = true)) {
            headers["Access-Control-Allow-Private-Network"] = "true"
        }
        return HttpResponse(204, headers = headers)
    }

    private fun methodNotAllowed(allowed: String) =
        HttpResponse(405, "text/plain; charset=utf-8", headers = mapOf("Allow" to allowed))

    private fun epos(request: HttpRequest): HttpResponse {
        val outcome = record(request, raw = false) { body ->
            try {
                outcomeOf(printer.print(EposToEscPos.convert(body())))
            } catch (e: EposSchemaException) {
                Outcome(SCHEMA_ERROR, e.message.orEmpty())
            } catch (e: HttpException) {
                Outcome(SCHEMA_ERROR, e.message.orEmpty())
            }
        }
        val success = outcome.code.isEmpty()
        val xml = """<?xml version="1.0" encoding="UTF-8"?>""" +
            """<response success="$success" code="${outcome.code}" status=""></response>"""
        return HttpResponse(200, "application/xml", xml.toByteArray(Charsets.UTF_8))
    }

    private fun raw(request: HttpRequest): HttpResponse {
        var status = 200
        val outcome = record(request, raw = true) { body ->
            try {
                val data = body()
                if (data.isEmpty()) throw HttpException(400, "empty body")
                outcomeOf(printer.print(data)).also { status = RAW_STATUS.getValue(it.code) }
            } catch (e: HttpException) {
                status = e.status
                Outcome(BAD_REQUEST, e.message.orEmpty())
            }
        }
        return HttpResponse.text(status, outcome.error.ifEmpty { "ok" })
    }

    private class Outcome(val code: String, val error: String)

    private fun outcomeOf(result: PrintResult) = when (result) {
        PrintResult.Printed -> Outcome("", "")
        PrintResult.QueueFull -> Outcome(TOO_MANY_REQUESTS, "print queue is full")
        is PrintResult.Failed -> Outcome(BAD_PORT, result.reason)
    }

    private fun record(request: HttpRequest, raw: Boolean, process: (body: () -> ByteArray) -> Outcome): Outcome {
        val start = clock()
        var size = 0
        val outcome = process { request.readBody().also { size = it.size } }
        if (outcome.code.isNotEmpty()) log.warning("${outcome.code}: ${outcome.error}")
        journal.add(
            JournalEntry(
                timeMs = start,
                remoteAddress = request.remoteAddress,
                origin = request.header("Origin").orEmpty(),
                bytes = size,
                raw = raw,
                code = outcome.code,
                error = outcome.error,
                durationMs = clock() - start
            )
        )
        return outcome
    }

    private companion object {
        const val EPOS_PATH = "/cgi-bin/epos/service.cgi"
        val PREFIXED_EPOS = Regex("/(p|usb/v1/printer)/[^/]+" + Regex.escape(EPOS_PATH))
        val RAW_PATH = Regex("/p/[^/]+/pstprnt")

        const val SCHEMA_ERROR = "SchemaError"
        const val TOO_MANY_REQUESTS = "TooManyRequests"
        const val BAD_PORT = "EX_BADPORT"
        const val BAD_REQUEST = "BadRequest"
        val RAW_STATUS = mapOf("" to 200, TOO_MANY_REQUESTS to 429, BAD_PORT to 500)
    }
}
