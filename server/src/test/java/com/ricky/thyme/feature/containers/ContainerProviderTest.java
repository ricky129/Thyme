package com.ricky.thyme.feature.containers;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class ContainerProviderTest {

    private static final String RUNNING_ID = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final String STOPPED_ID = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789";

    @Test
    void wiresSocketPathsAndEngineClient() {
        UnixSocketDockerClient defaultClient = new UnixSocketDockerClient();
        assertEquals(UnixSocketDockerClient.DEFAULT_SOCKET_PATH, defaultClient.testSocketPath());

        Path customSocket = Path.of("/tmp/test-docker.sock");
        DockerContainerProvider pathProvider = new DockerContainerProvider(customSocket);
        assertNotNull(pathProvider.testClient());

        IDockerEngineClient.Response ok = new IDockerEngineClient.Response(
                200, Map.of(), "{}".getBytes(StandardCharsets.UTF_8));
        assertEquals("{}", ok.bodyString());

        IDockerEngineClient fakeClient = (method, path) -> ok;
        DockerContainerProvider provider = DockerContainerProvider.testCreate(fakeClient);
        assertSame(fakeClient, provider.testClient());
    }

    @Test
    void parsesHttpResponsesAndChunkedEncoding() throws IOException {
        String getReq = new String(
                UnixSocketDockerClient.buildRequest("GET", "/containers/json?all=1", null),
                StandardCharsets.US_ASCII);
        assertTrue(getReq.startsWith("GET /containers/json?all=1 HTTP/1.1\r\n"));
        assertTrue(getReq.contains("Connection: close\r\n"));

        String postReq = new String(
                UnixSocketDockerClient.buildRequest("POST", "/containers/abc/start", null),
                StandardCharsets.US_ASCII);
        assertTrue(postReq.contains("Content-Length: 0\r\n"));

        byte[] chunkedRaw = ("HTTP/1.1 200 OK\r\n"
                + "Transfer-Encoding: chunked\r\n"
                + "Content-Type: application/json\r\n"
                + "\r\n"
                + "2;ext=1\r\n[]\r\n"
                + "0\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1);
        IDockerEngineClient.Response chunked = UnixSocketDockerClient.parseResponse(chunkedRaw);
        assertEquals(200, chunked.statusCode());
        assertEquals("[]", chunked.bodyString());

        byte[] contentLengthRaw = ("HTTP/1.1 200 OK\r\n"
                + "Content-Length: 2\r\n"
                + "\r\n"
                + "{}").getBytes(StandardCharsets.ISO_8859_1);
        assertEquals("{}", UnixSocketDockerClient.parseResponse(contentLengthRaw).bodyString());

        byte[] noContentRaw = "HTTP/1.1 204 No Content\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1);
        IDockerEngineClient.Response noContent = UnixSocketDockerClient.parseResponse(noContentRaw);
        assertEquals(204, noContent.statusCode());
        assertEquals(0, noContent.body().length);

        byte[] truncatedChunk = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n5\r\nhi"
                .getBytes(StandardCharsets.ISO_8859_1);
        assertThrows(IOException.class, () -> UnixSocketDockerClient.parseResponse(truncatedChunk));
    }

    @Test
    void listsRunningAndStoppedContainersWithStatsAndRestartCounts() throws Exception {
        List<String> requestedPaths = new CopyOnWriteArrayList<>();
        IDockerEngineClient fakeClient = (method, path) -> {
            requestedPaths.add(method + " " + path);
            if ("/containers/json?all=1".equals(path)) {
                return json(200, """
                        [
                          {
                            "Id": "%s",
                            "Names": ["/db"],
                            "Image": "postgres:16",
                            "State": "exited",
                            "Status": "Exited (1) 2 hours ago",
                            "Created": 1700000000
                          },
                          {
                            "Id": "%s",
                            "Names": ["/web"],
                            "Image": "nginx:alpine",
                            "State": "running",
                            "Status": "Up 4 hours",
                            "Created": 1700000000
                          }
                        ]
                        """.formatted(STOPPED_ID, RUNNING_ID));
            }
            if (("/containers/" + RUNNING_ID + "/json").equals(path))
                return json(200, """
                        {"RestartCount": 2, "State": {"ExitCode": 0, "StartedAt": "2026-11-28T10:00:00Z"}}
                        """);
            if (("/containers/" + STOPPED_ID + "/json").equals(path))
                return json(200, """
                        {"RestartCount": 0, "State": {"ExitCode": 1}}
                        """);
            if (("/containers/" + RUNNING_ID + "/stats?stream=false").equals(path)) {
                return json(200, """
                        {
                          "cpu_stats": {
                            "cpu_usage": {"total_usage": 200000000},
                            "system_cpu_usage": 2000000000,
                            "online_cpus": 2
                          },
                          "precpu_stats": {
                            "cpu_usage": {"total_usage": 100000000},
                            "system_cpu_usage": 1000000000
                          },
                          "memory_stats": {
                            "usage": 104857600,
                            "limit": 1073741824,
                            "stats": {"inactive_file": 0}
                          },
                          "networks": {
                            "eth0": {"rx_bytes": 1000, "tx_bytes": 2500}
                          },
                          "blkio_stats": {
                            "io_service_bytes_recursive": [
                              {"op": "read", "value": 3000},
                              {"op": "write", "value": 4000}
                            ]
                          },
                          "pids_stats": {"current": 5}
                        }
                        """);
            }
            throw new AssertionError("Unexpected request: " + method + " " + path);
        };

        List<RContainerSnapshot> containers = DockerContainerProvider.testCreate(fakeClient).list();

        assertEquals(List.of("web", "db"), containers.stream().map(RContainerSnapshot::name).toList());

        RContainerSnapshot web = containers.get(0);
        assertEquals("20.00%", web.cpuPercent());
        assertEquals("100.0MiB", web.memoryUsage());
        assertEquals("9.77%", web.memoryPercent());
        assertEquals("1.0kB / 2.5kB", web.networkIo());
        assertEquals("3.0kB / 4.0kB", web.blockIo());
        assertEquals("5", web.processCount());
        assertEquals(2, web.restartCount());
        assertNull(web.exitCode());

        RContainerSnapshot db = containers.get(1);
        assertEquals(1, db.exitCode());
        assertNull(db.cpuPercent());
        assertTrue(requestedPaths.stream().noneMatch(p -> p.contains(STOPPED_ID + "/stats")));
    }

    @Test
    void readsTheIconLabelsFromInspectWithThymeFirst() throws Exception {
        assertEquals("si:nginx", iconFor(
                "{\"thyme.icon\":\"si:nginx\",\"homepage.icon\":\"si:jellyfin\"}", "{}"));
        assertEquals("si:jellyfin", iconFor(
                "{\"homepage.icon\":\"si:jellyfin\"}", "{}"));
        assertEquals("si:redis", iconFor(
                "{}", "{\"thyme.icon\":\"si:redis\"}"));
        assertNull(iconFor("{}", "{}"));
    }

    private static String iconFor(String summaryLabels, String inspectLabels) throws Exception {
        IDockerEngineClient fakeClient = (method, path) -> {
            if ("/containers/json?all=1".equals(path)) {
                return json(200, """
                        [
                          {
                            "Id": "%s",
                            "Names": ["/web"],
                            "Image": "nginx",
                            "State": "running",
                            "Status": "Up",
                            "Labels": %s
                          }
                        ]
                        """.formatted(RUNNING_ID, summaryLabels));
            }
            if (("/containers/" + RUNNING_ID + "/json").equals(path))
                return json(200, """
                        {"RestartCount": 0, "State": {}, "Config": {"Labels": %s}}
                        """.formatted(inspectLabels));
            if (("/containers/" + RUNNING_ID + "/stats?stream=false").equals(path))
                return json(200, "{}");
            throw new AssertionError("Unexpected request: " + method + " " + path);
        };
        return DockerContainerProvider.testCreate(fakeClient).list().getFirst().icon();
    }

    @Test
    void executesValidatedContainerLifecycleAndLogRequests() throws Exception {
        List<String> calls = new ArrayList<>();
        byte[] stdoutFrame = frame((byte) 1, "2026-01-01T00:00:00Z ready\n");
        byte[] stderrFrame = frame((byte) 2, "2026-01-01T00:00:01Z error: failed\n");
        byte[] muxedLogs = new byte[stdoutFrame.length + stderrFrame.length];
        System.arraycopy(stdoutFrame, 0, muxedLogs, 0, stdoutFrame.length);
        System.arraycopy(stderrFrame, 0, muxedLogs, stdoutFrame.length, stderrFrame.length);

        IDockerEngineClient fakeClient = (method, path) -> {
            calls.add(method + " " + path);
            if ("POST".equals(method) && ("/containers/" + RUNNING_ID + "/stop").equals(path))
                return json(204, "");
            if ("POST".equals(method) && ("/containers/" + STOPPED_ID + "/start").equals(path))
                return json(304, "");
            if ("POST".equals(method) && ("/containers/" + RUNNING_ID + "/restart").equals(path))
                return json(204, "");
            if ("GET".equals(method) && ("/containers/" + RUNNING_ID + "/json").equals(path))
                return json(200, "{\"Config\":{\"Tty\":false}}");
            if ("GET".equals(method) && ("/containers/" + RUNNING_ID + "/logs?stdout=1&stderr=1&timestamps=1&tail=200").equals(path))
                return new IDockerEngineClient.Response(200, Map.of(), muxedLogs);
            if ("GET".equals(method) && ("/containers/" + STOPPED_ID + "/json").equals(path))
                return json(200, "{\"Config\":{\"Tty\":true}}");
            if ("GET".equals(method) && ("/containers/" + STOPPED_ID + "/logs?stdout=1&stderr=1&timestamps=1&tail=200").equals(path))
                return json(200, "2026-01-01T00:00:00Z tty raw line\n");
            throw new AssertionError("Unexpected request: " + method + " " + path);
        };

        DockerContainerProvider provider = DockerContainerProvider.testCreate(fakeClient);
        provider.stop(RUNNING_ID);
        provider.start(STOPPED_ID);
        provider.restart(RUNNING_ID);

        assertEquals(
                "2026-01-01T00:00:00Z ready\n2026-01-01T00:00:01Z error: failed\n",
                provider.logs(RUNNING_ID));
        assertEquals("2026-01-01T00:00:00Z tty raw line\n", provider.logs(STOPPED_ID));
        assertTrue(calls.contains("POST /containers/" + RUNNING_ID + "/stop"));
        assertTrue(calls.contains("POST /containers/" + STOPPED_ID + "/start"));
        assertTrue(calls.contains("POST /containers/" + RUNNING_ID + "/restart"));

        DockerContainerProvider failingProvider = DockerContainerProvider.testCreate(
                (method, path) -> json(500, "{\"message\":\"daemon error\"}"));
        assertThrows(IOException.class, () -> failingProvider.stop(RUNNING_ID));
    }

    @Test
    void refusesNonIdInputsBeforeCallingDockerSocket() {
        DockerContainerProvider provider = DockerContainerProvider.testCreate((method, path) -> {
            throw new AssertionError("invalid id must not invoke Docker socket");
        });

        assertThrows(IllegalArgumentException.class, () -> provider.stop("web;id"));
        assertThrows(IllegalArgumentException.class, () -> provider.start("../etc"));
        assertThrows(IllegalArgumentException.class, () -> provider.restart("bad"));
        assertThrows(IllegalArgumentException.class, () -> provider.logs("--all"));
    }

    private static byte[] frame(byte streamType, String text) {
        byte[] payload = text.getBytes(StandardCharsets.UTF_8);
        ByteBuffer buf = ByteBuffer.allocate(8 + payload.length);
        buf.put(streamType).put((byte) 0).put((byte) 0).put((byte) 0);
        buf.putInt(payload.length);
        buf.put(payload);
        return buf.array();
    }

    private static IDockerEngineClient.Response json(int statusCode, String body) {
        return new IDockerEngineClient.Response(
                statusCode,
                Map.of("content-type", "application/json"),
                body.getBytes(StandardCharsets.UTF_8));
    }
}
