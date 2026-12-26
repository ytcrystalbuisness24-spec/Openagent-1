package ai.antigem.data.local

import ai.antigem.domain.model.AiModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OpenagentFreeQuotaTest {

    @Test
    fun antigravityAndOpencodeAreOfficialOnlyWhileOtherFourCascadeFourQuotas() {
        val officialOnly = OpenagentFreeCliCatalog.OFFICIAL_ONLY_CLIS.map { it.id }
        assertEquals(listOf("antigravity", "opencode"), officialOnly)

        val cascade = OpenagentFreeCliCatalog.QUOTA_CASCADE_CLIS.map { it.id }
        assertEquals(listOf("codex", "claude", "cursor", "deepseek"), cascade)

        val quotaIds = OpenagentFreeCliCatalog.QuotaProviderId.entries.map { it.id }
        assertEquals(listOf("kilo", "freebuff", "omnirush", "hermes"), quotaIds)
        assertFalse(OpenagentFreeCliCatalog.PRIMARY_CLIS.first { it.id == "antigravity" }.supportsExtraQuotas)
        assertFalse(OpenagentFreeCliCatalog.PRIMARY_CLIS.first { it.id == "opencode" }.supportsExtraQuotas)
    }

    @Test
    fun mergeModelsForPickerMergesAndDeduplicatesCleanly() {
        val official = listOf(
            AiModel(id = "gpt-5.6", displayName = "GPT-5.6"),
            AiModel(id = "kilo-auto/free", displayName = "Kilo Auto Free")
        )
        val extra = OpenagentFreeCliCatalog.DEFAULT_KILO_FREE_MODELS +
            OpenagentFreeCliCatalog.DEFAULT_FREEBUFF_MODELS +
            OpenagentFreeCliCatalog.DEFAULT_OMNIRUSH_MODELS +
            OpenagentFreeCliCatalog.DEFAULT_HERMES_MODELS
        val merged = OpenagentFreeCliCatalog.mergeModelsForPicker(official, extra)
        assertEquals(1, merged.count { it.id == "kilo-auto/free" })
        assertTrue(merged.any { it.id == "gpt-5.6" })
        assertTrue(merged.any { it.id == "freebuff/auto-free" })
        assertTrue(merged.any { it.id == "omnirush/gpt-6-astra" })
        assertTrue(merged.any { it.id == "hermes/nous-hermes-3" })
    }

    @Test
    fun hermesYamlCreatedIdempotentlyWithoutClobberingExistingUserConfig() {
        val dir = java.nio.file.Files.createTempDirectory("openagent-hermes").toFile()
        try {
            val method = OpenagentFreeQuotaRouter::class.java.getDeclaredMethod("syncHermesConfigYaml", File::class.java)
            method.isAccessible = true
            method.invoke(OpenagentFreeQuotaRouter, dir)
            val cfg = File(dir, ".hermes/config.yaml")
            assertTrue(cfg.exists())
            assertTrue(cfg.readText().contains(OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL))
            cfg.writeText("custom: true\n")
            method.invoke(OpenagentFreeQuotaRouter, dir)
            assertEquals("custom: true\n", cfg.readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun freeModelsForCliRespectsOfficialOnlyAndCascadeFiltering() {
        val allFour = setOf("kilo", "freebuff", "omnirush", "hermes")
        assertTrue(OpenagentFreeCliCatalog.filterFreeModelsForCli("antigravity", allFour).isEmpty())
        assertTrue(OpenagentFreeCliCatalog.filterFreeModelsForCli("opencode", allFour).isEmpty())

        for (cli in listOf("codex", "claude", "cursor", "deepseek")) {
            val allModels = OpenagentFreeCliCatalog.filterFreeModelsForCli(cli, allFour)
            assertTrue("Expected models for $cli", allModels.any { it.id == "kilo-auto/free" })
            assertTrue("Expected freebuff for $cli", allModels.any { it.id == "freebuff/auto-free" })
            assertTrue("Expected omnirush for $cli", allModels.any { it.id == "omnirush/gpt-6-astra" })
            assertTrue("Expected hermes for $cli", allModels.any { it.id == "hermes/nous-hermes-3" })

            val onlyHermes = OpenagentFreeCliCatalog.filterFreeModelsForCli(cli, setOf("hermes"))
            assertTrue(onlyHermes.all { it.id.startsWith("hermes/") })
            assertFalse(onlyHermes.any { it.id == "kilo-auto/free" })
        }
    }

    @Test
    fun catalogMetadataAndSixPrimaryClisMatchSpec() {
        assertEquals("V1.0.0 Hv-beta", OpenagentFreeCliCatalog.DISPLAY_VERSION)
        assertEquals("hyprontech.pvt.ltd@gmail.com", OpenagentFreeCliCatalog.SUPPORT_EMAIL)
        assertEquals("https://website-eight-lilac-65.vercel.app/", OpenagentFreeCliCatalog.WEBSITE_URL)
        assertEquals("https://website-eight-lilac-65.vercel.app/privacy", OpenagentFreeCliCatalog.PRIVACY_URL)
        assertEquals("https://website-eight-lilac-65.vercel.app/terms", OpenagentFreeCliCatalog.TERMS_URL)
        assertEquals(
            listOf("antigravity", "opencode", "codex", "claude", "cursor", "deepseek"),
            OpenagentFreeCliCatalog.PRIMARY_CLIS.map { it.id }
        )
    }

    @Test
    fun fullLinuxBootstrapAndRecommendedPackagesConfigured() {
        assertEquals("~350 MB", LocalEnvironmentManager.BOOTSTRAP_SIZE_LABEL)
        assertTrue(TermuxTool.ARCHIVES.packages.contains("curl"))
        assertTrue(TermuxTool.recommended.containsAll(
            listOf(TermuxTool.GIT, TermuxTool.PYTHON, TermuxTool.NODE, TermuxTool.ZSH, TermuxTool.CLANG, TermuxTool.SSH)
        ))
    }
}
