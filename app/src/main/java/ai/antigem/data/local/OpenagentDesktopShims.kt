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
            "openagent-edit" to editorWrapperScript(),
            "openagent-provider" to customProviderCliScript(quotaDir),
            "openagent-provider-sync.py" to customProviderPythonSyncScript(),
            "openagent-key" to keySetterCliScript(quotaDir)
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

    private fun keySetterCliScript(quotaDir: File): String = """
        #!/usr/bin/env sh
        set -eu
        ENV_FILE="${quotaDir.absolutePath}/terminal_custom_providers.env"
        if [ "${'$'}#" -lt 2 ]; then
            echo "Usage: openagent-key <ENV_VAR_NAME> <API_KEY>" >&2
            exit 1
        fi
        VAR_NAME="${'$'}(printf '%s' "${'$'}1" | tr -cd 'A-Za-z0-9_')"
        VAR_VAL="${'$'}2"
        if [ -z "${'$'}VAR_NAME" ]; then
            echo "Invalid variable name" >&2
            exit 1
        fi
        mkdir -p "${quotaDir.absolutePath}"
        touch "${'$'}ENV_FILE"
        chmod 600 "${'$'}ENV_FILE"
        ESCAPED_VAL="${'$'}(printf '%s' "${'$'}VAR_VAL" | sed "s/'/'\"'\"'/g")"
        TMP_FILE="${'$'}{ENV_FILE}.tmp"
        grep -v "^export ${'$'}{VAR_NAME}=" "${'$'}ENV_FILE" > "${'$'}TMP_FILE" || true
        printf "export %s='%s'\n" "${'$'}VAR_NAME" "${'$'}ESCAPED_VAL" >> "${'$'}TMP_FILE"
        mv "${'$'}TMP_FILE" "${'$'}ENV_FILE"
        chmod 600 "${'$'}ENV_FILE"
        echo "Saved ${'$'}VAR_NAME across Openagent CLI shells (reload via: . \"${'$'}ENV_FILE\")"
    """.trimIndent()

    private fun customProviderCliScript(quotaDir: File): String = """
        #!/usr/bin/env sh
        set -eu
        QUOTA_DIR="${quotaDir.absolutePath}"
        ENV_FILE="${'$'}QUOTA_DIR/terminal_custom_providers.env"
        HOME_DIR="${'$'}{HOME:-${quotaDir.parentFile?.absolutePath ?: "/data/user/0/ai.antigem/files/home"}}"

        usage() {
            cat <<'EOF'
        Openagent Auto-Attach Custom Provider Helper
        Usage:
          openagent-provider add <name> <base_url> <api_key> [model] [openai|anthropic|google|deepseek|openrouter]
          openagent-provider list
          openagent-provider remove <id>
          openagent-provider env
        EOF
        }

        escape_sh() {
            printf '%s' "${'$'}1" | sed "s/'/'\"'\"'/g"
        }

        sanitize_id() {
            printf '%s' "${'$'}1" | tr '[:upper:]' '[:lower:]' | tr -cs 'a-z0-9' '_' | sed 's/^_//; s/_${'$'}//'
        }

        upsert_env() {
            VAR="${'$'}1"
            VAL="${'$'}(escape_sh "${'$'}2")"
            mkdir -p "${'$'}QUOTA_DIR"
            touch "${'$'}ENV_FILE"
            chmod 600 "${'$'}ENV_FILE"
            TMP="${'$'}{ENV_FILE}.tmp"
            grep -v "^export ${'$'}{VAR}=" "${'$'}ENV_FILE" > "${'$'}TMP" || true
            printf "export %s='%s'\n" "${'$'}VAR" "${'$'}VAL" >> "${'$'}TMP"
            mv "${'$'}TMP" "${'$'}ENV_FILE"
            chmod 600 "${'$'}ENV_FILE"
        }

        CMD="${'$'}{1:-}"
        case "${'$'}CMD" in
            env)
                [ -f "${'$'}ENV_FILE" ] && cat "${'$'}ENV_FILE"
                exit 0
                ;;
            list)
                echo "=== Managed Custom Providers (App UI) ==="
                if [ -f "${'$'}HOME_DIR/.openagent_custom_providers.json" ]; then
                    cat "${'$'}HOME_DIR/.openagent_custom_providers.json"
                else
                    echo "[]"
                fi
                echo "=== Terminal Attached Keys ==="
                if [ -f "${'$'}ENV_FILE" ]; then
                    grep '^export ' "${'$'}ENV_FILE" | sed "s/=.*'/=<configured>'/" || true
                else
                    echo "(none)"
                fi
                exit 0
                ;;
            remove)
                RAW_ID="${'$'}{2:-}"
                [ -z "${'$'}RAW_ID" ] && usage && exit 1
                CID="${'$'}(sanitize_id "${'$'}RAW_ID")"
                UPPER_ID="${'$'}(printf '%s' "${'$'}CID" | tr '[:lower:]' '[:upper:]')"
                if [ -f "${'$'}ENV_FILE" ]; then
                    TMP="${'$'}{ENV_FILE}.tmp"
                    grep -vE "^export (CUSTOM_PROVIDER_${'$'}CID|OPENAGENT_CUSTOM_${'$'}UPPER_ID)_" "${'$'}ENV_FILE" | grep -v "^export CUSTOM_PROVIDER_${'$'}CID=" > "${'$'}TMP" || true
                    mv "${'$'}TMP" "${'$'}ENV_FILE"
                fi
                if [ -f "${'$'}HOME_DIR/.codex/config.toml" ]; then
                    awk -v hdr="[model_providers.custom_${'$'}CID]" '
                        ${'$'}0 == hdr { skip=1; next }
                        /^\[/ { skip=0 }
                        !skip { print }
                    ' "${'$'}HOME_DIR/.codex/config.toml" > "${'$'}HOME_DIR/.codex/config.toml.tmp" && mv "${'$'}HOME_DIR/.codex/config.toml.tmp" "${'$'}HOME_DIR/.codex/config.toml"
                fi
                echo "Removed custom provider '${'$'}CID'"
                exit 0
                ;;
            add)
                NAME="${'$'}{2:-}"
                BASE_URL="${'$'}{3:-}"
                API_KEY="${'$'}{4:-}"
                MODEL="${'$'}{5:-gpt-4o-mini}"
                PTYPE="${'$'}{6:-openai}"
                if [ -z "${'$'}NAME" ] || [ -z "${'$'}BASE_URL" ] || [ -z "${'$'}API_KEY" ]; then
                    usage >&2
                    exit 1
                fi
                BASE_URL="${'$'}(printf '%s' "${'$'}BASE_URL" | sed 's:/*${'$'}::')"
                CID="${'$'}(sanitize_id "${'$'}NAME")"
                [ -z "${'$'}CID" ] && CID="custom"
                UPPER_ID="${'$'}(printf '%s' "${'$'}CID" | tr '[:lower:]' '[:upper:]')"
                ENV_KEY="CUSTOM_PROVIDER_${'$'}CID"

                upsert_env "${'$'}ENV_KEY" "${'$'}API_KEY"
                upsert_env "OPENAGENT_CUSTOM_${'$'}{UPPER_ID}_BASE_URL" "${'$'}BASE_URL"
                upsert_env "OPENAGENT_CUSTOM_${'$'}{UPPER_ID}_MODEL" "${'$'}MODEL"
                case "${'$'}PTYPE" in
                    anthropic)
                        upsert_env "ANTHROPIC_API_KEY" "${'$'}API_KEY"
                        upsert_env "ANTHROPIC_BASE_URL" "${'$'}BASE_URL"
                        ;;
                    deepseek)
                        upsert_env "DEEPSEEK_API_KEY" "${'$'}API_KEY"
                        upsert_env "DEEPSEEK_BASE_URL" "${'$'}BASE_URL"
                        upsert_env "OPENAI_API_KEY" "${'$'}API_KEY"
                        upsert_env "OPENAI_BASE_URL" "${'$'}BASE_URL"
                        ;;
                    google)
                        upsert_env "GEMINI_API_KEY" "${'$'}API_KEY"
                        ;;
                    openrouter)
                        upsert_env "OPENROUTER_API_KEY" "${'$'}API_KEY"
                        upsert_env "OPENAI_API_KEY" "${'$'}API_KEY"
                        upsert_env "OPENAI_BASE_URL" "${'$'}BASE_URL"
                        upsert_env "HERMES_API_KEY" "${'$'}API_KEY"
                        ;;
                    *)
                        upsert_env "OPENAI_API_KEY" "${'$'}API_KEY"
                        upsert_env "OPENAI_BASE_URL" "${'$'}BASE_URL"
                        upsert_env "HERMES_API_KEY" "${'$'}API_KEY"
                        ;;
                esac

                mkdir -p "${'$'}HOME_DIR/.codex"
                TOML="${'$'}HOME_DIR/.codex/config.toml"
                touch "${'$'}TOML"
                awk -v hdr="[model_providers.custom_${'$'}CID]" '
                    ${'$'}0 == hdr { skip=1; next }
                    /^\[/ { skip=0 }
                    !skip { print }
                ' "${'$'}TOML" > "${'$'}TOML.tmp" && mv "${'$'}TOML.tmp" "${'$'}TOML"
                {
                    echo ""
                    echo "[model_providers.custom_${'$'}CID]"
                    echo "name = \"${'$'}NAME\""
                    echo "base_url = \"${'$'}BASE_URL\""
                    echo "wire_api = \"responses\""
                    echo "env_key = \"${'$'}ENV_KEY\""
                } >> "${'$'}TOML"

                mkdir -p "${'$'}HOME_DIR/.hermes"
                printf "OPENAI_BASE_URL='%s'\nOPENAI_API_KEY='%s'\n" "${'$'}BASE_URL" "${'$'}(escape_sh "${'$'}API_KEY")" >> "${'$'}HOME_DIR/.hermes/.env"

                if command -v python3 >/dev/null 2>&1 && [ -x "${'$'}QUOTA_DIR/bin/openagent-provider-sync.py" ]; then
                    OA_HOME="${'$'}HOME_DIR" OA_ID="${'$'}CID" OA_NAME="${'$'}NAME" OA_URL="${'$'}BASE_URL" OA_KEY="${'$'}API_KEY" OA_MODEL="${'$'}MODEL" OA_TYPE="${'$'}PTYPE" \
                        python3 "${'$'}QUOTA_DIR/bin/openagent-provider-sync.py" add
                fi

                echo "Attached custom provider '${'$'}NAME' (${'$'}BASE_URL) to Codex, OpenCode, Claude Code, DeepSeek Harness, Hermes & shell env."
                echo "Run '. \"${'$'}ENV_FILE\"' or open a new shell to activate exports immediately."
                exit 0
                ;;
            *)
                usage >&2
                exit 1
                ;;
        esac
    """.trimIndent()

    private fun customProviderPythonSyncScript(): String = """
        #!/usr/bin/env python3
        import json
        import os
        import pathlib
        import sys

        mode = sys.argv[1] if len(sys.argv) > 1 else "add"
        home = pathlib.Path(os.environ["OA_HOME"])
        cid = os.environ["OA_ID"]

        def load_json(path, default):
            try:
                return json.loads(path.read_text()) if path.exists() else default
            except Exception:
                return default

        def write_json(path, data):
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(json.dumps(data, indent=2) + "\n")

        oc_id = f"custom_{cid}"[:40]
        cl_id = f"custom-{cid.replace('_', '-')}"[:40]
        dsh_id = f"c-{cid.replace('_', '-')}"[:32]
        dsh_key = f"ANTIGEM_DSH_KEY_{dsh_id.upper().replace('-', '_')}"

        if mode == "remove":
            bp = home / ".antigem_bridge/opencode/custom_providers.json"
            if bp.exists():
                write_json(bp, [x for x in load_json(bp, []) if x.get("id") != oc_id])
            op = home / ".config/opencode/opencode.json"
            if op.exists():
                cfg = load_json(op, {})
                provs = cfg.get("providers")
                if isinstance(provs, dict) and oc_id in provs:
                    del provs[oc_id]
                    write_json(op, cfg)
            cp = home / ".claude/agy_providers.json"
            if cp.exists():
                cfg = load_json(cp, {"providers": []})
                cfg["providers"] = [x for x in cfg.get("providers", []) if x.get("id") != cl_id]
                write_json(cp, cfg)
            dp = home / ".local/share/dsh/config.json"
            if dp.exists():
                cfg = load_json(dp, {})
                cfg["custom_providers"] = [x for x in cfg.get("custom_providers", []) if x.get("id") != dsh_id]
                keys = cfg.get("keys")
                if isinstance(keys, dict) and dsh_key in keys:
                    del keys[dsh_key]
                write_json(dp, cfg)
            sys.exit(0)

        name = os.environ["OA_NAME"]
        url = os.environ["OA_URL"]
        key = os.environ["OA_KEY"]
        model = os.environ["OA_MODEL"]
        ptype = os.environ["OA_TYPE"]

        # 1. OpenCode (~/.antigem_bridge/opencode/custom_providers.json & ~/.config/opencode/opencode.json)
        kind = "anthropic" if ptype == "anthropic" else "openai"
        bp = home / ".antigem_bridge/opencode/custom_providers.json"
        bridge_list = [x for x in load_json(bp, []) if x.get("id") != oc_id]
        bridge_list.append({
            "id": oc_id,
            "name": name,
            "kind": kind,
            "base_url": url,
            "api_key": key,
            "models": [{"id": model, "name": model, "images": True}],
        })
        write_json(bp, bridge_list)

        op = home / ".config/opencode/opencode.json"
        oc_cfg = load_json(op, {"${'$'}schema": "https://opencode.ai/config.json", "providers": {}})
        provs = oc_cfg.setdefault("providers", {})
        pkg = "@opencode/ai/providers/anthropic-compatible" if kind == "anthropic" else "@opencode/ai/providers/openai-compatible"
        provs[oc_id] = {
            "name": name,
            "package": pkg,
            "settings": {"baseURL": url, "apiKey": key},
            "models": {model: {"name": model}},
        }
        write_json(op, oc_cfg)

        # 2. Claude Code (~/.claude/agy_providers.json)
        cp = home / ".claude/agy_providers.json"
        cl_cfg = load_json(cp, {"providers": []})
        cl_list = [x for x in cl_cfg.get("providers", []) if x.get("id") != cl_id]
        cl_list.append({
            "id": cl_id,
            "name": name,
            "base_url": url,
            "api_key": key,
            "auth_mode": "x-api-key" if kind == "anthropic" else "bearer",
            "models": [{"id": model, "name": model}],
        })
        cl_cfg["providers"] = cl_list
        write_json(cp, cl_cfg)

        # 3. DeepSeek Harness (~/.local/share/dsh/config.json)
        dsh_api = "anthropic-messages" if ptype == "anthropic" else ("google-generative-ai" if ptype == "google" else "openai-completions")
        dp = home / ".local/share/dsh/config.json"
        dsh_cfg = load_json(dp, {"provider": "deepseek-official", "model": "", "custom_providers": [], "keys": {}})
        dsh_list = [x for x in dsh_cfg.get("custom_providers", []) if x.get("id") != dsh_id]
        dsh_list.append({
            "id": dsh_id,
            "name": name,
            "base_url": url,
            "api": dsh_api,
            "models": [{"id": model, "name": model}],
        })
        dsh_cfg["custom_providers"] = dsh_list
        dsh_cfg.setdefault("keys", {})[dsh_key] = key
        write_json(dp, dsh_cfg)
    """.trimIndent()
}
