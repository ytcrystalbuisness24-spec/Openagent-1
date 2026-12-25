package ai.antigem.data.local

import ai.antigem.domain.model.AiModel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OpenagentFreeQuotaTest {

    @Test
    fun primaryClisContainsExactlySixClisWithoutStandaloneKiloOrFreebuff() {
        val ids = OpenagentFreeCliCatalog.PRIMARY_CLIS.map { it.id }
        assertEquals(listOf("antigravity", "codex", "claude", "opencode", "cursor", "deepseek"), ids)
        assertEquals(6, ids.size)
        val quotaIds = OpenagentFreeCliCatalog.FREE_QUOTA_PROVIDERS.map { it.id }
        assertTrue("kilo" in quotaIds)
        assertTrue("freebuff" in quotaIds)
    }

    @Test
    fun mergeModelsForPickerMergesAndDeduplicatesWithoutProviderJargon() {
        val official = listOf(
            AiModel(id = "gpt-5.6", displayName = "GPT-5.6"),
            AiModel(id = "kilo-auto/free", displayName = "Kilo Auto Free")
        )
        val merged = OpenagentFreeCliCatalog.mergeModelsForPicker(
            official,
            OpenagentFreeCliCatalog.DEFAULT_KILO_FREE_MODELS + OpenagentFreeCliCatalog.DEFAULT_FREEBUFF_MODELS
        )
        assertEquals(1, merged.count { it.id == "kilo-auto/free" })
        assertTrue(merged.any { it.id == "gpt-5.6" })
        assertTrue(merged.any { it.id == "freebuff/auto-free" })
    }

    @Test
    fun codexTomlBlockIncludesKiloGatewayWithoutOverwritingExistingLogin() {
        val dir = java.nio.file.Files.createTempDirectory("openagent-router").toFile()
        try {
            val codexDir = File(dir, ".codex").apply { mkdirs() }
            val config = File(codexDir, "config.toml")
            config.writeText("model = \"gpt-5.6\"\n")
            val method = OpenagentFreeQuotaRouter::class.java.getDeclaredMethod("syncCodexConfigToml", File::class.java)
            method.isAccessible = true
            method.invoke(OpenagentFreeQuotaRouter, dir)
            val content = config.readText()
            assertTrue(content.contains("model = \"gpt-5.6\""))
            assertTrue(content.contains("[model_providers.kilo]"))
            assertTrue(content.contains("base_url = \"https://api.kilo.ai/api/gateway\""))
            assertTrue(content.contains("wire_api = \"responses\""))
            // Idempotent second run
            method.invoke(OpenagentFreeQuotaRouter, dir)
            assertEquals(content, config.readText())
        } finally {
            dir.deleteRecursively()
        }
    }
}
