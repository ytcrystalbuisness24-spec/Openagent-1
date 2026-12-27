package ai.antigem.data.local

import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class LocalEnvironmentBootstrapDownloadTest {

    private fun startMockHttpFileServer(
        payload: ByteArray,
        supportRanges: Boolean
    ): Triple<ServerSocket, AtomicInteger, AtomicBoolean> {
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val rangeRequests = AtomicInteger(0)
        val running = AtomicBoolean(true)
        Thread {
            while (running.get() && !server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                Thread {
                    sock.use { s ->
                        val reader = s.getInputStream().bufferedReader()
                        val requestLine = reader.readLine() ?: return@Thread
                        val headers = HashMap<String, String>()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            val idx = line.indexOf(':')
                            if (idx > 0) {
                                headers[line.substring(0, idx).trim().lowercase()] =
                                    line.substring(idx + 1).trim()
                            }
                        }
                        val out = ByteArrayOutputStream()
                        val method = requestLine.substringBefore(' ')
                        val rangeHeader = headers["range"]
                        if (supportRanges && rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                            rangeRequests.incrementAndGet()
                            val spec = rangeHeader.removePrefix("bytes=")
                            val start = spec.substringBefore('-').toInt()
                            val end = spec.substringAfter('-').toInt().coerceAtMost(payload.lastIndex)
                            val len = end - start + 1
                            out.write(
                                (
                                    "HTTP/1.1 206 Partial Content\r\n" +
                                        "Content-Length: $len\r\n" +
                                        "Content-Range: bytes $start-$end/${payload.size}\r\n" +
                                        "Accept-Ranges: bytes\r\n" +
                                        "Connection: close\r\n\r\n"
                                    ).toByteArray()
                            )
                            out.write(payload, start, len)
                        } else {
                            val acceptHeader = if (supportRanges) "Accept-Ranges: bytes\r\n" else ""
                            out.write(
                                (
                                    "HTTP/1.1 200 OK\r\n" +
                                        "Content-Length: ${payload.size}\r\n" +
                                        acceptHeader +
                                        "Connection: close\r\n\r\n"
                                    ).toByteArray()
                            )
                            if (!method.equals("HEAD", ignoreCase = true)) {
                                out.write(payload)
                            }
                        }
                        s.getOutputStream().write(out.toByteArray())
                        s.getOutputStream().flush()
                    }
                }.start()
            }
        }.apply { isDaemon = true }.start()
        return Triple(server, rangeRequests, running)
    }

    @Test
    fun multiStreamRangeDownloadAssemblesExactBytesAndSha256() {
        val payload = ByteArray(256 * 1024) { i -> ((i * 31 + 7) and 0xFF).toByte() }
        val expectedSha = MessageDigest.getInstance("SHA-256").digest(payload)
        val (server, rangeRequests, running) = startMockHttpFileServer(payload, supportRanges = true)
        val dir = Files.createTempDirectory("oa_fast_dl").toFile()
        try {
            val dest = File(dir, "bootstrap.tar.xz")
            val gotSha = LocalEnvironmentManager.downloadWithFastStreams(
                client = OkHttpClient(),
                url = "http://127.0.0.1:${server.localPort}/bootstrap.tar.xz",
                destFile = dest,
                expectedTotalHint = payload.size.toLong(),
                userAgent = "Openagent-Test",
                streamCount = 4,
                minParallelBytes = 1024L
            )
            assertEquals(4, rangeRequests.get())
            assertArrayEquals(expectedSha, gotSha)
            assertArrayEquals(payload, dest.readBytes())
        } finally {
            running.set(false)
            runCatching { server.close() }
            dir.deleteRecursively()
        }
    }

    @Test
    fun fallsBackToSingleStreamWhenRangesUnsupported() {
        val payload = ByteArray(64 * 1024) { i -> ((i * 17 + 3) and 0xFF).toByte() }
        val expectedSha = MessageDigest.getInstance("SHA-256").digest(payload)
        val (server, rangeRequests, running) = startMockHttpFileServer(payload, supportRanges = false)
        val dir = Files.createTempDirectory("oa_single_dl").toFile()
        try {
            val dest = File(dir, "bootstrap.tar.xz")
            val gotSha = LocalEnvironmentManager.downloadWithFastStreams(
                client = OkHttpClient(),
                url = "http://127.0.0.1:${server.localPort}/bootstrap.tar.xz",
                destFile = dest,
                expectedTotalHint = payload.size.toLong(),
                userAgent = "Openagent-Test",
                streamCount = 4,
                minParallelBytes = 1024L
            )
            assertEquals(0, rangeRequests.get())
            assertTrue(dest.exists())
            assertArrayEquals(expectedSha, gotSha)
            assertArrayEquals(payload, dest.readBytes())
        } finally {
            running.set(false)
            runCatching { server.close() }
            dir.deleteRecursively()
        }
    }
}
