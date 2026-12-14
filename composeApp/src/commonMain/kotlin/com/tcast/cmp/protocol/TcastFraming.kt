package com.tcast.cmp.protocol

sealed interface DiscoveryPacket {
    data class Online(
        val device: TcastDevice,
        val needsAnsEntryReply: Boolean = false
    ) : DiscoveryPacket

    data class Offline(val ip: String) : DiscoveryPacket
}

object TcastFraming {
    const val UDP_DISCOVERY_PORT: Int = 6537
    const val TCP_CONTROL_PORT: Int = 6553
    const val MAX_PAYLOAD_SIZE: Int = 16380
    const val HANDSHAKE_COMMAND: String = "159>>Phone>>1>>0>>1>>1"
    const val HEARTBEAT_COMMAND: String = "150>>"

    const val IPMSG_BR_ENTRY: Int = 1
    const val IPMSG_BR_EXIT: Int = 2
    const val IPMSG_ANSENTRY: Int = 3
    const val IPMSG_UNICAST_ENTRY: Int = 4

    /**
     * 4-byte big-endian length prefix + payload bytes (mirrors libtcast.so makeFrame).
     */
    fun encodeFrame(payload: ByteArray): ByteArray {
        val len = payload.size
        val out = ByteArray(4 + len)
        out[0] = ((len ushr 24) and 0xFF).toByte()
        out[1] = ((len ushr 16) and 0xFF).toByte()
        out[2] = ((len ushr 8) and 0xFF).toByte()
        out[3] = (len and 0xFF).toByte()
        payload.copyInto(out, destinationOffset = 4)
        return out
    }

    fun decodeLength(header: ByteArray): Int {
        if (header.size < 4) return -1
        return ((header[0].toInt() and 0xFF) shl 24) or
            ((header[1].toInt() and 0xFF) shl 16) or
            ((header[2].toInt() and 0xFF) shl 8) or
            (header[3].toInt() and 0xFF)
    }

    fun isHandshakeResponse(text: String): Boolean = text.startsWith("159>>")

    /**
     * Matches libtcast.so tcast::legacy_protocol::isValidProtocolData (0x36a68):
     * Trim leading/trailing ASCII whitespace (space, \t..\r).
     * Valid if starts with '{', OR starts with 1+ ASCII digits followed by end-of-buffer or ">>".
     */
    fun isValidProtocolData(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        var start = 0
        var end = bytes.size
        while (start < end && isAsciiSpace(bytes[start])) start++
        while (end > start && isAsciiSpace(bytes[end - 1])) end--
        if (start >= end) return false

        // JSON payload
        if (bytes[start].toInt() == 0x7B) return true // '{'

        // Leading ASCII digits
        var idx = start
        while (idx < end && bytes[idx].toInt() in 0x30..0x39) {
            idx++
        }
        if (idx == start) return false
        if (idx == end) return true
        return idx + 1 < end &&
            bytes[idx].toInt() == 0x3E &&
            bytes[idx + 1].toInt() == 0x3E
    }

    private fun isAsciiSpace(b: Byte): Boolean {
        val v = b.toInt() and 0xFF
        return v == 0x20 || v in 0x09..0x0D
    }

    /**
     * Matches libtcast.so tcast::legacy_protocol::parseHandshakeCryptoMode (0x36bac):
     * Split by ">>", field index 6 == "1" negotiates AES-128-CBC (mode 2), otherwise plaintext (mode 1).
     */
    fun parseHandshakeCryptoMode(text: String): CryptoMode {
        val parts = text.split(">>")
        val modeField = parts.getOrNull(6)?.trim()
        return if (modeField == "1") CryptoMode.LegacyAes else CryptoMode.Plain
    }

    /**
     * Matches libtcast.so BroadcastConfig::getDefaultReqMessage + transformReqMessage:
     * Format: "%d:%s:%s:%s:%d:%s:%s:%d:%d"
     * Default: "1:<epochSec>:TCL_PHONE:PHONE:<commandNo>:TCL_PHONE:00000000:0:0"
     */
    fun buildDiscoveryProbe(timestampSec: Long, commandNo: Int = IPMSG_BR_ENTRY): ByteArray {
        val msg = "1:$timestampSec:TCL_PHONE:PHONE:$commandNo:TCL_PHONE:00000000:0:0"
        return msg.encodeToByteArray()
    }

    /**
     * Matches libtcast.so BroadcastConfig::parseRespMessage (0x35ef4) + Broadcast::discoveryDevices (0x34e2c):
     * Colon-delimited tokens:
     *   [0] version (int)
     *   [1] packetNo
     *   [2] senderName (TV device name)
     *   [3] senderType ("TV" / "PHONE")
     *   [4] commandNo (1=BR_ENTRY, 2=BR_EXIT, 3=ANSENTRY, 4=UNICAST_ENTRY)
     *   [5] hostName
     *   [6] addition
     *   [7] port (int)
     *   [8] mac (with "&#058" -> ":")
     *   [9] functionCode (with "&#058" -> ":")
     *   [10] extra (with "&#058" -> ":")
     */
    fun parseDiscoveryPacket(raw: String, sourceIp: String, nowMs: Long): DiscoveryPacket? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split(":")
        if (parts.size < 5) return null

        val senderName = parts.getOrNull(2).orEmpty()
        val senderType = parts.getOrNull(3).orEmpty()
        // Ignore our own phone probe packets looped back on LAN
        if (senderName.equals("TCL_PHONE", ignoreCase = true) ||
            senderType.equals("PHONE", ignoreCase = true)
        ) {
            return null
        }

        val commandNo = parts.getOrNull(4)?.toIntOrNull() ?: return null
        if (commandNo == IPMSG_BR_EXIT) {
            return DiscoveryPacket.Offline(ip = sourceIp)
        }
        if (commandNo != IPMSG_BR_ENTRY &&
            commandNo != IPMSG_ANSENTRY &&
            commandNo != IPMSG_UNICAST_ENTRY
        ) {
            return null
        }

        val name = senderName.takeIf { it.isNotBlank() }
            ?: parts.getOrNull(5)?.takeIf { it.isNotBlank() }
            ?: "TCL TV ($sourceIp)"
        val mac = parts.getOrNull(8).orEmpty().replace("&#058", ":")
        val functionCode = parts.getOrNull(9).orEmpty().replace("&#058", ":")

        val device = TcastDevice(
            ip = sourceIp,
            name = name.replace("&#058", ":"),
            mac = mac,
            functionCode = functionCode,
            lastSeenMs = nowMs,
            isManual = false
        )
        return DiscoveryPacket.Online(
            device = device,
            needsAnsEntryReply = commandNo == IPMSG_BR_ENTRY
        )
    }
}
