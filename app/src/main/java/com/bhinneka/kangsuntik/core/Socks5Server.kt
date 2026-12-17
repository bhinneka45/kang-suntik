package com.bhinneka.kangsuntik.core

import android.util.Log
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

private const val TAG = "KS/Socks5"

/**
 * A minimal SOCKS5 server (RFC 1928) bound to 127.0.0.1 that forwards every
 * accepted TCP connection through a `direct-tcpip` channel on the active SSH
 * session. No auth, IPv4/domain/IPv6 CONNECT only - that is all any modern
 * browser or the TUN relay in [com.bhinneka.kangsuntik.service.KangSuntikVpnService]
 * needs.
 */
class Socks5Server(
    private val port: Int,
    private val sshTunnelManager: SshTunnelManager,
) {
    private var serverSocket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()
    @Volatile private var running = false

    fun start() {
        val server = ServerSocket()
        server.reuseAddress = true
        server.bind(InetSocketAddress("127.0.0.1", port))
        serverSocket = server
        running = true
        pool.execute { acceptLoop(server) }
        Log.i(TAG, "SOCKS5 listening on 127.0.0.1:$port")
    }

    fun stop() {
        running = false
        try { serverSocket?.close() } catch (_: IOException) {}
        pool.shutdownNow()
    }

    private fun acceptLoop(server: ServerSocket) {
        while (running) {
            val client = try {
                server.accept()
            } catch (e: IOException) {
                if (running) Log.w(TAG, "accept() failed: ${e.message}")
                return
            }
            pool.execute { handleClient(client) }
        }
    }

    private fun handleClient(client: Socket) {
        try {
            client.tcpNoDelay = true
            val input = client.getInputStream()
            val output = client.getOutputStream()

            if (!negotiateNoAuth(input, output)) return
            val target = readConnectRequest(input, output) ?: return

            val channel = sshTunnelManager.openDirectChannel(target.host, target.port)
            writeSuccessReply(output)

            val chanIn = channel.inputStream
            val chanOut = channel.outputStream

            val t1 = Thread { pipe(input, chanOut) { channel.close() } }
            val t2 = Thread { pipe(chanIn, output) { client.close() } }
            t1.isDaemon = true
            t2.isDaemon = true
            t1.start()
            t2.start()
            t1.join()
            t2.join()
        } catch (e: Exception) {
            Log.w(TAG, "client session ended: ${e.message}")
        } finally {
            try { client.close() } catch (_: IOException) {}
        }
    }

    private fun negotiateNoAuth(input: InputStream, output: OutputStream): Boolean {
        val ver = input.read()
        if (ver != 0x05) return false
        val nMethods = input.read()
        if (nMethods < 0) return false
        val methods = ByteArray(nMethods)
        readFully(input, methods)
        // We only ever offer "no authentication required".
        output.write(byteArrayOf(0x05, 0x00))
        output.flush()
        return true
    }

    private data class Target(val host: String, val port: Int)

    private fun readConnectRequest(input: InputStream, output: OutputStream): Target? {
        val header = ByteArray(4)
        readFully(input, header)
        val (ver, cmd, _, atyp) = header
        if (ver.toInt() != 0x05 || cmd.toInt() != 0x01) {
            writeReply(output, 0x07) // command not supported
            return null
        }

        val host: String = when (atyp.toInt()) {
            0x01 -> { // IPv4
                val addr = ByteArray(4)
                readFully(input, addr)
                addr.joinToString(".") { (it.toInt() and 0xFF).toString() }
            }
            0x03 -> { // domain name
                val len = input.read()
                val nameBytes = ByteArray(len)
                readFully(input, nameBytes)
                String(nameBytes, Charsets.US_ASCII)
            }
            0x04 -> { // IPv6
                val addr = ByteArray(16)
                readFully(input, addr)
                java.net.InetAddress.getByAddress(addr).hostAddress ?: ""
            }
            else -> {
                writeReply(output, 0x08) // address type not supported
                return null
            }
        }

        val portBytes = ByteArray(2)
        readFully(input, portBytes)
        val port = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)

        return Target(host, port)
    }

    private fun writeSuccessReply(output: OutputStream) = writeReply(output, 0x00)

    private fun writeReply(output: OutputStream, status: Int) {
        // BND.ADDR/BND.PORT are not meaningful for our use case; 0.0.0.0:0 is
        // accepted by every client that matters here.
        output.write(byteArrayOf(0x05, status.toByte(), 0x00, 0x01, 0, 0, 0, 0, 0, 0))
        output.flush()
    }

    private fun readFully(input: InputStream, buffer: ByteArray) {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read == -1) throw IOException("Unexpected EOF during SOCKS5 handshake")
            offset += read
        }
    }

    private fun pipe(from: InputStream, to: OutputStream, onDone: () -> Unit) {
        val buffer = ByteArray(16 * 1024)
        try {
            while (true) {
                val read = from.read(buffer)
                if (read == -1) break
                to.write(buffer, 0, read)
                to.flush()
            }
        } catch (_: IOException) {
            // normal on either side closing first
        } finally {
            onDone()
        }
    }
}

private operator fun ByteArray.component1() = this[0]
private operator fun ByteArray.component2() = this[1]
private operator fun ByteArray.component3() = this[2]
private operator fun ByteArray.component4() = this[3]
