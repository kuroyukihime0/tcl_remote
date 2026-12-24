package com.tcast.cmp.platform

import com.tcast.cmp.protocol.CloudFamilyInfo
import com.tcast.cmp.protocol.CloudFamilyMember
import com.tcast.cmp.protocol.CloudInviteCode
import com.tcast.cmp.protocol.CloudTokenExpiredException
import com.tcast.cmp.protocol.CloudTvDevice
import com.tcast.cmp.protocol.TclAccountSession
import com.tcast.cmp.protocol.isValidChinaPhone
import com.tcast.cmp.protocol.normalizeChinaPhone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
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
    private const val PUBLIC_KEY_TTL_MS = 30L * 60L * 1000L
    private const val MAX_DOWNLOAD_BYTES = 10 * 1024 * 1024
    private const val MAX_API_RESPONSE_BYTES = 4 * 1024 * 1024

    private val json = Json { ignoreUnknownKeys = true }
    private val secureRandom = SecureRandom()
    private val publicKeyMutex = Mutex()

    @Volatile
    private var cachedRsaPublicKey: String? = null

    @Volatile
    private var cachedRsaPublicKeyAtMs: Long = 0L

    @Volatile
    private var cachedVideoResource: Map<String, String>? = null

    private inline fun <T> runSuspendCatching(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Result.failure(t)
    }

    // -------------------------------------------------------------------------
    // 1. TCL Honghu Account API (https://ch.account.tcl.com)
    // -------------------------------------------------------------------------

    suspend fun sendSmsVerifyCode(
        phone: String,
        validate: String,
        clientDeviceId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runSuspendCatching {
            val cleanPhone = normalizeChinaPhone(phone)
            val cleanValidate = validate.trim()
            require(isValidChinaPhone(cleanPhone)) { "请输入有效的 11 位手机号" }
            require(cleanValidate.isNotEmpty()) { "安全验证票据为空，请重新验证" }

            val payload = buildJsonObject {
                put("validate", cleanValidate)
                put("bindName", cleanPhone)
                put("bindType", 3) // AccountConstants.VerifyCodeBindType.PHONE
                put("sceneType", 2) // AccountConstants.VerifyCodeSceneType.LOGIN
                put("areaCode", "+86")
                put("language", "cn")
            }.toString()

            executeAccountRequestWithKeyRetry(
                method = "POST",
                pathAndQuery = "/identify/common/sendVerifyCodeWithNetEase",
                plainJsonBody = payload,
                authToken = null,
                clientDeviceId = clientDeviceId,
                encryptBody = true
            )
            Unit
        }
    }

    suspend fun loginWithSmsCode(
        phone: String,
        code: String,
        clientDeviceId: String
    ): Result<TclAccountSession> = withContext(Dispatchers.IO) {
        runSuspendCatching {
            val cleanPhone = normalizeChinaPhone(phone)
            val cleanCode = code.trim()
            require(isValidChinaPhone(cleanPhone)) { "请输入有效的 11 位手机号" }
            require(cleanCode.length in 4..8) { "请输入有效的短信验证码" }

            val payload = buildJsonObject {
                put("loginName", cleanPhone)
                put("code", cleanCode)
                put("countryCode", "CN")
                put("areaCode", "+86")
            }.toString()

            val respJson = executeAccountRequestWithKeyRetry(
                method = "POST",
                pathAndQuery = "/identify/quickLogin",
                plainJsonBody = payload,
                authToken = null,
                clientDeviceId = clientDeviceId,
                encryptBody = true
            )
            parseAccessInfoToSession(respJson, fallbackPhone = cleanPhone)
        }
    }

    suspend fun loginWithPassword(
        phone: String,
        password: String,
        clientDeviceId: String
    ): Result<TclAccountSession> = withContext(Dispatchers.IO) {
        runSuspendCatching {
            val cleanPhone = phone.trim()
            require(cleanPhone.isNotEmpty()) { "请输入手机号或账号" }
            require(password.isNotEmpty()) { "请输入密码" }

            val payload = buildJsonObject {
                put("loginName", cleanPhone)
                put("password", md5Hex(password))
                put("countryCode", "CN")
                put("areaCode", "+86")
            }.toString()

            val respJson = executeAccountRequestWithKeyRetry(
                method = "POST",
                pathAndQuery = "/identify/login",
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
        runSuspendCatching {
            require(session.refreshToken.isNotBlank()) { "当前凭证不含 refreshToken，请重新登录" }
            val payload = buildJsonObject {
                put("refreshToken", session.refreshToken)
            }.toString()

            val respJson = executeAccountRequestWithKeyRetry(
                method = "POST",
                pathAndQuery = "/auth/refreshToken",
                plainJsonBody = payload,
                authToken = null,
                clientDeviceId = clientDeviceId,
                encryptBody = true
            )
            val data = respJson.objOrNull("data") ?: error("刷新 Token 响应为空")
            val newToken = data.strOrNull("token").orEmpty()
            val newRefresh = data.strOrNull("refreshToken").orEmpty()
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
        runSuspendCatching {
            val respJson = executeAccountRequest(
                method = "GET",
                pathAndQuery = "/user/getUserInfo",
                plainJsonBody = null,
                authToken = session.token,
                clientDeviceId = clientDeviceId,
                encryptBody = false
            )
            val data = respJson.objOrNull("data") ?: error("用户信息响应为空")
            session.copy(
                accountId = data.strOrNull("accountId")?.takeIf { it.isNotBlank() } ?: session.accountId,
                nickname = data.strOrNull("nickname") ?: session.nickname,
                avatar = data.strOrNull("avatar") ?: session.avatar,
                phone = data.strOrNull("phone")?.takeIf { it.isNotBlank() } ?: session.phone
            )
        }
    }

    suspend fun logout(
        session: TclAccountSession,
        clientDeviceId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runSuspendCatching {
            executeAccountRequest(
                method = "POST",
                pathAndQuery = "/identify/account/logout",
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
        deviceModel: String,
        systemVersion: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runSuspendCatching {
            val body = buildJsonObject {
                put("model", "android")
                put("appVer", OFFICIAL_APP_VERSION)
                put("phoneModel", deviceModel.ifBlank { "Android" })
                put("sysVer", systemVersion.ifBlank { "Android 14" })
                put("equipmentId", clientDeviceId)
                put("huanId", session.accountId)
            }.toString()

            val extraHeaders = mapOf("TCL-Authorization" to session.token)
            executeTcastGatewayRequest(
                method = "POST",
                pathAndQuery = "/tcast/equipment/v1/reportEquipmentId",
                jsonBody = body,
                extraHeaders = extraHeaders,
                session = session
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
        runSuspendCatching {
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
        runSuspendCatching {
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
        runSuspendCatching {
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
        runSuspendCatching {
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
        runSuspendCatching {
            val param = mapOf("familyId" to familyId)
            val resp = executeFamilyPost("/tcast/family/v1/invitation", param, session, clientDeviceId, deviceModel)
            val data = resp.objOrNull("data") ?: error("服务端未返回邀请码")
            val code = data.strOrNull("code").orEmpty()
            require(code.isNotBlank()) { "邀请码为空" }
            CloudInviteCode(
                code = code,
                expiredIn = data.strOrNull("expiredIn").orEmpty(),
                webViewUrl = data.strOrNull("webViewUrl").orEmpty()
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
        runSuspendCatching {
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
        runSuspendCatching {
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
        runSuspendCatching {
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
        runSuspendCatching {
            val param = mapOf("deviceId" to tvDeviceId)
            val resp = executeFamilyPost("/tcast/family/v1/getSnapshot", param, session, clientDeviceId, deviceModel)
            val url = resp.strOrNull("data")?.trim().orEmpty()
            url.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        }
    }

    /**
     * actionType = "004": Remote VOD / video URL push playback.
     * Matches official DetailPageViewModel: requires valid player metadata from `/tcast/v1/videoresource`.
     */
    suspend fun remotePlayUrl(
        session: TclAccountSession,
        clientDeviceId: String,
        deviceModel: String,
        tvDeviceId: String,
        videoUrl: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runSuspendCatching {
            val cleanUrl = videoUrl.trim()
            require(
                (cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) &&
                    !cleanUrl.contains('"') && !cleanUrl.contains('\\') &&
                    !cleanUrl.contains('\n') && !cleanUrl.contains('\r')
            ) {
                "请输入合法的 http:// 或 https:// 视频地址"
            }

            val defaultPlayer = cachedVideoResource ?: fetchDefaultVideoResource(session)?.also {
                cachedVideoResource = it
            } ?: error("无法获取电视播放器映射配置 (/tcast/v1/videoresource)，请稍后重试")

            val sourceIdStr = defaultPlayer["sourceId"].orEmpty().ifBlank { "9" }
            val sourceIdNum = sourceIdStr.toIntOrNull() ?: 9

            val actionParamsStr = buildJsonObject {
                put("action", defaultPlayer["action"].orEmpty())
                put("apkURL", defaultPlayer["apkurl"].orEmpty())
                put("className", defaultPlayer["classname"].orEmpty())
                put("cmd", "224")
                put("link", cleanUrl)
                put("packageName", defaultPlayer["packgename"].orEmpty())
                put("playerName", defaultPlayer["playername"].orEmpty())
                put("runtype", defaultPlayer["runtype"].orEmpty())
                put("sourceId", sourceIdStr)
            }.toString()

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

    suspend fun downloadBytes(url: String, followRedirects: Boolean = true): Result<ByteArray> = withContext(Dispatchers.IO) {
        val connRef = java.util.concurrent.atomic.AtomicReference<HttpURLConnection?>(null)
        val cancelHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                runCatching { connRef.get()?.disconnect() }
            }
        }
        try {
            runSuspendCatching {
                val uri = URI.create(url.trim())
                if ((!uri.scheme.equals("http", ignoreCase = true) && !uri.scheme.equals("https", ignoreCase = true)) ||
                    uri.host.isNullOrBlank()
                ) {
                    error("无效的图片下载地址")
                }
                val conn = (uri.toURL().openConnection() as? HttpURLConnection
                    ?: error("不支持的下载连接协议")).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    instanceFollowRedirects = followRedirects
                    setRequestProperty("Cache-Control", "no-cache")
                }
                connRef.set(conn)
                val code = conn.responseCode
                if (code !in 200..299) {
                    error("下载图片失败 (HTTP $code)")
                }
                val contentLen = conn.contentLengthLong
                if (contentLen > MAX_DOWNLOAD_BYTES) {
                    error("图片体积超出限制 (${contentLen / (1024 * 1024)} MB)")
                }
                conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_DOWNLOAD_BYTES) {
                            error("图片体积超出 10 MB 限制")
                        }
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                }
            }
        } finally {
            cancelHandle.dispose()
            runCatching { connRef.getAndSet(null)?.disconnect() }
        }
    }

    // -------------------------------------------------------------------------
    // Internal HTTP, Encryption, and Double-Layer Signing Helpers
    // -------------------------------------------------------------------------

    private suspend fun fetchDefaultVideoResource(session: TclAccountSession): Map<String, String>? {
        val raw = executeTcastGatewayRequest(
            method = "GET",
            pathAndQuery = "/tcast/v1/videoresource",
            jsonBody = null,
            extraHeaders = emptyMap(),
            session = session
        )
        val obj = parseJsonObj(raw, "播放器映射接口")
        val errorCode = obj.strOrNull("errorcode").orEmpty()
        if (errorCode.isNotEmpty() && errorCode != "0") {
            val errMsg = obj.strOrNull("errormsg").orEmpty().ifBlank { "播放器映射接口异常 ($errorCode)" }
            if (isAuthFailure(errorCode, errMsg)) {
                throw CloudTokenExpiredException(errMsg)
            }
            error(errMsg)
        }
        val arr = obj.arrOrNull("data") ?: return null
        val parsed = arr.mapNotNull { el ->
            val item = el as? JsonObject ?: return@mapNotNull null
            mapOf(
                "sourceId" to item.strOrNull("sourceId").orEmpty(),
                "runtype" to item.strOrNull("runtype").orEmpty(),
                "playername" to item.strOrNull("playername").orEmpty(),
                "apkurl" to item.strOrNull("apkurl").orEmpty(),
                "packgename" to item.strOrNull("packgename").orEmpty(),
                "classname" to item.strOrNull("classname").orEmpty(),
                "action" to item.strOrNull("action").orEmpty()
            )
        }
        return parsed.firstOrNull { it["sourceId"] == "9" } ?: parsed.firstOrNull()
    }

    private suspend fun executeFamilyPost(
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
            extraHeaders = familyHeaders,
            session = session
        )

        val respObj = parseJsonObj(respRaw, "家庭远控接口")
        val errorCode = respObj.strOrNull("errorcode").orEmpty()
        // Matches official RemoteBindViewModel: null/empty or "0" means success
        if (errorCode.isNotEmpty() && errorCode != "0") {
            val errMsg = respObj.strOrNull("errormsg").orEmpty()
                .ifBlank { "业务接口异常 ($errorCode)" }
            if (isAuthFailure(errorCode, errMsg)) {
                throw CloudTokenExpiredException(errMsg)
            }
            error(errMsg)
        }
        return respObj
    }

    private suspend fun executeTcastGatewayRequest(
        method: String,
        pathAndQuery: String,
        jsonBody: String?,
        extraHeaders: Map<String, String>,
        session: TclAccountSession? = null
    ): String {
        val qIdx = pathAndQuery.indexOf('?')
        val path = if (qIdx >= 0) pathAndQuery.substring(0, qIdx) else pathAndQuery
        val query = if (qIdx >= 0) pathAndQuery.substring(qIdx + 1) else ""

        val headers = LinkedHashMap<String, String>()
        headers["Content-Type"] = "application/json"
        if (session != null && session.accountId.isNotBlank() && session.token.isNotBlank()) {
            headers["user-id"] = session.accountId
            headers["user-token"] = session.token
        }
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
            body = jsonBody,
            followRedirects = false
        )
        if (status == 401) {
            throw CloudTokenExpiredException("登录凭证已过期 (HTTP 401)")
        }
        if (status !in 200..299) {
            error("远控网关异常 (HTTP $status)")
        }
        return respBody
    }

    private class RsaDecryptRetryException(message: String) : Exception(message)

    private suspend fun executeAccountRequestWithKeyRetry(
        method: String,
        pathAndQuery: String,
        plainJsonBody: String?,
        authToken: String?,
        clientDeviceId: String,
        encryptBody: Boolean
    ): JsonObject {
        return try {
            executeAccountRequest(method, pathAndQuery, plainJsonBody, authToken, clientDeviceId, encryptBody)
        } catch (_: RsaDecryptRetryException) {
            invalidateRsaPublicKey()
            executeAccountRequest(method, pathAndQuery, plainJsonBody, authToken, clientDeviceId, encryptBody)
        }
    }

    private suspend fun executeAccountRequest(
        method: String,
        pathAndQuery: String,
        plainJsonBody: String?,
        authToken: String?,
        clientDeviceId: String,
        encryptBody: Boolean
    ): JsonObject {
        val qIdx = pathAndQuery.indexOf('?')
        val path = if (qIdx >= 0) pathAndQuery.substring(0, qIdx) else pathAndQuery
        val query = if (qIdx >= 0) pathAndQuery.substring(qIdx + 1) else ""

        var aesKey: String? = null
        var bodyToSend: String? = plainJsonBody
        var contentType = "application/json;charset=UTF-8"
        var encryptedSecretHeader: String? = null

        if (encryptBody && method == "POST" && !plainJsonBody.isNullOrEmpty()) {
            val pubKey = fetchOrGetRsaPublicKey()
            val generatedAesKey = generateRandomAesKey()
            val encryptedAes = rsaEncryptWithPublicKey(generatedAesKey, pubKey)
            val encryptedPayload = aesCbcEncrypt(plainJsonBody, generatedAesKey, ACCOUNT_AES_IV)
            require(encryptedPayload.isNotEmpty()) { "请求体加密失败，已中止发送" }
            aesKey = generatedAesKey
            encryptedSecretHeader = encryptedAes
            bodyToSend = encryptedPayload
            contentType = "application/encrypted-json;charset=UTF-8"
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
                encodedQuery = query,
                bodyStr = bodyToSend.orEmpty()
            )
        )
        headers["env"] = "android"
        headers["requestId"] = UUID.randomUUID().toString().replace("-", "")
        headers["version"] = ACCOUNT_SDK_VERSION
        headers["X-Tenant-ID"] = ACCOUNT_TENANT_ID
        headers["deviceId"] = clientDeviceId
        if (!authToken.isNullOrBlank()) {
            // Raw JWT without "Bearer " prefix
            headers["Authorization"] = authToken
        }

        val (status, rawResp) = sendHttp(
            method = method,
            fullUrl = "$ACCOUNT_BASE_URL$pathAndQuery",
            headers = headers,
            body = bodyToSend,
            followRedirects = false
        )

        var decodedResp = rawResp
        if (aesKey != null && rawResp.isNotBlank()) {
            val trimmedRaw = rawResp.trim()
            if (!trimmedRaw.startsWith("{") && !trimmedRaw.startsWith("<")) {
                val decrypted = runCatching { aesCbcDecrypt(trimmedRaw, aesKey, ACCOUNT_AES_IV) }.getOrNull()
                if (!decrypted.isNullOrBlank() && decrypted.trimStart().startsWith("{")) {
                    decodedResp = decrypted
                } else {
                    invalidateRsaPublicKey()
                    if (status in 200..299 && !path.contains("sendVerifyCode", ignoreCase = true)) {
                        throw RsaDecryptRetryException("账号接口加密响应解密失败，可能公钥已轮换")
                    }
                }
            }
        }

        val parsedErrorJson = if (decodedResp.trimStart().startsWith("{")) {
            runCatching { json.parseToJsonElement(decodedResp) as? JsonObject }.getOrNull()
        } else {
            null
        }

        if (status == 401) {
            val msg = parsedErrorJson?.strOrNull("message").orEmpty().ifBlank { "账号登录已过期 (HTTP 401)" }
            throw CloudTokenExpiredException(msg)
        }
        if (status !in 200..299) {
            val msg = parsedErrorJson?.strOrNull("message").orEmpty()
            if (msg.contains("decrypt", ignoreCase = true) || msg.contains("密钥") || msg.contains("解密")) {
                invalidateRsaPublicKey()
            }
            error(if (msg.isNotBlank()) "$msg (HTTP $status)" else "TCL 账号服务异常 (HTTP $status)")
        }

        val respObj = parsedErrorJson ?: parseJsonObj(decodedResp, "TCL 账号接口")
        val errorCode = respObj.strOrNull("errorCode").orEmpty()
        if (errorCode.isNotEmpty()) {
            val msg = respObj.strOrNull("message").orEmpty()
            if (errorCode == "NeedCheckValidated") {
                error("服务端触发安全滑块风控验证 (NeedCheckValidated)，建议切至「短信验证码」模式登录，或手动导入已有 Token")
            }
            val isRefreshOrValidateEndpoint = path.contains("refreshToken", ignoreCase = true) ||
                path.contains("sendVerifyCode", ignoreCase = true)
            if (errorCode == "401" ||
                errorCode.equals("TokenExpired", ignoreCase = true) ||
                errorCode.equals("InvalidToken", ignoreCase = true) ||
                (!isRefreshOrValidateEndpoint && isAuthFailure(errorCode, msg))
            ) {
                throw CloudTokenExpiredException(msg.ifBlank { "Token 已失效 ($errorCode)" })
            }
            if (msg.contains("decrypt", ignoreCase = true) || msg.contains("密钥") || msg.contains("解密")) {
                invalidateRsaPublicKey()
                if (!path.contains("sendVerifyCode", ignoreCase = true)) {
                    throw RsaDecryptRetryException(msg)
                }
            }
            error(msg.ifBlank { "账号接口返回错误 ($errorCode)" })
        }
        return respObj
    }

    private suspend fun invalidateRsaPublicKey() {
        publicKeyMutex.withLock {
            cachedRsaPublicKey = null
            cachedRsaPublicKeyAtMs = 0L
        }
    }

    private suspend fun fetchOrGetRsaPublicKey(): String {
        val now = System.currentTimeMillis()
        val cached = cachedRsaPublicKey
        if (cached != null && now - cachedRsaPublicKeyAtMs < PUBLIC_KEY_TTL_MS) {
            return cached
        }
        return publicKeyMutex.withLock {
            val inside = cachedRsaPublicKey
            if (inside != null && System.currentTimeMillis() - cachedRsaPublicKeyAtMs < PUBLIC_KEY_TTL_MS) {
                return@withLock inside
            }
            val (status, raw) = sendHttp(
                method = "GET",
                fullUrl = "$ACCOUNT_BASE_URL/multi/publicKey?type=RSA",
                headers = emptyMap(),
                body = null,
                followRedirects = false
            )
            if (status !in 200..299) {
                error("获取 TCL 加密公钥失败 (HTTP $status)")
            }
            val obj = parseJsonObj(raw, "公钥接口")
            val key = obj.objOrNull("data")?.strOrNull("publicKey").orEmpty().trim()
            require(key.isNotEmpty()) { "TCL 加密公钥为空" }
            cachedRsaPublicKey = key
            cachedRsaPublicKeyAtMs = System.currentTimeMillis()
            key
        }
    }

    private suspend fun sendHttp(
        method: String,
        fullUrl: String,
        headers: Map<String, String>,
        body: String?,
        followRedirects: Boolean
    ): Pair<Int, String> {
        val conn = (URI.create(fullUrl).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = followRedirects
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (method == "POST") {
                doOutput = true
                if (body.isNullOrEmpty()) {
                    setFixedLengthStreamingMode(0)
                }
            }
        }
        val cancelHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                runCatching { conn.disconnect() }
            }
        }
        return try {
            if (method == "POST") {
                val bytes = (body ?: "").toByteArray(Charsets.UTF_8)
                conn.outputStream.use { it.write(bytes) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { JvmTcastCore.readStreamLimited(it, MAX_API_RESPONSE_BYTES).toString(Charsets.UTF_8) }.orEmpty()
            code to text
        } finally {
            cancelHandle.dispose()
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
        val data = respObj.objOrNull("data") ?: error("登录响应中缺少 data 字段")
        val token = data.strOrNull("token").orEmpty()
        val refreshToken = data.strOrNull("refreshToken").orEmpty()
        val userInfo = data.objOrNull("userInfoResp")
        val accountId = userInfo?.strOrNull("accountId").orEmpty()
            .ifBlank { data.strOrNull("accountId").orEmpty() }
        require(token.isNotBlank() && accountId.isNotBlank()) { "登录成功但未获取到有效的 Token 或 AccountId" }
        return TclAccountSession(
            accountId = accountId,
            token = token,
            refreshToken = refreshToken,
            phone = userInfo?.strOrNull("phone")?.takeIf { it.isNotBlank() } ?: fallbackPhone,
            nickname = userInfo?.strOrNull("nickname").orEmpty(),
            avatar = userInfo?.strOrNull("avatar").orEmpty(),
            loginTimeMs = System.currentTimeMillis()
        )
    }

    private fun parseFamilyInfo(respObj: JsonObject): CloudFamilyInfo {
        val data = respObj.objOrNull("data") ?: return CloudFamilyInfo()
        val familyId = data.strOrNull("familyId").orEmpty()
        val name = data.strOrNull("name").orEmpty()

        val members = data.arrOrNull("members")?.mapNotNull { el ->
            val m = el as? JsonObject ?: return@mapNotNull null
            CloudFamilyMember(
                role = m.strOrNull("role").orEmpty(),
                huanId = m.strOrNull("huanId").orEmpty(),
                accountId = m.strOrNull("accountId").orEmpty(),
                name = m.strOrNull("name").orEmpty(),
                headPic = m.strOrNull("headPic").orEmpty()
            )
        }.orEmpty()

        val devices = data.arrOrNull("devices")?.mapNotNull { el ->
            val d = el as? JsonObject ?: return@mapNotNull null
            CloudTvDevice(
                did = d.strOrNull("did").orEmpty(),
                messageBoxUserId = d.strOrNull("messageBoxUserId").orEmpty(),
                deviceId = d.strOrNull("deviceId").orEmpty(),
                name = d.strOrNull("name").orEmpty(),
                clientType = d.strOrNull("clientType").orEmpty(),
                dnum = d.strOrNull("dnum").orEmpty(),
                familyId = d.strOrNull("familyId").orEmpty().ifBlank { familyId },
                functionCode = d.strOrNull("functionCode").orEmpty(),
                ip = d.strOrNull("ip").orEmpty(),
                status = d.strOrNull("status").orEmpty(),
                cp = d.strOrNull("cp").orEmpty()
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
        val lower = msg.lowercase(Locale.ROOT)
        return code == "401" ||
            lower.contains("重新登录") ||
            lower.contains("登录过期") ||
            lower.contains("登录已过期") ||
            lower.contains("登录失效") ||
            lower.contains("未登录") ||
            lower.contains("unauthorized") ||
            (lower.contains("token") && !lower.contains("refresh") && !lower.contains("validate"))
    }

    private fun parseJsonObj(raw: String, context: String): JsonObject {
        val parsed = runCatching { json.parseToJsonElement(raw) }.getOrNull()
        return parsed as? JsonObject ?: error("$context 响应格式异常")
    }

    private fun JsonObject.objOrNull(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.arrOrNull(key: String): JsonArray? = this[key] as? JsonArray

    private fun JsonObject.strOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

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
        val cleaned = encryptedBase64.replace(Regex("\\s+"), "")
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(iv.toByteArray(Charsets.UTF_8))
        )
        val decoded = Base64.decode(cleaned)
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
