#!/usr/bin/env sh
set -eu

WEB_BIND="${WEB_BIND:-0.0.0.0}"
WEB_PORT="${WEB_PORT:-7681}"
WEB_THEME_BG="${WEB_THEME_BG:-#141416}"
WEB_PING_INTERVAL="${WEB_PING_INTERVAL:-300}"

INDEX_FLAG=""
if [ -r /opt/thyme/ttyd-base.html ] && awk -v bg="$WEB_THEME_BG" -f /opt/thyme/patch-index.awk /opt/thyme/ttyd-base.html > /tmp/index.html; then
    INDEX_FLAG="--index /tmp/index.html"
fi

set -- /usr/local/bin/ttyd -W -a -P "$WEB_PING_INTERVAL"
if [ -n "$INDEX_FLAG" ]; then
    set -- "$@" --index /tmp/index.html
fi
set -- "$@" -p "$WEB_PORT"
if [ "$WEB_BIND" != "0.0.0.0" ]; then
    set -- "$@" -i "$WEB_BIND"
fi

exec "$@" \
    -t titleFixed=Thyme \
    -t disableLeaveAlert=true \
    -t scrollback=0 \
    -t fontSize=16 \
    -t "fontFamily=JetBrains Mono, monospace" \
    -t "theme={\"background\":\"${WEB_THEME_BG}\"}" \
    /opt/thyme/bin/thyme-server --read-only
