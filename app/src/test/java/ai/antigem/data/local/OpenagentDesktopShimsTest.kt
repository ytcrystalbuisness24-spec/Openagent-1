package ai.antigem.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OpenagentDesktopShimsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun syncShimsCreatesExecutableBrowserClipboardAndNotifyWrappers() {
        val root = tempFolder.newFolder("termux")
        val home = File(root, "home").apply { mkdirs() }
        val prefix = File(root, "usr").apply { mkdirs() }
        File(prefix, "bin").mkdirs()
        File(prefix, "etc").mkdirs()
        File(prefix, "bin/zsh").writeText("#!/bin/sh\n")

        val shimDir = OpenagentDesktopShims.syncShims(home, prefix)

        val expected = listOf(
            "openagent-open", "xdg-open", "open", "sensible-browser", "x-www-browser",
            "xclip", "xsel", "wl-copy", "wl-paste", "pbcopy", "pbpaste",
            "notify-send", "openagent-edit"
        )
        expected.forEach { name ->
            val shim = File(shimDir, name)
            assertTrue("Expected shim $name", shim.isFile)
            assertTrue("Expected shim $name executable", shim.canExecute())
            assertTrue("Expected ~/.local/bin/$name fallback", File(home, ".local/bin/$name").isFile)
        }

        assertTrue(File(shimDir, "xdg-open").readText().contains("termux-open-url"))
        assertTrue(File(shimDir, "xclip").readText().contains("termux-clipboard-get"))
        assertTrue(File(shimDir, "xclip").readText().contains("termux-clipboard-set"))
        assertTrue(File(shimDir, "pbpaste").readText().contains("read_mode=1"))
        assertTrue(File(shimDir, "pbcopy").readText().contains("read_mode=0"))
        assertTrue(File(shimDir, "notify-send").readText().contains("termux-notification"))

        val zshEnv = File(prefix, "etc/zshenv").readText()
        assertTrue(zshEnv.contains(OpenagentDesktopShims.BASHRC_MARKER_START))
        assertTrue(zshEnv.contains("openagent-open"))
    }

    @Test
    fun syncShimsPreservesExistingLocalBinAndAvoidsDuplicateBashrcBlocks() {
        val root = tempFolder.newFolder("termux2")
        val home = File(root, "home").apply { mkdirs() }
        val localBin = File(home, ".local/bin").apply { mkdirs() }
        val customXclip = File(localBin, "xclip").apply { writeText("#!/bin/sh\necho custom\n") }
        val bashrc = File(home, ".bashrc").apply { writeText("export CUSTOM_USER_VAR=1\n") }

        OpenagentDesktopShims.syncShims(home, null)
        OpenagentDesktopShims.syncShims(home, null)

        assertEquals("#!/bin/sh\necho custom\n", customXclip.readText())
        val rc = bashrc.readText()
        assertTrue(rc.contains("export CUSTOM_USER_VAR=1"))
        assertEquals(
            1,
            rc.split(OpenagentDesktopShims.BASHRC_MARKER_START).size - 1
        )
        assertFalse(File(root, "usr/etc/zshenv").exists())
        val shimBin = File(home, ".openagent_quotas/bin")
        assertTrue(File(shimBin, "openagent-provider").canExecute())
        assertTrue(File(shimBin, "openagent-provider-sync.py").canExecute())
        assertTrue(File(shimBin, "openagent-key").canExecute())
    }

    @Test
    fun openagentProviderScriptExecutesEndToEndInTempHome() {
        val root = tempFolder.newFolder("termux3")
        val home = File(root, "home").apply { mkdirs() }
        val shimBin = OpenagentDesktopShims.syncShims(home, null)

        val providerScript = File(shimBin, "openagent-provider")
        val keyScript = File(shimBin, "openagent-key")

        // Verify valid POSIX shell syntax for all generated sh scripts
        listOf(
            "openagent-open", "xdg-open", "xclip", "notify-send", "openagent-edit",
            "openagent-provider", "openagent-key"
        ).forEach { name ->
            val p = ProcessBuilder("sh", "-n", File(shimBin, name).absolutePath)
                .redirectErrorStream(true)
                .start()
            val out = p.inputStream.bufferedReader().readText()
            assertEquals("sh -n failed for $name: $out", 0, p.waitFor())
        }

        val addProc = ProcessBuilder(
            "sh", providerScript.absolutePath,
            "add", "Groq Fast", "https://api.groq.com/openai/v1/", "sk-groq-999", "llama-3.3-70b", "openai"
        ).apply {
            environment()["HOME"] = home.absolutePath
            redirectErrorStream(true)
        }.start()
        val addOut = addProc.inputStream.bufferedReader().readText()
        assertEquals("openagent-provider add failed: $addOut", 0, addProc.waitFor())

        val keyProc = ProcessBuilder("sh", keyScript.absolutePath, "CUSTOM_EXTRA_TOKEN", "tok-abc")
            .apply {
                environment()["HOME"] = home.absolutePath
                redirectErrorStream(true)
            }.start()
        val keyOut = keyProc.inputStream.bufferedReader().readText()
        assertEquals("openagent-key failed: $keyOut", 0, keyProc.waitFor())

        val envFile = File(home, ".openagent_quotas/terminal_custom_providers.env").readText()
        assertTrue(envFile.contains("export CUSTOM_PROVIDER_groq_fast='sk-groq-999'"))
        assertTrue(envFile.contains("export OPENAI_API_KEY='sk-groq-999'"))
        assertTrue(envFile.contains("export CUSTOM_EXTRA_TOKEN='tok-abc'"))
        assertTrue(File(home, ".codex/config.toml").readText().contains("[model_providers.custom_groq_fast]"))
        assertTrue(File(home, ".hermes/.env").readText().contains("OPENAI_API_KEY='sk-groq-999'"))
        if (ProcessBuilder("sh", "-c", "command -v python3 >/dev/null 2>&1").start().waitFor() == 0) {
            assertTrue(File(home, ".config/opencode/opencode.json").readText().contains("custom_groq_fast"))
            assertTrue(File(home, ".claude/agy_providers.json").readText().contains("custom-groq-fast"))
            assertTrue(File(home, ".local/share/dsh/config.json").readText().contains("c-groq-fast"))
        }
    }
}
