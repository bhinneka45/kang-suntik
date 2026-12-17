package com.bhinneka.kangsuntik.core.ip

const val FLAG_FIN = 0x01
const val FLAG_SYN = 0x02
const val FLAG_RST = 0x04
const val FLAG_PSH = 0x08
const val FLAG_ACK = 0x10

/** Read-only view of a TCP segment living inside an IPv4 packet's payload. */
class TcpHeader(private val buf: ByteArray, private val offset: Int, val totalLen: Int) {
    val sourcePort: Int get() = read16(0)
    val destPort: Int get() = read16(2)
    val sequence: Long get() = read32(4)
    val ack: Long get() = read32(8)
    val dataOffset: Int get() = ((buf[offset + 12].toInt() and 0xF0) ushr 4) * 4
    val flags: Int get() = buf[offset + 13].toInt() and 0x3F
    val window: Int get() = read16(14)
    val payloadOffset: Int get() = offset + dataOffset
    val payloadLength: Int get() = totalLen - dataOffset

    fun hasFlag(flag: Int) = (flags and flag) != 0

    /** Copies out just the TCP payload bytes (safe to hold onto after the
     *  caller's packet buffer gets reused for the next read). */
    fun copyPayload(): ByteArray {
        val len = payloadLength
        if (len <= 0) return ByteArray(0)
        return buf.copyOfRange(payloadOffset, payloadOffset + len)
    }

    private fun read16(rel: Int): Int =
        ((buf[offset + rel].toInt() and 0xFF) shl 8) or (buf[offset + rel + 1].toInt() and 0xFF)

    private fun read32(rel: Int): Long {
        var v = 0L
        for (i in 0..3) v = (v shl 8) or (buf[offset + rel + i].toLong() and 0xFF)
        return v and 0xFFFFFFFFL
    }

    companion object {
        /**
         * Builds a full IPv4+TCP packet (no options, no payload beyond
         * [payload]) into a freshly allocated array and returns it.
         */
        fun buildSegment(
            srcIp: Int,
            srcPort: Int,
            dstIp: Int,
            dstPort: Int,
            seq: Long,
            ackNum: Long,
            flags: Int,
            window: Int,
            payload: ByteArray,
            payloadOffset: Int = 0,
            payloadLength: Int = payload.size,
            identification: Int = 0,
        ): ByteArray {
            val tcpLen = 20 + payloadLength
            val totalLen = 20 + tcpLen
            val out = ByteArray(totalLen)

            Ipv4Packet.writeHeader(out, totalLen, PROTO_TCP, srcIp, dstIp, identification)

            val t = 20
            out[t] = (srcPort ushr 8).toByte(); out[t + 1] = srcPort.toByte()
            out[t + 2] = (dstPort ushr 8).toByte(); out[t + 3] = dstPort.toByte()
            writeSeq(out, t + 4, seq)
            writeSeq(out, t + 8, ackNum)
            out[t + 12] = (5 shl 4).toByte() // data offset = 5 (no options)
            out[t + 13] = flags.toByte()
            out[t + 14] = (window ushr 8).toByte(); out[t + 15] = window.toByte()
            // checksum at t+16..17 filled below
            // urgent pointer t+18..19 left as 0
            System.arraycopy(payload, payloadOffset, out, t + 20, payloadLength)

            val csum = tcpChecksum(out, srcIp, dstIp, t, tcpLen)
            out[t + 16] = (csum ushr 8).toByte()
            out[t + 17] = csum.toByte()

            return out
        }

        private fun writeSeq(out: ByteArray, offset: Int, value: Long) {
            out[offset] = (value ushr 24).toByte()
            out[offset + 1] = (value ushr 16).toByte()
            out[offset + 2] = (value ushr 8).toByte()
            out[offset + 3] = value.toByte()
        }

        /** TCP checksum including the IPv4 pseudo-header (RFC 793 §3.1). */
        fun tcpChecksum(packet: ByteArray, srcIp: Int, dstIp: Int, tcpOffset: Int, tcpLen: Int): Int {
            var sum = 0L
            sum += (srcIp ushr 16) and 0xFFFF
            sum += srcIp and 0xFFFF
            sum += (dstIp ushr 16) and 0xFFFF
            sum += dstIp and 0xFFFF
            sum += PROTO_TCP
            sum += tcpLen

            var i = tcpOffset
            val end = tcpOffset + tcpLen
            while (i + 1 < end) {
                sum += ((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)
                i += 2
            }
            if (i < end) {
                sum += (packet[i].toInt() and 0xFF) shl 8
            }
            while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum ushr 16)
            return (sum.inv() and 0xFFFF).toInt()
        }
    }
}
