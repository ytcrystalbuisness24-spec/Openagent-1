package ai.antigem.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenagentCustomProvidersTest {

    @Test
    fun roundTripsCustomProviderSpecsIncludingHeadersAndTargetClis() {
        val input = listOf(
            CustomProviderSpec(
                id = "prov_1",
                displayName = "My OpenRouter Endpoint",
                type = CustomProviderType.OPENROUTER,
                baseUrl = "https://openrouter.ai/api/v1",
                modelId = "qwen/qwen3-coder:free",
                contextLength = 256_000,
                customHeaders = mapOf("HTTP-Referer" to "https://openagent.app", "X-Title" to "Openagent"),
                targetClis = setOf("opencode", "codex", "claude"),
                enabled = true
            ),
            CustomProviderSpec(
                id = "prov_2",
                displayName = "Local OmniRoute",
                type = CustomProviderType.OPENAI_COMPAT,
                baseUrl = "http://127.0.0.1:20128/v1",
                modelId = "gpt-4o-mini",
                contextLength = 128_000,
                customHeaders = emptyMap(),
                targetClis = setOf("opencode", "hermes"),
                enabled = false
            )
        )

        val json = OpenagentCustomProviders.serializeList(input)
        val restored = OpenagentCustomProviders.deserializeList(json)
        assertEquals(2, restored.size)
        assertEquals("prov_1", restored[0].id)
        assertEquals("My OpenRouter Endpoint", restored[0].displayName)
        assertEquals(CustomProviderType.OPENROUTER, restored[0].type)
        assertEquals(256_000, restored[0].contextLength)
        assertEquals("Openagent", restored[0].customHeaders["X-Title"])
        assertEquals(setOf("opencode", "codex", "claude"), restored[0].targetClis)
        assertTrue(restored[0].enabled)
        assertEquals(CustomProviderType.OPENAI_COMPAT, restored[1].type)
        assertEquals(setOf("opencode", "hermes"), restored[1].targetClis)
        assertEquals(false, restored[1].enabled)
    }

    @Test
    fun vaultKeyNameSanitizesProviderId() {
        val spec = CustomProviderSpec(
            id = "custom-api.01",
            displayName = "Test",
            type = CustomProviderType.CUSTOM,
            baseUrl = "https://example.com/v1",
            modelId = "model-a"
        )
        assertEquals("CUSTOM_PROVIDER_custom_api_01", spec.vaultKeyName)
    }

    @Test
    fun customProviderStorageIsolatesSignedInUsers() {
        assertEquals("openagent_custom_providers", OpenagentCustomProviders.prefsNameForUser(null))
        val a = OpenagentCustomProviders.prefsNameForUser("uid_alpha")
        val b = OpenagentCustomProviders.prefsNameForUser("uid_beta")
        assertNotEquals(a, b)
        assertNotEquals("openagent_custom_providers", a)
    }
}
