#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C

usage() {
    printf 'Usage: %s [user@host]\n' "${0##*/}" >&2
    printf 'Without arguments, deploy.user/deploy.host from config.properties are used.\n' >&2
}

if (( $# > 1 )); then
    usage
    exit 2
fi

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"

if [[ -n "${THYME_CONFIG:-}" ]]; then
    CONFIG_PATH=$THYME_CONFIG
elif [[ -f "$HOME/.config/thyme/config.properties" ]]; then
    CONFIG_PATH="$HOME/.config/thyme/config.properties"
elif [[ -f "$SCRIPT_DIR/config.properties" ]]; then
    CONFIG_PATH="$SCRIPT_DIR/config.properties"
else
    printf 'Error: config.properties file not found.\n' >&2
    printf 'Copy config.properties.example to config.properties or ~/.config/thyme/config.properties.\n' >&2
    exit 1
fi

if [[ ! -r "$CONFIG_PATH" ]]; then
    printf 'Error: configuration file is not readable: %s\n' "$CONFIG_PATH" >&2
    exit 1
fi

get_prop() {
    local key=$1
    awk -F= -v wanted="$key" '
        /^[[:space:]]*[#!]/ || index($0, "=") == 0 { next }
        {
            name = $1
            gsub(/^[[:space:]]+|[[:space:]]+$/, "", name)
            if (name == wanted) {
                sub(/^[^=]*=/, "")
                gsub(/^[[:space:]]+|[[:space:]]+$/, "")
                sub(/\r$/, "")
                print
                exit
            }
        }
    ' "$CONFIG_PATH"
}

DEPLOY_USER="$(get_prop deploy.user)"
DEPLOY_HOST="$(get_prop deploy.host)"
if [[ -z "$DEPLOY_HOST" ]]; then
    SERVER_URL="$(get_prop server.tailscale)"
    [[ -n "$SERVER_URL" ]] || SERVER_URL="$(get_prop server.local)"
    DEPLOY_HOST="${SERVER_URL#http://}"
    DEPLOY_HOST="${DEPLOY_HOST#https://}"
    DEPLOY_HOST="${DEPLOY_HOST%%/*}"
    DEPLOY_HOST="${DEPLOY_HOST%%:*}"
fi
DEPLOY_PORT="$(get_prop deploy.port)"
DEPLOY_KEY="$(get_prop deploy.key)"
REMOTE_DIR="$(get_prop deploy.remote_dir)"
REMOTE_DIR="${REMOTE_DIR:-~/docker/thyme}"

if (( $# == 1 )); then
    TARGET=$1
else
    TARGET="${DEPLOY_USER}@${DEPLOY_HOST}"
fi

if [[ ! "$TARGET" =~ ^[A-Za-z0-9_][A-Za-z0-9_.-]{0,31}@[A-Za-z0-9][A-Za-z0-9.-]{0,252}$ ]] \
    || [[ "$TARGET" == *..* ]] \
    || [[ "$TARGET" == *.-* ]] \
    || [[ "$TARGET" == *-. ]]; then
    printf 'Error: invalid SSH target: %s\n' "$TARGET" >&2
    exit 2
fi

if [[ -n "$DEPLOY_PORT" ]] \
    && { [[ ! "$DEPLOY_PORT" =~ ^[0-9]+$ ]] || (( DEPLOY_PORT < 1 || DEPLOY_PORT > 65535 )); }; then
    printf 'Error: deploy.port must be between 1 and 65535.\n' >&2
    exit 2
fi

if [[ ! "$REMOTE_DIR" =~ ^(~/|/)[A-Za-z0-9_./~-]*$ ]] \
    || [[ "$REMOTE_DIR" == *"/../"* ]] \
    || [[ "$REMOTE_DIR" == */.. ]] \
    || [[ "$REMOTE_DIR" == .. ]]; then
    printf 'Error: deploy.remote_dir contains invalid characters or path segments.\n' >&2
    exit 2
fi

is_private_or_tailscale_ipv4() {
    local host=$1 a b c d
    [[ "$host" =~ ^([0-9]{1,3})\.([0-9]{1,3})\.([0-9]{1,3})\.([0-9]{1,3})$ ]] || return 1
    a=$((10#${BASH_REMATCH[1]}))
    b=$((10#${BASH_REMATCH[2]}))
    c=$((10#${BASH_REMATCH[3]}))
    d=$((10#${BASH_REMATCH[4]}))
    (( a <= 255 && b <= 255 && c <= 255 && d <= 255 )) || return 1
    if (( a == 10 || a == 127 )); then
        return 0
    fi
    if (( a == 100 && b >= 64 && b <= 127 )); then
        return 0
    fi
    if (( a == 172 && b >= 16 && b <= 31 )); then
        return 0
    fi
    if (( a == 192 && b == 168 )); then
        return 0
    fi
    return 1
}

TARGET_HOST="${TARGET#*@}"
WEB_BIND="$(get_prop web.bind)"
if [[ -z "$WEB_BIND" ]]; then
    if is_private_or_tailscale_ipv4 "$TARGET_HOST"; then
        WEB_BIND="$TARGET_HOST"
    else
        WEB_BIND="127.0.0.1"
    fi
fi
if [[ ! "$WEB_BIND" =~ ^[A-Za-z0-9._:-]+$ ]]; then
    printf 'Error: web.bind contains invalid characters: %s\n' "$WEB_BIND" >&2
    exit 2
fi

WEB_PORT="$(get_prop web.port)"
WEB_PORT="${WEB_PORT:-7681}"
if [[ ! "$WEB_PORT" =~ ^[0-9]+$ ]] || (( WEB_PORT < 1 || WEB_PORT > 65535 )); then
    printf 'Error: web.port must be between 1 and 65535.\n' >&2
    exit 2
fi

WEB_WRITABLE_RAW="$(get_prop web.writable)"
WEB_WRITABLE_RAW="${WEB_WRITABLE_RAW:-false}"
case "${WEB_WRITABLE_RAW,,}" in
    true|1|yes)
        WEB_WRITABLE=true
        SERVER_ARGS=""
        ;;
    false|0|no)
        WEB_WRITABLE=false
        SERVER_ARGS=" --read-only"
        ;;
    *)
        printf 'Error: web.writable must be true/false/1/0/yes/no (got: %s).\n' "$WEB_WRITABLE_RAW" >&2
        exit 2
        ;;
esac

WEB_THEME="$(get_prop web.theme)"
WEB_THEME="${WEB_THEME:-warm}"
if [[ ! "$WEB_THEME" =~ ^[A-Za-z0-9_-]+$ ]]; then
    printf 'Error: web.theme contains invalid characters: %s\n' "$WEB_THEME" >&2
    exit 2
fi

WEB_THEME_BG="$(get_prop web.theme_bg)"
WEB_THEME_BG="${WEB_THEME_BG:-#141416}"
if [[ ! "$WEB_THEME_BG" =~ ^#[0-9A-Fa-f]{6}$ ]]; then
    printf 'Error: web.theme_bg must be a 6-digit hex color (e.g. #141416): %s\n' "$WEB_THEME_BG" >&2
    exit 2
fi

SSH_OPTS=()
if [[ -n "$DEPLOY_PORT" ]]; then
    SSH_OPTS+=(-p "$DEPLOY_PORT")
fi
if [[ -n "$DEPLOY_KEY" ]]; then
    DEPLOY_KEY="${DEPLOY_KEY/#\~/$HOME}"
    SSH_OPTS+=(-i "$DEPLOY_KEY")
fi

printf '==> Target web deploy: %s:%s (%s:%s, writable=%s)\n' \
    "$TARGET" "$REMOTE_DIR" "$WEB_BIND" "$WEB_PORT" "$WEB_WRITABLE"
if [[ "$(uname -s)" != Linux || "$(uname -m)" != x86_64 ]]; then
    printf 'Error: the server runtime is built for Linux x86_64; run deployment from Linux x86_64.\n' >&2
    exit 1
fi

fail_jdk_check() {
    printf 'Error: %s\n' "$1" >&2
    printf 'JAVA_HOME must point to a complete local JDK 25+ with bin/java, bin/javac, bin/jlink, and jmods.\n' >&2
    printf 'The build runs on this computer; the remote server JAVA_HOME is not used.\n' >&2
    exit 1
}

jdk_version() {
    local home=$1 output version
    output=$("$home/bin/java" -XshowSettings:properties -version 2>&1) || return 1
    version=$(printf '%s\n' "$output" |
        sed -n 's/^[[:space:]]*java.specification.version = //p')
    [[ "$version" =~ ^[0-9]+$ ]] || return 1
    printf '%s\n' "$version"
}

jdk_is_usable() {
    local home=${1%/} tool version
    [[ -n "$home" && -d "$home" ]] || return 1
    for tool in java javac jlink; do
        [[ -x "$home/bin/$tool" ]] || return 1
    done
    [[ -d "$home/jmods" ]] || return 1
    version=$(jdk_version "$home") || return 1
    (( version >= 25 ))
}

if ! jdk_is_usable "${JAVA_HOME:-}"; then
    detected_jdk=''
    while IFS= read -r candidate; do
        if jdk_is_usable "$candidate"; then
            detected_jdk=${candidate%/}
            break
        fi
    done < <(printf '%s\n' /usr/lib/jvm/*/ | sort -rV)
    if [[ -n "$detected_jdk" ]]; then
        printf '==> JAVA_HOME=%s is not a complete JDK 25+; using %s.\n' \
            "${JAVA_HOME:-<unset>}" "$detected_jdk"
        export JAVA_HOME=$detected_jdk
    fi
fi

if [[ -z "${JAVA_HOME:-}" ]]; then
    fail_jdk_check 'JAVA_HOME is not set.'
fi
if [[ ! -d "$JAVA_HOME" ]]; then
    fail_jdk_check "JAVA_HOME points to a directory that does not exist: $JAVA_HOME"
fi
for tool in java javac jlink; do
    if [[ ! -x "$JAVA_HOME/bin/$tool" ]]; then
        fail_jdk_check "missing $JAVA_HOME/bin/$tool."
    fi
done
if [[ ! -d "$JAVA_HOME/jmods" ]]; then
    fail_jdk_check "missing $JAVA_HOME/jmods: jlink requires it to create the Thyme runtime."
fi

if ! JAVA_VERSION_OUTPUT=$("$JAVA_HOME/bin/java" -XshowSettings:properties -version 2>&1); then
    fail_jdk_check "cannot run Java from $JAVA_HOME/bin/java."
fi
JAVA_VERSION=$(printf '%s\n' "$JAVA_VERSION_OUTPUT" |
    sed -n 's/^[[:space:]]*java.specification.version = //p')
if [[ ! "$JAVA_VERSION" =~ ^[0-9]+$ ]]; then
    fail_jdk_check "cannot determine the Java version in $JAVA_HOME."
fi
if (( JAVA_VERSION < 25 )); then
    fail_jdk_check "JAVA_HOME contains Java $JAVA_VERSION; this project requires Java 25 or later."
fi

printf '==> Checking server architecture and prerequisites...\n'
if ! ssh "${SSH_OPTS[@]}" "$TARGET" \
    'test "$(uname -s)" = Linux && test "$(uname -m)" = x86_64'; then
    printf 'Error: the server must be Linux x86_64.\n' >&2
    exit 1
fi

TTYD_BIN=$(ssh "${SSH_OPTS[@]}" "$TARGET" 'command -v ttyd 2>/dev/null || { [ -x "$HOME/.local/bin/ttyd" ] && printf "%s\n" "$HOME/.local/bin/ttyd"; } || true')
if [[ -z "$TTYD_BIN" ]]; then
    printf '==> ttyd is not installed on %s; installing to ~/.local/bin/ttyd...\n' "$TARGET"
    ssh "${SSH_OPTS[@]}" "$TARGET" 'sh -c '\''
        set -eu
        mkdir -p "$HOME/.local/bin"
        tmp=$(mktemp "$HOME/.local/bin/.ttyd.XXXXXX")
        trap "rm -f -- \"$tmp\"" EXIT
        URL="https://github.com/tsl0922/ttyd/releases/latest/download/ttyd.x86_64"
        if command -v curl >/dev/null 2>&1; then
            curl -fsSL -o "$tmp" "$URL"
        elif command -v wget >/dev/null 2>&1; then
            wget -qO "$tmp" "$URL"
        else
            echo "Error: neither curl nor wget is installed on the server." >&2
            exit 1
        fi
        chmod 0755 "$tmp"
        "$tmp" --version >/dev/null
        mv -f -- "$tmp" "$HOME/.local/bin/ttyd"
        trap - EXIT
    '\'''
    if ! TTYD_BIN=$(ssh "${SSH_OPTS[@]}" "$TARGET" 'command -v ttyd 2>/dev/null || { [ -x "$HOME/.local/bin/ttyd" ] && printf "%s\n" "$HOME/.local/bin/ttyd"; }'); then
        printf 'Error: ttyd installation failed on %s.\n' "$TARGET" >&2
        exit 1
    fi
fi
if ! ssh "${SSH_OPTS[@]}" "$TARGET" 'systemctl --user show-environment >/dev/null'; then
    printf 'Error: systemd --user session is not available on %s.\n' "$TARGET" >&2
    exit 1
fi
LINGER_STATE=$(ssh "${SSH_OPTS[@]}" "$TARGET" 'loginctl show-user "$USER" -p Linger --value 2>/dev/null || true')

printf '==> Building the client and server runtime...\n'
PATH="$JAVA_HOME/bin:$PATH" "$SCRIPT_DIR/mvnw" -f "$SCRIPT_DIR/pom.xml" clean verify

printf '==> Preparing the remote directory...\n'
REMOTE_SHELL_DIR="${REMOTE_DIR/#\~/\$HOME}"
ssh "${SSH_OPTS[@]}" "$TARGET" "mkdir -p \"$REMOTE_SHELL_DIR\""
REMOTE_ABS_DIR=$(ssh "${SSH_OPTS[@]}" "$TARGET" "cd \"$REMOTE_SHELL_DIR\" && pwd")

printf '==> Creating a remote staging directory...\n'
REMOTE_STAGING_DIR=$(ssh "${SSH_OPTS[@]}" "$TARGET" \
    "mktemp -d \"$REMOTE_SHELL_DIR/.thyme-server-runtime.XXXXXX\"")
REMOTE_RUNTIME_STAGING="$REMOTE_STAGING_DIR/thyme-server-runtime"
REMOTE_RUNTIME="$REMOTE_SHELL_DIR/thyme-server-runtime"
REMOTE_RUNTIME_BACKUP="$REMOTE_SHELL_DIR/.thyme-server-runtime.previous.$RANDOM"
LOCAL_TMP_DIR=""

cleanup_all() {
    if [[ -n "${REMOTE_STAGING_DIR:-}" ]]; then
        ssh "${SSH_OPTS[@]}" "$TARGET" "rm -rf -- \"$REMOTE_STAGING_DIR\"" >/dev/null 2>&1 || true
    fi
    if [[ -n "${LOCAL_TMP_DIR:-}" && -d "$LOCAL_TMP_DIR" ]]; then
        rm -rf -- "$LOCAL_TMP_DIR"
    fi
}
trap cleanup_all EXIT

printf '==> Transferring the server runtime to staging...\n'
if ! tar -czf - -C "$SCRIPT_DIR/server/target" thyme-server-runtime \
    | ssh "${SSH_OPTS[@]}" "$TARGET" "tar -xzf - -C \"$REMOTE_STAGING_DIR\""; then
    printf 'Error: could not transfer the server runtime to the remote staging directory.\n' >&2
    exit 1
fi

printf '==> Verifying the staged server runtime...\n'
if ! ssh "${SSH_OPTS[@]}" "$TARGET" \
    "test -x \"$REMOTE_RUNTIME_STAGING/bin/java\""; then
    printf 'Error: staged server runtime is incomplete: bin/java is missing or not executable.\n' >&2
    exit 1
fi

printf '==> Activating the new server runtime...\n'
if ! ssh "${SSH_OPTS[@]}" "$TARGET" "sh -c '
    set -eu
    moved_old=0
    rollback() {
        if [ \"\$moved_old\" -eq 1 ] && [ ! -e \"$REMOTE_RUNTIME\" ] && [ ! -L \"$REMOTE_RUNTIME\" ]; then
            mv -- \"$REMOTE_RUNTIME_BACKUP\" \"$REMOTE_RUNTIME\"
        fi
    }
    trap rollback EXIT
    if [ -e \"$REMOTE_RUNTIME_BACKUP\" ] || [ -L \"$REMOTE_RUNTIME_BACKUP\" ]; then
        rm -rf -- \"$REMOTE_RUNTIME_BACKUP\"
    fi
    if [ -e \"$REMOTE_RUNTIME\" ] || [ -L \"$REMOTE_RUNTIME\" ]; then
        mv -- \"$REMOTE_RUNTIME\" \"$REMOTE_RUNTIME_BACKUP\"
        moved_old=1
    fi
    mv -- \"$REMOTE_RUNTIME_STAGING\" \"$REMOTE_RUNTIME\"
    trap - EXIT
    rm -rf -- \"$REMOTE_RUNTIME_BACKUP\" || true
'"; then
    printf 'Error: could not activate the staged server runtime.\n' >&2
    exit 1
fi

REMOTE_STAGING_DIR=''

printf '==> Verifying the server runtime...\n'
ssh "${SSH_OPTS[@]}" "$TARGET" \
    "test -x \"$REMOTE_RUNTIME/bin/java\""

printf '==> Pre-converting icons for existing containers...\n'
if ! ssh "${SSH_OPTS[@]}" "$TARGET" \
    "\"$REMOTE_RUNTIME/bin/java\" --enable-native-access=com.sun.jna -m com.ricky.thyme.server/com.ricky.thyme.server.ServerMain --sync-icons"; then
    printf 'Warning: container icon pre-conversion skipped (offline or Docker unavailable).\n' >&2
fi

printf '==> Generating custom ttyd index.html (preserving Alt+0..9 browser shortcuts)...\n'
TTYD_INDEX_FLAG=""
if ssh "${SSH_OPTS[@]}" "$TARGET" "TTYD_BIN=\"$TTYD_BIN\" REMOTE_ABS_DIR=\"$REMOTE_ABS_DIR\" sh -s" << 'EOF'
set -eu
mkdir -p "$REMOTE_ABS_DIR/web"
tmp_html=$(mktemp "$REMOTE_ABS_DIR/web/.index.html.XXXXXX")
patched_html=""
ttyd_pid=""
cleanup_tmp_ttyd() {
    if [ -n "$ttyd_pid" ]; then
        kill "$ttyd_pid" >/dev/null 2>&1 || true
        wait "$ttyd_pid" >/dev/null 2>&1 || true
    fi
    rm -f -- "$tmp_html"
    if [ -n "$patched_html" ]; then
        rm -f -- "$patched_html"
    fi
}
trap cleanup_tmp_ttyd EXIT

port=$((38000 + $(awk 'BEGIN{srand(); print int(rand()*10000)}')))
"$TTYD_BIN" -i 127.0.0.1 -p "$port" /bin/true >/dev/null 2>&1 &
ttyd_pid=$!

fetched=0
i=0
while [ "$i" -lt 20 ]; do
    if command -v curl >/dev/null 2>&1; then
        if curl -fsS --compressed "http://127.0.0.1:$port/" -o "$tmp_html" 2>/dev/null; then
            fetched=1
            break
        fi
    elif command -v wget >/dev/null 2>&1; then
        if wget -qO "$tmp_html" "http://127.0.0.1:$port/" 2>/dev/null; then
            fetched=1
            break
        fi
    else
        exit 1
    fi
    i=$((i + 1))
    sleep 0.1
done

[ "$fetched" -eq 1 ] || exit 1

if command -v gzip >/dev/null 2>&1 && gzip -t "$tmp_html" 2>/dev/null; then
    gzip -dc "$tmp_html" > "${tmp_html}.plain"
    mv -f -- "${tmp_html}.plain" "$tmp_html"
fi

patched_html=$(mktemp "$REMOTE_ABS_DIR/web/.index-patched.html.XXXXXX")
awk '
BEGIN {
    inject = "<script>(function(){function passAltDigit(e){if(e.altKey&&!e.ctrlKey&&!e.metaKey&&(/^[0-9]$/.test(e.key)||/^Digit[0-9]$/.test(e.code))){e.stopImmediatePropagation();}}window.addEventListener(\"keydown\",passAltDigit,true);window.addEventListener(\"keypress\",passAltDigit,true);})();</script></head>"
    done = 0
}
{
    if (!done) {
        idx = index($0, "</head>")
        if (idx > 0) {
            printf "%s%s%s\n", substr($0, 1, idx - 1), inject, substr($0, idx + 7)
            done = 1
            next
        }
    }
    print
}
END {
    if (!done) exit 1
}
' "$tmp_html" > "$patched_html"

mv -f -- "$patched_html" "$REMOTE_ABS_DIR/web/index.html"
patched_html=""
chmod 0644 "$REMOTE_ABS_DIR/web/index.html"
EOF
then
    TTYD_INDEX_FLAG="--index ${REMOTE_ABS_DIR}/web/index.html "
else
    printf 'Warning: could not generate custom index.html; Alt+0..9 browser tab switching may be intercepted by ttyd.\n' >&2
fi

printf '==> Installing systemd --user unit...\n'
LOCAL_TMP_DIR=$(mktemp -d)
sed \
    -e "s|__TTYD_BIN__|${TTYD_BIN}|g" \
    -e "s|__TTYD_INDEX_FLAG__|${TTYD_INDEX_FLAG}|g" \
    -e "s|__WEB_BIND__|${WEB_BIND}|g" \
    -e "s|__WEB_PORT__|${WEB_PORT}|g" \
    -e "s|__WEB_THEME_BG__|${WEB_THEME_BG}|g" \
    -e "s|__THYME_THEME__|${WEB_THEME}|g" \
    -e "s|__REMOTE_DIR__|${REMOTE_ABS_DIR}|g" \
    -e "s|__SERVER_ARGS__|${SERVER_ARGS}|g" \
    "$SCRIPT_DIR/deploy/systemd/thyme-ttyd.service.template" \
    > "$LOCAL_TMP_DIR/thyme-ttyd.service"

ssh "${SSH_OPTS[@]}" "$TARGET" "mkdir -p \"\$HOME/.config/systemd/user\""
ssh "${SSH_OPTS[@]}" "$TARGET" \
    "cat > \"\$HOME/.config/systemd/user/thyme-ttyd.service\"" \
    < "$LOCAL_TMP_DIR/thyme-ttyd.service"

printf '==> Enabling and restarting systemd --user service...\n'
ssh "${SSH_OPTS[@]}" "$TARGET" \
    'systemctl --user disable --now thyme-tmux.service >/dev/null 2>&1 || true; rm -f "$HOME/.config/systemd/user/thyme-tmux.service"; systemctl --user daemon-reload && systemctl --user enable thyme-ttyd.service && systemctl --user restart thyme-ttyd.service'

printf '\nWeb TUI deployment completed on %s.\n' "$TARGET"
printf '  Mode: %s\n' "$([[ "$WEB_WRITABLE" == true ]] && printf 'writable' || printf 'read-only (UI navigation enabled, container actions blocked)')"
printf '  URL:  http://%s:%s\n' "$WEB_BIND" "$WEB_PORT"
if [[ "$WEB_BIND" == "127.0.0.1" || "$WEB_BIND" == "localhost" ]]; then
    printf '  SSH tunnel: ssh -L %s:127.0.0.1:%s %s\n' "$WEB_PORT" "$WEB_PORT" "$TARGET"
fi
if [[ "$LINGER_STATE" != "yes" ]]; then
    REMOTE_USER="${TARGET%%@*}"
    printf '  Note: user lingering is "%s". To keep services running after SSH logout, run on the server:\n' "${LINGER_STATE:-no}"
    printf '        sudo loginctl enable-linger %s\n' "$REMOTE_USER"
fi
