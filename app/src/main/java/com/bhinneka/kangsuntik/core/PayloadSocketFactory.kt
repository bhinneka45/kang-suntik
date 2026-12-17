package com.bhinneka.kangsuntik.core

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.SocketFactory

private const val CONNECT_TIMEOUT_MS = 10_000
private const val HEADER_READ_TIMEOUT_MS = 8_000

/**
 * A [SocketFactory] that, before handing the socket to SSHJ, opens a raw TCP
 * connection to [frontHost]:[frontPort] (the "bug"/front server - often a
 * provider's own always-free endpoint, or the ISP's zero-rated proxy), sends
 * the expanded payload, and discards the HTTP response headers it gets back.
 * The same, now-"warmed up" socket is then returned so the SSH banner/KEX
 * for [realHost]:[realPort] continues straight on top of it.
 *
 * This is exactly the trick "Use Payload" toggles do in SSH/VPN tunnel apps:
 * it lets a connection reach an SSH server that's reachable through the
 * carrier's proxy but not directly, without needing root or a custom kernel
 * module.
 */
class PayloadSocketFactory(
    private val payloadLines: List<String>,
    private val frontHost: String,
    private val frontPort: Int,
) : SocketFactory() {

    override fun createSocket(): Socket = connectWithPayload()

    override fun createSocket(host: String?, port: Int): Socket = connectWithPayload()

    override fun createSocket(
        host: String?,
        port: Int,
        localHost: java.net.InetAddress?,
        localPort: Int,
    ): Socket = connectWithPayload()

    override fun createSocket(host: java.net.InetAddress?, port: Int): Socket =
        connectWithPayload()

    override fun createSocket(
        address: java.net.InetAddress?,
        port: Int,
        localAddress: java.net.InetAddress?,
        localPort: Int,
    ): Socket = connectWithPayload()

    private fun connectWithPayload(): Socket {
        val socket = Socket()
        socket.tcpNoDelay = true
        socket.connect(InetSocketAddress(frontHost, frontPort), CONNECT_TIMEOUT_MS)
        socket.soTimeout = HEADER_READ_TIMEOUT_MS

        val out = socket.getOutputStream()
        val inp = socket.getInputStream()

        for ((index, request) in payloadLines.withIndex()) {
            if (request.isBlank()) continue
            out.write(request.toByteArray(Charsets.ISO_8859_1))
            out.flush()
            // Every request in the chain except possibly the very last one
            // is expected to get an HTTP-shaped response; read and discard
            // it so the next write (or the SSH banner) starts on a clean
            // stream. If the "response" doesn't look like HTTP at all, we
            // assume the backend already switched protocols and stop
            // consuming - that remainder belongs to SSH, not to us.
            if (looksLikeHttpRequest(request)) {
                consumeHttpResponse(inp)
            }
            if (index != payloadLines.lastIndex) {
                // brief pause helps flaky mobile proxies flush each leg
                Thread.sleep(150)
            }
        }

        socket.soTimeout = 0
        return socket
    }

    private fun looksLikeHttpRequest(request: String): Boolean {
        val firstLine = request.substringBefore("\r\n").substringBefore("\n")
        return firstLine.startsWith("GET ") || firstLine.startsWith("POST ") ||
            firstLine.startsWith("HEAD ") || firstLine.startsWith("PUT ") ||
            firstLine.startsWith("PATCH ") || firstLine.startsWith("OPTIONS ") ||
            firstLine.startsWith("CONNECT ")
    }

    /** Reads and throws away bytes up to the blank line that ends HTTP
     *  response headers (`\r\n\r\n`), tolerating a bare `\n\n` too. */
    private fun consumeHttpResponse(inp: java.io.InputStream) {
        var matched = 0
        val marker = "\r\n\r\n"
        val altMarker = "\n\n"
        var altMatched = 0
        var total = 0
        val maxHeaderBytes = 32 * 1024

        while (true) {
            val b = inp.read()
            if (b == -1) throw IOException("Front server closed connection while sending payload")
            total++
            if (total > maxHeaderBytes) {
                // Not an HTTP response (or an unreasonably large one) -
                // treat whatever is left as the start of the SSH banner.
                return
            }
            matched = if (b.toChar() == marker[matched]) matched + 1 else {
                if (b.toChar() == marker[0]) 1 else 0
            }
            if (matched == marker.length) return

            altMatched = if (b.toChar() == altMarker[altMatched]) altMatched + 1 else {
                if (b.toChar() == altMarker[0]) 1 else 0
            }
            if (altMatched == altMarker.length) return
        }
    }
}
