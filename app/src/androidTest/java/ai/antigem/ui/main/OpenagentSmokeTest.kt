package ai.antigem.ui.main

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import ai.antigem.BuildConfig
import ai.antigem.MainActivity
import ai.antigem.data.local.TermuxExecutionPolicy
import kotlinx.coroutines.runBlocking
import android.os.Build
import ai.antigem.data.local.CustomProviderSpec
import ai.antigem.data.local.CustomProviderType
import ai.antigem.data.local.LocalEnvironmentManager
import ai.antigem.data.local.OpenagentCustomProviders
import ai.antigem.data.local.OpenagentFreeQuotaRouter
import ai.antigem.data.local.OpenagentKeyVault
import ai.antigem.ui.ads.OpenagentBannerAd
import ai.antigem.ui.ads.OpenagentWorkingLoopIndicator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class OpenagentSmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun mainActivityLaunchesWithoutCrash() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertFalse(activity.isFinishing)
                assertFalse(activity.isDestroyed)
            }
        }
    }

    @Test
    fun keyVaultEncryptsAndIsolatesPerUserScope() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        try {
            OpenagentKeyVault.setActiveUserScope("smoke_user_a")
            OpenagentKeyVault.setKey(ctx, "OPENAI_API_KEY", "sk-user-a-secret-123456")
            assertEquals("sk-user-a-secret-123456", OpenagentKeyVault.getKey(ctx, "OPENAI_API_KEY"))

            // Raw SharedPreferences value must be encrypted (never plaintext)
            val rawPref = ctx.getSharedPreferences(
                OpenagentKeyVault.prefsNameForUser("smoke_user_a"),
                Context.MODE_PRIVATE
            ).getString("OPENAI_API_KEY", "") ?: ""
            assertFalse(rawPref.contains("sk-user-a-secret-123456"))

            // User B must not see User A's keys
            OpenagentKeyVault.setActiveUserScope("smoke_user_b")
            assertNull(OpenagentKeyVault.getKey(ctx, "OPENAI_API_KEY"))
        } finally {
            OpenagentKeyVault.setActiveUserScope("smoke_user_a")
            OpenagentKeyVault.clearAll(ctx, clearCustomPrefixKeys = false)
            OpenagentKeyVault.setActiveUserScope("smoke_user_b")
            OpenagentKeyVault.clearAll(ctx, clearCustomPrefixKeys = false)
            OpenagentKeyVault.setActiveUserScope(null)
        }
    }

    @Test
    fun customProvidersCleanStaleCodexTomlWhenDeleted() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val codexCfg = File(LocalEnvironmentManager.getHomeDir(ctx), ".codex/config.toml")
        try {
            OpenagentCustomProviders.setActiveUserScope("smoke_prov_user")
            val spec = CustomProviderSpec(
                id = "smokeprov1",
                displayName = "Smoke Provider",
                type = CustomProviderType.OPENAI_COMPAT,
                baseUrl = "https://example.invalid/v1",
                modelId = "test-model",
                targetClis = setOf("codex")
            )
            OpenagentCustomProviders.save(ctx, spec, "sk-smoke-key")
            assertTrue(codexCfg.exists())
            assertTrue(codexCfg.readText().contains("[model_providers.custom_smokeprov1]"))

            OpenagentCustomProviders.delete(ctx, "smokeprov1")
            assertFalse(codexCfg.readText().contains("[model_providers.custom_smokeprov1]"))

            OpenagentFreeQuotaRouter.markWizardCompleted(ctx, "codex")
            OpenagentFreeQuotaRouter.clearAllUserQuotaData(ctx)
            assertFalse(OpenagentFreeQuotaRouter.isWizardCompleted(ctx, "codex"))
        } finally {
            OpenagentCustomProviders.clearAll(ctx)
            OpenagentCustomProviders.setActiveUserScope(null)
            OpenagentKeyVault.setActiveUserScope(null)
        }
    }

    @Test
    fun bannerAdAndWorkingLoopIndicatorRenderCleanly() {
        composeRule.setContent {
            MaterialTheme {
                OpenagentWorkingLoopIndicator(active = true, statusText = "Openagent Working")
                OpenagentBannerAd(renderLiveAdView = false)
            }
        }
        composeRule.onNodeWithText("Openagent Working").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Openagent Banner Ad").assertExists()
    }

    @Test
    fun targetSdkAndWxPolicyMatchDistributionFlavor() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val targetSdk = ctx.applicationInfo.targetSdkVersion
        if (BuildConfig.IS_PLAY_FLAVOR) {
            assertEquals(36, targetSdk)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                assertTrue(TermuxExecutionPolicy.isAppDataExecutionBlocked(ctx))
                val logs = mutableListOf<String>()
                val res = LocalEnvironmentManager.executeCommandLive(ctx, "echo ok") { logs.add(it) }
                assertEquals(126, res.exitCode)
                assertTrue(res.output.contains("W^X"))
            }
        } else {
            assertEquals(28, targetSdk)
            assertFalse(TermuxExecutionPolicy.isAppDataExecutionBlocked(ctx))
        }
    }
}
