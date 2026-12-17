FROM eclipse-temurin:25-jdk AS jlink

ARG MODULES_DIR=modules
COPY ${MODULES_DIR} /tmp/modules
RUN jlink \
    --module-path /tmp/modules \
    --add-modules com.ricky.thyme.server,jdk.crypto.ec \
    --no-man-pages \
    --no-header-files \
    --strip-debug \
    --output /opt/thyme/runtime

FROM debian:trixie-slim

RUN apt-get update \
    && apt-get install -y --no-install-recommends \
        ca-certificates \
        curl \
        gawk \
        gzip \
        locales \
        pciutils \
        systemd \
    && rm -rf /var/lib/apt/lists/*

RUN curl -fsSL -o /usr/local/bin/ttyd \
        https://github.com/tsl0922/ttyd/releases/latest/download/ttyd.x86_64 \
    && chmod 0755 /usr/local/bin/ttyd \
    && /usr/local/bin/ttyd --version >/dev/null

RUN mkdir -p /opt/thyme/bin \
    && sh -eu -c ' \
        ttyd_pid=""; \
        tmp_html="/tmp/ttyd-base.html"; \
        cleanup() { \
            if [ -n "$ttyd_pid" ]; then \
                kill "$ttyd_pid" >/dev/null 2>&1 || true; \
                wait "$ttyd_pid" >/dev/null 2>&1 || true; \
            fi; \
            rm -f "$tmp_html" "${tmp_html}.plain"; \
        }; \
        trap cleanup EXIT; \
        /usr/local/bin/ttyd -i 127.0.0.1 -p 38765 /bin/true >/dev/null 2>&1 & \
        ttyd_pid=$!; \
        i=0; fetched=0; \
        while [ "$i" -lt 30 ]; do \
            if curl -fsS --compressed "http://127.0.0.1:38765/" -o "$tmp_html" 2>/dev/null; then \
                fetched=1; \
                break; \
            fi; \
            i=$((i + 1)); \
            sleep 0.1; \
        done; \
        [ "$fetched" -eq 1 ]; \
        if gzip -t "$tmp_html" 2>/dev/null; then \
            gzip -dc "$tmp_html" > "${tmp_html}.plain"; \
            mv -f "${tmp_html}.plain" "$tmp_html"; \
        fi; \
        test -s "$tmp_html"; \
        mv -f "$tmp_html" /opt/thyme/ttyd-base.html; \
        chmod 0644 /opt/thyme/ttyd-base.html; \
    '

RUN install -d --owner=65534 --group=65534 --mode=0700 /run/thyme-jna \
    && install -d --owner=65534 --group=65534 --mode=0755 /cache/thyme

COPY --chmod=0755 deploy/docker/thyme-server /opt/thyme/bin/thyme-server
COPY --chmod=0755 deploy/docker/entrypoint-web.sh /opt/thyme/entrypoint-web.sh
COPY --chmod=0644 deploy/docker/patch-index.awk /opt/thyme/patch-index.awk

COPY --from=jlink --chown=65534:65534 /opt/thyme/runtime /opt/thyme/runtime

ENV LC_ALL=C.UTF-8 \
    COLORTERM=truecolor \
    THYME_HOST_ROOT=/host \
    THYME_DOCKER_SOCKET=/var/run/docker.sock \
    THYME_ICON_CACHE=/cache/thyme/container-icons.json

WORKDIR /opt/thyme
USER 65534:65534
HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD sh -ec 'if [ -n "${WEB_PORT:-}" ]; then host="${WEB_BIND:-127.0.0.1}"; [ "$host" = "0.0.0.0" ] && host="127.0.0.1"; curl -fsS "http://${host}:${WEB_PORT}/" >/dev/null; else test -x /opt/thyme/bin/thyme-server && test -x /opt/thyme/runtime/bin/java; fi'
ENTRYPOINT ["/opt/thyme/bin/thyme-server"]
