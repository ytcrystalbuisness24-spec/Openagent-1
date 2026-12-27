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
    }
}
