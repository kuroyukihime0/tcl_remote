package com.tcast.cmp.protocol

class CloudTokenExpiredException(message: String) : Exception(message)

class CloudCaptchaCancelledException(message: String = "已取消人机安全验证") : Exception(message)

const val TCL_YIDUN_CAPTCHA_ID_CN = "3d52897607474bf787201909fb95a880"

/**
 * Persisted TCL Honghu account session credentials used for WAN remote control.
 */
data class TclAccountSession(
    val accountId: String,
    val token: String,
    val refreshToken: String = "",
    val phone: String = "",
    val nickname: String = "",
    val avatar: String = "",
    val loginTimeMs: Long = 0L
) {
    val displayName: String
        get() = nickname.ifBlank { phone.ifBlank { "TCL 用户 $accountId" } }
}

data class CloudFamilyMember(
    val role: String = "",
    val huanId: String = "",
    val accountId: String = "",
    val name: String = "",
    val headPic: String = ""
) {
    val roleLabel: String
        get() = when (role.lowercase()) {
            "owner" -> "管理员"
            "admin" -> "成员管理"
            else -> "家庭成员"
        }
}

data class CloudTvDevice(
    val did: String = "",
    val messageBoxUserId: String = "",
    val deviceId: String = "",
    val name: String = "",
    val clientType: String = "",
    val dnum: String = "",
    val familyId: String = "",
    val functionCode: String = "",
    val ip: String = "",
    val status: String = "0",
    val cp: String = ""
) {
    val isOnline: Boolean
        get() = status.trim() == "1"

    val displayName: String
        get() = name.ifBlank { "TCL 电视 (${deviceId.takeLast(6)})" }
}

data class CloudFamilyInfo(
    val familyId: String = "",
    val name: String = "",
    val members: List<CloudFamilyMember> = emptyList(),
    val devices: List<CloudTvDevice> = emptyList()
)

data class CloudInviteCode(
    val code: String,
    val expiredIn: String = "",
    val webViewUrl: String = ""
)

sealed interface CloudSnapshotState {
    data object Idle : CloudSnapshotState
    data class Capturing(val attempt: Int, val maxAttempts: Int) : CloudSnapshotState
    data class Loaded(
        val imageUrl: String,
        val imageBytes: ByteArray,
        val capturedAtText: String
    ) : CloudSnapshotState {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Loaded) return false
            return imageUrl == other.imageUrl &&
                capturedAtText == other.capturedAtText &&
                imageBytes.contentEquals(other.imageBytes)
        }

        override fun hashCode(): Int {
            var result = imageUrl.hashCode()
            result = 31 * result + imageBytes.contentHashCode()
            result = 31 * result + capturedAtText.hashCode()
            return result
        }
    }

    data class Error(val message: String) : CloudSnapshotState
}

data class CloudLoginResult(
    val session: TclAccountSession
)

data class CloudRemoteUiState(
    val session: TclAccountSession? = null,
    val isLoggingIn: Boolean = false,
    val isSendingSmsCode: Boolean = false,
    val smsCooldownSeconds: Int = 0,
    val smsStatusHint: String? = null,
    val loginError: String? = null,
    val familyInfo: CloudFamilyInfo? = null,
    val selectedDeviceId: String? = null,
    val isLoadingFamily: Boolean = false,
    val isOperating: Boolean = false,
    val snapshotState: CloudSnapshotState = CloudSnapshotState.Idle,
    val inviteCode: CloudInviteCode? = null,
    val lastError: String? = null
) {
    val isLoggedIn: Boolean
        get() = session != null && session.token.isNotBlank() && session.accountId.isNotBlank()

    val selectedDevice: CloudTvDevice?
        get() = familyInfo?.devices?.firstOrNull { it.deviceId == selectedDeviceId }
            ?: familyInfo?.devices?.firstOrNull()
}

object CloudQrParser {
    /**
     * Parses a TCL remote bind QR URL (must contain `deviceId` and `qrtype=1`),
     * stripping `#fragment` and decoding percent-encoded values,
     * or returns the trimmed string directly if the user enters a raw deviceId.
     */
    fun extractTvDeviceId(input: String): Result<String> {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("请输入电视 deviceId 或远程绑定二维码链接"))

        if (!trimmed.contains("?") && !trimmed.contains("=")) {
            return Result.success(trimmed.substringBefore("#").trim())
        }

        val withoutFragment = trimmed.substringBefore("#")
        val query = withoutFragment.substringAfter("?", withoutFragment)
        val params = query.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null
            else decodePercent(pair.substring(0, idx).trim()) to decodePercent(pair.substring(idx + 1).trim())
        }.toMap()

        val qrType = params["qrtype"]
        val deviceId = params["deviceId"].orEmpty().trim()
        if (qrType != null && qrType != "1") {
            return Result.failure(IllegalArgumentException("仅支持远程绑定二维码 (qrtype=1)，旧版纯局域网二维码不包含 deviceId"))
        }
        if (deviceId.isBlank()) {
            return Result.failure(IllegalArgumentException("二维码中未包含有效的 deviceId 参数"))
        }
        return Result.success(deviceId)
    }

    private fun decodePercent(raw: String): String {
        if (!raw.contains('%') && !raw.contains('+')) return raw
        val out = ByteArray(raw.length)
        var outLen = 0
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            when {
                ch == '+' -> {
                    out[outLen++] = ' '.code.toByte()
                    i++
                }
                ch == '%' && i + 2 < raw.length -> {
                    val hi = raw[i + 1].digitToIntOrNull(16)
                    val lo = raw[i + 2].digitToIntOrNull(16)
                    if (hi != null && lo != null) {
                        out[outLen++] = ((hi shl 4) or lo).toByte()
                        i += 3
                    } else {
                        out[outLen++] = ch.code.toByte()
                        i++
                    }
                }
                else -> {
                    val bytes = ch.toString().encodeToByteArray()
                    for (b in bytes) {
                        if (outLen < out.size) out[outLen++] = b
                    }
                    i++
                }
            }
        }
        return out.decodeToString(0, outLen)
    }
}
