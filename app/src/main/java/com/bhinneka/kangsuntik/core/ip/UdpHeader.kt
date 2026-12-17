package com.bhinneka.kangsuntik.core.ip

class UdpHeader(private val buf: ByteArray, private val offset: Int, val totalLen: Int) {
    val sourcePort: Int get() = read16(0)
    val destPort: Int get() = read16(2)
    val payloadOffset: Int get() = offset + 8
    val payloadLength: Int get() = totalLen - 8

    private fun read16(rel: Int): Int =
        ((buf[offset + rel].toInt() and 0xFF) shl 8) or (buf[offset + rel + 1].toInt() and 0xFF)

    companion object {
        fun buildDatagram(
            srcIp: Int,
            srcPort: Int,
            dstIp: Int,
            dstPort: Int,
            payload: ByteArray,
            payloadLength: Int = payload.size,
            identification: Int = 0,
        ): ByteArray {
            val udpLen = 8 + payloadLength
            val totalLen = 20 + udpLen
            val out = ByteArray(totalLen)

            Ipv4Packet.writeHeader(out, totalLen, PROTO_UDP, srcIp, dstIp, identification)

            val u = 20
            out[u] = (srcPort ushr 8).toByte(); out[u + 1] = srcPort.toByte()
            out[u + 2] = (dstPort ushr 8).toByte(); out[u + 3] = dstPort.toByte()
            out[u + 4] = (udpLen ushr 8).toByte(); out[u + 5] = udpLen.toByte()
            // checksum (u+6..7) left as 0 - optional for IPv4/UDP, routers accept it
            System.arraycopy(payload, 0, out, u + 8, payloadLength)

            return out
        }
    }
}
