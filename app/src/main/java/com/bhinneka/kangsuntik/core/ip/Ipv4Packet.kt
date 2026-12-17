package com.bhinneka.kangsuntik.core.ip

const val PROTO_TCP = 6
const val PROTO_UDP = 17

/** Thin, allocation-light view over a raw IPv4 packet sitting in [buf]
 *  (position 0 .. [length]). Only the handful of fields the relay needs are
 *  exposed - this is not a general-purpose IP stack. */
class Ipv4Packet(val buf: ByteArray, val length: Int) {
    val version: Int get() = (buf[0].toInt() and 0xF0) ushr 4
    val ihl: Int get() = (buf[0].toInt() and 0x0F) * 4
    val protocol: Int get() = buf[9].toInt() and 0xFF
    val sourceAddress: Int get() = readInt(12)
    val destAddress: Int get() = readInt(16)
    val payloadOffset: Int get() = ihl
    val payloadLength: Int get() = length - ihl

    private fun readInt(offset: Int): Int =
        ((buf[offset].toInt() and 0xFF) shl 24) or
            ((buf[offset + 1].toInt() and 0xFF) shl 16) or
            ((buf[offset + 2].toInt() and 0xFF) shl 8) or
            (buf[offset + 3].toInt() and 0xFF)

    companion object {
        fun ipToString(addr: Int): String =
            "${(addr ushr 24) and 0xFF}.${(addr ushr 16) and 0xFF}.${(addr ushr 8) and 0xFF}.${addr and 0xFF}"

        fun stringToIp(s: String): Int {
            val parts = s.split(".").map { it.toInt() }
            return (parts[0] shl 24) or (parts[1] shl 16) or (parts[2] shl 8) or parts[3]
        }

        /** Writes a minimal 20-byte IPv4 header (no options) into [out] at
         *  offset 0, with [protocol], [src] and [dst] already in host order,
         *  and total length [totalLength]. Checksum is computed here. */
        fun writeHeader(
            out: ByteArray,
            totalLength: Int,
            protocol: Int,
            src: Int,
            dst: Int,
            identification: Int,
        ) {
            out[0] = 0x45 // version 4, IHL 5
            out[1] = 0
            out[2] = (totalLength ushr 8).toByte()
            out[3] = totalLength.toByte()
            out[4] = (identification ushr 8).toByte()
            out[5] = identification.toByte()
            out[6] = 0x40.toByte() // Don't Fragment
            out[7] = 0
            out[8] = 64 // TTL
            out[9] = protocol.toByte()
            out[10] = 0
            out[11] = 0 // checksum placeholder
            writeInt(out, 12, src)
            writeInt(out, 16, dst)

            val checksum = checksum(out, 0, 20)
            out[10] = (checksum ushr 8).toByte()
            out[11] = checksum.toByte()
        }

        fun writeInt(out: ByteArray, offset: Int, value: Int) {
            out[offset] = (value ushr 24).toByte()
            out[offset + 1] = (value ushr 16).toByte()
            out[offset + 2] = (value ushr 8).toByte()
            out[offset + 3] = value.toByte()
        }

        /** RFC 791 one's-complement checksum over [offset, offset+len). */
        fun checksum(data: ByteArray, offset: Int, len: Int): Int {
            var sum = 0L
            var i = offset
            val end = offset + len
            while (i + 1 < end) {
                sum += ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
                i += 2
            }
            if (i < end) {
                sum += (data[i].toInt() and 0xFF) shl 8
            }
            while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum ushr 16)
            return (sum.inv() and 0xFFFF).toInt()
        }
    }
}
