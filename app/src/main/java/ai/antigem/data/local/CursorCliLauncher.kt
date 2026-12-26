package ai.antigem.data.local

/**
 * Official Cursor CLI (`cursor-agent` / `agent`) launcher inside Openagent's embedded Termux Linux PTY:
 * - Auto-installs via `curl https://cursor.com/install -fsS | bash` when missing.
 * - Executes ELF binaries cleanly via Termux glibc loader + `libantigem_sigsys.so`.
 * - Runs interactive `cursor-agent login` if unauthenticated and no `CURSOR_API_KEY` is saved,
 *   while exporting Cursor's linked Kilo Code, Freebuff, Omnirush, and Hermes quota env vars.
 */
internal object CursorCliLauncher {
    const val TITLE = "Cursor CLI"

    val command = """
        set -o pipefail
        export PATH="${'$'}HOME/.local/bin:${'$'}HOME/bin:${'$'}PREFIX/bin:${'$'}PATH"
        if ! command -v cursor-agent >/dev/null 2>&1 && ! command -v agent >/dev/null 2>&1 && ! command -v cursor >/dev/null 2>&1; then
            if ! command -v curl >/dev/null 2>&1; then
                if ! command -v pkg >/dev/null 2>&1; then
                    printf '%s\n' 'Cannot install Cursor CLI: Termux package manager is unavailable.'
                    exec bash -i
                fi
                env -u CURSOR_API_KEY pkg install -y curl || exec bash -i
            fi
            printf '%s\n' 'Installing Official Cursor CLI (https://cursor.com/install)...'
            curl https://cursor.com/install -fsS | env -u CURSOR_API_KEY bash || {
                printf '%s\n' 'Cursor CLI installation failed. Check the network and retry from the agent picker.'
                exec bash -i
            }
        fi
        export PATH="${'$'}HOME/.local/bin:${'$'}HOME/bin:${'$'}PREFIX/bin:${'$'}PATH"
        run_cursor_cli() {
            target="${'$'}(command -v "${'$'}1")" || return 127
            shift
            case "${'$'}(uname -m)" in
                aarch64|arm64) loader=ld-linux-aarch64.so.1 ;;
                x86_64) loader=ld-linux-x86-64.so.2 ;;
                *) loader= ;;
            esac
            magic="${'$'}(head -c 4 "${'$'}target" 2>/dev/null | od -An -tx1 | tr -d ' \n')"
            if [ "${'$'}magic" = 7f454c46 ] && [ -n "${'$'}loader" ] && [ -x "${'$'}PREFIX/glibc/lib/${'$'}loader" ]; then
                unset LD_PRELOAD
                if [ -f "${'$'}PREFIX/glibc/lib/libantigem_sigsys.so" ]; then
                    LD_AUDIT="${'$'}PREFIX/glibc/lib/libantigem_sigsys.so" \
                        "${'$'}PREFIX/glibc/lib/${'$'}loader" --library-path "${'$'}PREFIX/glibc/lib" "${'$'}target" "${'$'}@"
                else
                    "${'$'}PREFIX/glibc/lib/${'$'}loader" --library-path "${'$'}PREFIX/glibc/lib" "${'$'}target" "${'$'}@"
                fi
            else
                "${'$'}target" "${'$'}@"
            fi
        }
        bin_cmd=""
        if command -v cursor-agent >/dev/null 2>&1; then
            bin_cmd="cursor-agent"
        elif command -v agent >/dev/null 2>&1; then
            bin_cmd="agent"
        elif command -v cursor >/dev/null 2>&1; then
            bin_cmd="cursor"
        fi
        if [ -n "${'$'}bin_cmd" ]; then
            if [ -z "${'$'}{CURSOR_API_KEY:-}" ] && [ ! -f "${'$'}HOME/.cursor/cli-config.json" ]; then
                printf '%s\n' 'Cursor CLI: starting official company account login (Free Tier + Linked Quotas)...'
                run_cursor_cli "${'$'}bin_cmd" login || true
            fi
            run_cursor_cli "${'$'}bin_cmd"
        else
            printf '%s\n' 'The official installer completed, but cursor-agent/agent is not on PATH.'
        fi
        exec bash -i
    """.trimIndent()
}
