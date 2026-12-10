package com.ricky.thyme.feature.containers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ricky.thyme.feature.containers.IDockerEngineClient.Response;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Pattern;

/**
 * Docker Engine API provider backed by {@link IDockerEngineClient}.
 */
public final class DockerContainerProvider implements IContainerProvider {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern ID = Pattern.compile("[0-9a-f]{12,64}");

    private final IDockerEngineClient client;

    public DockerContainerProvider(Path socketPath) {
        this(new UnixSocketDockerClient(socketPath));
    }

    private DockerContainerProvider(IDockerEngineClient client) {
        this.client = Objects.requireNonNull(client, "client");
    }

    public static DockerContainerProvider testCreate(IDockerEngineClient client) {
        return new DockerContainerProvider(client);
    }

    IDockerEngineClient testClient() {
        return client;
    }

    @Override
    public List<RContainerSnapshot> list() throws IOException, InterruptedException {
        Response response = client.request("GET", "/containers/json?all=1");
        if (response.statusCode() != 200)
            throw new IOException("Docker returned HTTP " + response.statusCode() + " listing containers");
        JsonNode array = MAPPER.readTree(response.body());
        if (!array.isArray() || array.isEmpty())
            return List.of();

        List<Future<RContainerSnapshot>> tasks = new ArrayList<>();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (JsonNode summary : array)
                tasks.add(executor.submit(() -> {
                    String id = summary.path("Id").asText("");
                    requireId(id);
                    JsonNode names = summary.path("Names");
                    String rawName = names.isArray() && !names.isEmpty() ? names.get(0).asText("") : id;
                    String name = rawName.startsWith("/") ? rawName.substring(1) : rawName;
                    String image = summary.path("Image").asText("");
                    String state = summary.path("State").asText("");
                    String status = summary.path("Status").asText("");
                    boolean running = "running".equalsIgnoreCase(state);

                    // Inspect (/containers/{id}/json)
                    String icon = extractIcon(summary.path("Labels"));
                    long createdEpoch = summary.path("Created").asLong(0L);
                    String runningFor = createdEpoch > 0L
                            ? formatDurationAge(Duration.between(Instant.ofEpochSecond(createdEpoch), Instant.now()))
                            : "n/a";
                    int restartCount = 0;
                    Integer exitCode = null;

                    Response inspectRes = client.request("GET", "/containers/" + id + "/json");
                    if (inspectRes.statusCode() == 200) {
                        JsonNode inspectRoot = MAPPER.readTree(inspectRes.body());
                        restartCount = Math.max(0, inspectRoot.path("RestartCount").asInt(0));
                        JsonNode stateNode = inspectRoot.path("State");
                        if (!running && stateNode.path("ExitCode").isIntegralNumber())
                            exitCode = stateNode.get("ExitCode").asInt();
                        String startedAt = stateNode.path("StartedAt").asText("");
                        if (running && !startedAt.isBlank() && !startedAt.startsWith("0001-01-01")) {
                            try {
                                runningFor = formatDurationAge(
                                        Duration.between(Instant.parse(startedAt), Instant.now()));
                            } catch (DateTimeParseException ignored) {
                                // Keep fallback Created age when daemon timestamp cannot be parsed
                            }
                        }
                        if (icon == null)
                            icon = extractIcon(inspectRoot.path("Config").path("Labels"));
                    }

                    // Stats (/containers/{id}/stats?stream=false) for running containers only
                    String cpuPercent = null;
                    String memoryUsage = null;
                    String memoryPercent = null;
                    String networkIo = null;
                    String blockIo = null;
                    String processCount = null;

                    if (running) {
                        Response statsRes = client.request("GET", "/containers/" + id + "/stats?stream=false");
                        if (statsRes.statusCode() == 200) {
                            JsonNode statsRoot = MAPPER.readTree(statsRes.body());
                            if (statsRoot != null && statsRoot.isObject()) {
                                JsonNode cpuStats = statsRoot.path("cpu_stats");
                                JsonNode preCpuStats = statsRoot.path("precpu_stats");
                                JsonNode totalNode = cpuStats.path("cpu_usage").path("total_usage");
                                JsonNode preTotalNode = preCpuStats.path("cpu_usage").path("total_usage");
                                JsonNode sysNode = cpuStats.path("system_cpu_usage");
                                JsonNode preSysNode = preCpuStats.path("system_cpu_usage");
                                if (totalNode.isIntegralNumber() && preTotalNode.isIntegralNumber()
                                        && sysNode.isIntegralNumber() && preSysNode.isIntegralNumber()) {
                                    long cpuDelta = totalNode.asLong() - preTotalNode.asLong();
                                    long sysDelta = sysNode.asLong() - preSysNode.asLong();
                                    if (sysDelta > 0 && cpuDelta >= 0) {
                                        long cpus = cpuStats.path("online_cpus").asLong(0L);
                                        if (cpus <= 0) {
                                            JsonNode perCpu = cpuStats.path("cpu_usage").path("percpu_usage");
                                            cpus = perCpu.isArray() && !perCpu.isEmpty() ? perCpu.size() : 1L;
                                        }
                                        double pct = cpuDelta / (double) sysDelta * cpus * 100.0;
                                        cpuPercent = String.format(Locale.ROOT, "%.2f%%", pct);
                                    }
                                }

                                JsonNode memStats = statsRoot.path("memory_stats");
                                long memUsageRaw = memStats.path("usage").asLong(-1L);
                                long memLimit = memStats.path("limit").asLong(-1L);
                                if (memUsageRaw >= 0) {
                                    JsonNode memDetail = memStats.path("stats");
                                    long cache = 0L;
                                    if (memDetail.path("inactive_file").isIntegralNumber())
                                        cache = memDetail.get("inactive_file").asLong();
                                    else if (memDetail.path("total_inactive_file").isIntegralNumber())
                                        cache = memDetail.get("total_inactive_file").asLong();
                                    long used = Math.max(0L, memUsageRaw - cache);
                                    memoryUsage = formatBinaryBytes(used);
                                    if (memLimit > 0)
                                        memoryPercent = String.format(
                                                Locale.ROOT, "%.2f%%", used / (double) memLimit * 100.0);
                                }

                                JsonNode networks = statsRoot.path("networks");
                                if (networks.isObject() && !networks.isEmpty()) {
                                    long rx = 0L;
                                    long tx = 0L;
                                    for (JsonNode iface : networks) {
                                        rx += Math.max(0L, iface.path("rx_bytes").asLong(0L));
                                        tx += Math.max(0L, iface.path("tx_bytes").asLong(0L));
                                    }
                                    networkIo = formatDecimalBytes(rx) + " / " + formatDecimalBytes(tx);
                                }

                                JsonNode blkEntries = statsRoot.path("blkio_stats").path("io_service_bytes_recursive");
                                if (blkEntries.isArray()) {
                                    long read = 0L;
                                    long write = 0L;
                                    for (JsonNode entry : blkEntries) {
                                        String op = entry.path("op").asText("");
                                        long val = Math.max(0L, entry.path("value").asLong(0L));
                                        if ("read".equalsIgnoreCase(op))
                                            read += val;
                                        else if ("write".equalsIgnoreCase(op))
                                            write += val;
                                    }
                                    blockIo = formatDecimalBytes(read) + " / " + formatDecimalBytes(write);
                                }

                                JsonNode pidsCurrent = statsRoot.path("pids_stats").path("current");
                                if (pidsCurrent.isIntegralNumber() && pidsCurrent.asLong() >= 0)
                                    processCount = String.valueOf(pidsCurrent.asLong());
                            }
                        }
                    }

                    return new RContainerSnapshot(
                            id,
                            name,
                            image,
                            state,
                            status,
                            runningFor,
                            restartCount,
                            exitCode,
                            cpuPercent,
                            memoryUsage,
                            memoryPercent,
                            networkIo,
                            blockIo,
                            processCount,
                            icon);
                }));

            List<RContainerSnapshot> snapshots = new ArrayList<>(tasks.size());
            for (Future<RContainerSnapshot> task : tasks) {
                try {
                    snapshots.add(task.get());
                } catch (ExecutionException e) {
                    throw rethrowCause(e);
                }
            }
            snapshots.sort((left, right) -> {
                int stateOrder = Boolean.compare(
                        !"running".equalsIgnoreCase(left.state()),
                        !"running".equalsIgnoreCase(right.state()));
                return stateOrder == 0 ? left.name().compareToIgnoreCase(right.name()) : stateOrder;
            });
            return List.copyOf(snapshots);
        }
    }

    private static IOException rethrowCause(ExecutionException error) throws InterruptedException {
        Throwable cause = error.getCause();
        if (cause instanceof IOException io)
            return io;
        if (cause instanceof InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw interrupted;
        }
        if (cause instanceof RuntimeException runtime)
            throw runtime;
        return new IOException("Container enrichment failed", error);
    }

    static String formatBinaryBytes(long bytes) {
        if (bytes < 1024L)
            return bytes + "B";
        double kib = bytes / 1024.0;
        if (kib < 1024.0)
            return String.format(Locale.ROOT, "%.1fKiB", kib);
        double mib = kib / 1024.0;
        if (mib < 1024.0)
            return String.format(Locale.ROOT, "%.1fMiB", mib);
        double gib = mib / 1024.0;
        return String.format(Locale.ROOT, "%.2fGiB", gib);
    }

    static String formatDecimalBytes(long bytes) {
        if (bytes < 1000L)
            return bytes + "B";
        double kb = bytes / 1000.0;
        if (kb < 1000.0)
            return String.format(Locale.ROOT, "%.1fkB", kb);
        double mb = kb / 1000.0;
        if (mb < 1000.0)
            return String.format(Locale.ROOT, "%.1fMB", mb);
        double gb = mb / 1000.0;
        return String.format(Locale.ROOT, "%.2fGB", gb);
    }

    private static String formatDurationAge(Duration duration) {
        long seconds = Math.max(0L, duration.getSeconds());
        if (seconds < 60L)
            return seconds + "s";
        long minutes = seconds / 60L;
        if (minutes < 60L)
            return minutes + "m";
        long hours = minutes / 60L;
        if (hours < 48L)
            return hours + "h";
        return (hours / 24L) + "d";
    }

    private static String extractIcon(JsonNode labels) {
        if (!labels.isObject())
            return null;
        String thymeIcon = labels.path("thyme.icon").asText("").strip();
        if (!thymeIcon.isEmpty())
            return thymeIcon;
        String homepageIcon = labels.path("homepage.icon").asText("").strip();
        return !homepageIcon.isEmpty() ? homepageIcon : null;
    }

    private static void requireId(String id) {
        if (id == null || !ID.matcher(id).matches())
            throw new IllegalArgumentException("invalid container ID");
    }

    @Override
    public String logs(String id) throws IOException, InterruptedException {
        requireId(id);
        boolean tty = false;
        Response inspectRes = client.request("GET", "/containers/" + id + "/json");
        if (inspectRes.statusCode() == 200) {
            JsonNode inspectRoot = MAPPER.readTree(inspectRes.body());
            tty = inspectRoot.path("Config").path("Tty").asBoolean(false);
        }

        Response response = client.request(
                "GET", "/containers/" + id + "/logs?stdout=1&stderr=1&timestamps=1&tail=200");
        if (response.statusCode() != 200)
            throw new IOException("Docker returned HTTP " + response.statusCode()
                    + " fetching container " + id + " logs");

        byte[] body = response.body();
        if (tty || body.length == 0)
            return new String(body, StandardCharsets.UTF_8);

        ByteArrayOutputStream out = new ByteArrayOutputStream(body.length);
        int pos = 0;
        while (pos + 8 <= body.length) {
            int frameSize = ByteBuffer.wrap(body, pos + 4, 4).getInt();
            if (frameSize < 0 || pos + 8 + frameSize > body.length)
                throw new IOException("Truncated Docker log stream frame");
            out.write(body, pos + 8, frameSize);
            pos += 8 + frameSize;
        }
        if (pos < body.length)
            throw new IOException("Trailing bytes in Docker log stream");
        return out.toString(StandardCharsets.UTF_8);
    }

    @Override
    public void start(String id) throws IOException, InterruptedException {
        postAction("start", id);
    }

    @Override
    public void stop(String id) throws IOException, InterruptedException {
        postAction("stop", id);
    }

    @Override
    public void restart(String id) throws IOException, InterruptedException {
        postAction("restart", id);
    }

    private void postAction(String action, String id) throws IOException, InterruptedException {
        requireId(id);
        Response response = client.request("POST", "/containers/" + id + "/" + action);
        int status = response.statusCode();
        if (status != 204 && status != 304 && status != 200) {
            String detail = response.bodyString().strip();
            throw new IOException("Docker returned HTTP " + status + " on container " + action
                    + (detail.isEmpty() ? "" : ": " + detail));
        }
    }
}
