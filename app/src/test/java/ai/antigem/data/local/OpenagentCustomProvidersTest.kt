package ai.antigem.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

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

    @Test
    fun defaultSpecTargetsAllSupportedClis() {
        val spec = CustomProviderSpec(
            id = "groq_custom",
            displayName = "Groq",
            type = CustomProviderType.OPENAI_COMPAT,
            baseUrl = "https://api.groq.com/openai/v1",
            modelId = "llama-3.3-70b"
        )
        assertEquals(OpenagentCustomProviders.DEFAULT_ALL_CLI_TARGETS, spec.targetClis)
        assertTrue(spec.targetClis.containsAll(listOf("codex", "claude", "opencode", "deepseek", "kilo", "freebuff", "omnirush", "antigravity", "hermes")))
    }

    @Test
    fun syncResolvedToHomeDirAttachesAcrossAllClisAndPreservesUserEntries() {
        val home = Files.createTempDirectory("oa_custom_sync").toFile()
        try {
            File(home, ".codex").mkdirs()
            File(home, ".codex/config.toml").writeText(
                """
                [model_providers.user_manual]
                name = "Manual"
                base_url = "https://manual.example/v1"
                """.trimIndent() + "\n"
            )
            File(home, ".claude").mkdirs()
            File(home, ".claude/agy_providers.json").writeText("""{"providers":[{"id":"user-claude","name":"UserClaude","base_url":"https://u.example","models":[{"id":"m1"}]}],"sessions":{"s1":"m1"}}""")
            File(home, ".local/share/dsh").mkdirs()
            File(home, ".local/share/dsh/config.json").writeText("""{"provider":"deepseek-official","model":"deepseek-chat","keys":{"DEEPSEEK_API_KEY":"ds-real"}}""")

            val spec = CustomProviderSpec(
                id = "my_gw",
                displayName = "My Gateway",
                type = CustomProviderType.OPENROUTER,
                baseUrl = "https://openrouter.ai/api/v1",
                modelId = "qwen/qwen3-coder:free",
                contextLength = 256_000,
                customHeaders = mapOf("X-Title" to "Openagent"),
                targetClis = OpenagentCustomProviders.DEFAULT_ALL_CLI_TARGETS,
                enabled = true
            )
            OpenagentCustomProviders.syncResolvedToHomeDir(home, listOf(ResolvedCustomProvider(spec, "sk-custom-123")))

            val codexToml = File(home, ".codex/config.toml").readText()
            assertTrue(codexToml.contains("[model_providers.user_manual]"))
            assertTrue(codexToml.contains("[model_providers.custom_my_gw]"))
            assertTrue(codexToml.contains("env_key = \"CUSTOM_PROVIDER_my_gw\""))

            val ocBridge = File(home, ".antigem_bridge/opencode/custom_providers.json").readText()
            assertTrue(ocBridge.contains("custom_my_gw"))
            assertTrue(ocBridge.contains("sk-custom-123"))

            val ocCfg = File(home, ".config/opencode/opencode.json").readText()
            assertTrue(ocCfg.contains("custom_my_gw"))
            assertTrue(ocCfg.contains("https://openrouter.ai/api/v1"))

            val claudeBridge = File(home, ".claude/agy_providers.json").readText()
            assertTrue(claudeBridge.contains("user-claude"))
            assertTrue(claudeBridge.contains("custom-my-gw"))

            val dshCfg = File(home, ".local/share/dsh/config.json").readText()
            assertTrue(dshCfg.contains("c-my-gw"))
            assertTrue(dshCfg.contains("ANTIGEM_DSH_KEY_C_MY_GW"))
            assertTrue(dshCfg.contains("ds-real"))

            val hermesEnv = File(home, ".hermes/.env").readText()
            assertTrue(hermesEnv.contains("CUSTOM_PROVIDER_my_gw='sk-custom-123'"))
            assertTrue(hermesEnv.contains("OPENROUTER_API_KEY='sk-custom-123'"))

            // Removing custom providers clears managed sections while preserving existing manual config
            OpenagentCustomProviders.syncResolvedToHomeDir(home, emptyList())
            val codexAfter = File(home, ".codex/config.toml").readText()
            assertTrue(codexAfter.contains("[model_providers.user_manual]"))
            assertFalse(codexAfter.contains("[model_providers.custom_my_gw]"))
            val claudeAfter = File(home, ".claude/agy_providers.json").readText()
            assertTrue(claudeAfter.contains("user-claude"))
            assertFalse(claudeAfter.contains("custom-my-gw"))
            val dshAfter = File(home, ".local/share/dsh/config.json").readText()
            assertTrue(dshAfter.contains("ds-real"))
            assertFalse(dshAfter.contains("c-my-gw"))
        } finally {
            home.deleteRecursively()
        }
    }

    @Test
    fun buildEnvExportsFillsUnsetCliVariablesWithoutOverridingNativeKeys() {
        val spec = CustomProviderSpec(
            id = "or_free",
            displayName = "OR Free",
            type = CustomProviderType.OPENROUTER,
            baseUrl = "https://openrouter.ai/api/v1",
            modelId = "qwen/qwen3-coder",
            targetClis = OpenagentCustomProviders.DEFAULT_ALL_CLI_TARGETS
        )
        val env = OpenagentCustomProviders.buildEnvExports(
            resolved = listOf(ResolvedCustomProvider(spec, "sk-or-custom")),
            existingKeys = mapOf("DEEPSEEK_API_KEY" to "sk-native-ds")
        )
        assertEquals("sk-or-custom", env["CUSTOM_PROVIDER_or_free"])
        assertEquals("https://openrouter.ai/api/v1", env["OPENAGENT_CUSTOM_OR_FREE_BASE_URL"])
        assertEquals("sk-or-custom", env["OPENAI_API_KEY"])
        assertEquals("https://openrouter.ai/api/v1", env["OPENAI_BASE_URL"])
        assertEquals("sk-or-custom", env["OPENROUTER_API_KEY"])
        // Existing native Keystore key MUST NOT be overridden
        assertFalse(env.containsKey("DEEPSEEK_API_KEY"))
    }
}
