package com.tcast.cmp.platform

import com.tcast.cmp.protocol.CryptoMode
import com.tcast.cmp.protocol.DiscoveryPacket
import com.tcast.cmp.protocol.GitHubReleaseInfo
import com.tcast.cmp.protocol.LocalApkItem
import com.tcast.cmp.protocol.TcastDevice
import com.tcast.cmp.protocol.TcastFraming
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.autohead.AutoHeadResponse
import io.ktor.server.plugins.partialcontent.PartialContent
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.util.cio.readChannel
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipFile
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread

/**
 * Shared JVM/Android low-level T-Cast networking, AES-128-CBC cipher,
 * APK manifest parser, and Ktor CIO APK HTTP server.
 */
object JvmTcastCore {
    private val LEGACY_AES_KEY = "tnscreentnscreen".toByteArray(Charsets.UTF_8)
    private val LEGACY_AES_IV = byteArrayOf(
        0x12, 0x34, 0x56, 0x78,
        0x90.toByte(), 0xAB.toByte(), 0xCD.toByte(), 0xEF.toByte(),
        0x12, 0x34, 0x56, 0x78,
        0x90.toByte(), 0xAB.toByte(), 0xCD.toByte(), 0xEF.toByte()
    )

    fun formatClockTime(millis: Long): String {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        return fmt.format(Date(millis))
    }

    private val excludedInterfacePrefixes = listOf(
        "utun", "tun", "tap", "ppp", "wg", "tailscale",
        "docker", "veth", "br-", "virbr", "vboxnet", "vmnet",
        "bridge", "awdl", "llw", "p2p", "rmnet", "ccmni", "lo"
    )

    private val excludedDisplayNameKeywords = listOf(
        "hyper-v", "wsl", "vmware", "virtualbox", "wintun",
        "wireguard", "tailscale", "tap-windows", "bluetooth",
        "clash", "zerotier", "hamachi", "loopback", "teredo"
    )

    private fun interfacePriority(name: String): Int {
        val lower = name.lowercase(Locale.ROOT)
        return when {
            lower.startsWith("wlan") || lower.startsWith("wlp") -> 0
            lower.startsWith("en") -> 1
            lower.startsWith("eth") || lower.startsWith("enp") -> 2
            else -> 3
        }
    }

    fun getLanNetworkInfo(): NetworkInfo {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val candidates = mutableListOf<Pair<Int, NetworkInfo>>()
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback || ni.isVirtual) continue
                val lowerName = ni.name.orEmpty().lowercase(Locale.ROOT)
                if (excludedInterfacePrefixes.any { lowerName.startsWith(it) }) continue
                val lowerDisplay = ni.displayName.orEmpty().lowercase(Locale.ROOT)
                if (excludedDisplayNameKeywords.any { lowerDisplay.contains(it) }) continue
                for (ifAddr in ni.interfaceAddresses) {
                    val addr = ifAddr.address
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        val ip = addr.hostAddress
                        val bcast = ifAddr.broadcast?.hostAddress ?: fallbackBroadcast(ip)
                        candidates.add(interfacePriority(lowerName) to NetworkInfo(localIp = ip, broadcastIp = bcast))
                    }
                }
            }
            candidates.minByOrNull { it.first }?.second ?: NetworkInfo(null, "255.255.255.255")
        }.getOrElse {
            NetworkInfo(null, "255.255.255.255")
        }
    }

    private fun fallbackBroadcast(localIp: String?): String {
        if (localIp == null) return "255.255.255.255"
        val parts = localIp.split(".")
        return if (parts.size == 4) "${parts[0]}.${parts[1]}.${parts[2]}.255" else "255.255.255.255"
    }

    fun legacyAesEncrypt(input: ByteArray): ByteArray? = runCatching {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(LEGACY_AES_KEY, "AES"), IvParameterSpec(LEGACY_AES_IV))
        cipher.doFinal(input)
    }.getOrNull()

    fun legacyAesDecrypt(input: ByteArray): ByteArray? = runCatching {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(LEGACY_AES_KEY, "AES"), IvParameterSpec(LEGACY_AES_IV))
        cipher.doFinal(input)
    }.getOrNull()

    fun startUdpDiscovery(
        networkInfo: NetworkInfo,
        onDeviceFound: (TcastDevice) -> Unit,
        onDeviceOffline: (String) -> Unit,
        onLog: (String) -> Unit,
        onStopCallback: (() -> Unit)? = null,
        networkInfoProvider: () -> NetworkInfo = { getLanNetworkInfo() }
    ): DiscoverySession {
        val running = AtomicBoolean(true)
        val socketRef = AtomicReference<DatagramSocket?>(null)

        val worker = thread(name = "TcastUdpDiscovery", isDaemon = true) {
            try {
                val buf = ByteArray(2048)
                var currentNetInfo = networkInfo
                var lastNetRefreshMs = System.currentTimeMillis()
                var lastErrorLogMs = 0L

                while (running.get()) {
                    var socket: DatagramSocket? = null
                    var boundLocalIp: String? = null
                    try {
                        // Prefer binding port 6537 with SO_REUSEADDR so passive TV BR_ENTRY / BR_EXIT broadcasts are received
                        socket = runCatching {
                            val s = DatagramSocket(null)
                            try {
                                s.reuseAddress = true
                                s.bind(InetSocketAddress(TcastFraming.UDP_DISCOVERY_PORT))
                                s
                            } catch (e: Throwable) {
                                runCatching { s.close() }
                                throw e
                            }
                        }.getOrElse {
                            val localIp = currentNetInfo.localIp
                            if (!localIp.isNullOrBlank()) {
                                runCatching {
                                    DatagramSocket(0, InetAddress.getByName(localIp)).also {
                                        boundLocalIp = localIp
                                    }
                                }.getOrElse { DatagramSocket() }
                            } else {
                                DatagramSocket()
                            }
                        }
                        socketRef.set(socket)
                        if (!running.get()) {
                            runCatching { socket.close() }
                            break
                        }
                        socket.broadcast = true
                        socket.soTimeout = 1000

                        var targetAddr = InetAddress.getByName(currentNetInfo.broadcastIp ?: "255.255.255.255")
                        var lastProbeMs = 0L
                        var consecutiveSendFailures = 0

                        while (running.get()) {
                            val now = System.currentTimeMillis()
                            if (now - lastNetRefreshMs >= 15_000L) {
                                val refreshed = runCatching { networkInfoProvider() }.getOrNull()
                                lastNetRefreshMs = now
                                if (refreshed != null) {
                                    val ipChangedOnBoundSocket = boundLocalIp != null && refreshed.localIp != boundLocalIp
                                    currentNetInfo = refreshed
                                    runCatching {
                                        targetAddr = InetAddress.getByName(refreshed.broadcastIp ?: "255.255.255.255")
                                    }
                                    if (ipChangedOnBoundSocket) {
                                        throw IOException("UDP 绑定接口 IP 已变更 ($boundLocalIp -> ${refreshed.localIp})")
                                    }
                                }
                            }
                            if (now - lastProbeMs >= 2500L) {
                                val probe = TcastFraming.buildDiscoveryProbe(now / 1000L, TcastFraming.IPMSG_BR_ENTRY)
                                val pkt = DatagramPacket(probe, probe.size, targetAddr, TcastFraming.UDP_DISCOVERY_PORT)
                                val sendRes = runCatching { socket.send(pkt) }
                                if (sendRes.isSuccess) {
                                    consecutiveSendFailures = 0
                                } else {
                                    // Refresh network info immediately; retry with refreshed directed broadcast first, then 255.255.255.255
                                    val prevTargetIp = targetAddr.hostAddress
                                    val refreshed = runCatching { networkInfoProvider() }.getOrNull()
                                    if (refreshed != null) {
                                        val ipChangedOnBoundSocket = boundLocalIp != null && refreshed.localIp != boundLocalIp
                                        currentNetInfo = refreshed
                                        lastNetRefreshMs = now
                                        runCatching {
                                            targetAddr = InetAddress.getByName(refreshed.broadcastIp ?: "255.255.255.255")
                                        }
                                        if (ipChangedOnBoundSocket) {
                                            throw IOException("UDP 绑定接口 IP 已变更 ($boundLocalIp -> ${refreshed.localIp})")
                                        }
                                    }
                                    var retrySucceeded = false
                                    if (targetAddr.hostAddress != prevTargetIp) {
                                        val newDirectedPkt = DatagramPacket(probe, probe.size, targetAddr, TcastFraming.UDP_DISCOVERY_PORT)
                                        retrySucceeded = runCatching { socket.send(newDirectedPkt) }.isSuccess
                                    }
                                    if (!retrySucceeded && targetAddr.hostAddress != "255.255.255.255") {
                                        val fallbackAddr = InetAddress.getByName("255.255.255.255")
                                        val fallbackPkt = DatagramPacket(probe, probe.size, fallbackAddr, TcastFraming.UDP_DISCOVERY_PORT)
                                        retrySucceeded = runCatching { socket.send(fallbackPkt) }.isSuccess
                                    }
                                    if (retrySucceeded) {
                                        consecutiveSendFailures = 0
                                    } else {
                                        consecutiveSendFailures++
                                        if (now - lastErrorLogMs >= 15_000L) {
                                            lastErrorLogMs = now
                                            onLog("UDP 广播发送异常: ${sendRes.exceptionOrNull()?.message}")
                                        }
                                        if (consecutiveSendFailures >= 3) {
                                            throw IOException("UDP 广播连续失败 $consecutiveSendFailures 次，重建监听 Socket")
                                        }
                                    }
                                }
                                lastProbeMs = now
                            }
                            try {
                                val recv = DatagramPacket(buf, buf.size)
                                socket.receive(recv)
                                if (!running.get()) break
                                val text = String(recv.data, recv.offset, recv.length, Charsets.UTF_8)
                                val sourceIp = recv.address.hostAddress.orEmpty()
                                when (val parsed = TcastFraming.parseDiscoveryPacket(text, sourceIp, System.currentTimeMillis())) {
                                    is DiscoveryPacket.Online -> {
                                        if (!running.get()) break
                                        if (parsed.needsAnsEntryReply) {
                                            // Mirror libtcast.so Broadcast::discoveryDevices: reply unicast IPMSG_ANSENTRY (3)
                                            val ans = TcastFraming.buildDiscoveryProbe(
                                                System.currentTimeMillis() / 1000L,
                                                TcastFraming.IPMSG_ANSENTRY
                                            )
                                            val replyPkt = DatagramPacket(ans, ans.size, recv.address, recv.port)
                                            runCatching { socket.send(replyPkt) }
                                        }
                                        onDeviceFound(parsed.device)
                                    }
                                    is DiscoveryPacket.Offline -> if (running.get()) onDeviceOffline(parsed.ip)
                                    null -> Unit
                                }
                            } catch (_: SocketTimeoutException) {
                                // continue polling until stopped
                            }
                        }
                    } catch (e: Exception) {
                        if (!running.get()) break
                        val now = System.currentTimeMillis()
                        if (now - lastErrorLogMs >= 15_000L) {
                            lastErrorLogMs = now
                            onLog("UDP 扫描监听波动，2 秒后自动重建: ${e.message ?: e::class.simpleName}")
                        }
                        runCatching { socket?.close() }
                        socketRef.compareAndSet(socket, null)
                        try {
                            Thread.sleep(2_000L)
                        } catch (_: InterruptedException) {
                            if (!running.get()) break
                        }
                        runCatching { networkInfoProvider() }.getOrNull()?.let {
                            currentNetInfo = it
                            lastNetRefreshMs = System.currentTimeMillis()
                        }
                    } finally {
                        runCatching { socket?.close() }
                        socketRef.compareAndSet(socket, null)
                    }
                }
            } finally {
                runCatching { socketRef.getAndSet(null)?.close() }
                runCatching { onStopCallback?.invoke() }
            }
        }

        return object : DiscoverySession {
            override fun stop() {
                if (running.getAndSet(false)) {
                    runCatching { socketRef.getAndSet(null)?.close() }
                    worker.interrupt()
                }
            }
        }
    }

    internal inline fun <T> runSuspendCatching(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Result.failure(t)
    }

    suspend fun connectTcp(
        ip: String,
        port: Int,
        onMessage: (String) -> Unit,
        onDisconnected: (String) -> Unit,
        onLog: (String) -> Unit,
        connectTimeoutMs: Int = 5000
    ): Result<TcpSession> = withContext(Dispatchers.IO) {
        val socket = Socket()
        val cancelHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                runCatching { socket.close() }
            }
        }
        try {
            runSuspendCatching {
                socket.tcpNoDelay = true
                socket.keepAlive = true
                socket.connect(InetSocketAddress(ip, port), connectTimeoutMs.coerceAtLeast(300))
                // Detach connect-phase cancel hook before creating reader thread so cancellation races cannot fire spurious onDisconnected
                cancelHandle.dispose()
                if (!currentCoroutineContext().isActive) {
                    runCatching { socket.close() }
                    throw CancellationException("TCP 连接已取消")
                }

                val closed = AtomicBoolean(false)
                val cryptoModeRef = AtomicReference(CryptoMode.Plain)
                val sendLock = Any()
                val outStream = socket.getOutputStream()
                val inStream = DataInputStream(socket.getInputStream())
                val readerRef = AtomicReference<Thread?>(null)

                val session = object : TcpSession {
                    override fun setCryptoMode(mode: CryptoMode) {
                        cryptoModeRef.set(mode)
                    }

                    override suspend fun sendCommand(rawCommand: String, encrypt: Boolean): Result<Unit> =
                        withContext(Dispatchers.IO) {
                            runSuspendCatching {
                                if (closed.get()) error("Socket 已关闭")
                                val rawBytes = rawCommand.toByteArray(Charsets.UTF_8)
                                val payload = if (encrypt) {
                                    legacyAesEncrypt(rawBytes)
                                        ?: error("AES-128-CBC 帧加密失败，已中止发送")
                                } else {
                                    rawBytes
                                }
                                if (payload.size > TcastFraming.MAX_PAYLOAD_SIZE) {
                                    error("加密后协议帧超出上限 (${payload.size} > ${TcastFraming.MAX_PAYLOAD_SIZE})")
                                }
                                val frame = TcastFraming.encodeFrame(payload)
                                synchronized(sendLock) {
                                    outStream.write(frame)
                                    outStream.flush()
                                }
                            }
                        }

                    override fun close() {
                        if (!closed.getAndSet(true)) {
                            runCatching { socket.close() }
                            readerRef.get()?.interrupt()
                            onLog("TCP Socket 已关闭 ($ip:$port)")
                        }
                    }
                }

                val reader = thread(name = "TcastTcpRecv-$ip", isDaemon = true) {
                    try {
                        val header = ByteArray(4)
                        while (!closed.get()) {
                            inStream.readFully(header)
                            val len = TcastFraming.decodeLength(header)
                            if (len <= 0 || len > 1024 * 1024) {
                                throw EOFException("非法协议帧长度: $len")
                            }
                            val payload = ByteArray(len)
                            inStream.readFully(payload)
                            val decoded = decodePayload(payload, cryptoModeRef.get())
                            onMessage(decoded)
                        }
                    } catch (e: Exception) {
                        if (!closed.getAndSet(true)) {
                            runCatching { socket.close() }
                            onDisconnected(e.message ?: "远端关闭连接")
                        }
                    }
                }
                readerRef.set(reader)
                session
            }.onFailure {
                runCatching { socket.close() }
            }
        } finally {
            cancelHandle.dispose()
        }
    }

    /**
     * Exact match with libtcast.so TcpSocket::recvTcpData (0x37b2c):
     * - When negotiated mode is LegacyAes: try AES decrypt first and validate via isValidProtocolData;
     *   if that fails, fall back to raw plaintext if valid.
     * - When negotiated mode is Plain: check isValidProtocolData on raw bytes first;
     *   if not valid, fall back to AES decrypt.
     */
    private fun decodePayload(payload: ByteArray, mode: CryptoMode): String {
        if (mode == CryptoMode.LegacyAes) {
            val decrypted = legacyAesDecrypt(payload)
            if (decrypted != null && TcastFraming.isValidProtocolData(decrypted)) {
                return decrypted.toString(Charsets.UTF_8)
            }
            if (TcastFraming.isValidProtocolData(payload)) {
                return payload.toString(Charsets.UTF_8)
            }
            if (decrypted != null) {
                return decrypted.toString(Charsets.UTF_8)
            }
            return payload.toString(Charsets.UTF_8)
        } else {
            if (TcastFraming.isValidProtocolData(payload)) {
                return payload.toString(Charsets.UTF_8)
            }
            val decrypted = legacyAesDecrypt(payload)
            if (decrypted != null && TcastFraming.isValidProtocolData(decrypted)) {
                return decrypted.toString(Charsets.UTF_8)
            }
            return payload.toString(Charsets.UTF_8)
        }
    }

    fun buildLocalApkItem(
        file: File,
        packageNameOverride: String? = null,
        appNameOverride: String? = null,
        md5Override: String? = null
    ): LocalApkItem {
        val md5 = md5Override?.takeIf { it.isNotBlank() } ?: computeMd5(file)
        val baseName = file.name.replace(Regex("\\.apk$", RegexOption.IGNORE_CASE), "")
        val resolvedPkg = packageNameOverride?.takeIf { it.isNotBlank() }
            ?: ApkManifestParser.extractPackageName(file)
            ?: inferPackageName(baseName)
        val resolvedAppName = appNameOverride?.takeIf { it.isNotBlank() } ?: baseName
        return LocalApkItem(
            id = "$md5-${file.length()}",
            fileName = file.name,
            appName = resolvedAppName,
            packageName = resolvedPkg,
            filePath = file.absolutePath,
            sizeBytes = file.length(),
            md5 = md5
        )
    }

    fun isValidApkFile(file: File): Boolean = runCatching {
        ZipFile(file).use { it.getEntry("AndroidManifest.xml") != null }
    }.getOrDefault(false)

    private fun inferPackageName(baseName: String): String {
        val sanitized = baseName.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9._]"), "")
            .trim('.')
        if (sanitized.isEmpty()) return "com.local.apk.app"
        return if (sanitized.contains(".")) sanitized else "com.local.apk.$sanitized"
    }

    private fun computeMd5(file: File): String {
        val digest = MessageDigest.getInstance("MD5")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(8192)
            while (true) {
                val read = fis.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private val githubJson = Json { ignoreUnknownKeys = true }

    suspend fun fetchLatestGitHubRelease(
        repoSlug: String,
        currentVersion: String,
        isAndroid: Boolean
    ): Result<GitHubReleaseInfo?> = withContext(Dispatchers.IO) {
        runSuspendCatching {
            val latestResp = requestGitHubApi(
                url = "https://api.github.com/repos/$repoSlug/releases/latest",
                currentVersion = currentVersion
            )
            val releaseObj: JsonObject? = when (latestResp.first) {
                200 -> githubJson.parseToJsonElement(latestResp.second).jsonObject
                404 -> {
                    val listResp = requestGitHubApi(
                        url = "https://api.github.com/repos/$repoSlug/releases?per_page=1",
                        currentVersion = currentVersion
                    )
                    when (listResp.first) {
                        200 -> {
                            val arr = githubJson.parseToJsonElement(listResp.second) as? JsonArray
                            arr?.firstOrNull()?.jsonObject
                        }
                        404 -> null
                        else -> error(formatGitHubHttpError(listResp.first, listResp.second))
                    }
                }
                else -> error(formatGitHubHttpError(latestResp.first, latestResp.second))
            }

            if (releaseObj == null) return@runSuspendCatching null

            val tagName = releaseObj["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            val versionName = tagName.removePrefix("v").removePrefix("V").ifBlank { tagName }
            val title = releaseObj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: tagName.ifBlank { "最新发行版" }
            val body = releaseObj["body"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            val publishedRaw = releaseObj["published_at"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val publishedAt = publishedRaw.substringBefore("T").ifBlank { publishedRaw }
            val htmlUrl = releaseObj["html_url"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?: "https://github.com/$repoSlug/releases"

            val assets = (releaseObj["assets"] as? JsonArray)
                ?.mapNotNull { el ->
                    val obj = el as? JsonObject ?: return@mapNotNull null
                    val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val dlUrl = obj["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val size = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L
                    if (name.isNotBlank() && dlUrl.isNotBlank()) Triple(name, dlUrl, size) else null
                }
                .orEmpty()

            val matchedAsset = selectPlatformAsset(assets, isAndroid)
            val sha256Asset = assets.firstOrNull { it.first.equals("SHA256SUMS.txt", ignoreCase = true) }

            GitHubReleaseInfo(
                tagName = tagName.ifBlank { "v$versionName" },
                versionName = versionName,
                title = title,
                releaseNotes = body,
                publishedAt = publishedAt,
                htmlUrl = htmlUrl,
                downloadUrl = matchedAsset?.second ?: htmlUrl,
                assetName = matchedAsset?.first.orEmpty(),
                assetSizeBytes = matchedAsset?.third ?: 0L,
                sha256Url = sha256Asset?.second.orEmpty()
            )
        }
    }

    private const val MAX_UPDATE_APK_BYTES = 256L * 1024L * 1024L
    private const val MAX_UPDATE_REDIRECTS = 6

    suspend fun downloadApkUpdate(
        targetDir: File,
        downloadUrl: String,
        fileName: String,
        expectedSizeBytes: Long,
        sha256Url: String,
        currentVersion: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        onVerifying: () -> Unit = {}
    ): Result<String> = withContext(Dispatchers.IO) {
        val activeConnRef = AtomicReference<HttpURLConnection?>(null)
        val cancelHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                runCatching { activeConnRef.get()?.disconnect() }
            }
        }
        var partFile: File? = null
        try {
            val cleanUrl = downloadUrl.trim()
            if (!cleanUrl.startsWith("https://", ignoreCase = true)) {
                return@withContext Result.failure(IllegalArgumentException("仅支持通过 HTTPS 下载应用更新包"))
            }
            if (!targetDir.exists()) {
                targetDir.mkdirs()
            }
            val safeName = File(fileName.trim()).name
                .replace(Regex("[/\\\\:*?\"<>|]"), "_")
                .ifBlank { "TcastDeck-update.apk" }
                .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }

            val tmpFile = File(targetDir, "${UUID.randomUUID()}_$safeName.part")
            partFile = tmpFile

            val coroutineJob = currentCoroutineContext().job
            val conn = openHttpsWithRedirects(
                initialUrl = cleanUrl,
                currentVersion = currentVersion,
                connectTimeoutMs = 15_000,
                readTimeoutMs = 30_000,
                activeConnRef = activeConnRef,
                isCancelled = { !coroutineJob.isActive }
            )
            val actualSha256: String
            var downloaded = 0L
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    error("下载安装包失败 (HTTP $code)")
                }
                val serverContentLen = conn.contentLengthLong
                val contentLen = serverContentLen.takeIf { it > 0L } ?: expectedSizeBytes.coerceAtLeast(0L)
                if (contentLen > MAX_UPDATE_APK_BYTES) {
                    error("安装包大小超过 256MB 安全上限")
                }
                val digest = MessageDigest.getInstance("SHA-256")
                var lastReportAt = 0L
                var lastReportPercent = -1
                onProgress(0L, contentLen)

                conn.inputStream.use { input ->
                    tmpFile.outputStream().use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            if (!currentCoroutineContext().isActive) {
                                throw CancellationException("已取消更新下载")
                            }
                            val read = input.read(buf)
                            if (read <= 0) break
                            downloaded += read
                            if (downloaded > MAX_UPDATE_APK_BYTES) {
                                error("安装包大小超过 256MB 安全上限")
                            }
                            output.write(buf, 0, read)
                            digest.update(buf, 0, read)

                            val now = System.currentTimeMillis()
                            val pct = if (contentLen > 0L) ((downloaded * 100L) / contentLen).toInt().coerceIn(0, 100) else -1
                            if (now - lastReportAt >= 120L || (pct >= 0 && pct != lastReportPercent)) {
                                lastReportAt = now
                                lastReportPercent = pct
                                val reportedTotal = if (contentLen > 0L) maxOf(contentLen, downloaded) else 0L
                                onProgress(downloaded, reportedTotal)
                            }
                        }
                    }
                }
                if (downloaded <= 0L) {
                    error("下载的安装包为空")
                }
                if (serverContentLen > 0L && downloaded != serverContentLen) {
                    error("安装包下载不完整（已下载 $downloaded / 预期 $serverContentLen 字节），请重试")
                }
                onProgress(downloaded, downloaded)
                actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            } finally {
                activeConnRef.set(null)
                runCatching { conn.disconnect() }
            }

            if (!currentCoroutineContext().isActive) {
                throw CancellationException("已取消更新下载")
            }

            onVerifying()

            if (!isValidApkFile(tmpFile)) {
                error("下载的文件不是有效的 APK 安装包")
            }

            val cleanShaUrl = sha256Url.trim()
            if (cleanShaUrl.startsWith("https://", ignoreCase = true) && fileName.isNotBlank()) {
                val expectedSha = fetchExpectedSha256(
                    sha256Url = cleanShaUrl,
                    assetName = fileName,
                    currentVersion = currentVersion,
                    activeConnRef = activeConnRef,
                    isCancelled = { !coroutineJob.isActive }
                )
                if (!currentCoroutineContext().isActive) {
                    throw CancellationException("已取消更新下载")
                }
                if (expectedSha == null) {
                    error("无法拉取或匹配安装包 SHA-256 校验值，已拒绝安装，请稍后重试")
                }
                if (!expectedSha.equals(actualSha256, ignoreCase = true)) {
                    error("安装包 SHA-256 校验失败，文件可能已损坏，请重试")
                }
            }

            if (!currentCoroutineContext().isActive) {
                throw CancellationException("已取消更新下载")
            }

            val finalFile = File(targetDir, safeName)
            if (finalFile.exists()) {
                finalFile.delete()
            }
            if (!tmpFile.renameTo(finalFile)) {
                tmpFile.copyTo(finalFile, overwrite = true)
                tmpFile.delete()
            }
            partFile = null

            // Remove stale previous APKs / stray .part files to keep cache tidy
            targetDir.listFiles()?.forEach { f ->
                if (f.name != finalFile.name) {
                    runCatching { f.delete() }
                }
            }

            Result.success(finalFile.absolutePath)
        } catch (ce: CancellationException) {
            runCatching { partFile?.delete() }
            throw ce
        } catch (t: Throwable) {
            runCatching { partFile?.delete() }
            Result.failure(t)
        } finally {
            activeConnRef.set(null)
            cancelHandle.dispose()
        }
    }

    /**
     * Sends standard 102-byte Wake-on-LAN / WoWLAN Magic Packets (6x 0xFF + 16x MAC)
     * across subnet broadcast, limited broadcast (255.255.255.255), and optional target unicast IP.
     */
    suspend fun sendWakeOnLan(
        macAddress: String,
        targetIp: String?,
        broadcastIp: String?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runSuspendCatching {
            val macBytes = parseMacBytes(macAddress)
                ?: error("无效的电视 MAC 地址：$macAddress")
            val packet = ByteArray(6 + 16 * 6)
            for (i in 0 until 6) packet[i] = 0xFF.toByte()
            for (rep in 0 until 16) {
                macBytes.copyInto(packet, destinationOffset = 6 + rep * 6)
            }

            val targets = linkedSetOf<Pair<String, Int>>()
            val cleanBroadcast = broadcastIp?.trim().orEmpty()
            if (isValidIpv4Address(cleanBroadcast)) {
                targets.add(cleanBroadcast to 9)
                targets.add(cleanBroadcast to 7)
            }
            targets.add("255.255.255.255" to 9)
            targets.add("255.255.255.255" to 7)
            val cleanTargetIp = targetIp?.trim().orEmpty()
            if (isValidIpv4Address(cleanTargetIp)) {
                targets.add(cleanTargetIp to 9)
            }

            var sentCount = 0
            DatagramSocket().use { socket ->
                socket.broadcast = true
                repeat(2) { round ->
                    if (!currentCoroutineContext().isActive) {
                        throw CancellationException("已取消网络唤醒")
                    }
                    for ((host, port) in targets) {
                        val ok = runCatching {
                            val addr = InetAddress.getByName(host)
                            socket.send(DatagramPacket(packet, packet.size, addr, port))
                            true
                        }.getOrDefault(false)
                        if (ok) sentCount++
                    }
                    if (round == 0) {
                        kotlinx.coroutines.delay(120L)
                    }
                }
            }
            if (sentCount == 0) {
                error("无法向局域网发送唤醒魔术包，请检查 Wi-Fi 连接")
            }
            Unit
        }
    }

    private fun parseMacBytes(raw: String): ByteArray? {
        val hex = raw.trim().replace(":", "").replace("-", "").replace(".", "")
        if (hex.length != 12 || !hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            return null
        }
        val bytes = ByteArray(6) { idx ->
            hex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
        }
        if (bytes.all { it == 0.toByte() } || bytes.all { it == 0xFF.toByte() }) {
            return null
        }
        return bytes
    }

    private fun isValidIpv4Address(ip: String): Boolean {
        val parts = ip.split(".")
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all { it.isDigit() } &&
                (part.toIntOrNull()?.let { it in 0..255 } == true)
        }
    }

    private fun openHttpsWithRedirects(
        initialUrl: String,
        currentVersion: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        activeConnRef: AtomicReference<HttpURLConnection?>,
        isCancelled: () -> Boolean = { false }
    ): HttpURLConnection {
        var currentUrl = initialUrl
        for (hop in 0..MAX_UPDATE_REDIRECTS) {
            if (isCancelled()) {
                throw CancellationException("已取消更新下载")
            }
            val uri = URI.create(currentUrl)
            if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank()) {
                error("拒绝不安全的非 HTTPS 下载地址")
            }
            val conn = (uri.toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "TcastDeck/$currentVersion")
                setRequestProperty("Accept", "application/octet-stream, */*")
            }
            activeConnRef.set(conn)
            val code = conn.responseCode
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val location = conn.getHeaderField("Location").orEmpty().trim()
                activeConnRef.set(null)
                runCatching { conn.disconnect() }
                if (location.isEmpty()) {
                    error("下载重定向缺少目标地址 (HTTP $code)")
                }
                if (hop == MAX_UPDATE_REDIRECTS) {
                    error("下载重定向次数过多")
                }
                currentUrl = uri.resolve(location).toASCIIString()
                continue
            }
            return conn
        }
        error("下载重定向异常")
    }

    private fun fetchExpectedSha256(
        sha256Url: String,
        assetName: String,
        currentVersion: String,
        activeConnRef: AtomicReference<HttpURLConnection?>,
        isCancelled: () -> Boolean = { false }
    ): String? {
        if (isCancelled()) throw CancellationException("已取消更新下载")
        return try {
            val conn = openHttpsWithRedirects(
                initialUrl = sha256Url,
                currentVersion = currentVersion,
                connectTimeoutMs = 6_000,
                readTimeoutMs = 8_000,
                activeConnRef = activeConnRef,
                isCancelled = isCancelled
            )
            try {
                if (conn.responseCode !in 200..299) return null
                val text = conn.inputStream.use { readStreamLimited(it, 256 * 1024).toString(Charsets.UTF_8) }
                val targetBase = File(assetName).name
                val lineRegex = Regex("""^\s*([0-9a-fA-F]{64})\s+\*?(.+?)\s*$""")
                text.lineSequence().firstNotNullOfOrNull { line ->
                    val match = lineRegex.matchEntire(line) ?: return@firstNotNullOfOrNull null
                    val nameInFile = File(match.groupValues[2].trim()).name
                    if (nameInFile.equals(targetBase, ignoreCase = true)) match.groupValues[1].lowercase(Locale.ROOT) else null
                }
            } finally {
                activeConnRef.set(null)
                runCatching { conn.disconnect() }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            if (isCancelled()) throw CancellationException("已取消更新下载")
            null
        }
    }

    private fun requestGitHubApi(url: String, currentVersion: String): Pair<Int, String> {
        val conn = (URI.create(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "TcastDeck/$currentVersion")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.use { readStreamLimited(it, 2 * 1024 * 1024).toString(Charsets.UTF_8) }.orEmpty()
            code to body
        } finally {
            conn.disconnect()
        }
    }

    internal fun readStreamLimited(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            val allowed = (maxBytes - total).coerceAtLeast(0)
            if (allowed == 0) break
            val toWrite = minOf(read, allowed)
            out.write(buf, 0, toWrite)
            total += toWrite
            if (total >= maxBytes) break
        }
        return out.toByteArray()
    }

    private fun formatGitHubHttpError(code: Int, body: String): String {
        return when {
            code == 403 && body.contains("rate limit", ignoreCase = true) ->
                "GitHub API 访问频率受限，请稍后再试"
            code == 403 -> "GitHub API 拒绝访问 (HTTP 403)"
            code >= 500 -> "GitHub 服务暂时不可用 (HTTP $code)"
            else -> "检查更新失败 (HTTP $code)"
        }
    }

    private fun selectPlatformAsset(
        assets: List<Triple<String, String, Long>>,
        isAndroid: Boolean
    ): Triple<String, String, Long>? {
        if (assets.isEmpty()) return null
        if (isAndroid) {
            return assets.firstOrNull { it.first.endsWith("-release.apk", ignoreCase = true) }
                ?: assets.firstOrNull { it.first.endsWith(".apk", ignoreCase = true) }
        }
        val os = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT)
        val arch = System.getProperty("os.arch").orEmpty().lowercase(Locale.ROOT)
        val isArm = arch.contains("aarch64") || arch.contains("arm")
        val targetExt = when {
            os.contains("mac") -> ".dmg"
            os.contains("win") -> ".msi"
            else -> ".deb"
        }
        val extMatches = assets.filter { it.first.endsWith(targetExt, ignoreCase = true) }
        if (extMatches.isEmpty()) return null

        // Match CPU architecture strictly when asset names specify an architecture token
        val archMatched = extMatches.firstOrNull { (name, _, _) ->
            val lower = name.lowercase(Locale.ROOT)
            val mentionsArm = lower.contains("arm64") || lower.contains("aarch64")
            val mentionsX64 = lower.contains("x64") || lower.contains("x86_64") || lower.contains("amd64")
            when {
                isArm && mentionsArm -> true
                !isArm && mentionsX64 -> true
                !mentionsArm && !mentionsX64 -> true
                else -> false
            }
        }
        return archMatched
    }
}

/**
 * Lightweight pure-JVM binary AndroidManifest.xml (AXML) parser to extract
 * the real `package` attribute from any APK file on Desktop/JVM without Android SDK.
 */
internal object ApkManifestParser {
    private const val CHUNK_XML = 0x0003
    private const val CHUNK_STRING_POOL = 0x0001
    private const val CHUNK_START_ELEMENT = 0x0102
    private const val TYPE_STRING = 0x03
    private const val MAX_MANIFEST_BYTES = 4 * 1024 * 1024

    fun extractPackageName(apkFile: File): String? = runCatching {
        ZipFile(apkFile).use { zip ->
            val entry = zip.getEntry("AndroidManifest.xml") ?: return null
            if (entry.size > MAX_MANIFEST_BYTES) return null
            val bytes = zip.getInputStream(entry).use { JvmTcastCore.readStreamLimited(it, MAX_MANIFEST_BYTES) }
            parsePackageFromAxml(bytes)
        }
    }.getOrNull()

    private fun parsePackageFromAxml(data: ByteArray): String? {
        if (data.size < 8) return null
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val rootType = buf.short.toInt() and 0xFFFF
        val rootHeaderSize = buf.short.toInt() and 0xFFFF
        if (rootType != CHUNK_XML || rootHeaderSize < 8 || rootHeaderSize > data.size) return null

        var offset = rootHeaderSize
        var strings: List<String> = emptyList()

        while (offset <= data.size - 8) {
            val chunkType = buf.getShort(offset).toInt() and 0xFFFF
            val headerSize = buf.getShort(offset + 2).toInt() and 0xFFFF
            val chunkSize = buf.getInt(offset + 4)
            if (chunkSize < 8 || chunkSize > data.size - offset || headerSize < 8 || headerSize > chunkSize) break
            val chunkEnd = offset + chunkSize

            when (chunkType) {
                CHUNK_STRING_POOL -> {
                    strings = parseStringPool(data, offset, headerSize, chunkSize)
                }
                CHUNK_START_ELEMENT -> {
                    val extBase = offset + headerSize
                    if (strings.isNotEmpty() && extBase <= chunkEnd - 20) {
                        val nameIdx = buf.getInt(extBase + 4)
                        val elemName = strings.getOrNull(nameIdx)
                        if (elemName == "manifest") {
                            val attrStart = buf.getShort(extBase + 8).toInt() and 0xFFFF
                            val attrSize = buf.getShort(extBase + 10).toInt() and 0xFFFF
                            val attrCount = buf.getShort(extBase + 12).toInt() and 0xFFFF
                            val attrsBase = extBase.toLong() + attrStart.toLong()
                            if (attrSize >= 20 && attrsBase >= extBase.toLong()) {
                                for (i in 0 until attrCount) {
                                    val aOffLong = attrsBase + i.toLong() * attrSize.toLong()
                                    if (aOffLong < 0L || aOffLong > chunkEnd.toLong() - 20L) break
                                    val aOff = aOffLong.toInt()
                                    val nsIdx = buf.getInt(aOff)
                                    if (nsIdx != -1) continue
                                    val attrNameIdx = buf.getInt(aOff + 4)
                                    val rawValIdx = buf.getInt(aOff + 8)
                                    val valType = buf.get(aOff + 15).toInt() and 0xFF
                                    val valData = buf.getInt(aOff + 16)
                                    if (strings.getOrNull(attrNameIdx) == "package") {
                                        if (rawValIdx >= 0 && rawValIdx < strings.size) {
                                            return strings[rawValIdx]
                                        }
                                        if (valType == TYPE_STRING && valData >= 0 && valData < strings.size) {
                                            return strings[valData]
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            offset = chunkEnd
        }
        return null
    }

    private fun parseStringPool(data: ByteArray, chunkOffset: Int, headerSize: Int, chunkSize: Int): List<String> {
        if (headerSize < 28 || chunkSize < headerSize) return emptyList()
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val chunkEnd = chunkOffset + chunkSize
        val rawStringCount = buf.getInt(chunkOffset + 8)
        val flags = buf.getInt(chunkOffset + 16)
        val stringsStart = buf.getInt(chunkOffset + 20)
        if (stringsStart < headerSize || stringsStart > chunkSize) return emptyList()

        val maxPossibleStrings = ((stringsStart - headerSize) / 4).coerceAtLeast(0)
        val stringCount = rawStringCount.coerceIn(0, maxPossibleStrings)
        val isUtf8 = (flags and (1 shl 8)) != 0
        val offsetsBase = chunkOffset + headerSize
        val dataBase = chunkOffset + stringsStart
        val result = ArrayList<String>(stringCount)

        for (i in 0 until stringCount) {
            val offsetSlot = offsetsBase + i * 4
            if (offsetSlot > chunkEnd - 4) break
            val strRelOffset = buf.getInt(offsetSlot)
            if (strRelOffset < 0 || strRelOffset > chunkEnd - dataBase) {
                result.add("")
                continue
            }
            var pos = dataBase + strRelOffset
            if (pos < dataBase || pos >= chunkEnd) {
                result.add("")
                continue
            }
            if (isUtf8) {
                val first = data[pos].toInt() and 0xFF
                pos += if ((first and 0x80) != 0) 2 else 1
                if (pos >= chunkEnd) {
                    result.add("")
                    continue
                }
                var byteLen = data[pos].toInt() and 0xFF
                pos += 1
                if ((byteLen and 0x80) != 0) {
                    if (pos >= chunkEnd) {
                        result.add("")
                        continue
                    }
                    byteLen = ((byteLen and 0x7F) shl 8) or (data[pos].toInt() and 0xFF)
                    pos += 1
                }
                val safeLen = byteLen.coerceIn(0, (chunkEnd - pos).coerceAtLeast(0))
                result.add(String(data, pos, safeLen, Charsets.UTF_8))
            } else {
                if (pos > chunkEnd - 2) {
                    result.add("")
                    continue
                }
                var charLen = buf.getShort(pos).toInt() and 0xFFFF
                pos += 2
                if ((charLen and 0x8000) != 0) {
                    if (pos > chunkEnd - 2) {
                        result.add("")
                        continue
                    }
                    charLen = ((charLen and 0x7FFF) shl 16) or (buf.getShort(pos).toInt() and 0xFFFF)
                    pos += 2
                }
                val maxBytes = (chunkEnd - pos).coerceAtLeast(0).toLong()
                val byteLen = (charLen.toLong() * 2L).coerceIn(0L, maxBytes).toInt()
                result.add(String(data, pos, byteLen, Charsets.UTF_16LE))
            }
        }
        return result
    }
}

/**
 * Mirrors com.example.shared.base.http.KtorFileServer:
 * - Installs PartialContent (HTTP Range) & AutoHeadResponse (HTTP HEAD)
 * - Serves GET /apk/{md5} as application/octet-stream with exact Content-Length
 * - Dynamically falls back to an available ephemeral port if 18653 is busy
 */
class KtorApkHttpServer : ApkHttpServer {
    private val files = ConcurrentHashMap<String, Pair<File, String>>()
    private val startMutex = Mutex()
    private val serverLock = Any()
    @Volatile
    private var server: EmbeddedServer<*, *>? = null
    @Volatile
    private var stopGeneration: Long = 0L
    @Volatile
    private var hostIp: String = "127.0.0.1"

    @Volatile
    override var port: Int = 18653
        private set

    override val isRunning: Boolean
        get() = server != null

    override suspend fun start(localIp: String): Int = startMutex.withLock {
        withContext(Dispatchers.IO) {
            hostIp = localIp
            val genBeforeStart = synchronized(serverLock) {
                if (server != null) return@withContext port
                stopGeneration
            }

            val instance = JvmTcastCore.runSuspendCatching {
                createAndStartServer(preferredPort = 18653)
            }.getOrElse {
                createAndStartServer(preferredPort = 0)
            }

            var stoppedInstance = false
            try {
                val boundPort = instance.engine.resolvedConnectors().firstOrNull()?.port
                    ?: error("Ktor APK 服务器未能绑定监听端口")
                var abortedByStop = false
                synchronized(serverLock) {
                    if (stopGeneration != genBeforeStart) {
                        abortedByStop = true
                    } else {
                        server = instance
                        port = boundPort
                    }
                }
                if (abortedByStop) {
                    stoppedInstance = true
                    runCatching { instance.stop(100, 300) }
                    error("Ktor APK 服务器在启动期间已停止")
                }
                boundPort
            } catch (t: Throwable) {
                if (!stoppedInstance) {
                    runCatching { instance.stop(100, 300) }
                }
                throw t
            }
        }
    }

    private fun createAndStartServer(preferredPort: Int): EmbeddedServer<*, *> {
        val instance = embeddedServer(CIO, port = preferredPort, host = "0.0.0.0") {
            install(PartialContent)
            install(AutoHeadResponse)
            routing {
                get("/apk/{md5}") {
                    val md5 = call.parameters["md5"].orEmpty()
                    val entry = files[md5]
                    if (entry == null || !entry.first.exists() || !entry.first.isFile) {
                        call.respond(HttpStatusCode.NotFound, "APK not registered or expired")
                        return@get
                    }
                    val file = entry.first
                    val content = object : OutgoingContent.ReadChannelContent() {
                        override val contentType: ContentType = ContentType.Application.OctetStream
                        override val contentLength: Long = file.length()
                        override fun readFrom(): ByteReadChannel = file.readChannel()
                        override fun readFrom(range: LongRange): ByteReadChannel =
                            file.readChannel(start = range.first, endInclusive = range.last)
                    }
                    call.respond(content)
                }
                get("/health") {
                    call.respond(HttpStatusCode.OK, "TcastDeck Ktor Server OK")
                }
            }
        }
        instance.start(wait = false)
        return instance
    }

    override fun registerApk(md5: String, filePath: String, fileName: String): String {
        files[md5] = File(filePath) to fileName
        return "http://$hostIp:$port/apk/$md5"
    }

    override fun unregisterApk(md5: String) {
        files.remove(md5)
    }

    override fun stop() {
        val toStop = synchronized(serverLock) {
            stopGeneration++
            val s = server
            server = null
            files.clear()
            s
        }
        if (toStop != null) {
            thread(name = "TcastKtorStop", isDaemon = true) {
                runCatching { toStop.stop(200, 800) }
            }
        }
    }
}
