package ai.antigem.crash

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashHandlerSanitizeTest {

    @Test
    fun sanitizeSensitiveTextRedactsApiKeysAndBearerHeadersWithoutDroppingTrace() {
        val raw = """
            Openagent crash report
            java.lang.IllegalStateException: Request failed
              Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.secretpayload.sig
              x-api-key: sk-ant-api03-1234567890abcdef1234567890
              key=AIzaSyDummyKeyForTest1234567890abcdefg
              token: ghp_abcdefghijklmnopqrstuvwxyz123456
              sk-proj-abc123def456ghi789jkl012mno345
                at ai.antigem.ui.chat.ChatScreenKt.ChatScreen(ChatScreen.kt:120)
        """.trimIndent()

        val scrubbed = CrashHandler.sanitizeSensitiveText(raw)
        assertFalse(scrubbed.contains("secretpayload"))
        assertFalse(scrubbed.contains("sk-ant-api03"))
        assertFalse(scrubbed.contains("AIzaSyDummyKeyForTest"))
        assertFalse(scrubbed.contains("ghp_abcdef"))
        assertFalse(scrubbed.contains("sk-proj-abc123"))
        assertTrue(scrubbed.contains("[REDACTED]"))
        assertTrue(scrubbed.contains("ChatScreen.kt:120"))
    }
}
