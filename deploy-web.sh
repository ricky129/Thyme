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

TARGET_HOST="${TARGET#*@}"
WEB_BIND="$(get_prop web.bind)"
WEB_BIND="${WEB_BIND:-0.0.0.0}"
if [[ ! "$WEB_BIND" =~ ^[A-Za-z0-9._:-]+$ ]]; then
    printf 'Error: web.bind contains invalid characters: %s\n' "$WEB_BIND" >&2
    exit 2
fi
if [[ "$WEB_BIND" == "0.0.0.0" ]]; then
    TTYD_BIND_FLAG=""
else
    TTYD_BIND_FLAG="-i ${WEB_BIND} "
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

printf '==> Generating custom ttyd index.html (touch ergonomics & Alt+0..9 shortcuts)...\n'
TTYD_INDEX_FLAG=""
if ssh "${SSH_OPTS[@]}" "$TARGET" "TTYD_BIN=\"$TTYD_BIN\" REMOTE_ABS_DIR=\"$REMOTE_ABS_DIR\" WEB_THEME_BG=\"$WEB_THEME_BG\" sh -s" << 'EOF'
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
awk -v bg="$WEB_THEME_BG" '
BEGIN {
    inject = "<meta name=\"color-scheme\" content=\"dark\">" \
        "<meta name=\"theme-color\" content=\"" bg "\">" \
        "<meta name=\"apple-mobile-web-app-capable\" content=\"yes\">" \
        "<meta name=\"apple-mobile-web-app-title\" content=\"Thyme\">" \
        "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,viewport-fit=cover\">" \
        "<style>html,body{background:" bg "!important;margin:0;padding:0;width:100%;height:100%;height:100dvh;overflow:hidden;overscroll-behavior:none;-webkit-tap-highlight-color:transparent;-webkit-text-size-adjust:100%;}" \
        "body{box-sizing:border-box;padding:env(safe-area-inset-top,0px) env(safe-area-inset-right,0px) 0 env(safe-area-inset-left,0px);}" \
        "#terminal-container{background:" bg "!important;margin:0;padding:0;width:100%;height:100%;overflow:hidden;}" \
        "#terminal-container .terminal{padding:2px 4px!important;height:calc(100% - 4px)!important;}" \
        ".xterm-viewport{overflow-y:hidden!important;}" \
        ".xterm-helper-textarea{font-size:16px!important;}" \
        ".thyme-status-bar{display:none;}" \
        "html.thyme-standalone body{padding-top:env(safe-area-inset-top,0px);}" \
        "html.thyme-standalone .thyme-status-bar{display:block;position:fixed;top:0;left:0;right:0;width:100%;height:max(env(safe-area-inset-top,0px),6px);background:" bg ";z-index:9998;pointer-events:none;}" \
        "@media (display-mode:standalone),(display-mode:fullscreen){body{padding-top:env(safe-area-inset-top,0px);}.thyme-status-bar{display:block;position:fixed;top:0;left:0;right:0;width:100%;height:max(env(safe-area-inset-top,0px),6px);background:" bg ";z-index:9998;pointer-events:none;}}" \
        ".thyme-touch-bar{position:fixed;right:max(12px,env(safe-area-inset-right));bottom:max(12px,env(safe-area-inset-bottom));z-index:9999;display:flex;flex-wrap:wrap;align-items:center;gap:5px;max-width:calc(100vw - 24px);padding:5px 7px;border-radius:10px;background:rgba(28,28,32,0.92);border:1px solid #3a3a42;backdrop-filter:blur(8px);-webkit-backdrop-filter:blur(8px);font-family:-apple-system,system-ui,sans-serif;}" \
        ".thyme-touch-extra{display:inline-flex;flex-wrap:wrap;align-items:center;gap:5px;}" \
        ".thyme-touch-bar.collapsed .thyme-touch-extra{display:none;}" \
        ".thyme-touch-btn{appearance:none;border:1px solid #3a3a42;background:#232329;color:#d6d3cd;font-size:13px;font-weight:500;padding:6px 10px;border-radius:7px;touch-action:manipulation;-webkit-tap-highlight-color:transparent;user-select:none;-webkit-user-select:none;cursor:pointer;}" \
        ".thyme-touch-btn:active{background:#3a3a44;transform:scale(0.96);}" \
        ".thyme-touch-btn.active{background:#d4a359;color:#141416;border-color:#d4a359;}" \
        ".thyme-touch-sep{width:1px;height:20px;background:#3a3a42;margin:0 2px;}" \
        ".thyme-font-bar{position:fixed;right:12px;bottom:12px;z-index:9999;display:flex;gap:4px;padding:4px 6px;border-radius:8px;background:rgba(28,28,32,0.92);border:1px solid #3a3a42;opacity:0.45;transition:opacity .15s;font-family:-apple-system,system-ui,sans-serif;}" \
        "@media (hover:hover) and (pointer:fine){.thyme-font-bar:hover{opacity:1;}}" \
        ".thyme-reconnect-btn{position:fixed;left:50%;top:50%;transform:translate(-50%,-50%);z-index:10000;display:none;padding:12px 22px;border-radius:10px;background:#d4a359;color:#141416;border:0;font-size:15px;font-weight:600;cursor:pointer;touch-action:manipulation;box-shadow:0 8px 24px rgba(0,0,0,0.45);font-family:-apple-system,system-ui,sans-serif;}</style>" \
        "<script>(function(){" \
        "function passAltDigit(e){if(e.altKey&&!e.ctrlKey&&!e.metaKey&&(/^[0-9]$/.test(e.key)||/^Digit[0-9]$/.test(e.code))){e.stopImmediatePropagation();}}" \
        "window.addEventListener(\"keydown\",passAltDigit,true);window.addEventListener(\"keypress\",passAltDigit,true);" \
        "if(window.navigator&&window.navigator.standalone){document.documentElement.classList.add(\"thyme-standalone\");}" \
        "var isTouch=navigator.maxTouchPoints>0&&window.matchMedia&&window.matchMedia(\"(pointer: coarse)\").matches;" \
        "if(isTouch&&location.search.indexOf(\"arg=--touch\")===-1){" \
        "history.replaceState(null,\"\",location.pathname+location.search+(location.search?\"&\":\"?\")+\"arg=--touch\"+location.hash);" \
        "}" \
        "var activeWs=null,reconnectBtn=null,wsClosed=false,NativeWS=window.WebSocket;" \
        "function hideTtydReconnectOverlay(){var divs=document.querySelectorAll(\"div\");for(var i=0;i<divs.length;i++){var d=divs[i];if(d!==reconnectBtn&&d.childElementCount===0&&d.textContent&&d.textContent.indexOf(\"Reconnect\")!==-1){d.style.display=\"none\";}}}" \
        "function showReconnect(){wsClosed=true;hideTtydReconnectOverlay();if(reconnectBtn){reconnectBtn.style.display=\"block\";}}" \
        "function hideReconnect(){wsClosed=false;if(reconnectBtn){reconnectBtn.style.display=\"none\";}}" \
        "if(NativeWS){window.WebSocket=function(url,protocols){var ws=protocols!==undefined?new NativeWS(url,protocols):new NativeWS(url);activeWs=ws;ws.addEventListener(\"open\",hideReconnect);ws.addEventListener(\"close\",showReconnect);if(isTouch){ws.addEventListener(\"message\",function(ev){function checkText(txt){if(txt&&txt.indexOf(\"]99;filter\")!==-1){setTimeout(function(){var q=window.prompt(\"Filter events (empty to clear):\");if(q===null||q===\"\"){sendKey(\"\\u001b\");}else{sendKey(q+\"\\r\");}},0);}}if(typeof ev.data===\"string\"){checkText(ev.data);}else if(ev.data instanceof ArrayBuffer){checkText(new TextDecoder().decode(ev.data));}else if(ev.data&&ev.data.arrayBuffer){ev.data.arrayBuffer().then(function(buf){checkText(new TextDecoder().decode(buf));});}});}return ws;};window.WebSocket.prototype=NativeWS.prototype;window.WebSocket.CONNECTING=NativeWS.CONNECTING;window.WebSocket.OPEN=NativeWS.OPEN;window.WebSocket.CLOSING=NativeWS.CLOSING;window.WebSocket.CLOSED=NativeWS.CLOSED;}" \
        "function sendKey(seq){if(activeWs&&activeWs.readyState===1){activeWs.send(new TextEncoder().encode(\"0\"+seq));}}" \
        "function getFontSize(){return(window.term&&window.term.options&&window.term.options.fontSize)||16;}" \
        "function applyFontSize(px){var s=Math.max(10,Math.min(28,px));try{localStorage.setItem(\"thyme_font_size\",String(s));}catch(_e){}if(window.term&&window.term.options){window.term.options.fontSize=s;window.dispatchEvent(new Event(\"resize\"));}}" \
        "function refitTerminal(){window.scrollTo(0,0);if(window.term&&window.term.options){window.term.options.scrollback=0;}if(window.term&&window.term.fit){window.term.fit();}}" \
        "function scheduleRefit(){requestAnimationFrame(refitTerminal);setTimeout(refitTerminal,200);}" \
        "window.addEventListener(\"load\",scheduleRefit);" \
        "window.addEventListener(\"pageshow\",scheduleRefit);" \
        "window.addEventListener(\"orientationchange\",scheduleRefit);" \
        "if(window.visualViewport){window.visualViewport.addEventListener(\"resize\",function(){requestAnimationFrame(refitTerminal);});}" \
        "function lockKeyboard(){var tas=document.querySelectorAll(\".xterm-helper-textarea\");for(var i=0;i<tas.length;i++){tas[i].setAttribute(\"inputmode\",\"none\");tas[i].setAttribute(\"readonly\",\"readonly\");}}" \
        "if(window.MutationObserver){new MutationObserver(function(){if(isTouch){lockKeyboard();}if(wsClosed){hideTtydReconnectOverlay();}}).observe(document.documentElement,{childList:true,subtree:true});}" \
        "document.addEventListener(\"DOMContentLoaded\",function(){" \
        "var statusBar=document.createElement(\"div\");statusBar.className=\"thyme-status-bar\";statusBar.setAttribute(\"aria-hidden\",\"true\");document.body.insertBefore(statusBar,document.body.firstChild);" \
        "reconnectBtn=document.createElement(\"button\");reconnectBtn.type=\"button\";reconnectBtn.className=\"thyme-reconnect-btn\";reconnectBtn.textContent=\"Reconnect ⏎\";reconnectBtn.addEventListener(\"click\",function(e){e.stopPropagation();if(window.fetch){fetch(location.href,{cache:\"reload\"}).then(function(){location.reload();},function(){location.reload();});}else{location.reload();}});document.body.appendChild(reconnectBtn);if(wsClosed){reconnectBtn.style.display=\"block\";}" \
        "var savedFont=null;try{savedFont=parseInt(localStorage.getItem(\"thyme_font_size\")||\"\",10);}catch(_e){}" \
        "if(savedFont>=10&&savedFont<=28){var tries=0;var t=setInterval(function(){if(window.term&&window.term.options){applyFontSize(savedFont);clearInterval(t);}else if(++tries>40){clearInterval(t);}},150);}" \
        "function mkFontBtn(label,delta){var b=document.createElement(\"button\");b.type=\"button\";b.className=\"thyme-touch-btn\";b.textContent=label;b.addEventListener(\"click\",function(e){e.stopPropagation();applyFontSize(getFontSize()+delta);});return b;}" \
        "if(isTouch){" \
        "lockKeyboard();" \
        "var bar=document.createElement(\"div\");bar.className=\"thyme-touch-bar\";" \
        "var collapsed=false;try{collapsed=localStorage.getItem(\"thyme_bar_collapsed\")===\"1\";}catch(_e){}" \
        "if(collapsed){bar.classList.add(\"collapsed\");}" \
        "function mkBtn(label,seq,cls){var b=document.createElement(\"button\");b.type=\"button\";b.className=\"thyme-touch-btn\"+(cls?\" \"+cls:\"\");b.textContent=label;b.addEventListener(\"click\",function(e){e.stopPropagation();if(seq!==null){sendKey(seq);}});return b;}" \
        "var home=mkBtn(\"Home\",\"1\",\"active\");" \
        "var cont=mkBtn(\"Containers\",\"2\",\"\");" \
        "home.addEventListener(\"click\",function(){home.classList.add(\"active\");cont.classList.remove(\"active\");});" \
        "cont.addEventListener(\"click\",function(){cont.classList.add(\"active\");home.classList.remove(\"active\");});" \
        "var extra=document.createElement(\"span\");extra.className=\"thyme-touch-extra\";" \
        "var sep=document.createElement(\"span\");sep.className=\"thyme-touch-sep\";" \
        "var sep2=document.createElement(\"span\");sep2.className=\"thyme-touch-sep\";" \
        "extra.appendChild(sep);" \
        "extra.appendChild(mkBtn(\"Theme\",\"t\"));" \
        "extra.appendChild(mkBtn(\"Events\",\"x\"));" \
        "extra.appendChild(mkBtn(\"Help\",\"?\"));" \
        "extra.appendChild(sep2);" \
        "extra.appendChild(mkFontBtn(\"A-\",-1));" \
        "extra.appendChild(mkFontBtn(\"A+\",1));" \
        "var tog=mkBtn(collapsed?\"▸\":\"▾\",null);" \
        "tog.addEventListener(\"click\",function(){var c=bar.classList.toggle(\"collapsed\");tog.textContent=c?\"▸\":\"▾\";try{localStorage.setItem(\"thyme_bar_collapsed\",c?\"1\":\"0\");}catch(_e){}});" \
        "function stopFocusSteal(e){e.stopPropagation();}" \
        "bar.addEventListener(\"mousedown\",stopFocusSteal);" \
        "bar.addEventListener(\"pointerdown\",stopFocusSteal);" \
        "bar.appendChild(home);bar.appendChild(cont);bar.appendChild(extra);bar.appendChild(tog);document.body.appendChild(bar);" \
        "var sx=0,sy=0,swiping=false;" \
        "document.addEventListener(\"touchstart\",function(e){if(e.touches.length!==1||bar.contains(e.target)){swiping=false;return;}sx=e.touches[0].clientX;sy=e.touches[0].clientY;swiping=true;},{passive:true});" \
        "document.addEventListener(\"touchend\",function(e){if(!swiping||e.changedTouches.length!==1){return;}swiping=false;var dx=e.changedTouches[0].clientX-sx,dy=e.changedTouches[0].clientY-sy;if(Math.abs(dx)>=60&&Math.abs(dx)>Math.abs(dy)*1.5){sendKey(dx<0?\"\\u001b[C\":\"\\u001b[D\");}},{passive:true});" \
        "}else{" \
        "var fbar=document.createElement(\"div\");fbar.className=\"thyme-font-bar\";" \
        "fbar.addEventListener(\"mousedown\",function(e){e.stopPropagation();});" \
        "fbar.addEventListener(\"pointerdown\",function(e){e.stopPropagation();});" \
        "fbar.appendChild(mkFontBtn(\"A-\",-1));" \
        "fbar.appendChild(mkFontBtn(\"A+\",1));" \
        "document.body.appendChild(fbar);" \
        "}" \
        "scheduleRefit();" \
        "});" \
        "})();</script></head>"
    done = 0
}
{
    if (!done) {
        gsub(/<meta[^>]*name=["\047]viewport["\047][^>]*>/, "")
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
    -e "s|__TTYD_BIND_FLAG__|${TTYD_BIND_FLAG}|g" \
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
if [[ "$WEB_BIND" == "0.0.0.0" ]]; then
    printf '  URL:  http://%s:%s (listening on all interfaces: LAN & Tailscale)\n' "$TARGET_HOST" "$WEB_PORT"
else
    printf '  URL:  http://%s:%s\n' "$WEB_BIND" "$WEB_PORT"
fi
if [[ "$WEB_BIND" == "127.0.0.1" || "$WEB_BIND" == "localhost" ]]; then
    printf '  SSH tunnel: ssh -L %s:127.0.0.1:%s %s\n' "$WEB_PORT" "$WEB_PORT" "$TARGET"
fi
if [[ "$LINGER_STATE" != "yes" ]]; then
    REMOTE_USER="${TARGET%%@*}"
    printf '  Note: user lingering is "%s". To keep services running after SSH logout, run on the server:\n' "${LINGER_STATE:-no}"
    printf '        sudo loginctl enable-linger %s\n' "$REMOTE_USER"
fi
