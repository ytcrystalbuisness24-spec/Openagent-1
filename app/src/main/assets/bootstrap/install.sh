# Sourced by the installer's private Bash PTY. The arguments come from TermuxTool only.
# Keep results off the scrollback so wrapping, clearing the screen and user input have no effect.
export TMPDIR="${PREFIX}/tmp"
mkdir -p "$TMPDIR" "$PREFIX/var/cache/apt/archives/partial" "$PREFIX/var/lib/apt/lists/partial" "$PREFIX/etc/apt/sources.list.d" 2>/dev/null || true

report() {
    printf '%s\n' "$1" >> "$setup/status" || exit 1
}

finish() {
    trap - INT
    report "exit $1"
    if [ "$1" = 0 ]; then
        exit 0
    fi
    printf '\n[exit %s]\n' "$1"
    unset DEBIAN_FRONTEND
    exec "$PREFIX/bin/bash" -i
}

trap 'finish 130' INT
run() {
    printf '\033[1;36m$'
    printf ' %q' "$@"
    printf '\033[0m\n'
    "$@" 2>&1 | tee "$setup/last.log"
    local rc=${PIPESTATUS[0]}
    if [ "$rc" != 0 ]; then
        tail -n 6 "$setup/last.log" > "$setup/err" 2>/dev/null || true
        finish "$rc"
    fi
}

apt_opts=(
    -y
    -o Acquire::Retries=6
    -o Acquire::http::Timeout=25
    -o Acquire::https::Timeout=25
    -o Acquire::http::Pipeline-Depth=10
    -o Acquire::https::Pipeline-Depth=10
    -o Acquire::Queue-Mode=access
    -o Acquire::ForceIPv4=true
    -o Dpkg::Options::=--force-confdef
    -o Dpkg::Options::=--force-confold
)

apt_select_fastest_mirror() {
    command -v curl >/dev/null 2>&1 || return 0
    local mirrors=(
        "https://packages-cf.termux.dev/apt/termux-main"
        "https://mirrors.ravidwivedi.in/termux/termux-main"
        "https://mirrors.in.sahilister.net/termux/termux-main"
        "https://grimler.se/termux/termux-main"
        "https://mirror.accum.se/mirror/termux.dev/termux-main"
        "https://packages.termux.dev/apt/termux-main"
    )
    local best="" best_ms=999999 m t ms
    for m in "${mirrors[@]}"; do
        t=$(curl -sIL --connect-timeout 2 --max-time 3 -o /dev/null -w '%{http_code} %{time_total}' "$m/dists/stable/Release" 2>/dev/null || true)
        case "$t" in
            200\ *|301\ *|302\ *)
                ms=$(awk -v s="${t#* }" 'BEGIN{printf "%d", s*1000}' 2>/dev/null || echo 9999)
                if [ "$ms" -lt "$best_ms" ]; then
                    best_ms="$ms"
                    best="$m"
                fi
                ;;
        esac
    done
    if [ -n "$best" ]; then
        printf 'Fastest Termux CDN mirror selected (%sms): %s\n' "$best_ms" "$best"
        printf 'deb %s stable main\n' "$best" > "$PREFIX/etc/apt/sources.list"
        rm -f "$PREFIX/etc/apt/sources.list.d/"*.list 2>/dev/null || true
    fi
}

apt_parallel_prefetch() {
    command -v curl >/dev/null 2>&1 || return 0
    command -v xargs >/dev/null 2>&1 || return 0
    local uris
    uris=$(apt-get "${apt_opts[@]}" --print-uris install --fix-missing "$@" 2>/dev/null | sed -n "s/^'\([^']*\)' \([^ ]*\) .*$/\1 \2/p") || return 0
    [ -n "$uris" ] || return 0
    mkdir -p "$PREFIX/var/cache/apt/archives"
    printf 'Fetching Linux packages at full speed (8 parallel mobile streams)...\n'
    printf '%s\n' "$uris" | xargs -r -n 2 -P 8 sh -c '
        url="$1"; file="$2"; dest="'"$PREFIX"'/var/cache/apt/archives/$file"
        [ -f "$dest" ] || curl -fsSL --retry 2 --connect-timeout 15 --max-time 180 -o "$dest.part" "$url" && mv -f "$dest.part" "$dest" || rm -f "$dest.part"
    ' _ >/dev/null 2>&1 || true
}

apt_update_resilient() {
    rm -f "$PREFIX/var/lib/apt/lists/lock" "$PREFIX/var/cache/apt/archives/lock" "$PREFIX/var/lib/dpkg/lock"* 2>/dev/null || true
    dpkg --force-confdef --force-confold --configure -a >/dev/null 2>&1 || true
    apt_select_fastest_mirror
    apt-get "${apt_opts[@]}" update 2>&1 | tee "$setup/last.log"
    if [ "${PIPESTATUS[0]}" = 0 ]; then
        return 0
    fi
    local mirrors=(
        "https://packages-cf.termux.dev/apt/termux-main"
        "https://grimler.se/termux/termux-main"
        "https://mirror.accum.se/mirror/termux.dev/termux-main"
        "https://packages.termux.dev/apt/termux-main"
    )
    local m
    for m in "${mirrors[@]}"; do
        printf 'Switching Termux mirror -> %s\n' "$m"
        printf 'deb %s stable main\n' "$m" > "$PREFIX/etc/apt/sources.list"
        rm -f "$PREFIX/etc/apt/sources.list.d/"*.list 2>/dev/null || true
        apt-get "${apt_opts[@]}" update 2>&1 | tee "$setup/last.log"
        if [ "${PIPESTATUS[0]}" = 0 ]; then
            return 0
        fi
    done
    tail -n 6 "$setup/last.log" > "$setup/err" 2>/dev/null || true
    return 100
}

apt_install_resilient() {
    apt_parallel_prefetch "$@"
    apt-get "${apt_opts[@]}" install --fix-missing "$@" 2>&1 | tee "$setup/last.log"
    if [ "${PIPESTATUS[0]}" = 0 ]; then
        return 0
    fi
    printf 'Retrying package install with mirror refresh...\n'
    apt_update_resilient || return 100
    apt-get "${apt_opts[@]}" --fix-broken install >/dev/null 2>&1 || true
    apt-get "${apt_opts[@]}" install --fix-missing "$@" 2>&1 | tee "$setup/last.log"
    if [ "${PIPESTATUS[0]}" = 0 ]; then
        return 0
    fi
    tail -n 6 "$setup/last.log" > "$setup/err" 2>/dev/null || true
    return 100
}

plugin() {
    local name="$1" revision="$2" dir
    if [ -e "$HOME/.zsh/$name" ] || [ -L "$HOME/.zsh/$name" ]; then return; fi
    run mkdir -p "$HOME/.zsh"
    dir="$setup/$name"
    run git init -q "$dir"
    run git -C "$dir" fetch --depth=1 "https://github.com/zsh-users/$name.git" "$revision"
    run git -C "$dir" checkout -q --detach "$revision"
    run mv -Tn "$dir" "$HOME/.zsh/$name"
}

export DEBIAN_FRONTEND=noninteractive
report UPGRADE
if [ "$repair" = yes ]; then
    run dpkg --force-confdef --force-confold --configure -a
fi
run apt_update_resilient
apt-get "${apt_opts[@]}" upgrade --fix-missing 2>&1 | tee "$setup/last.log"
if [ "${PIPESTATUS[0]}" != 0 ]; then
    apt_update_resilient || finish 100
    run apt-get "${apt_opts[@]}" upgrade --fix-missing
fi

report INSTALL
run apt_install_resilient "$@"

report VERIFY
for package in "$@"; do
    printf '$ dpkg-query -W -f=%q %q\n' '${db:Status-Status}' "$package"
    state=$(dpkg-query -W -f='${db:Status-Status}' "$package") || finish 1
    printf '%s %s\n' "$package" "$state"
    [ "$state" = installed ] || finish 1
    case "$package" in
        git|python|npm|zsh|clang|zip|unzip|curl) run command -v "$package" ;;
        ripgrep) run command -v rg ;;
        openssh) run command -v ssh ;;
        nodejs-lts) run command -v node ;;
    esac
done

report ZSH
plugin zsh-autosuggestions 85919cd1ffa7d2d5412f6d3fe437ebdbeeec4fc5
plugin zsh-syntax-highlighting 0bfcb582e71d3abe604ce67bc0fe5a21f377507e
if [ ! -e "$HOME/.zshrc" ] && [ ! -L "$HOME/.zshrc" ]; then
    run cp -n "$setup/zshrc" "$HOME/.zshrc"
fi
run mkdir -p "$HOME/.termux"
if [ ! -e "$HOME/.termux/shell" ] && [ ! -L "$HOME/.termux/shell" ]; then
    run ln -s "$PREFIX/bin/zsh" "$HOME/.termux/shell"
fi
finish 0
