package com.tcast.cmp.platform

import com.tcast.cmp.protocol.CloudFamilyInfo
import com.tcast.cmp.protocol.CloudFamilyMember
import com.tcast.cmp.protocol.CloudInviteCode
import com.tcast.cmp.protocol.CloudTvDevice
import com.tcast.cmp.protocol.TclAccountSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URI
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

class CloudTokenExpiredException(message: String) : Exception(message)

/**
 * Pure JVM/Android implementation of the official TCL Honghu Account API (`ch.account.tcl.com`)
 * and T-Cast WAN Family Remote Control API (`tcast-o.api.leiniao.com`).
 */
object TclCloudApiClient {
    private const val ACCOUNT_BASE_URL = "https://ch.account.tcl.com"
    private const val ACCOUNT_APP_ID = "84381781693795664"
    private const val ACCOUNT_APP_SECRET = "xuIwPSNCj3lyGQKQsSpT#g#3Ef\$RmYGM"
    private const val ACCOUNT_AES_IV = "0000000000000000"
    private const val ACCOUNT_SDK_VERSION = "1.0.10"
    private const val ACCOUNT_TENANT_ID = "tcl"

    private const val TCAST_BASE_URL = "https://tcast-o.api.leiniao.com"
    private const val SIGN_APP_ID = "4624243af26e4bfb81a27ad43c0be1c5"
    private const val SIGN_APP_SECRET = "YXVp@2k%3Yp@bJi#iiaKtjPDsJ4&8nBD"
    private const val FAMILY_MD5_KEY = "1606891957426"

    private const val OFFICIAL_APP_PACKAGE = "com.tnscreen.main"
    private const val OFFICIAL_APP_VERSION = "11.0.0005"
    private const val OFFICIAL_VERSION_CODE = "11000005"

    private const val ALGORITHM = "TCL1-HMAC-SHA256"
    private const val DEFAULT_SIGNED_HEADERS = "xtcl-nonce;xtcl-timestamp;"
    private const val AES_KEY_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789"

    private val json = Json { ignoreUnknownKeys = true }
    private val secureRandom = SecureRandom()

    @Volatile
    private var cachedRsaPublicKey: String? = null

    // -------------------------------------------------------------------------
    // 1. TCL Honghu Account API (https://ch.account.tcl.com)
    // -------------------------------------------------------------------------

    suspend fun loginWithPassword(
        phone: String,
        password: String,
        clientDeviceId: String
    ): Result<TclAccountSession> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPhone = phone.trim()
            require(cleanPhone.isNotEmpty()) { "请输入手机号或账号" }
            require(password.isNotEmpty()) { "请输入密码" }

            val payload = buildJsonObject {
                put("loginName", cleanPhone)
                put("password", md5Hex(password))
                put("countryCode", "CN")
                put("areaCode", "+86")
            }.toString()

            val respJson = executeAccountRequest(
                method = "POST",
                path = "/identify/login",
                plainJsonBody = payload,
                authToken = null,
                clientDeviceId = clientDeviceId,
                encryptBody = true
            )
            parseAccessInfoToSession(respJson, fallbackPhone = cleanPhone)
        }
    }

    suspend fun refreshToken(
        session: TclAccountSession,
        clientDeviceId: String
    ): Result<TclAccountSession> = withContext(Dispatchers.IO) {
        runCatching {
            require(session.refreshToken.isNotBlank()) { "当前凭证不含 refreshToken，请重新登录" }
            val payload = buildJsonObject {
                put("refreshToken", session.refreshToken)
            }.toString()

            val respJson = executeAccountRequest(
                method = "POST",
                path = "/auth/refreshToken",
                plainJsonBody = payload,
                authToken = null,
                clientDeviceId = clientDeviceId,
                encryptBody = true
            )
            val data = respJson["data"]?.jsonObject ?: error("刷新 Token 响应为空")
            val newToken = data["token"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val newRefresh = data["refreshToken"]?.jsonPrimitive?.contentOrNull.orEmpty()
            require(newToken.isNotBlank()) { "服务端未返回新的 AccessToken" }
            session.copy(
                token = newToken,
                refreshToken = newRefresh.ifBlank { session.refreshToken },
                loginTimeMs = System.currentTimeMillis()
            )
        }
    }

    suspend fun fetchUserInfo(
        session: TclAccountSession,
        clientDeviceId: String
    ): Result<TclAccountSession> = withContext(Dispatchers.IO) {
        runCatching {
            val respJson = executeAccountRequest(
                method = "GET",
                path = "/user/getUserInfo",
                plainJsonBody = null,
                authToken = session.token,
                clientDeviceId = clientDeviceId,
                encryptBody = false
            )
            val data = respJson["data"]?.jsonObject ?: error("用户信息响应为空")
            session.copy(
                accountId = data["accountId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: session.accountId,
                nickname = data["nickname"]?.jsonPrimitive?.contentOrNull ?: session.nickname,
                avatar = data["avatar"]?.jsonPrimitive?.contentOrNull ?: session.avatar,
                phone = data["phone"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: session.phone
            )
        }
    }

    suspend fun logout(
        session: TclAccountSession,
        clientDeviceId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            executeAccountRequest(
                method = "POST",
                path = "/identify/account/logout",
                plainJsonBody = null,
                authToken = session.token,
                clientDeviceId = clientDeviceId,
                encryptBody = false
            )
            Unit
        }
    }

    suspend fun reportEquipment(
        session: TclAccountSession,
        clientDeviceId: String,
        deviceModel: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val body = buildJsonObject {
                put("model", "android")
                put("appVer", OFFICIAL_APP_VERSION)
                put("phoneModel", deviceModel.ifBlank { "Android" })
                put("sysVer", System.getProperty("os.version").orEmpty().ifBlank { "14" })
                put("equipmentId", clientDeviceId)
                put("huanId", session.accountId)
            }.toString()

            val extraHeaders = mapOf("TCL-Authorization" to session.token)
            executeTcastGatewayRequest(
                method = "POST",
                pathAndQuery = "/tcast/equipment/v1/reportEquipmentId",
                jsonBody = body,
                extraHeaders = extraHeaders
            )
            Unit
        }
    }

    // -------------------------------------------------------------------------
    // 2. T-Cast Family & WAN Remote Control API (https://tcast-o.api.leiniao.com)
    // -------------------------------------------------------------------------

    suspend fun getFamilyInfo(
        session: TclAccountSession,
        clientDeviceId: String,
        deviceModel: String,
        familyId: String? = null
    ): Result<CloudFamilyInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val param = if (!familyId.isNullOrBlank()) mapOf("familyId" to familyId) else emptyMap()
            val resp = executeFamilyPost("/tcast/family/v1/info", param, session, clientDeviceId, deviceModel)
            parseFamilyInfo(resp)
        }
    }

    suspend fun bindTvDevice(
        session: TclAccountSession,
        clientDeviceId: String,
        deviceModel: String,
        familyId: String,
        tvDeviceId: String
    ): Result<CloudFamilyInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val param = mapOf(
                "familyId" to familyId,
                "deviceId" to tvDeviceId.trim()
            )
            val resp = executeFamilyPost("/tcast/family/v1/device/bind", param, session, clientDeviceId, deviceModel)
            parseFamilyInfo(resp)
        }
    }

    suspend fun removeTvDevice(
        session: TclAccountSession,
        clientDeviceId: String,
        deviceModel: String,
        familyId: String,
        tvDeviceId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val param = mapOf(
                "deviceId" to tvDeviceId,
                "familyId" to familyId
            )
            executeFamilyPost("/tcast/family/v1/removeDevice", param, session, clientDeviceId, deviceModel)
            Unit
        }
    }

    suspend fun acceptFamilyInvite(
        session: TclAccountSession,
        clientDeviceId: String,
        deviceModel: String,
        inviteCode: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val param = mapOf("code" to inviteCode.trim())
            executeFamilyPost("/tcast/family/v1/invitation/accept", param, session, clientDeviceId, deviceModel)
            Unit
        }
    }

    suspend fun createFamilyInvite(
        session: TclAccountSession,
        clientDeviceId: String,
        deviceModel: String,
        familyId: String
    ): Result<CloudInviteCode> = withContext(Dispatchers.IO) {
        runCatching {
            val param = mapOf("familyId" to familyId)
            val resp = executeFamilyPost("/tcast/family/v1/invitation", param, session, clientDeviceId, deviceModel)
            val data = resp["data"]?.jsonObject ?: error("服务端未返回邀请码")
            val code = data["code"]?.jsonPrimitive?.contentOrNull.orEmpty()
            require(code.isNotBlank()) { "邀请码为空" }
            CloudInviteCode(
                code = code,
                expiredIn = data["expiredIn"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                webViewUrl = data["webViewUrl"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
        }
    }

    suspend fun updateFamilyName(
        session: TclAccountSession,
        clientDeviceId: String,
        deviceModel: String,
        familyId: String,
        newName: String
    ): Result<CloudFamilyInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val param = mapOf(
                "familyId" to familyId,
                "name" to newName.trim()
            )
            val resp = executeFamilyPost("/tcast/family/v1/updateInfo", param, session, clientDeviceId, deviceModel)
            parseFamilyInfo(resp)
        }
    }

    /**
     * actionType = "002": Remote power off (WAN).
     */
    suspend fun remotePowerOff(
        session: TclAccountSession,
        clientDeviceId: String,
        deviceModel: String,
        tvDeviceId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val param = mapOf(
                "actionType" to "002",
                "deviceId" to tvDeviceId
            )
            executeFamilyPost("/tcast/family/v1/remote", param, session, clientDeviceId, deviceModel)
            Unit
        }
    }

    /**
     * actionType = "003": Trigger TV remote screenshot upload (stage 1).
     */
    suspend fun triggerRemoteSnapshot(
        session: TclAccountSession,
        clientDeviceId: String,
        deviceModel: String,
        tvDeviceId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val param = mapOf(
                "actionType" to "003",
                "deviceId" to tvDeviceId
            )
            executeFamilyPost("/tcast/family/v1/remote", param, session, clientDeviceId, deviceModel)
            Unit
        }
    }

    /**
     * Stage 2 of remote screenshot: poll `/tcast/family/v1/getSnapshot` for the image URL.
     */
    suspend fun pollRemoteSnapshotUrl(
        session: TclAccountSession,
        clientDeviceId: String,
        deviceModel: String,
        tvDeviceId: String
    ): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            val param = mapOf("deviceId" to tvDeviceId)
            val resp = executeFamilyPost("/tcast/family/v1/getSnapshot", param, session, clientDeviceId, deviceModel)
            val url = resp["data"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            url.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        }
    }

    /**
     * actionType = "004": Remote VOD / video URL push playback.
     */
    suspend fun remotePlayUrl(
        session: TclAccountSession,
        clientDeviceId: String,
        deviceModel: String,
        tvDeviceId: String,
        videoUrl: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = videoUrl.trim()
            require(cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
                "请输入以 http:// 或 https:// 开头的视频地址"
            }

            // Query official player mapping config (fallback to sourceId=9 if unavailable)
            val defaultPlayer = runCatching { fetchDefaultVideoResource() }.getOrNull()
            val sourceIdStr = defaultPlayer?.get("sourceId").orEmpty().ifBlank { "9" }
            val sourceIdNum = sourceIdStr.toIntOrNull() ?: 9

            val actionMap = mapOf(
                "action" to defaultPlayer?.get("action").orEmpty(),
                "apkURL" to defaultPlayer?.get("apkurl").orEmpty(),
                "className" to defaultPlayer?.get("classname").orEmpty(),
                "cmd" to "224",
                "link" to cleanUrl,
                "packageName" to defaultPlayer?.get("packgename").orEmpty(),
                "playerName" to defaultPlayer?.get("playername").orEmpty(),
                "runtype" to defaultPlayer?.get("runtype").orEmpty(),
                "sourceId" to sourceIdStr
            )
            val actionParamsStr = jsonStringWithDict(actionMap)

            val param = mapOf<String, Any?>(
                "actionType" to "004",
                "deviceId" to tvDeviceId,
                "sourceId" to sourceIdNum,
                "actionParams" to actionParamsStr
            )
            executeFamilyPost("/tcast/family/v1/remote", param, session, clientDeviceId, deviceModel)
            Unit
        }
    }

    suspend fun downloadBytes(url: String): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URI.create(url).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
                instanceFollowRedirects = true
                setRequestProperty("Cache-Control", "no-cache")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    error("下载图片失败 (HTTP $code)")
                }
                conn.inputStream.use { it.readBytes() }
            } finally {
                conn.disconnect()
            }
        }
    }

    // -------------------------------------------------------------------------
    // Internal HTTP, Encryption, and Double-Layer Signing Helpers
    // -------------------------------------------------------------------------

    private fun fetchDefaultVideoResource(): Map<String, String>? {
        val raw = executeTcastGatewayRequest(
            method = "GET",
            pathAndQuery = "/tcast/v1/videoresource",
            jsonBody = null,
            extraHeaders = emptyMap()
        )
        val obj = json.parseToJsonElement(raw).jsonObject
        val arr = obj["data"] as? JsonArray ?: return null
        val parsed = arr.mapNotNull { el ->
            val item = el as? JsonObject ?: return@mapNotNull null
            mapOf(
                "sourceId" to item["sourceId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                "runtype" to item["runtype"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                "playername" to item["playername"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                "apkurl" to item["apkurl"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                "packgename" to item["packgename"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                "classname" to item["classname"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                "action" to item["action"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
        }
        return parsed.firstOrNull { it["sourceId"] == "9" } ?: parsed.firstOrNull()
    }

    private fun executeFamilyPost(
        path: String,
        paramMap: Map<String, Any?>,
        session: TclAccountSession,
        clientDeviceId: String,
        deviceModel: String
    ): JsonObject {
        if (session.accountId.isBlank() || session.token.isBlank()) {
            throw CloudTokenExpiredException("登录凭证缺失，请重新登录 TCL 账号")
        }

        val clientMap = mapOf<String, Any?>(
            "id" to session.accountId,
            "timestamp" to System.currentTimeMillis()
        )
        val signOrigin = "client=${jsonStringWithDict(clientMap)}&param=${jsonStringWithDict(paramMap)}&key=$FAMILY_MD5_KEY"
        val md5Sign = md5Hex(signOrigin).uppercase(Locale.ROOT)

        val requestObj = buildJsonObject {
            put("client", mapToJsonObject(clientMap))
            put("param", mapToJsonObject(paramMap))
            put("sign", md5Sign)
            put("model", "android")
            put("appVer", OFFICIAL_APP_VERSION)
        }
        val bodyStr = requestObj.toString()

        val familyHeaders = mapOf(
            "versionCode" to OFFICIAL_VERSION_CODE,
            "platform" to "android",
            "deviceId" to clientDeviceId,
            "appId" to OFFICIAL_APP_PACKAGE,
            "clientType" to "phone",
            "module" to deviceModel.ifBlank { "Android" },
            "TCL-Authorization" to session.token
        )

        val respRaw = executeTcastGatewayRequest(
            method = "POST",
            pathAndQuery = path,
            jsonBody = bodyStr,
            extraHeaders = familyHeaders
        )

        val respObj = json.parseToJsonElement(respRaw).jsonObject
        val errorCode = respObj["errorcode"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (errorCode != "0") {
            val errMsg = respObj["errormsg"]?.jsonPrimitive?.contentOrNull.orEmpty()
                .ifBlank { "业务接口异常 ($errorCode)" }
            if (isAuthFailure(errorCode, errMsg)) {
                throw CloudTokenExpiredException(errMsg)
            }
            error(errMsg)
        }
        return respObj
    }

    private fun executeTcastGatewayRequest(
        method: String,
        pathAndQuery: String,
        jsonBody: String?,
        extraHeaders: Map<String, String>
    ): String {
        val qIdx = pathAndQuery.indexOf('?')
        val path = if (qIdx >= 0) pathAndQuery.substring(0, qIdx) else pathAndQuery
        val query = if (qIdx >= 0) pathAndQuery.substring(qIdx + 1) else ""

        val headers = LinkedHashMap<String, String>()
        headers["Content-Type"] = "application/json"
        headers.putAll(
            buildTclSignHeaders(
                appId = SIGN_APP_ID,
                appSecret = SIGN_APP_SECRET,
                method = method,
                encodedPath = path,
                encodedQuery = query,
                bodyStr = jsonBody.orEmpty()
            )
        )
        headers.putAll(extraHeaders)

        val (status, respBody) = sendHttp(
            method = method,
            fullUrl = "$TCAST_BASE_URL$pathAndQuery",
            headers = headers,
            body = jsonBody
        )
        if (status == 401) {
            throw CloudTokenExpiredException("登录凭证已过期 (HTTP 401)")
        }
        if (status !in 200..299) {
            error("远控网关异常 (HTTP $status): ${respBody.take(160)}")
        }
        return respBody
    }

    private fun executeAccountRequest(
        method: String,
        path: String,
        plainJsonBody: String?,
        authToken: String?,
        clientDeviceId: String,
        encryptBody: Boolean
    ): JsonObject {
        var aesKey: String? = null
        var bodyToSend: String? = plainJsonBody
        var contentType = "application/json;charset=UTF-8"
        var encryptedSecretHeader: String? = null

        if (encryptBody && method == "POST" && !plainJsonBody.isNullOrEmpty()) {
            val pubKey = fetchOrGetRsaPublicKey()
            val generatedAesKey = generateRandomAesKey()
            val encryptedAes = rsaEncryptWithPublicKey(generatedAesKey, pubKey)
            val encryptedPayload = aesCbcEncrypt(plainJsonBody, generatedAesKey, ACCOUNT_AES_IV)
            if (encryptedPayload.isNotEmpty()) {
                aesKey = generatedAesKey
                encryptedSecretHeader = encryptedAes
                bodyToSend = encryptedPayload
                contentType = "application/encrypted-json;charset=UTF-8"
            }
        }

        // Signature MUST be computed on the encrypted body (PublicKeyEncryptInterceptor runs before AccountHeaderInterceptor)
        val headers = LinkedHashMap<String, String>()
        headers["Content-Type"] = contentType
        if (encryptedSecretHeader != null) {
            headers["X-TCL-SECRET"] = encryptedSecretHeader
        }
        headers.putAll(
            buildTclSignHeaders(
                appId = ACCOUNT_APP_ID,
                appSecret = ACCOUNT_APP_SECRET,
                method = method,
                encodedPath = path,
                encodedQuery = "",
                bodyStr = bodyToSend.orEmpty()
            )
        )
        headers["env"] = "android"
        headers["requestId"] = UUID.randomUUID().toString().replace("-", "")
        headers["version"] = ACCOUNT_SDK_VERSION
        headers["X-Tenant-ID"] = ACCOUNT_TENANT_ID
        headers["deviceId"] = clientDeviceId
        if (!authToken.isNullOrBlank()) {
            // Raw JWT without "Bearer " prefix (matches AccountHeaderInterceptor & LoginRegisterService)
            headers["Authorization"] = authToken
        }

        val (status, rawResp) = sendHttp(
            method = method,
            fullUrl = "$ACCOUNT_BASE_URL$path",
            headers = headers,
            body = bodyToSend
        )

        var decodedResp = rawResp
        if (status in 200..299 && aesKey != null && rawResp.isNotBlank()) {
            val decrypted = runCatching { aesCbcDecrypt(rawResp.trim(), aesKey, ACCOUNT_AES_IV) }.getOrNull()
            if (!decrypted.isNullOrBlank() && decrypted.trimStart().startsWith("{")) {
                decodedResp = decrypted
            }
        }

        if (status == 401) {
            throw CloudTokenExpiredException("账号登录已过期 (HTTP 401)")
        }
        if (status !in 200..299) {
            error("TCL 账号服务异常 (HTTP $status): ${decodedResp.take(180)}")
        }

        val respObj = json.parseToJsonElement(decodedResp).jsonObject
        val errorCode = respObj["errorCode"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (errorCode.isNotEmpty()) {
            val msg = respObj["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (errorCode == "NeedCheckValidated") {
                error("服务端触发安全滑块风控验证 (NeedCheckValidated)，请稍后重试，或展开下方「手动导入凭证」使用已有 Token")
            }
            if (errorCode == "401" || (msg.contains("Token", ignoreCase = true) && !msg.contains("RefreshToken", ignoreCase = true))) {
                throw CloudTokenExpiredException(msg.ifBlank { "Token 已失效 ($errorCode)" })
            }
            error(msg.ifBlank { "账号接口返回错误 ($errorCode)" })
        }
        return respObj
    }

    private fun fetchOrGetRsaPublicKey(): String {
        cachedRsaPublicKey?.let { return it }
        val (status, raw) = sendHttp(
            method = "GET",
            fullUrl = "$ACCOUNT_BASE_URL/multi/publicKey?type=RSA",
            headers = emptyMap(),
            body = null
        )
        if (status !in 200..299) {
            error("获取 TCL 加密公钥失败 (HTTP $status)")
        }
        val obj = json.parseToJsonElement(raw).jsonObject
        val key = obj["data"]?.jsonObject?.get("publicKey")?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        require(key.isNotEmpty()) { "TCL 加密公钥为空" }
        cachedRsaPublicKey = key
        return key
    }

    private fun sendHttp(
        method: String,
        fullUrl: String,
        headers: Map<String, String>,
        body: String?
    ): Pair<Int, String> {
        val conn = (URI.create(fullUrl).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (method == "POST") {
                doOutput = true
            }
        }
        return try {
            if (method == "POST") {
                val bytes = (body ?: "").toByteArray(Charsets.UTF_8)
                conn.outputStream.use { it.write(bytes) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            code to text
        } finally {
            conn.disconnect()
        }
    }

    private fun buildTclSignHeaders(
        appId: String,
        appSecret: String,
        method: String,
        encodedPath: String,
        encodedQuery: String,
        bodyStr: String
    ): Map<String, String> {
        val timestamp = (System.currentTimeMillis() / 1000L).toString()
        val nonce = UUID.randomUUID().toString().replace("-", "")
        val canonicalHeaders = "xtcl-nonce:$nonce;xtcl-timestamp:$timestamp;"
        val hashedPayload = sha256Base64(bodyStr)
        val canonicalRequest = "$method\n$encodedPath\n$encodedQuery\n$canonicalHeaders\n$hashedPayload"
        val hashedCanonicalRequest = sha256Base64(canonicalRequest)
        val stringToSign = "$ALGORITHM\n$timestamp\n$hashedCanonicalRequest"
        val signature = hmacSha256Base64(appSecret, stringToSign)

        return mapOf(
            "xtcl-timestamp" to timestamp,
            "xtcl-nonce" to nonce,
            "xtcl-app" to appId,
            "xtcl-authorization" to "$ALGORITHM Credential=$appId,SignedHeaders=$DEFAULT_SIGNED_HEADERS,Signature=$signature"
        )
    }

    private fun parseAccessInfoToSession(respObj: JsonObject, fallbackPhone: String): TclAccountSession {
        val data = respObj["data"]?.jsonObject ?: error("登录响应中缺少 data 字段")
        val token = data["token"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val refreshToken = data["refreshToken"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val userInfo = data["userInfoResp"]?.jsonObject
        val accountId = userInfo?.get("accountId")?.jsonPrimitive?.contentOrNull.orEmpty()
        require(token.isNotBlank() && accountId.isNotBlank()) { "登录成功但未获取到有效的 Token 或 AccountId" }
        return TclAccountSession(
            accountId = accountId,
            token = token,
            refreshToken = refreshToken,
            phone = userInfo?.get("phone")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: fallbackPhone,
            nickname = userInfo?.get("nickname")?.jsonPrimitive?.contentOrNull.orEmpty(),
            avatar = userInfo?.get("avatar")?.jsonPrimitive?.contentOrNull.orEmpty(),
            loginTimeMs = System.currentTimeMillis()
        )
    }

    private fun parseFamilyInfo(respObj: JsonObject): CloudFamilyInfo {
        val data = respObj["data"] as? JsonObject ?: return CloudFamilyInfo()
        val familyId = data["familyId"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val name = data["name"]?.jsonPrimitive?.contentOrNull.orEmpty()

        val members = (data["members"] as? JsonArray)?.mapNotNull { el ->
            val m = el as? JsonObject ?: return@mapNotNull null
            CloudFamilyMember(
                role = m["role"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                huanId = m["huanId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                accountId = m["accountId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                name = m["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                headPic = m["headPic"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
        }.orEmpty()

        val devices = (data["devices"] as? JsonArray)?.mapNotNull { el ->
            val d = el as? JsonObject ?: return@mapNotNull null
            CloudTvDevice(
                did = d["did"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                messageBoxUserId = d["messageBoxUserId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                deviceId = d["deviceId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                name = d["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                clientType = d["clientType"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                dnum = d["dnum"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                familyId = d["familyId"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { familyId },
                functionCode = d["functionCode"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                ip = d["ip"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                status = d["status"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                cp = d["cp"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
        }.orEmpty()

        return CloudFamilyInfo(
            familyId = familyId,
            name = name,
            members = members,
            devices = devices
        )
    }

    private fun isAuthFailure(code: String, msg: String): Boolean {
        return code == "401" ||
            msg.contains("重新登录", ignoreCase = true) ||
            msg.contains("token", ignoreCase = true) ||
            msg.contains("未登录", ignoreCase = true)
    }

    /**
     * Exact match with `KmpApiSignUtils.jsonStringWithDict(dict, "YES")`:
     * sorts keys ascending and serializes without extra spaces or string escaping.
     */
    internal fun jsonStringWithDict(dict: Map<String, Any?>): String {
        if (dict.isEmpty()) return "{}"
        val sortedKeys = dict.keys.sorted()
        val sb = StringBuilder("{")
        sortedKeys.forEachIndexed { idx, key ->
            if (idx > 0) sb.append(",")
            sb.append("\"").append(key).append("\":")
            appendSortedValue(dict[key], sb)
        }
        sb.append("}")
        return sb.toString()
    }

    @Suppress("UNCHECKED_CAST")
    private fun appendSortedValue(value: Any?, sb: StringBuilder) {
        when (value) {
            is Map<*, *> -> sb.append(jsonStringWithDict(value as Map<String, Any?>))
            is List<*> -> {
                sb.append("[")
                value.forEachIndexed { i, item ->
                    if (i > 0) sb.append(",")
                    appendSortedValue(item, sb)
                }
                sb.append("]")
            }
            is Boolean -> sb.append(if (value) "true" else "false")
            is Number -> sb.append(value.toString())
            else -> sb.append("\"").append(value?.toString().orEmpty()).append("\"")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun mapToJsonObject(map: Map<String, Any?>): JsonObject {
        val entries = LinkedHashMap<String, JsonElement>()
        for ((k, v) in map) {
            val el = anyToJsonElement(v) ?: continue
            entries[k] = el
        }
        return JsonObject(entries)
    }

    @Suppress("UNCHECKED_CAST")
    private fun anyToJsonElement(value: Any?): JsonElement? = when (value) {
        null -> null
        is String -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        is Map<*, *> -> mapToJsonObject(value as Map<String, Any?>)
        is List<*> -> JsonArray(value.mapNotNull { anyToJsonElement(it) })
        else -> JsonPrimitive(value.toString())
    }

    private fun generateRandomAesKey(): String {
        val sb = StringBuilder(32)
        repeat(32) {
            sb.append(AES_KEY_CHARS[secureRandom.nextInt(AES_KEY_CHARS.length)])
        }
        return sb.toString()
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun rsaEncryptWithPublicKey(plainText: String, publicKeyPem: String): String {
        val cleaned = publicKeyPem
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace(Regex("\\s+"), "")
        val keyBytes = Base64.decode(cleaned)
        val pubKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, pubKey)
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return Base64.encode(encrypted)
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun aesCbcEncrypt(plainText: String, key: String, iv: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(iv.toByteArray(Charsets.UTF_8))
        )
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return Base64.encode(encrypted)
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun aesCbcDecrypt(encryptedBase64: String, key: String, iv: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(iv.toByteArray(Charsets.UTF_8))
        )
        val decoded = Base64.decode(encryptedBase64)
        return String(cipher.doFinal(decoded), Charsets.UTF_8)
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun sha256Base64(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return Base64.encode(digest)
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun hmacSha256Base64(secret: String, data: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val bytes = mac.doFinal(data.toByteArray(Charsets.UTF_8))
        return Base64.encode(bytes)
    }

    private fun md5Hex(text: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
