package ai.antigem.data.local

import ai.antigem.domain.model.AiModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenagentFreeQuotaTest {

    @Test
    fun primaryFiveClisAndOptionalSettingsClisFollowGenuineSpec() {
        assertEquals(
            listOf("antigravity", "codex", "claude", "opencode", "deepseek"),
            OpenagentFreeCliCatalog.PRIMARY_CLIS.map { it.id }
        )
        assertEquals(
            listOf(1, 2, 3, 4, 5),
            OpenagentFreeCliCatalog.PRIMARY_CLIS.map { it.stepOrder }
        )
        assertEquals(
            listOf("kilo", "opencode_zen"),
            OpenagentFreeCliCatalog.OPTIONAL_SETTINGS_CLIS.map { it.id }
        )
        assertTrue(OpenagentFreeCliCatalog.OPTIONAL_SETTINGS_CLIS.all { it.optionalInSettings })
        assertEquals(
            listOf("codex", "claude", "opencode", "deepseek"),
            OpenagentFreeCliCatalog.QUOTA_CASCADE_CLIS.map { it.id }
        )
        assertEquals(
            listOf("official", "opencode_zen", "kilo"),
            OpenagentFreeCliCatalog.chainedStepsForCli("codex").map { it.id }
        )
        assertEquals(
            listOf("official", "kilo"),
            OpenagentFreeCliCatalog.chainedStepsForCli("opencode").map { it.id }
        )
        assertFalse(OpenagentFreeCliCatalog.PRIMARY_CLIS.any { it.id == "cursor" })
        assertTrue(OpenagentKeyVault.SUPPORTED_KEYS.any { it.first == "OPENAGENT_UNIVERSAL_API_KEY" })
        assertFalse(OpenagentKeyVault.SUPPORTED_KEYS.any { it.first in setOf("FREEBUFF_TOKEN", "OMNIRUSH_TOKEN", "HERMES_API_KEY") })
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
    fun petKindHasThreeOriginalOpenagentMascotsAndLegacyFallback() {
        assertEquals(
            listOf("tom", "jerry", "pom"),
            ai.antigem.ui.components.pet.PetKind.drawn.map { it.id }
        )
        assertEquals(ai.antigem.ui.components.pet.PetKind.TOM, ai.antigem.ui.components.pet.PetKind.of("astra"))
        assertEquals(ai.antigem.ui.components.pet.PetKind.TOM, ai.antigem.ui.components.pet.PetKind.of("gemmy"))
        assertEquals(ai.antigem.ui.components.pet.PetKind.JERRY, ai.antigem.ui.components.pet.PetKind.of("jerry"))
        assertEquals(ai.antigem.ui.components.pet.PetKind.POM, ai.antigem.ui.components.pet.PetKind.of("pom"))
    }

    @Test
    fun freeModelsForCliRespectsOfficialOnlyAndKiloAttachedFilter() {
        val withKilo = setOf("kilo")
        assertTrue(OpenagentFreeCliCatalog.filterFreeModelsForCli("antigravity", withKilo).isEmpty())

        for (cli in listOf("codex", "claude", "opencode", "deepseek")) {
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
