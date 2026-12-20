package com.codegeasse1.hikariadblock.desktop.engine

import com.codegeasse1.hikariadblock.desktop.model.BlockResponseType
import java.io.ByteArrayOutputStream
import java.net.InetAddress

/**
 * Pure-Kotlin RFC 1035 DNS wire-format parser and response builder.
 * Handles UDP & TCP DNS messages without external native libraries.
 */
object DnsPacket {

    const val TYPE_A = 1
    const val TYPE_NS = 2
    const val TYPE_CNAME = 5
    const val TYPE_SOA = 6
    const val TYPE_PTR = 12
    const val TYPE_MX = 15
    const val TYPE_TXT = 16
    const val TYPE_AAAA = 28
    const val TYPE_SRV = 33
    const val TYPE_OPT = 41
    const val TYPE_SVCB = 64
    const val TYPE_HTTPS = 65
    const val TYPE_ANY = 255

    const val CLASS_IN = 1

    const val RCODE_NOERROR = 0
    const val RCODE_FORMERR = 1
    const val RCODE_SERVFAIL = 2
    const val RCODE_NXDOMAIN = 3
    const val RCODE_REFUSED = 5

    data class ParsedQuery(
        val id: Int,
        val flags: Int,
        val domain: String,
        val qtype: Int,
        val qclass: Int,
        val questionEndOffset: Int
    ) {
        val typeName: String
            get() = when (qtype) {
                TYPE_A -> "A"
                TYPE_AAAA -> "AAAA"
                TYPE_CNAME -> "CNAME"
                TYPE_HTTPS -> "HTTPS"
                TYPE_SVCB -> "SVCB"
                TYPE_TXT -> "TXT"
                TYPE_MX -> "MX"
                TYPE_NS -> "NS"
                TYPE_PTR -> "PTR"
                TYPE_SRV -> "SRV"
                TYPE_SOA -> "SOA"
                TYPE_ANY -> "ANY"
                else -> "TYPE$qtype"
            }
    }

    fun parseQuery(packet: ByteArray, length: Int = packet.size): ParsedQuery? {
        if (length < 12) return null
        val id = ((packet[0].toInt() and 0xFF) shl 8) or (packet[1].toInt() and 0xFF)
        val flags = ((packet[2].toInt() and 0xFF) shl 8) or (packet[3].toInt() and 0xFF)
        val qdCount = ((packet[4].toInt() and 0xFF) shl 8) or (packet[5].toInt() and 0xFF)
        if (qdCount < 1) return null

        val (domain, offsetAfterName) = readName(packet, 12, length) ?: return null
        if (offsetAfterName + 4 > length) return null

        val qtype = ((packet[offsetAfterName].toInt() and 0xFF) shl 8) or
            (packet[offsetAfterName + 1].toInt() and 0xFF)
        val qclass = ((packet[offsetAfterName + 2].toInt() and 0xFF) shl 8) or
            (packet[offsetAfterName + 3].toInt() and 0xFF)

        return ParsedQuery(
            id = id,
            flags = flags,
            domain = domain.lowercase(),
            qtype = qtype,
            qclass = qclass,
            questionEndOffset = offsetAfterName + 4
        )
    }

    fun readName(packet: ByteArray, startOffset: Int, length: Int = packet.size): Pair<String, Int>? {
        val sb = StringBuilder()
        var offset = startOffset
        var jumped = false
        var endOffset = -1
        var guard = 0

        while (offset < length && guard++ < 128) {
            val len = packet[offset].toInt() and 0xFF
            if (len == 0) {
                if (!jumped) endOffset = offset + 1
                break
            }
            if ((len and 0xC0) == 0xC0) {
                if (offset + 1 >= length) return null
                val ptr = ((len and 0x3F) shl 8) or (packet[offset + 1].toInt() and 0xFF)
                if (!jumped) {
                    endOffset = offset + 2
                    jumped = true
                }
                offset = ptr
            } else {
                offset++
                if (offset + len > length) return null
                if (sb.isNotEmpty()) sb.append('.')
                for (i in 0 until len) {
                    sb.append((packet[offset + i].toInt() and 0xFF).toChar())
                }
                offset += len
            }
        }
        if (endOffset < 0) return null
        return sb.toString() to endOffset
    }

    /**
     * Synthesizes a blocked DNS response according to the user's [BlockResponseType].
     * Uses TTL=1s so OS & browser DNS caches pick up rule/whitelist changes immediately.
     */
    fun buildBlockedResponse(
        queryPacket: ByteArray,
        parsed: ParsedQuery,
        responseType: BlockResponseType
    ): ByteArray {
        val rd = parsed.flags and 0x0100
        return when (responseType) {
            BlockResponseType.NXDOMAIN -> buildHeaderOnlyResponse(queryPacket, parsed, RCODE_NXDOMAIN, rd)
            BlockResponseType.REFUSED -> buildHeaderOnlyResponse(queryPacket, parsed, RCODE_REFUSED, rd)
            BlockResponseType.CUSTOM_IP -> {
                when (parsed.qtype) {
                    TYPE_A -> buildIpAnswerResponse(queryPacket, parsed, byteArrayOf(0, 0, 0, 0), TYPE_A, ttlSeconds = 1)
                    TYPE_AAAA -> buildIpAnswerResponse(queryPacket, parsed, ByteArray(16), TYPE_AAAA, ttlSeconds = 1)
                    // For HTTPS/SVCB/CNAME/etc., return NOERROR with 0 answers (NODATA) so clients don't stall
                    else -> buildHeaderOnlyResponse(queryPacket, parsed, RCODE_NOERROR, rd)
                }
            }
        }
    }

    /**
     * Builds a synthetic A / AAAA response pointing to [addresses] (used for SafeSearch & YouTube Restricted).
     */
    fun buildRedirectIpResponse(
        queryPacket: ByteArray,
        parsed: ParsedQuery,
        addresses: List<InetAddress>,
        ttlSeconds: Int = 60
    ): ByteArray {
        val matching = addresses.filter { addr ->
            when (parsed.qtype) {
                TYPE_A -> addr.address.size == 4
                TYPE_AAAA -> addr.address.size == 16
                else -> false
            }
        }
        if (matching.isEmpty()) {
            val rd = parsed.flags and 0x0100
            return buildHeaderOnlyResponse(queryPacket, parsed, RCODE_NOERROR, rd)
        }

        val out = ByteArrayOutputStream(parsed.questionEndOffset + matching.size * 28)
        val rd = parsed.flags and 0x0100
        val respFlags = 0x8000 or rd or 0x0080 or RCODE_NOERROR

        writeShort(out, parsed.id)
        writeShort(out, respFlags)
        writeShort(out, 1) // QDCOUNT
        writeShort(out, matching.size) // ANCOUNT
        writeShort(out, 0) // NSCOUNT
        writeShort(out, 0) // ARCOUNT

        // Copy original question section
        out.write(queryPacket, 12, parsed.questionEndOffset - 12)

        for (addr in matching) {
            val raw = addr.address
            writeShort(out, 0xC00C) // Pointer to question name at offset 12
            writeShort(out, parsed.qtype)
            writeShort(out, CLASS_IN)
            writeInt(out, ttlSeconds)
            writeShort(out, raw.size)
            out.write(raw)
        }
        return out.toByteArray()
    }

    fun buildServFailResponse(queryPacket: ByteArray, parsed: ParsedQuery): ByteArray {
        val rd = parsed.flags and 0x0100
        return buildHeaderOnlyResponse(queryPacket, parsed, RCODE_SERVFAIL, rd)
    }

    /**
     * Replaces the 2-byte transaction ID of a cached DNS response with [newId].
     */
    fun withTransactionId(response: ByteArray, newId: Int): ByteArray {
        if (response.size < 2) return response
        val copy = response.copyOf()
        copy[0] = ((newId shr 8) and 0xFF).toByte()
        copy[1] = (newId and 0xFF).toByte()
        return copy
    }

    /**
     * Clamps TTL values in Answer RRs to at most [maxTtlSeconds] so whitelist/blacklist
     * updates take effect quickly without stale OS caches.
     */
    fun clampResponseTtl(packet: ByteArray, maxTtlSeconds: Int = 60): Int {
        if (packet.size < 12) return maxTtlSeconds
        val qdCount = ((packet[4].toInt() and 0xFF) shl 8) or (packet[5].toInt() and 0xFF)
        val anCount = ((packet[6].toInt() and 0xFF) shl 8) or (packet[7].toInt() and 0xFF)
        var offset = 12
        var minTtl = maxTtlSeconds

        // Skip questions
        for (i in 0 until qdCount) {
            val (_, next) = readName(packet, offset, packet.size) ?: return minTtl
            offset = next + 4
            if (offset > packet.size) return minTtl
        }

        // Clamp answers
        for (i in 0 until anCount) {
            val (_, next) = readName(packet, offset, packet.size) ?: return minTtl
            if (next + 10 > packet.size) return minTtl
            val ttlOffset = next + 4
            val ttl = ((packet[ttlOffset].toInt() and 0xFF) shl 24) or
                ((packet[ttlOffset + 1].toInt() and 0xFF) shl 16) or
                ((packet[ttlOffset + 2].toInt() and 0xFF) shl 8) or
                (packet[ttlOffset + 3].toInt() and 0xFF)
            val clamped = ttl.coerceIn(1, maxTtlSeconds)
            if (clamped < minTtl) minTtl = clamped
            packet[ttlOffset] = ((clamped shr 24) and 0xFF).toByte()
            packet[ttlOffset + 1] = ((clamped shr 16) and 0xFF).toByte()
            packet[ttlOffset + 2] = ((clamped shr 8) and 0xFF).toByte()
            packet[ttlOffset + 3] = (clamped and 0xFF).toByte()

            val rdLen = ((packet[next + 8].toInt() and 0xFF) shl 8) or (packet[next + 9].toInt() and 0xFF)
            offset = next + 10 + rdLen
            if (offset > packet.size) return minTtl
        }
        return minTtl
    }

    /**
     * Summarizes a DNS response packet for the query log (e.g., "93.184.216.34", "NXDOMAIN", "NOERROR").
     */
    fun summarizeResponse(packet: ByteArray): String {
        if (packet.size < 12) return "INVALID"
        val rcode = packet[3].toInt() and 0x0F
        if (rcode != RCODE_NOERROR) {
            return when (rcode) {
                RCODE_NXDOMAIN -> "NXDOMAIN"
                RCODE_REFUSED -> "REFUSED"
                RCODE_SERVFAIL -> "SERVFAIL"
                RCODE_FORMERR -> "FORMERR"
                else -> "RCODE($rcode)"
            }
        }
        val qdCount = ((packet[4].toInt() and 0xFF) shl 8) or (packet[5].toInt() and 0xFF)
        val anCount = ((packet[6].toInt() and 0xFF) shl 8) or (packet[7].toInt() and 0xFF)
        if (anCount == 0) return "NOERROR (0)"

        var offset = 12
        for (i in 0 until qdCount) {
            val (_, next) = readName(packet, offset, packet.size) ?: return "NOERROR"
            offset = next + 4
        }
        for (i in 0 until anCount) {
            val (_, next) = readName(packet, offset, packet.size) ?: break
            if (next + 10 > packet.size) break
            val type = ((packet[next].toInt() and 0xFF) shl 8) or (packet[next + 1].toInt() and 0xFF)
            val rdLen = ((packet[next + 8].toInt() and 0xFF) shl 8) or (packet[next + 9].toInt() and 0xFF)
            val rdataStart = next + 10
            if (rdataStart + rdLen > packet.size) break
            if (type == TYPE_A && rdLen == 4) {
                val ip = InetAddress.getByAddress(packet.copyOfRange(rdataStart, rdataStart + 4)).hostAddress
                return ip
            }
            if (type == TYPE_AAAA && rdLen == 16) {
                val ip = InetAddress.getByAddress(packet.copyOfRange(rdataStart, rdataStart + 16)).hostAddress
                return ip
            }
            offset = rdataStart + rdLen
        }
        return "NOERROR ($anCount)"
    }

    private fun buildHeaderOnlyResponse(
        queryPacket: ByteArray,
        parsed: ParsedQuery,
        rcode: Int,
        rd: Int
    ): ByteArray {
        val out = ByteArrayOutputStream(parsed.questionEndOffset)
        val respFlags = 0x8000 or rd or 0x0080 or (rcode and 0x0F)
        writeShort(out, parsed.id)
        writeShort(out, respFlags)
        writeShort(out, 1) // QDCOUNT
        writeShort(out, 0) // ANCOUNT
        writeShort(out, 0) // NSCOUNT
        writeShort(out, 0) // ARCOUNT
        out.write(queryPacket, 12, parsed.questionEndOffset - 12)
        return out.toByteArray()
    }

    private fun buildIpAnswerResponse(
        queryPacket: ByteArray,
        parsed: ParsedQuery,
        ipBytes: ByteArray,
        qtype: Int,
        ttlSeconds: Int
    ): ByteArray {
        val out = ByteArrayOutputStream(parsed.questionEndOffset + 16 + ipBytes.size)
        val rd = parsed.flags and 0x0100
        val respFlags = 0x8000 or rd or 0x0080 or RCODE_NOERROR
        writeShort(out, parsed.id)
        writeShort(out, respFlags)
        writeShort(out, 1) // QDCOUNT
        writeShort(out, 1) // ANCOUNT
        writeShort(out, 0) // NSCOUNT
        writeShort(out, 0) // ARCOUNT
        out.write(queryPacket, 12, parsed.questionEndOffset - 12)
        writeShort(out, 0xC00C) // pointer to question name
        writeShort(out, qtype)
        writeShort(out, CLASS_IN)
        writeInt(out, ttlSeconds)
        writeShort(out, ipBytes.size)
        out.write(ipBytes)
        return out.toByteArray()
    }

    private fun writeShort(out: ByteArrayOutputStream, value: Int) {
        out.write((value shr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun writeInt(out: ByteArrayOutputStream, value: Int) {
        out.write((value shr 24) and 0xFF)
        out.write((value shr 16) and 0xFF)
        out.write((value shr 8) and 0xFF)
        out.write(value and 0xFF)
    }
}
