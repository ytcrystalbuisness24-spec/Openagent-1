package ai.antigem.data.local

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Genuine on-device OpenAI/Anthropic-compatible loopback failover router (`127.0.0.1:8080`).
 *
 * Strictly routes requests across the user's own Keystore-backed credentials in priority order:
 * 1. Official Account / Dedicated API Key (`OPENAI_API_KEY`, `ANTHROPIC_API_KEY`, `DEEPSEEK_API_KEY`) or Universal Key
 * 2. Kilo Code Gateway (`KILOCODE_API_KEY` -> `https://api.kilo.ai/api/gateway`, `kilo-auto/free`)
 * 3. OpenCode Zen (`OPENCODE_ZEN_API_KEY` -> `https://opencode.ai/zen/v1`)
 * 4. OpenRouter (`OPENROUTER_API_KEY` -> `https://openrouter.ai/api/v1`)
 *
 * When any configured upstream returns HTTP 429, 402, 403, 401, 5xx, or times out,
 * the router silently retries the next configured upstream target without interrupting the CLI.
 * Contains zero hardcoded/scraped credentials or simulated responses.
 */
class LocalQuotaRouterEngine(
    private val targetsProvider: (cliHint: String?) -> List<UpstreamTarget>,
    private val client: OkHttpClient = defaultHttpClient()
) {
    data class UpstreamTarget(
        val id: String,
        val displayName: String,
        val baseUrl: String,
        val apiKey: String,
        val defaultModelOverride: String? = null,
        val authHeader: String = "Authorization",
        val authPrefix: String = "Bearer ",
        val customHeaders: Map<String, String> = emptyMap()
    )

    data class Status(
        val running: Boolean = false,
        val port: Int = 8080,
        val activeTargets: List<String> = emptyList(),
        val totalRequests: Long = 0,
        val failoverCount: Long = 0,
        val lastActiveProvider: String? = null,
        val lastFailoverReason: String? = null
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private val running = AtomicBoolean(false)
    private val requestCounter = AtomicLong(0)
    private val failoverCounter = AtomicLong(0)
    private val activePort = AtomicInteger(8080)
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var executor: ExecutorService? = null
    @Volatile private var acceptThread: Thread? = null

    val boundPort: Int get() = activePort.get()

    @Synchronized
    fun start(preferredPort: Int = 8080): Int {
        if (running.get() && serverSocket?.isClosed == false) return activePort.get()
        val loop = InetAddress.getByName("127.0.0.1")
        val sock = runCatching { ServerSocket(preferredPort, 64, loop) }.getOrElse {
            ServerSocket(0, 64, loop)
        }
        serverSocket = sock
        activePort.set(sock.localPort)
        running.set(true)
        val pool = Executors.newCachedThreadPool { r ->
            Thread(r, "OpenagentQuotaRouterWorker").apply { isDaemon = true }
        }
        executor = pool
        refreshSnapshot()
        acceptThread = Thread({
            while (running.get()) {
                val clientSock = runCatching { sock.accept() }.getOrNull() ?: break
                pool.execute { handleConnection(clientSock) }
            }
        }, "OpenagentQuotaRouterAccept").apply {
            isDaemon = true
            start()
        }
        return sock.localPort
    }

    @Synchronized
    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        executor?.shutdownNow()
        executor = null
        acceptThread = null
        _status.value = _status.value.copy(running = false)
    }

    fun refreshSnapshot(cliHint: String? = null) {
        val names = targetsProvider(cliHint).map { it.displayName }
        _status.value = _status.value.copy(
            running = running.get(),
            port = activePort.get(),
            activeTargets = names
        )
    }

    private fun handleConnection(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 90_000
            val input = BufferedInputStream(sock.getInputStream())
            val output = sock.getOutputStream()
            val req = readHttpRequest(input) ?: return

            if (req.path == "/health") {
                val body = """{"status":"ok","port":${activePort.get()},"activeTargets":${_status.value.activeTargets.size}}"""
                writeHttpResponse(output, 200, "OK", mapOf("Content-Type" to "application/json"), body.toByteArray())
                return
            }

            val cliHint = req.headers["x-openagent-cli"]
            val targets = targetsProvider(cliHint)
            if (targets.isEmpty()) {
                val msg = """{"error":{"message":"No API keys configured for local quota router. Add keys or complete the 4-Step Setup Wizard in Settings.","type":"configuration_required"}}"""
                writeHttpResponse(output, 503, "Service Unavailable", mapOf("Content-Type" to "application/json"), msg.toByteArray())
                return
            }

            val total = requestCounter.incrementAndGet()
            var lastErrorStatus = 503
            var lastErrorBody = """{"error":{"message":"All configured providers failed","type":"upstream_unavailable"}}""".toByteArray()
            var lastContentType = "application/json"
            var failoverHappened = false
            var lastReason: String? = null

            for ((idx, target) in targets.withIndex()) {
                val rewrittenBody = maybeRewriteModel(req.body, target.defaultModelOverride, idx > 0)
                val targetUrl = buildTargetUrl(target.baseUrl, req.path)
                val builder = Request.Builder().url(targetUrl)

                req.headers.forEach { (k, v) ->
                    val lower = k.lowercase(Locale.US)
                    if (lower !in HOP_HEADERS && lower != "authorization" && lower != "x-api-key" && lower != "host" && lower != "content-length") {
                        builder.header(k, v)
                    }
                }
                if (target.apiKey.isNotBlank()) {
                    builder.header(target.authHeader, target.authPrefix + target.apiKey)
                    if (target.authHeader.equals("x-api-key", ignoreCase = true) && !req.headers.containsKey("anthropic-version")) {
                        builder.header("anthropic-version", "2023-06-01")
                    }
                }
                target.customHeaders.forEach { (k, v) ->
                    if (k.isNotBlank()) builder.header(k.trim(), v)
                }
                val contentType = req.headers["content-type"] ?: "application/json"
                when (req.method) {
                    "GET", "HEAD", "DELETE" -> builder.method(req.method, null)
                    else -> builder.method(req.method, rewrittenBody.toRequestBody(contentType.toMediaTypeOrNull()))
                }

                try {
                    client.newCall(builder.build()).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val outHeaders = LinkedHashMap<String, String>()
                            resp.headers("Content-Type").firstOrNull()?.let { outHeaders["Content-Type"] = it }
                            val isSse = outHeaders["Content-Type"]?.contains("text/event-stream", ignoreCase = true) == true
                            val respBody = resp.body
                            if (isSse && respBody != null) {
                                writeSseHeader(output, resp.code, resp.message.ifBlank { "OK" }, outHeaders)
                                val buf = ByteArray(4096)
                                val stream = respBody.byteStream()
                                while (true) {
                                    val read = stream.read(buf)
                                    if (read <= 0) break
                                    output.write(buf, 0, read)
                                    output.flush()
                                }
                            } else {
                                val bytes = respBody?.bytes() ?: ByteArray(0)
                                writeHttpResponse(output, resp.code, resp.message.ifBlank { "OK" }, outHeaders, bytes)
                            }
                            _status.value = _status.value.copy(
                                totalRequests = total,
                                lastActiveProvider = target.displayName,
                                lastFailoverReason = if (failoverHappened) lastReason else _status.value.lastFailoverReason
                            )
                            return
                        }

                        lastErrorStatus = resp.code
                        lastContentType = resp.header("Content-Type") ?: "application/json"
                        lastErrorBody = resp.body?.bytes() ?: lastErrorBody
                        if (shouldFailover(resp.code) && idx < targets.lastIndex) {
                            failoverHappened = true
                            lastReason = "${target.displayName} returned HTTP ${resp.code} -> switched"
                            failoverCounter.incrementAndGet()
                            _status.value = _status.value.copy(
                                failoverCount = failoverCounter.get(),
                                lastFailoverReason = lastReason
                            )
                            return@use
                        } else {
                            writeHttpResponse(
                                output,
                                resp.code,
                                resp.message.ifBlank { "Error" },
                                mapOf("Content-Type" to lastContentType),
                                lastErrorBody
                            )
                            return
                        }
                    }
                } catch (e: Exception) {
                    lastErrorStatus = 502
                    lastReason = "${target.displayName}: ${e.message ?: "connection error"}"
                    if (idx < targets.lastIndex) {
                        failoverHappened = true
                        failoverCounter.incrementAndGet()
                        _status.value = _status.value.copy(
                            failoverCount = failoverCounter.get(),
                            lastFailoverReason = "$lastReason -> switched"
                        )
                    } else {
                        val errJson = buildErrorJson(lastReason ?: "Upstream request failed", "upstream_error")
                        writeHttpResponse(output, 502, "Bad Gateway", mapOf("Content-Type" to "application/json"), errJson.toByteArray())
                        return
                    }
                }
            }

            writeHttpResponse(output, lastErrorStatus, "Error", mapOf("Content-Type" to lastContentType), lastErrorBody)
        }
    }

    internal fun buildErrorJson(message: String, type: String): String = buildJsonObject {
        put(
            "error",
            buildJsonObject {
                put("message", message)
                put("type", type)
            }
        )
    }.toString()

    internal fun shouldFailover(code: Int): Boolean =
        code == 429 || code == 402 || code == 403 || code == 401 || code == 408 || code >= 500

    internal fun buildTargetUrl(baseUrl: String, requestPath: String): String {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val cleanPath = if (requestPath.startsWith("/v1/")) requestPath.removePrefix("/v1")
        else if (requestPath == "/v1") ""
        else requestPath
        return if (cleanBase.endsWith("/v1") || cleanBase.endsWith("/gateway") || cleanPath.isEmpty()) {
            "$cleanBase$cleanPath"
        } else {
            "$cleanBase$cleanPath"
        }
    }

    internal fun maybeRewriteModel(body: ByteArray, defaultModelOverride: String?, isFailover: Boolean): ByteArray {
        if (!isFailover || defaultModelOverride.isNullOrBlank() || body.isEmpty()) return body
        return runCatching {
            val text = String(body, Charsets.UTF_8)
            val parsed = Json.parseToJsonElement(text).jsonObject
            if (!parsed.containsKey("model")) return body
            buildJsonObject {
                parsed.forEach { (k, v) ->
                    if (k == "model") put("model", JsonPrimitive(defaultModelOverride)) else put(k, v)
                }
            }.toString().toByteArray(Charsets.UTF_8)
        }.getOrDefault(body)
    }

    private data class RawHttpRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: ByteArray
    )

    private fun readHttpRequest(input: InputStream): RawHttpRequest? {
        val headerBytes = ByteArrayOutputStream()
        var prev = 0
        var crlfState = 0
        while (true) {
            val b = input.read()
            if (b == -1) return null
            headerBytes.write(b)
            if (headerBytes.size() > 65536) return null
            when (crlfState) {
                0 -> crlfState = if (b == '\r'.code) 1 else if (b == '\n'.code && prev == '\n'.code) 4 else 0
                1 -> crlfState = if (b == '\n'.code) 2 else 0
                2 -> crlfState = if (b == '\r'.code) 3 else 0
                3 -> crlfState = if (b == '\n'.code) 4 else 0
            }
            prev = b
            if (crlfState == 4) break
        }
        val headerStr = headerBytes.toString(Charsets.ISO_8859_1.name())
        val lines = headerStr.split("\r\n", "\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val firstParts = lines[0].split(' ')
        if (firstParts.size < 2) return null
        val method = firstParts[0].uppercase(Locale.US)
        val path = firstParts[1]
        val headers = LinkedHashMap<String, String>()
        for (i in 1 until lines.size) {
            val colon = lines[i].indexOf(':')
            if (colon > 0) {
                headers[lines[i].substring(0, colon).trim().lowercase(Locale.US)] =
                    lines[i].substring(colon + 1).trim()
            }
        }
        val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 16 * 1024 * 1024) ?: 0
        val body = ByteArray(contentLength)
        var off = 0
        while (off < contentLength) {
            val n = input.read(body, off, contentLength - off)
            if (n <= 0) break
            off += n
        }
        return RawHttpRequest(method, path, headers, if (off == contentLength) body else body.copyOf(off))
    }

    private fun writeHttpResponse(
        output: OutputStream,
        code: Int,
        reason: String,
        headers: Map<String, String>,
        body: ByteArray
    ) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
        sb.append("Connection: close\r\n")
        sb.append("Content-Length: ").append(body.size).append("\r\n")
        headers.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
        sb.append("\r\n")
        output.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        output.write(body)
        output.flush()
    }

    private fun writeSseHeader(output: OutputStream, code: Int, reason: String, headers: Map<String, String>) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
        sb.append("Connection: close\r\n")
        sb.append("Cache-Control: no-cache\r\n")
        headers.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
        sb.append("\r\n")
        output.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        output.flush()
    }

    companion object {
        private val HOP_HEADERS = setOf(
            "connection", "keep-alive", "proxy-authenticate", "proxy-authorization",
            "te", "trailers", "transfer-encoding", "upgrade"
        )

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}

/** Application singleton wrapper binding `LocalQuotaRouterEngine` to Android Keystore credentials. */
object LocalQuotaRouter {
    private const val TAG = "LocalQuotaRouter"
    @Volatile private var appContext: Context? = null
    @Volatile private var engine: LocalQuotaRouterEngine? = null

    private fun ensureEngine(): LocalQuotaRouterEngine {
        engine?.let { return it }
        return synchronized(this) {
            engine ?: LocalQuotaRouterEngine(targetsProvider = { cliHint ->
                val ctx = appContext ?: return@LocalQuotaRouterEngine emptyList()
                buildConfiguredTargets(ctx, cliHint)
            }).also { engine = it }
        }
    }

    val status: StateFlow<LocalQuotaRouterEngine.Status> get() = ensureEngine().status
    val boundPort: Int get() = ensureEngine().boundPort
    val baseUrl: String get() = "http://127.0.0.1:$boundPort/v1"

    fun startAsync(context: Context) {
        appContext = context.applicationContext
        Thread {
            runCatching {
                val port = ensureEngine().start(8080)
                Log.i(TAG, "LocalQuotaRouter listening cleanly on 127.0.0.1:$port")
            }.onFailure {
                Log.w(TAG, "LocalQuotaRouter start deferred: ${it.message}")
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    fun refresh(context: Context) {
        appContext = context.applicationContext
        ensureEngine().refreshSnapshot()
    }

    fun buildConfiguredTargets(context: Context, cliHint: String? = null): List<LocalQuotaRouterEngine.UpstreamTarget> {
        val app = context.applicationContext
        val targets = mutableListOf<LocalQuotaRouterEngine.UpstreamTarget>()

        val universalKey = OpenagentKeyVault.getKey(app, "OPENAGENT_UNIVERSAL_API_KEY")

        // Tier 1: Official User Account / Dedicated API Key (or Universal Key fallback) for non-Antigravity CLIs
        when (cliHint?.lowercase(Locale.US)) {
            "claude" -> (OpenagentKeyVault.getKey(app, "ANTHROPIC_API_KEY") ?: universalKey)?.let { key ->
                targets.add(
                    LocalQuotaRouterEngine.UpstreamTarget(
                        id = "anthropic",
                        displayName = "Anthropic Official API",
                        baseUrl = "https://api.anthropic.com/v1",
                        apiKey = key,
                        authHeader = "x-api-key",
                        authPrefix = ""
                    )
                )
            }
            "deepseek" -> (OpenagentKeyVault.getKey(app, "DEEPSEEK_API_KEY") ?: universalKey)?.let { key ->
                targets.add(
                    LocalQuotaRouterEngine.UpstreamTarget(
                        id = "deepseek",
                        displayName = "DeepSeek Official API",
                        baseUrl = "https://api.deepseek.com/v1",
                        apiKey = key
                    )
                )
            }
            "antigravity" -> { /* Antigravity remains strictly native Google + GEMINI_API_KEY */ }
            else -> (OpenagentKeyVault.getKey(app, "OPENAI_API_KEY") ?: universalKey)?.let { key ->
                targets.add(
                    LocalQuotaRouterEngine.UpstreamTarget(
                        id = "openai",
                        displayName = "OpenAI Official API",
                        baseUrl = "https://api.openai.com/v1",
                        apiKey = key
                    )
                )
            }
        }

        // Also include the remaining official keys if cliHint wasn't specified
        if (cliHint.isNullOrBlank()) {
            OpenagentKeyVault.getKey(app, "DEEPSEEK_API_KEY")?.takeIf {
                targets.none { t -> t.id == "deepseek" }
            }?.let { key ->
                targets.add(
                    LocalQuotaRouterEngine.UpstreamTarget(
                        id = "deepseek",
                        displayName = "DeepSeek Official API",
                        baseUrl = "https://api.deepseek.com/v1",
                        apiKey = key
                    )
                )
            }
        }

        // Tier 1.5: Enabled User Custom Providers (matching targeted CLI or all when un-hinted)
        val normalizedHint = cliHint?.lowercase(Locale.US)
        OpenagentCustomProviders.list(app)
            .filter { spec ->
                spec.enabled && spec.baseUrl.isNotBlank() &&
                    (normalizedHint == null || normalizedHint in spec.targetClis)
            }
            .forEach { spec ->
                val key = OpenagentCustomProviders.getApiKey(app, spec).orEmpty().trim()
                val isLoopback = spec.baseUrl.contains("127.0.0.1") || spec.baseUrl.contains("localhost")
                if (key.isNotEmpty() || isLoopback) {
                    val isAnthropic = spec.type == CustomProviderType.ANTHROPIC_COMPAT
                    targets.add(
                        LocalQuotaRouterEngine.UpstreamTarget(
                            id = "custom_${spec.id}",
                            displayName = spec.displayName.ifBlank { spec.type.label },
                            baseUrl = spec.baseUrl,
                            apiKey = key,
                            defaultModelOverride = spec.modelId.takeIf { it.isNotBlank() },
                            authHeader = if (isAnthropic) "x-api-key" else "Authorization",
                            authPrefix = if (isAnthropic) "" else "Bearer ",
                            customHeaders = spec.customHeaders
                        )
                    )
                }
            }

        // Tier 2: Kilo Code Gateway (kilo-auto/free)
        OpenagentKeyVault.getKey(app, "KILOCODE_API_KEY")?.let { kiloKey ->
            targets.add(
                LocalQuotaRouterEngine.UpstreamTarget(
                    id = "kilo",
                    displayName = "Kilo Code Gateway",
                    baseUrl = OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL,
                    apiKey = kiloKey,
                    defaultModelOverride = "kilo-auto/free"
                )
            )
        }

        // Tier 3: OpenCode Zen Free / Gateway
        OpenagentKeyVault.getKey(app, "OPENCODE_ZEN_API_KEY")?.let { zenKey ->
            targets.add(
                LocalQuotaRouterEngine.UpstreamTarget(
                    id = "opencode_zen",
                    displayName = "OpenCode Zen",
                    baseUrl = OpenagentFreeCliCatalog.OPENCODE_ZEN_BASE_URL,
                    apiKey = zenKey
                )
            )
        }

        // Tier 4: OpenRouter (explicit or Universal Key)
        val orKey = OpenagentKeyVault.getKey(app, "OPENROUTER_API_KEY")
            ?: if (cliHint?.lowercase(Locale.US) == "antigravity") null else universalKey
        if (!orKey.isNullOrBlank()) {
            targets.add(
                LocalQuotaRouterEngine.UpstreamTarget(
                    id = "openrouter",
                    displayName = "OpenRouter / Universal Fallback",
                    baseUrl = "https://openrouter.ai/api/v1",
                    apiKey = orKey
                )
            )
        }

        return targets
    }
}
