package ai.antigem.data.local

internal object CursorCliLauncher {
    const val TITLE = "Cursor CLI"

    val command = """
        set -o pipefail
        export PATH="${'$'}HOME/.local/bin:${'$'}HOME/bin:${'$'}PATH"
        if ! command -v cursor-agent >/dev/null 2>&1 && ! command -v cursor >/dev/null 2>&1; then
            if ! command -v curl >/dev/null 2>&1; then
                if ! command -v pkg >/dev/null 2>&1; then
                    printf '%s\n' 'Cannot install Cursor CLI: Termux package manager is unavailable.'
                    exec bash -i
                fi
                env -u CURSOR_API_KEY pkg install -y curl || exec bash -i
            fi
            curl -fsSL https://cursor.com/install | env -u CURSOR_API_KEY bash || {
                printf '%s\n' 'Cursor CLI installation failed. Check the network and retry from the agent picker.'
                exec bash -i
            }
        fi
        export PATH="${'$'}HOME/.local/bin:${'$'}HOME/bin:${'$'}PATH"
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
        if command -v cursor-agent >/dev/null 2>&1; then
            run_cursor_cli cursor-agent
        elif command -v cursor >/dev/null 2>&1; then
            run_cursor_cli cursor
        else
            printf '%s\n' 'The official installer completed, but neither cursor-agent nor cursor is available on PATH.'
        fi
        exec bash -i
    """.trimIndent()
}
