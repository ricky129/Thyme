package com.ricky.thyme.feature.containers;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * HTTP/1.1 client over {@link UnixDomainSocketAddress} and {@link SocketChannel}
 * for the local Docker daemon socket.
 */
public final class UnixSocketDockerClient implements IDockerEngineClient {

    public static final Path DEFAULT_SOCKET_PATH = Path.of("/var/run/docker.sock");

    private final Path socketPath;

    public UnixSocketDockerClient() {
        this(DEFAULT_SOCKET_PATH);
    }

    public UnixSocketDockerClient(Path socketPath) {
        this.socketPath = Objects.requireNonNull(socketPath, "socketPath");
    }

    public Path testSocketPath() {
        return socketPath;
    }

    @Override
    public Response request(String method, String pathAndQuery) throws IOException, InterruptedException {
        if (Thread.interrupted())
            throw new InterruptedException();
        byte[] rawRequest = buildRequest(method, pathAndQuery, null);
        UnixDomainSocketAddress address = UnixDomainSocketAddress.of(socketPath);
        try (SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX)) {
            channel.connect(address);
            ByteBuffer requestBuf = ByteBuffer.wrap(rawRequest);
            while (requestBuf.hasRemaining())
                channel.write(requestBuf);
            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            ByteBuffer readBuf = ByteBuffer.allocate(8192);
            int read = channel.read(readBuf);
            while (read != -1) {
                readBuf.flip();
                raw.write(readBuf.array(), 0, readBuf.limit());
                readBuf.clear();
                read = channel.read(readBuf);
            }
            return parseResponse(raw.toByteArray());
        }
    }

    static byte[] buildRequest(String method, String pathAndQuery, byte[] body) {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(pathAndQuery, "pathAndQuery");
        if (containsCrlf(method) || containsCrlf(pathAndQuery))
            throw new IllegalArgumentException("HTTP request line must not contain CR/LF");
        StringBuilder sb = new StringBuilder();
        sb.append(method).append(' ').append(pathAndQuery).append(" HTTP/1.1\r\n");
        sb.append("Host: docker\r\n");
        sb.append("Connection: close\r\n");
        if (body != null) {
            sb.append("Content-Type: application/json\r\n");
            sb.append("Content-Length: ").append(body.length).append("\r\n");
        } else if (!"GET".equals(method) && !"HEAD".equals(method))
            sb.append("Content-Length: 0\r\n");
        sb.append("\r\n");

        byte[] head = sb.toString().getBytes(StandardCharsets.US_ASCII);
        if (body == null)
            return head;
        byte[] out = new byte[head.length + body.length];
        System.arraycopy(head, 0, out, 0, head.length);
        System.arraycopy(body, 0, out, head.length, body.length);
        return out;
    }

    static Response parseResponse(byte[] response) throws IOException {
        int end = -1;
        for (int i = 0; i + 3 < response.length; i++) {
            if (response[i] == '\r'
                    && response[i + 1] == '\n'
                    && response[i + 2] == '\r'
                    && response[i + 3] == '\n') {
                end = i;
                break;
            }
        }
        if (end < 0)
            throw new IOException("Malformed HTTP response: missing header terminator");
        String head = new String(response, 0, end, StandardCharsets.ISO_8859_1);
        String[] lines = head.split("\r\n");
        if (lines.length == 0)
            throw new IOException("Malformed HTTP response: empty status line");
        String[] statusParts = lines[0].split(" ", 3);
        if (statusParts.length < 2)
            throw new IOException("Malformed HTTP status line: " + lines[0]);
        int status;
        try {
            status = Integer.parseInt(statusParts[1]);
        } catch (NumberFormatException e) {
            throw new IOException("Invalid HTTP status code: " + statusParts[1], e);
        }

        Map<String, String> headers = new HashMap<>();
        for (String line : Arrays.asList(lines).subList(1, lines.length)) {
            int colon = line.indexOf(':');
            if (colon > 0)
                headers.put(
                        line.substring(0, colon).trim().toLowerCase(Locale.ROOT),
                        line.substring(colon + 1).trim());
        }

        byte[] rawBody = Arrays.copyOfRange(response, end + 4, response.length);
        byte[] body;
        if (status == 204 || status == 304 || (status >= 100 && status < 200))
            body = new byte[0];
        else if ("chunked".equalsIgnoreCase(headers.get("transfer-encoding")))
            body = decodeChunked(rawBody);
        else if (headers.containsKey("content-length")) {
            int length;
            try {
                length = Integer.parseInt(headers.get("content-length"));
            } catch (NumberFormatException e) {
                throw new IOException("Invalid Content-Length header", e);
            }
            if (length < 0 || rawBody.length < length)
                throw new IOException("Truncated HTTP body: expected " + length + " bytes");
            body = Arrays.copyOf(rawBody, length);
        } else
            body = rawBody;
        return new Response(status, Map.copyOf(headers), body);
    }

    static byte[] decodeChunked(byte[] d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int pos = 0;
        while (true) {
            int eol = pos;
            while (eol + 1 < d.length && !(d[eol] == '\r' && d[eol + 1] == '\n'))
                eol++;
            if (eol + 1 >= d.length)
                throw new IOException("Truncated chunked body");
            String sizeLine = new String(d, pos, eol - pos, StandardCharsets.US_ASCII);
            int semi = sizeLine.indexOf(';');
            if (semi >= 0)
                sizeLine = sizeLine.substring(0, semi);
            int size;
            try {
                size = Integer.parseInt(sizeLine.trim(), 16);
            } catch (NumberFormatException e) {
                throw new IOException("Invalid chunk size: " + sizeLine, e);
            }
            if (size < 0)
                throw new IOException("Negative chunk size: " + size);
            pos = eol + 2;
            if (size == 0)
                break;
            if (pos + size + 2 > d.length
                    || d[pos + size] != '\r'
                    || d[pos + size + 1] != '\n')
                throw new IOException("Truncated chunked payload");
            out.write(d, pos, size);
            pos += size + 2;
        }
        return out.toByteArray();
    }

    private static boolean containsCrlf(String value) {
        return value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0;
    }
}
