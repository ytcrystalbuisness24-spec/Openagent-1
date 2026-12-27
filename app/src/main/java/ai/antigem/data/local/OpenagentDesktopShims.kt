package ai.antigem.data.local

import android.content.Context
import java.io.File

/**
 * Installs lightweight POSIX desktop compatibility shims inside `$HOME/.openagent_quotas/bin`
 * (plus non-destructive symlinks in `$HOME/.local/bin` when absent) so desktop coding CLIs
 * (Codex, Claude Code, OpenCode, Kilo Code, Freebuff, OmniRush, DeepSeek Harness, Hermes)
 * work seamlessly on Android Termux with zero broken desktop assumptions:
 * - Browser / OAuth link opening: `xdg-open`, `open`, `sensible-browser`, `x-www-browser`
 * - System clipboard read/write: `xclip`, `xsel`, `wl-copy`, `wl-paste`, `pbcopy`, `pbpaste`
 * - Completion notifications: `notify-send` -> `termux-notification` / `termux-toast`
 * - Interactive editor fallback & 24-bit color defaults sourced cleanly from `router.env`.
 */
object OpenagentDesktopShims {

    const val BASHRC_MARKER_START = "# >>> Openagent Desktop CLI Bridge >>>"
    const val BASHRC_MARKER_END = "# <<< Openagent Desktop CLI Bridge <<<"

    fun syncShims(context: Context): File {
        val app = context.applicationContext
        val homeDir = LocalEnvironmentManager.getHomeDir(app)
        val prefixDir = LocalEnvironmentManager.getPrefixDir(app)
        return syncShims(homeDir, prefixDir)
    }

    @Synchronized
    fun syncShims(homeDir: File, prefixDir: File? = null): File {
        if (!homeDir.exists()) homeDir.mkdirs()
        val quotaDir = File(homeDir, ".openagent_quotas").apply { mkdirs() }
        val shimDir = File(quotaDir, "bin").apply { mkdirs() }
        val localBin = File(homeDir, ".local/bin").apply { mkdirs() }

        val scripts = linkedMapOf(
            "openagent-open" to browserOpenerScript(),
            "xdg-open" to browserOpenerScript(),
            "open" to macOpenScript(),
            "sensible-browser" to browserOpenerScript(),
            "x-www-browser" to browserOpenerScript(),
            "xclip" to clipboardScript(mode = ClipboardMode.XCLIP),
            "xsel" to clipboardScript(mode = ClipboardMode.XSEL),
            "wl-copy" to clipboardScript(mode = ClipboardMode.SET_ONLY),
            "wl-paste" to clipboardScript(mode = ClipboardMode.GET_ONLY),
            "pbcopy" to clipboardScript(mode = ClipboardMode.SET_ONLY),
            "pbpaste" to clipboardScript(mode = ClipboardMode.GET_ONLY),
            "notify-send" to notifySendScript(),
            "openagent-edit" to editorWrapperScript()
        )

        scripts.forEach { (name, body) ->
            val target = File(shimDir, name)
            writeExecutableIfChanged(target, body)
            // Populate ~/.local/bin only when absent so real Termux packages are never shadowed.
            val alias = File(localBin, name)
            if (!alias.exists()) {
                writeExecutableIfChanged(alias, body)
            }
        }

        ensureRcSourceBlock(File(homeDir, ".bashrc"), quotaDir, shimDir)
        if (prefixDir != null && File(prefixDir, "bin/zsh").exists() && File(prefixDir, "etc").isDirectory) {
            ensureRcSourceBlock(File(prefixDir, "etc/zshenv"), quotaDir, shimDir)
        }
        return shimDir
    }

    private fun writeExecutableIfChanged(file: File, content: String) {
        val normalized = if (content.endsWith("\n")) content else "$content\n"
        if (!file.exists() || runCatching { file.readText() != normalized }.getOrDefault(true)) {
            file.writeText(normalized)
        }
        file.setExecutable(true, false)
    }

    internal fun ensureRcSourceBlock(rcFile: File, quotaDir: File, shimDir: File) {
        val block = """
            $BASHRC_MARKER_START
            export PATH="${shimDir.absolutePath}:${'$'}HOME/.local/bin:${'$'}HOME/.opencode/bin:${'$'}PATH"
            export BROWSER="${File(shimDir, "openagent-open").absolutePath}"
            export EDITOR="${'$'}{EDITOR:-nano}"
            export VISUAL="${'$'}{VISUAL:-${'$'}EDITOR}"
            export COLORTERM="${'$'}{COLORTERM:-truecolor}"
            export PAGER="${'$'}{PAGER:-less -R}"
            if [ -f "${File(quotaDir, "router.env").absolutePath}" ]; then
                . "${File(quotaDir, "router.env").absolutePath}"
            fi
            $BASHRC_MARKER_END
        """.trimIndent()

        val existing = if (rcFile.exists()) rcFile.readText() else ""
        if (existing.contains(BASHRC_MARKER_START)) {
            val regex = Regex("""${Regex.escape(BASHRC_MARKER_START)}[\s\S]*?${Regex.escape(BASHRC_MARKER_END)}""")
            val updated = regex.replace(existing) { block }
            if (updated != existing) {
                rcFile.writeText(if (updated.endsWith("\n")) updated else "$updated\n")
            }
            return
        }
        val sep = when {
            existing.isEmpty() -> ""
            existing.endsWith("\n") -> "\n"
            else -> "\n\n"
        }
        rcFile.parentFile?.mkdirs()
        rcFile.writeText(existing + sep + block + "\n")
    }

    private fun browserOpenerScript(): String = """
        #!/usr/bin/env sh
        set -u
        while [ "${'$'}#" -gt 0 ]; do
            case "${'$'}1" in
                --) shift; break ;;
                -*) shift ;;
                *) break ;;
            esac
        done
        target="${'$'}{1:-}"
        [ -z "${'$'}target" ] && exit 1
        if [ -n "${'$'}{PREFIX:-}" ] && [ -x "${'$'}PREFIX/bin/xdg-open" ] && [ "${'$'}PREFIX/bin/xdg-open" != "${'$'}0" ]; then
            exec "${'$'}PREFIX/bin/xdg-open" "${'$'}target"
        fi
        if command -v termux-open-url >/dev/null 2>&1; then
            exec termux-open-url "${'$'}target"
        fi
        if command -v termux-open >/dev/null 2>&1; then
            exec termux-open "${'$'}target"
        fi
        if command -v am >/dev/null 2>&1; then
            exec am start --user 0 -a android.intent.action.VIEW -d "${'$'}target" >/dev/null 2>&1
        fi
        echo "Openagent URL: ${'$'}target"
        exit 0
    """.trimIndent()

    private fun macOpenScript(): String = """
        #!/usr/bin/env sh
        # macOS `open` compatibility shim for desktop CLIs running on Android Termux.
        exec "${'$'}(dirname "${'$'}0")/openagent-open" "${'$'}@"
    """.trimIndent()

    private enum class ClipboardMode { XCLIP, XSEL, SET_ONLY, GET_ONLY }

    private fun clipboardScript(mode: ClipboardMode): String {
        val detectRead = when (mode) {
            ClipboardMode.GET_ONLY -> "read_mode=1"
            ClipboardMode.SET_ONLY -> "read_mode=0"
            ClipboardMode.XCLIP, ClipboardMode.XSEL -> """
                read_mode=0
                for arg in "${'$'}@"; do
                    case "${'$'}arg" in
                        -o|--output|-ob|-op|--print) read_mode=1 ;;
                    esac
                done
            """.trimIndent()
        }
        return """
            #!/usr/bin/env sh
            $detectRead
            if [ "${'$'}read_mode" -eq 1 ]; then
                if command -v termux-clipboard-get >/dev/null 2>&1; then
                    exec termux-clipboard-get
                fi
                exit 1
            else
                if command -v termux-clipboard-set >/dev/null 2>&1; then
                    exec termux-clipboard-set
                fi
                cat >/dev/null
                exit 0
            fi
        """.trimIndent()
    }

    private fun notifySendScript(): String = """
        #!/usr/bin/env sh
        title=""
        body=""
        skip_next=0
        for arg in "${'$'}@"; do
            if [ "${'$'}skip_next" -eq 1 ]; then
                skip_next=0
                continue
            fi
            case "${'$'}arg" in
                -u|-t|-i|-a|-c|-h|--urgency|--expire-time|--icon|--app-name|--category|--hint)
                    skip_next=1
                    ;;
                -*=*) ;;
                -*) ;;
                *)
                    if [ -z "${'$'}title" ]; then
                        title="${'$'}arg"
                    elif [ -z "${'$'}body" ]; then
                        body="${'$'}arg"
                    else
                        body="${'$'}body ${'$'}arg"
                    fi
                    ;;
            esac
        done
        if command -v termux-notification >/dev/null 2>&1; then
            exec termux-notification --title "${'$'}{title:-Openagent}" --content "${'$'}{body:-Task finished}"
        fi
        if command -v termux-toast >/dev/null 2>&1; then
            exec termux-toast "${'$'}{title:-Openagent}${'$'}{body:+: ${'$'}body}"
        fi
        exit 0
    """.trimIndent()

    private fun editorWrapperScript(): String = """
        #!/usr/bin/env sh
        for candidate in nano nvim vim vi; do
            if command -v "${'$'}candidate" >/dev/null 2>&1; then
                exec "${'$'}candidate" "${'$'}@"
            fi
        done
        echo "No terminal editor installed (run: pkg install nano)" >&2
        exit 1
    """.trimIndent()
}
