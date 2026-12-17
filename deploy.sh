#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C

usage() {
    printf 'Usage: %s [--web | --no-web] [user@host]\n' "${0##*/}" >&2
    printf 'Without --web or --no-web, asks interactively whether to include the read-only Web TUI.\n' >&2
    printf 'Without [user@host], deploy.user/deploy.host from config.properties are used.\n' >&2
}

INCLUDE_WEB=""
POSITIONAL=()
PARSE_FLAGS=true
while (( $# > 0 )); do
    if [[ "$PARSE_FLAGS" == true ]]; then
        case "$1" in
            -h|--help)
                usage
                exit 0
                ;;
            --web)
                if [[ "$INCLUDE_WEB" == false ]]; then
                    printf 'Error: --web and --no-web cannot be used together.\n' >&2
                    usage
                    exit 2
                fi
                INCLUDE_WEB=true
                shift
                continue
                ;;
            --no-web)
                if [[ "$INCLUDE_WEB" == true ]]; then
                    printf 'Error: --web and --no-web cannot be used together.\n' >&2
                    usage
                    exit 2
                fi
                INCLUDE_WEB=false
                shift
                continue
                ;;
            --)
                PARSE_FLAGS=false
                shift
                continue
                ;;
            -*)
                printf 'Error: unknown option: %s\n' "$1" >&2
                usage
                exit 2
                ;;
        esac
    fi
    POSITIONAL+=("$1")
    shift
done

if (( ${#POSITIONAL[@]} > 1 )); then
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

if (( ${#POSITIONAL[@]} == 1 )); then
    TARGET="${POSITIONAL[0]}"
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

SSH_OPTS=()
if [[ -n "$DEPLOY_PORT" ]]; then
    SSH_OPTS+=(-p "$DEPLOY_PORT")
fi
if [[ -n "$DEPLOY_KEY" ]]; then
    DEPLOY_KEY="${DEPLOY_KEY/#\~/$HOME}"
    SSH_OPTS+=(-i "$DEPLOY_KEY")
fi

if [[ -z "$INCLUDE_WEB" ]]; then
    if [[ -t 0 ]]; then
        while true; do
            if ! IFS= read -r -p 'Include Web TUI (read-only) in this deployment? [y/N]: ' REPLY; then
                INCLUDE_WEB=false
                printf '\n'
                break
            fi
            case "${REPLY,,}" in
                ""|n|no)
                    INCLUDE_WEB=false
                    break
                    ;;
                y|yes|s|si)
                    INCLUDE_WEB=true
                    break
                    ;;
                *)
                    printf 'Please answer y or n.\n'
                    ;;
            esac
        done
    else
        INCLUDE_WEB=false
    fi
fi

TARGET_HOST="${TARGET#*@}"
WEB_BIND="0.0.0.0"
WEB_PORT="7681"
WEB_THEME="warm"
WEB_THEME_BG="#141416"

if [[ "$INCLUDE_WEB" == true ]]; then
    WEB_BIND="$(get_prop web.bind)"
    WEB_BIND="${WEB_BIND:-0.0.0.0}"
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
fi

if [[ "$INCLUDE_WEB" == true ]]; then
    printf '==> Target deploy: %s:%s (Docker + Web TUI read-only on %s:%s)\n' \
        "$TARGET" "$REMOTE_DIR" "$WEB_BIND" "$WEB_PORT"
else
    printf '==> Target deploy: %s:%s (Docker, Web TUI disabled)\n' "$TARGET" "$REMOTE_DIR"
fi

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

printf '==> Checking server architecture and Docker prerequisites...\n'
if ! ssh "${SSH_OPTS[@]}" "$TARGET" \
    'test "$(uname -s)" = Linux && test "$(uname -m)" = x86_64'; then
    printf 'Error: the server must be Linux x86_64.\n' >&2
    exit 1
fi

if ! ssh "${SSH_OPTS[@]}" "$TARGET" \
    'command -v docker >/dev/null 2>&1 && docker compose version >/dev/null 2>&1'; then
    printf 'Error: docker and docker compose (v2) must be installed on %s.\n' "$TARGET" >&2
    exit 1
fi

DOCKER_GID=$(ssh "${SSH_OPTS[@]}" "$TARGET" 'stat -c "%g" /var/run/docker.sock 2>/dev/null || echo 999')
if [[ ! "$DOCKER_GID" =~ ^[0-9]+$ ]]; then
    DOCKER_GID=999
fi

printf '==> Building the client and server runtime...\n'
PATH="$JAVA_HOME/bin:$PATH" "$SCRIPT_DIR/mvnw" -f "$SCRIPT_DIR/pom.xml" clean verify

printf '==> Preparing the remote directory...\n'
REMOTE_SHELL_DIR="${REMOTE_DIR/#\~/\$HOME}"
ssh "${SSH_OPTS[@]}" "$TARGET" "mkdir -p \"$REMOTE_SHELL_DIR\""

printf '==> Creating a remote staging directory...\n'
REMOTE_STAGING_DIR=$(ssh "${SSH_OPTS[@]}" "$TARGET" \
    "mktemp -d \"$REMOTE_SHELL_DIR/.thyme-modules.XXXXXX\"")
REMOTE_MODULES_STAGING="$REMOTE_STAGING_DIR/modules"
REMOTE_MODULES="$REMOTE_SHELL_DIR/modules"
REMOTE_MODULES_BACKUP="$REMOTE_SHELL_DIR/.thyme-modules.previous.$RANDOM"

cleanup_remote_staging() {
    if [[ -n "${REMOTE_STAGING_DIR:-}" ]]; then
        ssh "${SSH_OPTS[@]}" "$TARGET" "rm -rf -- \"$REMOTE_STAGING_DIR\"" >/dev/null 2>&1 || true
    fi
}
trap cleanup_remote_staging EXIT

printf '==> Transferring server modules to staging...\n'
if ! tar -czf - -C "$SCRIPT_DIR/server/target" modules \
    | ssh "${SSH_OPTS[@]}" "$TARGET" "tar -xzf - -C \"$REMOTE_STAGING_DIR\""; then
    printf 'Error: could not transfer server modules to the remote staging directory.\n' >&2
    exit 1
fi

printf '==> Verifying staged server modules...\n'
if ! ssh "${SSH_OPTS[@]}" "$TARGET" \
    "test -f \"$REMOTE_MODULES_STAGING/thyme-server.jar\""; then
    printf 'Error: staged server modules are incomplete: thyme-server.jar is missing.\n' >&2
    exit 1
fi

printf '==> Activating new server modules...\n'
if ! ssh "${SSH_OPTS[@]}" "$TARGET" "sh -c '
    set -eu
    moved_old=0
    rollback() {
        if [ \"\$moved_old\" -eq 1 ] && [ ! -e \"$REMOTE_MODULES\" ] && [ ! -L \"$REMOTE_MODULES\" ]; then
            mv -- \"$REMOTE_MODULES_BACKUP\" \"$REMOTE_MODULES\"
        fi
    }
    trap rollback EXIT
    if [ -e \"$REMOTE_MODULES_BACKUP\" ] || [ -L \"$REMOTE_MODULES_BACKUP\" ]; then
        rm -rf -- \"$REMOTE_MODULES_BACKUP\"
    fi
    if [ -e \"$REMOTE_MODULES\" ] || [ -L \"$REMOTE_MODULES\" ]; then
        mv -- \"$REMOTE_MODULES\" \"$REMOTE_MODULES_BACKUP\"
        moved_old=1
    fi
    mv -- \"$REMOTE_MODULES_STAGING\" \"$REMOTE_MODULES\"
    trap - EXIT
    rm -rf -- \"$REMOTE_MODULES_BACKUP\" \"$REMOTE_SHELL_DIR/thyme-server-runtime\" || true
'"; then
    printf 'Error: could not activate staged server modules.\n' >&2
    exit 1
fi

REMOTE_STAGING_DIR=''
trap - EXIT

printf '==> Transferring Docker build and Compose configuration...\n'
if ! tar -czf - -C "$SCRIPT_DIR" Dockerfile docker-compose.yml .dockerignore deploy/docker \
    | ssh "${SSH_OPTS[@]}" "$TARGET" "tar -xzf - -C \"$REMOTE_SHELL_DIR\""; then
    printf 'Error: could not transfer Docker configuration to %s.\n' "$TARGET" >&2
    exit 1
fi

printf '==> Writing Docker Compose .env...\n'
ssh "${SSH_OPTS[@]}" "$TARGET" "cat > \"$REMOTE_SHELL_DIR/.env\"" << EOF
DOCKER_GID=$DOCKER_GID
WEB_BIND=$WEB_BIND
WEB_PORT=$WEB_PORT
WEB_THEME=$WEB_THEME
WEB_THEME_BG=$WEB_THEME_BG
EOF

printf '==> Cleaning up any legacy systemd --user web units...\n'
ssh "${SSH_OPTS[@]}" "$TARGET" \
    'sh -c '\''if command -v systemctl >/dev/null 2>&1 && systemctl --user show-environment >/dev/null 2>&1; then
        systemctl --user disable --now thyme-ttyd.service thyme-tmux.service >/dev/null 2>&1 || true
        rm -f "$HOME/.config/systemd/user/thyme-ttyd.service" "$HOME/.config/systemd/user/thyme-tmux.service"
        systemctl --user daemon-reload >/dev/null 2>&1 || true
    fi'\'''

printf '==> Checking for NVIDIA GPU passthrough...\n'
NVIDIA_STATUS=$(ssh "${SSH_OPTS[@]}" "$TARGET" "sh -c '
    set -eu
    target_dir=\"$REMOTE_SHELL_DIR\"
    nvml=\"\"
    if [ -e /dev/nvidiactl ]; then
        if command -v ldconfig >/dev/null 2>&1; then
            nvml=\$(ldconfig -p 2>/dev/null | awk \"/libnvidia-ml\\.so\\.1/ {print \\\$NF; exit}\" || true)
        fi
        if [ -z \"\$nvml\" ] || [ ! -r \"\$nvml\" ]; then
            for cand in /usr/lib/x86_64-linux-gnu/libnvidia-ml.so.1 /usr/lib64/libnvidia-ml.so.1 /usr/lib/libnvidia-ml.so.1; do
                if [ -r \"\$cand\" ]; then
                    nvml=\"\$cand\"
                    break
                fi
            done
        fi
        if [ -n \"\$nvml\" ] && [ -r \"\$nvml\" ]; then
            nvml=\$(readlink -f \"\$nvml\" 2>/dev/null || printf \"%s\" \"\$nvml\")
        else
            nvml=\"\"
        fi
    fi

    if [ -e /dev/nvidiactl ] && [ -n \"\$nvml\" ]; then
        nvidia_gid=\$(stat -c \"%g\" /dev/nvidiactl 2>/dev/null || echo 0)
        devs=\"      - /dev/nvidiactl:/dev/nvidiactl\"
        for dev in /dev/nvidia[0-9]*; do
            if [ -e \"\$dev\" ]; then
                devs=\"\$devs\n      - \$dev:\$dev\"
            fi
        done
        group_block=\"\"
        case \"\$nvidia_gid\" in
            \"\"|0|*[!0-9]*) ;;
            *) group_block=\"\n    group_add:\n      - \\\"\$nvidia_gid\\\"\" ;;
        esac
        {
            printf \"services:\n\"
            for svc in thyme thyme-web; do
                printf \"  %s:\n\" \"\$svc\"
                printf \"    devices:\n%b\n\" \"\$devs\"
                printf \"    volumes:\n      - %s:/usr/lib/x86_64-linux-gnu/libnvidia-ml.so.1:ro\n\" \"\$nvml\"
                if [ -n \"\$group_block\" ]; then
                    printf \"%b\n\" \"\$group_block\"
                fi
            done
        } > \"\$target_dir/docker-compose.nvidia.yml\"
        printf \"enabled\n\"
    else
        rm -f -- \"\$target_dir/docker-compose.nvidia.yml\"
        printf \"disabled\n\"
    fi
'")

COMPOSE_FILES="-f docker-compose.yml"
if [[ "$NVIDIA_STATUS" == "enabled" ]]; then
    printf '==> NVIDIA GPU detected on %s; enabling NVML passthrough.\n' "$TARGET"
    COMPOSE_FILES="-f docker-compose.yml -f docker-compose.nvidia.yml"
fi

if [[ "$INCLUDE_WEB" == true ]]; then
    printf '==> Starting Thyme and Web TUI containers...\n'
    ssh "${SSH_OPTS[@]}" "$TARGET" \
        "cd \"$REMOTE_SHELL_DIR\" && docker compose $COMPOSE_FILES --profile web up -d --build --force-recreate"
else
    printf '==> Stopping Web TUI container (if running) and starting Thyme container...\n'
    ssh "${SSH_OPTS[@]}" "$TARGET" \
        "sh -c 'cd \"$REMOTE_SHELL_DIR\" && { docker compose $COMPOSE_FILES --profile web stop thyme-web >/dev/null 2>&1 || true; docker compose $COMPOSE_FILES --profile web rm -f thyme-web >/dev/null 2>&1 || true; } && docker compose $COMPOSE_FILES up -d --build --force-recreate'"
fi

printf '==> Pre-converting icons for existing containers...\n'
if ! ssh "${SSH_OPTS[@]}" "$TARGET" \
    "cd \"$REMOTE_SHELL_DIR\" && docker compose exec -T thyme /opt/thyme/bin/thyme-server --sync-icons"; then
    printf 'Warning: container icon pre-conversion skipped (offline or Docker unavailable).\n' >&2
fi

printf '==> Installing the local client...\n'
install -d "$HOME/.local/bin" "$HOME/.local/lib/thyme"
install -m 0644 "$SCRIPT_DIR/client/target/thyme-client.jar" "$HOME/.local/lib/thyme/thyme-client.jar"
install -m 0755 "$SCRIPT_DIR/bin/thyme" "$HOME/.local/bin/thyme"

printf 'Deployment completed on %s.\n' "$TARGET"
if [[ "$INCLUDE_WEB" == true ]]; then
    printf '\nWeb TUI (container: thyme-web):\n'
    printf '  Mode: read-only (UI navigation enabled, container actions blocked)\n'
    if [[ "$WEB_BIND" == "0.0.0.0" ]]; then
        printf '  URL:  http://%s:%s (listening on all interfaces: LAN & Tailscale)\n' "$TARGET_HOST" "$WEB_PORT"
    else
        printf '  URL:  http://%s:%s\n' "$WEB_BIND" "$WEB_PORT"
    fi
    if [[ "$WEB_BIND" == "127.0.0.1" || "$WEB_BIND" == "localhost" ]]; then
        printf '  SSH tunnel: ssh -L %s:127.0.0.1:%s %s\n' "$WEB_PORT" "$WEB_PORT" "$TARGET"
    fi
else
    printf 'Web TUI: disabled (thyme-web container stopped/removed).\n'
fi
