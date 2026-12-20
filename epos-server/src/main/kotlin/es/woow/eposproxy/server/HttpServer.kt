// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

package es.woow.eposproxy.server

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext

/**
 * Servidor HTTP/1.1 mínimo: un hilo por conexión y una petición por conexión.
 *
 * Solo tiene que entenderse con un navegador local que hace unas pocas
 * peticiones por ticket; a cambio no añade dependencias ni peso a la APK.
 */
class HttpServer private constructor(
    private val socket: ServerSocket,
    private val secure: Boolean,
    private val log: ServerLog,
    private val limits: Limits,
    private val handler: (HttpRequest) -> HttpResponse
) : Closeable {

    data class Limits(
        val maxBodyBytes: Int = 32 * 1024 * 1024,
        /** Por encima de los 100 trabajos de la cola, para poder contestar que está llena. */
        val maxConnections: Int = 160,
        /** Silencio máximo mientras se espera la petición. */
        val readTimeoutMs: Int = 15_000
    )

    private val connections = HashSet<Socket>()
    private val pool = ThreadPoolExecutor(
        0,
        limits.maxConnections,
        10,
        TimeUnit.SECONDS,
        SynchronousQueue()
    ) { task -> Thread(task, "http-connection").apply { isDaemon = true } }
    private val acceptor = Thread(::acceptLoop, "http-accept").apply { isDaemon = true }

    val port: Int get() = socket.localPort
    val isRunning: Boolean get() = !socket.isClosed

    private fun acceptLoop() {
        while (!socket.isClosed) {
            try {
                val client = socket.accept()
                try {
                    pool.execute { serve(client) }
                } catch (_: RejectedExecutionException) {
                    log.warning("too many connections, dropping ${client.inetAddress.hostAddress}")
                    client.close()
                }
            } catch (e: IOException) {
                if (!socket.isClosed) {
                    log.warning("accept failed", e)
                    // Evita un bucle cerrado si el sistema se queda sin descriptores.
                    Thread.sleep(ACCEPT_RETRY_MS)
                }
            }
        }
    }

    private fun serve(client: Socket) {
        synchronized(connections) {
            if (socket.isClosed) return client.closeQuietly()
            connections += client
        }
        try {
            client.soTimeout = limits.readTimeoutMs
            client.tcpNoDelay = true
            val input = BufferedInputStream(client.getInputStream())
            val output = BufferedOutputStream(client.getOutputStream())
            val remote = client.inetAddress.hostAddress.orEmpty()
            var method = ""
            val response = try {
                val request = HttpCodec.readRequest(input, output, remote, limits.maxBodyBytes) ?: return
                method = request.method
                handler(request)
            } catch (e: HttpException) {
                HttpResponse.text(e.status, e.message.orEmpty())
            }
            HttpCodec.writeResponse(output, response, includeBody = method != "HEAD")
            lingeringClose(client)
        } catch (e: IOException) {
            // Preconexiones sin usar, clientes que se van, certificados rechazados…
            log.debug("connection dropped: ${e.message}")
        } catch (e: RuntimeException) {
            log.warning("unexpected error serving a request", e)
        } finally {
            client.closeQuietly()
            synchronized(connections) { connections -= client }
        }
    }

    /**
     * Cerrar con datos sin leer envía un RST que puede borrar la respuesta
     * antes de que el cliente la lea; se descarta un resto acotado.
     */
    private fun lingeringClose(client: Socket) {
        if (secure) return
        try {
            client.shutdownOutput()
            client.soTimeout = LINGER_MS
            val buffer = ByteArray(16 * 1024)
            var left = MAX_LINGER_BYTES
            while (left > 0) {
                val read = client.getInputStream().read(buffer)
                if (read < 0) break
                left -= read
            }
        } catch (_: IOException) {
        }
    }

    /** Al volver, el puerto está libre: se puede abrir otro servidor en él. */
    override fun close() {
        socket.closeQuietly()
        // El sistema no suelta el puerto hasta que el hilo bloqueado en accept() despierta.
        if (Thread.currentThread() !== acceptor) acceptor.join(CLOSE_WAIT_MS)
        pool.shutdown()
        synchronized(connections) { connections.toList() }.forEach { it.closeQuietly() }
        log.info("stopped listening")
    }

    private fun Closeable.closeQuietly() {
        try {
            close()
        } catch (_: IOException) {
        }
    }

    companion object {
        private const val ACCEPT_RETRY_MS = 200L
        private const val CLOSE_WAIT_MS = 1_000L
        private const val LINGER_MS = 500
        private const val MAX_LINGER_BYTES = 1024 * 1024
        private const val BACKLOG = 50

        /**
         * Abre el puerto y empieza a atender.
         *
         * @param port 0 para que el sistema elija uno libre.
         * @param allInterfaces `false` escucha solo en 127.0.0.1.
         * @param tls si no es `null`, sirve HTTPS.
         */
        @Throws(IOException::class)
        fun start(
            port: Int,
            allInterfaces: Boolean,
            tls: SSLContext? = null,
            log: ServerLog = ServerLog.NONE,
            limits: Limits = Limits(),
            handler: (HttpRequest) -> HttpResponse
        ): HttpServer {
            val address = InetAddress.getByName(if (allInterfaces) "0.0.0.0" else "127.0.0.1")
            val socket = tls?.serverSocketFactory?.createServerSocket() ?: ServerSocket()
            try {
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(address, port), BACKLOG)
            } catch (e: IOException) {
                socket.close()
                throw IOException("cannot listen on port $port: ${e.message}", e)
            }
            val server = HttpServer(socket, tls != null, log, limits, handler)
            server.acceptor.start()
            log.info("listening on ${address.hostAddress}:${server.port}${if (tls != null) " (TLS)" else ""}")
            return server
        }
    }
}
