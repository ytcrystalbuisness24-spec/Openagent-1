package ai.antigem.data.local

import ai.antigem.domain.model.AiModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenagentFreeQuotaTest {

    @Test
    fun primarySevenClisAndOptionalSettingsClisFollowGenuineSpec() {
        assertEquals(
            listOf("codex", "kilo", "freebuff", "antigravity", "opencode", "claude", "deepseek"),
            OpenagentFreeCliCatalog.PRIMARY_CLIS.map { it.id }
        )
        assertEquals(
            listOf(1, 2, 3, 4, 5, 6, 7),
            OpenagentFreeCliCatalog.PRIMARY_CLIS.map { it.stepOrder }
        )
        assertEquals(
            listOf("freebuff", "omnirush"),
            OpenagentFreeCliCatalog.OPTIONAL_SETTINGS_CLIS.map { it.id }
        )
        assertTrue(OpenagentFreeCliCatalog.OPTIONAL_SETTINGS_CLIS.all { it.optionalInSettings })
        assertEquals(
            listOf("codex", "claude", "deepseek"),
            OpenagentFreeCliCatalog.QUOTA_CASCADE_CLIS.map { it.id }
        )
        assertEquals(
            listOf("official", "opencode_zen", "kilo", "hermes"),
            OpenagentFreeCliCatalog.chainedStepsForCli("codex").map { it.id }
        )
        assertFalse(OpenagentFreeCliCatalog.PRIMARY_CLIS.any { it.id == "cursor" })
    }

    @Test
    fun mergeModelsForPickerMergesAndDeduplicatesGenuineKiloModelsOnly() {
        val official = listOf(
            AiModel(id = "gpt-5.4", displayName = "GPT-5.4"),
            AiModel(id = "kilo-auto/free", displayName = "Kilo Auto Free")
        )
        val merged = OpenagentFreeCliCatalog.mergeModelsForPicker(
            official,
            OpenagentFreeCliCatalog.DEFAULT_KILO_FREE_MODELS
        )
        assertEquals(1, merged.count { it.id == "kilo-auto/free" })
        assertTrue(merged.any { it.id == "gpt-5.4" })
        assertFalse(merged.any { it.id.startsWith("omnirush/") || it.id.startsWith("hermes/") })
    }

    @Test
    fun hermesYamlCreatedIdempotentlyWithoutClobberingExistingUserConfig() {
        val dir = java.nio.file.Files.createTempDirectory("openagent-hermes").toFile()
        try {
            OpenagentFreeQuotaRouter.ensureHermesConfigYaml(dir)
            val cfg = java.io.File(dir, ".hermes/config.yaml")
            assertTrue(cfg.exists())
            assertTrue(cfg.readText().contains("Openagent"))
            cfg.writeText("custom: true\n")
            OpenagentFreeQuotaRouter.ensureHermesConfigYaml(dir)
            assertEquals("custom: true\n", cfg.readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun freeModelsForCliRespectsOfficialOnlyAndKiloAttachedFilter() {
        val withKilo = setOf("kilo")
        assertTrue(OpenagentFreeCliCatalog.filterFreeModelsForCli("antigravity", withKilo).isEmpty())
        assertTrue(OpenagentFreeCliCatalog.filterFreeModelsForCli("opencode", withKilo).isEmpty())
        assertTrue(OpenagentFreeCliCatalog.filterFreeModelsForCli("freebuff", withKilo).isEmpty())
        assertTrue(OpenagentFreeCliCatalog.filterFreeModelsForCli("kilo", withKilo).isEmpty())

        for (cli in listOf("codex", "claude", "deepseek")) {
            val models = OpenagentFreeCliCatalog.filterFreeModelsForCli(cli, withKilo)
            assertTrue("Expected Kilo Auto Free for $cli", models.any { it.id == "kilo-auto/free" })
            val disabled = OpenagentFreeCliCatalog.filterFreeModelsForCli(cli, setOf("other"))
            assertTrue(disabled.isEmpty())
        }
    }

    @Test
    fun catalogMetadataAndLinuxBootstrapMatchSpec() {
        assertEquals("V1.0.0 Hv-beta", OpenagentFreeCliCatalog.DISPLAY_VERSION)
        assertEquals("hyprontech.pvt.ltd@gmail.com", OpenagentFreeCliCatalog.SUPPORT_EMAIL)
        assertEquals("https://website-eight-lilac-65.vercel.app/", OpenagentFreeCliCatalog.WEBSITE_URL)
        assertEquals("https://website-eight-lilac-65.vercel.app/privacy", OpenagentFreeCliCatalog.PRIVACY_URL)
        assertEquals("https://website-eight-lilac-65.vercel.app/terms", OpenagentFreeCliCatalog.TERMS_URL)
        assertEquals("~350 MB", LocalEnvironmentManager.BOOTSTRAP_SIZE_LABEL)
        assertTrue(TermuxTool.ARCHIVES.packages.contains("curl"))
        assertTrue(TermuxTool.recommended.containsAll(
            listOf(TermuxTool.GIT, TermuxTool.PYTHON, TermuxTool.NODE, TermuxTool.ZSH, TermuxTool.CLANG, TermuxTool.SSH)
        ))
    }
}
