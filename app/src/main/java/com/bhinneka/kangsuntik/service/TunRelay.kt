package com.bhinneka.kangsuntik.service

import android.os.ParcelFileDescriptor
import android.util.Log
import com.bhinneka.kangsuntik.core.ip.Ipv4Packet
import com.bhinneka.kangsuntik.core.ip.PROTO_TCP
import com.bhinneka.kangsuntik.core.ip.PROTO_UDP
import com.bhinneka.kangsuntik.core.ip.TcpHeader
import com.bhinneka.kangsuntik.core.ip.UdpHeader
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

private const val TAG = "KS/TunRelay"
private const val MAX_PACKET = 32 * 1024

/**
 * Reads IPv4 packets off the TUN device, routes TCP through [TcpSession]
 * (which in turn goes out via the local SOCKS5 proxy / SSH tunnel), and
 * relays UDP directly from the device's network (DNS and other UDP traffic
 * is not SSH-tunnelled in this version - see README "Known limitations").
 */
class TunRelay(
    private val tunFd: ParcelFileDescriptor,
    private val socksPort: Int,
) {
    private val sessions = ConcurrentHashMap<SessionKey, TcpSession>()
    private val udpExecutor = Executors.newCachedThreadPool()
    @Volatile private var running = false
    private var readerThread: Thread? = null

    private val outFd = FileOutputStream(tunFd.fileDescriptor)
    private val writeLock = Any()

    fun start() {
        running = true
        readerThread = Thread({ readLoop() }, "KS-TunReader").also { it.start() }
    }

    fun stop() {
        running = false
        try { readerThread?.interrupt() } catch (_: Exception) {}
        sessions.values.forEach { it.close() }
        sessions.clear()
        udpExecutor.shutdownNow()
    }

    private fun writePacket(data: ByteArray, length: Int) {
        synchronized(writeLock) {
            try {
                outFd.write(data, 0, length)
            } catch (e: Exception) {
                if (running) Log.w(TAG, "write to TUN failed: ${e.message}")
            }
        }
    }

    private fun readLoop() {
        val inFd = FileInputStream(tunFd.fileDescriptor)
        val buffer = ByteArray(MAX_PACKET)
        while (running) {
            val length = try {
                inFd.read(buffer)
            } catch (e: Exception) {
                if (running) Log.w(TAG, "read from TUN failed: ${e.message}")
                break
            }
            if (length <= 0) continue

            try {
                dispatch(buffer, length)
            } catch (e: Exception) {
                Log.w(TAG, "dropping malformed packet: ${e.message}")
            }
        }
    }

    private fun dispatch(buffer: ByteArray, length: Int) {
        val ip = Ipv4Packet(buffer, length)
        if (ip.version != 4) return // IPv6 not handled in this version

        when (ip.protocol) {
            PROTO_TCP -> dispatchTcp(ip, buffer)
            PROTO_UDP -> dispatchUdp(ip, buffer)
            else -> { /* ICMP and others are ignored for now */ }
        }
    }

    private fun dispatchTcp(ip: Ipv4Packet, buffer: ByteArray) {
        val tcp = TcpHeader(buffer, ip.payloadOffset, ip.payloadLength)
        val key = SessionKey(ip.sourceAddress, tcp.sourcePort, ip.destAddress, tcp.destPort)
        val session = sessions.getOrPut(key) {
            TcpSession(key, socksPort, ::writePacket) { closedKey -> sessions.remove(closedKey) }
        }
        session.handle(ip, tcp)
    }

    private fun dispatchUdp(ip: Ipv4Packet, buffer: ByteArray) {
        val udp = UdpHeader(buffer, ip.payloadOffset, ip.payloadLength)
        val payload = buffer.copyOfRange(udp.payloadOffset, udp.payloadOffset + udp.payloadLength)
        val srcIp = ip.sourceAddress
        val srcPort = udp.sourcePort
        val dstIp = ip.destAddress
        val dstPort = udp.destPort

        udpExecutor.execute {
            try {
                DatagramSocket().use { socket ->
                    socket.soTimeout = 10_000
                    val dest = InetSocketAddress(Ipv4Packet.ipToString(dstIp), dstPort)
                    socket.send(DatagramPacket(payload, payload.size, dest))

                    val replyBuf = ByteArray(MAX_PACKET)
                    val replyPacket = DatagramPacket(replyBuf, replyBuf.size)
                    socket.receive(replyPacket)

                    val response = UdpHeader.buildDatagram(
                        srcIp = dstIp,
                        srcPort = dstPort,
                        dstIp = srcIp,
                        dstPort = srcPort,
                        payload = replyBuf,
                        payloadLength = replyPacket.length,
                    )
                    writePacket(response, response.size)
                }
            } catch (_: Exception) {
                // best-effort: UDP has no retry/ack semantics to honour here
            }
        }
    }
}
