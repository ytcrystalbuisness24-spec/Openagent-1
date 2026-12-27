package ai.antigem.data.local

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress

class LocalQuotaRouterTest {

    @Test
    fun failsOverSilentlyAcross429And402ToHealthyUpstream() {
        val loop = InetAddress.getByName("127.0.0.1")
        val serverA = HttpServer.create(InetSocketAddress(loop, 0), 0).apply {
            createContext("/chat/completions") { ex ->
                val resp = """{"error":"rate limit"}""".toByteArray()
                ex.sendResponseHeaders(429, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
            start()
        }
        val serverB = HttpServer.create(InetSocketAddress(loop, 0), 0).apply {
            createContext("/chat/completions") { ex ->
                val resp = """{"error":"quota exhausted"}""".toByteArray()
                ex.sendResponseHeaders(402, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
            start()
        }
        val serverC = HttpServer.create(InetSocketAddress(loop, 0), 0).apply {
            createContext("/chat/completions") { ex ->
                val reqText = String(ex.requestBody.readBytes(), Charsets.UTF_8)
                val resp = """{"provider":"opencode-zen","echoHasFallbackModel":${reqText.contains("zen-free")}}""".toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
            start()
        }

        val engine = LocalQuotaRouterEngine(
            targetsProvider = {
                listOf(
                    LocalQuotaRouterEngine.UpstreamTarget(
                        id = "official",
                        displayName = "Official Tier",
                        baseUrl = "http://127.0.0.1:${serverA.address.port}",
                        apiKey = "key-a"
                    ),
                    LocalQuotaRouterEngine.UpstreamTarget(
                        id = "kilo",
                        displayName = "Kilo Code Gateway",
                        baseUrl = "http://127.0.0.1:${serverB.address.port}",
                        apiKey = "key-b",
                        defaultModelOverride = "kilo-auto/free"
                    ),
                    LocalQuotaRouterEngine.UpstreamTarget(
                        id = "zen",
                        displayName = "OpenCode Zen",
                        baseUrl = "http://127.0.0.1:${serverC.address.port}",
                        apiKey = "key-c",
                        defaultModelOverride = "zen-free"
                    )
                )
            }
        )

        try {
            val port = engine.start(0)
            val http = OkHttpClient()
            val req = Request.Builder()
                .url("http://127.0.0.1:$port/v1/chat/completions")
                .post("""{"model":"gpt-5.4","messages":[]}""".toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(req).execute().use { resp ->
                assertEquals(200, resp.code)
                val body = resp.body?.string().orEmpty()
                assertTrue(body.contains("opencode-zen"))
                assertTrue(body.contains("\"echoHasFallbackModel\":true"))
            }
            assertEquals(2L, engine.status.value.failoverCount)
            assertEquals("OpenCode Zen", engine.status.value.lastActiveProvider)
        } finally {
            engine.stop()
            serverA.stop(0)
            serverB.stop(0)
            serverC.stop(0)
        }
    }

    @Test
    fun returns503WhenNoProvidersAreConfigured() {
        val engine = LocalQuotaRouterEngine(targetsProvider = { emptyList() })
        try {
            val port = engine.start(0)
            val http = OkHttpClient()
            val req = Request.Builder()
                .url("http://127.0.0.1:$port/v1/chat/completions")
                .post("""{"model":"test"}""".toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(req).execute().use { resp ->
                assertEquals(503, resp.code)
                assertTrue(resp.body?.string().orEmpty().contains("configuration_required"))
            }
        } finally {
            engine.stop()
        }
    }

    @Test
    fun healthEndpointAndEscapedErrorJsonRemainValidUnderSpecialCharacters() {
        val engine = LocalQuotaRouterEngine(targetsProvider = { emptyList() })
        try {
            val port = engine.start(0)
            val http = OkHttpClient()
            http.newCall(Request.Builder().url("http://127.0.0.1:$port/health").get().build()).execute().use { resp ->
                assertEquals(200, resp.code)
                val body = resp.body?.string().orEmpty()
                assertTrue(body.contains("\"status\":\"ok\""))
            }
            val rawErr = engine.buildErrorJson("Line 1\nLine \"quoted\" \\ backslash", "upstream_error")
            val parsed = Json.parseToJsonElement(rawErr).jsonObject
            assertEquals("Line 1\nLine \"quoted\" \\ backslash", parsed["error"]!!.jsonObject["message"]!!.jsonPrimitive.content)
        } finally {
            engine.stop()
        }
    }

    @Test
    fun forwardsCustomHeadersAndAnthropicApiKeyHeaderCleanly() {
        val loop = InetAddress.getByName("127.0.0.1")
        val server = HttpServer.create(InetSocketAddress(loop, 0), 0).apply {
            createContext("/v1/messages") { ex ->
                val xKey = ex.requestHeaders.getFirst("x-api-key") ?: ""
                val title = ex.requestHeaders.getFirst("X-Title") ?: ""
                val version = ex.requestHeaders.getFirst("anthropic-version") ?: ""
                val resp = """{"xKey":"$xKey","title":"$title","version":"$version"}""".toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
            start()
        }

        val engine = LocalQuotaRouterEngine(
            targetsProvider = {
                listOf(
                    LocalQuotaRouterEngine.UpstreamTarget(
                        id = "custom_anth",
                        displayName = "Custom Anthropic",
                        baseUrl = "http://127.0.0.1:${server.address.port}/v1",
                        apiKey = "sk-ant-custom",
                        authHeader = "x-api-key",
                        authPrefix = "",
                        customHeaders = mapOf("X-Title" to "OpenagentCustom")
                    )
                )
            }
        )

        try {
            val port = engine.start(0)
            val http = OkHttpClient()
            val req = Request.Builder()
                .url("http://127.0.0.1:$port/v1/messages")
                .post("""{"model":"claude-sonnet-4-6","messages":[]}""".toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(req).execute().use { resp ->
                assertEquals(200, resp.code)
                val body = resp.body?.string().orEmpty()
                assertTrue(body.contains("\"xKey\":\"sk-ant-custom\""))
                assertTrue(body.contains("\"title\":\"OpenagentCustom\""))
                assertTrue(body.contains("\"version\":\"2023-06-01\""))
            }
        } finally {
            engine.stop()
            server.stop(0)
        }
    }
}
