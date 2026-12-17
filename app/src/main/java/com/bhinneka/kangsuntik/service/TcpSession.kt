package com.bhinneka.kangsuntik.service

import android.util.Log
import com.bhinneka.kangsuntik.core.ip.FLAG_ACK
import com.bhinneka.kangsuntik.core.ip.FLAG_FIN
import com.bhinneka.kangsuntik.core.ip.FLAG_PSH
import com.bhinneka.kangsuntik.core.ip.FLAG_RST
import com.bhinneka.kangsuntik.core.ip.FLAG_SYN
import com.bhinneka.kangsuntik.core.ip.Ipv4Packet
import com.bhinneka.kangsuntik.core.ip.TcpHeader
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import kotlin.random.Random

private const val TAG = "KS/TcpSession"

data class SessionKey(
    val srcIp: Int,
    val srcPort: Int,
    val dstIp: Int,
    val dstPort: Int,
)

/**
 * Emulates the "server" end of one TCP connection as seen by the app that
 * originated it, while quietly relaying the actual bytes through our local
 * SOCKS5 proxy (which itself tunnels them over SSH). This is the standard
 * technique for a VpnService-based proxy that doesn't bundle a native
 * tun2socks binary: we assume the loopback path between the OS network
 * stack and our TUN reads/writes never reorders or drops segments, which
 * holds in practice, so a full retransmission/congestion-control
 * implementation is not needed - only correct sequence-number bookkeeping.
 */
class TcpSession(
    private val key: SessionKey,
    private val socksPort: Int,
    private val writePacket: (ByteArray, Int) -> Unit,
    private val onClose: (SessionKey) -> Unit,
) {
    private val executor = Executors.newSingleThreadExecutor()
    private var socket: Socket? = null

    private var clientSeq: Long = 0 // next sequence number we expect FROM the device
    private var serverSeq: Long = Random.nextInt(0, Int.MAX_VALUE).toLong() // our own sequence number
    @Volatile private var established = false
    @Volatile private var closed = false

    fun handle(ip: Ipv4Packet, tcp: TcpHeader) {
        when {
            tcp.hasFlag(FLAG_RST) -> close()
            tcp.hasFlag(FLAG_SYN) && !established -> onSyn(tcp)
            tcp.hasFlag(FLAG_FIN) -> onFin(tcp)
            tcp.hasFlag(FLAG_ACK) && tcp.payloadLength > 0 -> onData(tcp)
            tcp.hasFlag(FLAG_ACK) -> { /* pure ack, nothing to do */ }
        }
    }

    private fun onSyn(tcp: TcpHeader) {
        clientSeq = tcp.sequence + 1
        executor.execute {
            try {
                val s = Socket()
                s.tcpNoDelay = true
                s.connect(InetSocketAddress("127.0.0.1", socksPort), 8_000)
                socksConnect(s, Ipv4Packet.ipToString(key.dstIp), key.dstPort)
                socket = s
                established = true

                sendControl(FLAG_SYN or FLAG_ACK, serverSeq, clientSeq)
                serverSeq += 1

                startUpstreamPump(s)
            } catch (e: Exception) {
                Log.w(TAG, "upstream connect failed for ${Ipv4Packet.ipToString(key.dstIp)}:${key.dstPort}: ${e.message}")
                sendControl(FLAG_RST or FLAG_ACK, serverSeq + 1, clientSeq)
                close()
            }
        }
    }

    /** Minimal SOCKS5 client handshake against our own [Socks5Server]. */
    private fun socksConnect(s: Socket, host: String, port: Int) {
        val out = s.getOutputStream()
        val inp = s.getInputStream()
        out.write(byteArrayOf(0x05, 0x01, 0x00)) // ver, 1 method, no-auth
        out.flush()
        val methodResp = ByteArray(2)
        readFully(inp, methodResp)

        val hostBytes = host.toByteArray(Charsets.US_ASCII)
        val req = ByteArray(7 + hostBytes.size)
        req[0] = 0x05; req[1] = 0x01; req[2] = 0x00; req[3] = 0x03
        req[4] = hostBytes.size.toByte()
        System.arraycopy(hostBytes, 0, req, 5, hostBytes.size)
        req[5 + hostBytes.size] = (port ushr 8).toByte()
        req[6 + hostBytes.size] = port.toByte()
        out.write(req)
        out.flush()

        val replyHeader = ByteArray(4)
        readFully(inp, replyHeader)
        if (replyHeader[1].toInt() != 0x00) throw IOException("SOCKS5 CONNECT failed: status ${replyHeader[1]}")
        val addrLen = when (replyHeader[3].toInt()) {
            0x01 -> 4
            0x03 -> inp.read()
            0x04 -> 16
            else -> throw IOException("unknown SOCKS5 address type")
        }
        readFully(inp, ByteArray(addrLen + 2))
    }

    private fun readFully(inp: java.io.InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = inp.read(buf, off, buf.size - off)
            if (n == -1) throw IOException("EOF during SOCKS5 handshake")
            off += n
        }
    }

    private fun startUpstreamPump(s: Socket) {
        executor.execute {
            val buffer = ByteArray(16 * 1024)
            try {
                val inp = s.getInputStream()
                while (!closed) {
                    val read = inp.read(buffer)
                    if (read == -1) break
                    sendData(buffer, read)
                }
            } catch (_: IOException) {
                // socket closed from either side
            } finally {
                sendControl(FLAG_FIN or FLAG_ACK, serverSeq, clientSeq)
                serverSeq += 1
                close()
            }
        }
    }

    private fun onData(tcp: TcpHeader) {
        clientSeq += tcp.payloadLength
        val s = socket ?: return
        val payload = tcp.copyPayload()
        executor.execute {
            try {
                s.getOutputStream().write(payload)
                sendControl(FLAG_ACK, serverSeq, clientSeq)
            } catch (e: IOException) {
                close()
            }
        }
    }

    private fun onFin(tcp: TcpHeader) {
        clientSeq = tcp.sequence + 1
        sendControl(FLAG_ACK, serverSeq, clientSeq)
        executor.execute {
            try { socket?.shutdownOutput() } catch (_: Exception) {}
        }
    }

    private fun sendData(data: ByteArray, length: Int) {
        val packet = TcpHeader.buildSegment(
            srcIp = key.dstIp,
            srcPort = key.dstPort,
            dstIp = key.srcIp,
            dstPort = key.srcPort,
            seq = serverSeq,
            ackNum = clientSeq,
            flags = FLAG_ACK or FLAG_PSH,
            window = 65535,
            payload = data,
            payloadLength = length,
        )
        writePacket(packet, packet.size)
        serverSeq += length
    }

    private fun sendControl(flags: Int, seq: Long, ack: Long) {
        val packet = TcpHeader.buildSegment(
            srcIp = key.dstIp,
            srcPort = key.dstPort,
            dstIp = key.srcIp,
            dstPort = key.srcPort,
            seq = seq,
            ackNum = ack,
            flags = flags,
            window = 65535,
            payload = ByteArray(0),
        )
        writePacket(packet, packet.size)
    }

    fun close() {
        if (closed) return
        closed = true
        try { socket?.close() } catch (_: Exception) {}
        executor.shutdownNow()
        onClose(key)
    }
}
