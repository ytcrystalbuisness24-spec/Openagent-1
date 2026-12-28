package ai.antigem.data.local

import ai.antigem.ui.components.pet.PetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenagentFreeQuotaTest {

    @Test
    fun keyVaultSupportsOfficialAndUniversalKeysOnly() {
        assertTrue(OpenagentKeyVault.SUPPORTED_KEYS.any { it.first == "OPENAGENT_UNIVERSAL_API_KEY" })
        assertFalse(OpenagentKeyVault.SUPPORTED_KEYS.any { it.first in setOf("FREEBUFF_TOKEN", "OMNIRUSH_TOKEN", "HERMES_API_KEY") })
    }

    @Test
    fun petKindHasThreeOriginalOpenagentMascotsAndLegacyFallback() {
        assertEquals(
            listOf("tom", "jerry", "pom"),
            PetKind.drawn.map { it.id }
        )
        assertEquals(PetKind.TOM, PetKind.of("astra"))
        assertEquals(PetKind.TOM, PetKind.of("orbit"))
        assertEquals(PetKind.JERRY, PetKind.of("spark"))
        assertEquals(PetKind.POM, PetKind.of("nova"))
        assertEquals(listOf("Orbit", "Spark", "Nova"), PetKind.drawn.map { it.displayName })
        assertEquals(5, OpenagentFreeCliCatalog.PRIMARY_CLIS.size)
    }

    @Test
    fun catalogMetadataAndLinuxBootstrapMatchSpec() {
        assertEquals("v1.0.0", OpenagentFreeCliCatalog.DISPLAY_VERSION)
        assertEquals("hyprontech.pvt.ltd@gmail.com", OpenagentFreeCliCatalog.SUPPORT_EMAIL)
        assertEquals("https://website-eight-lilac-65.vercel.app/", OpenagentFreeCliCatalog.WEBSITE_URL)
        assertEquals("https://website-eight-lilac-65.vercel.app/privacy", OpenagentFreeCliCatalog.PRIVACY_URL)
        assertEquals("https://website-eight-lilac-65.vercel.app/terms", OpenagentFreeCliCatalog.TERMS_URL)
        assertEquals("~350 MB", LocalEnvironmentManager.BOOTSTRAP_SIZE_LABEL)
        assertTrue(TermuxTool.ARCHIVES.packages.contains("curl"))
        assertTrue(TermuxTool.recommended.containsAll(
            listOf(TermuxTool.GIT, TermuxTool.PYTHON, TermuxTool.NODE, TermuxTool.ZSH, TermuxTool.CLANG, TermuxTool.SSH)
        ))
        assertEquals(
            "ytcrystalbuisness24-spec/Openagent-1",
            AndroidRuntimeCompat.normalizeGitHubSlug("https://github.com/ytcrystalbuisness24-spec/Openagent-1.git")
        )
        assertEquals(
            "owner/repo",
            AndroidRuntimeCompat.normalizeGitHubSlug("owner/repo")
        )
        assertEquals(
            "gemini-2.5-flash",
            ai.antigem.data.agent.local.PlayDirectCloudClient.defaultModelForType(CustomProviderType.GOOGLE_COMPAT)
        )
        assertEquals(
            "Hello",
            ai.antigem.data.agent.local.PlayDirectCloudClient.extractSseDelta(
                """{"choices":[{"delta":{"content":"Hello"}}]}""",
                isAnthropic = false
            )
        )
        assertEquals(
            "Hi",
            ai.antigem.data.agent.local.PlayDirectCloudClient.extractSseDelta(
                """{"type":"content_block_delta","delta":{"text":"Hi"}}""",
                isAnthropic = true
            )
        )
    }
}
