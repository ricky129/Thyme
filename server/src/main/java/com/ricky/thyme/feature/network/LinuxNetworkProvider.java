package com.ricky.thyme.feature.network;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import oshi.SystemInfo;
import oshi.hardware.NetworkIF;

public final class LinuxNetworkProvider implements INetworkProvider {

    private static final double NANOS_PER_SECOND = 1_000_000_000.0;

    record Sample(String name, long bytesRecv, long bytesSent) {
    }

    private record Interval(long prevRecv, long prevSent, long nanos) {
    }

    private final Supplier<List<Sample>> sampler;
    private final LongSupplier clockNanos;
    private final Map<String, Interval> recorded = new HashMap<>();

    public LinuxNetworkProvider() {
        this(Path.of("/"));
    }

    public LinuxNetworkProvider(Path hostRoot) {
        if (hostRoot == null)
            throw new IllegalArgumentException("host root is required");
        SystemInfo systemInfo = new SystemInfo();
        this.sampler = () -> readOshiSamples(systemInfo);
        this.clockNanos = System::nanoTime;
    }

    private LinuxNetworkProvider(Supplier<List<Sample>> sampler, LongSupplier clockNanos) {
        this.sampler = sampler;
        this.clockNanos = clockNanos;
    }

    static LinuxNetworkProvider testCreate(Supplier<List<Sample>> sampler, LongSupplier clockNanos) {
        return new LinuxNetworkProvider(sampler, clockNanos);
    }

    @Override
    public synchronized RNetworkSnapshot read() throws IOException {
        long nowNanos = clockNanos.getAsLong();
        List<Sample> samples = sampler.get();
        List<RNetworkSnapshot.Interface> list = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        double rxTotal = 0;
        double txTotal = 0;
        boolean hasRx = false;
        boolean hasTx = false;

        for (Sample sample : samples) {
            String name = sample.name();
            if (name == null || name.isBlank() || isIgnoredInterface(name))
                continue;
            seen.add(name);
            long recvNow = sample.bytesRecv();
            long sentNow = sample.bytesSent();
            Interval prev = recorded.get(name);
            recorded.put(name, new Interval(recvNow, sentNow, nowNanos));
            if (prev == null) {
                list.add(new RNetworkSnapshot.Interface(name, null, null));
                continue;
            }
            double elapsedSeconds = (nowNanos - prev.nanos()) / NANOS_PER_SECOND;
            Double recvSpeed = elapsedSeconds > 0 && recvNow >= prev.prevRecv()
                    ? (recvNow - prev.prevRecv()) / elapsedSeconds
                    : null;
            Double sentSpeed = elapsedSeconds > 0 && sentNow >= prev.prevSent()
                    ? (sentNow - prev.prevSent()) / elapsedSeconds
                    : null;
            if (recvSpeed != null) {
                rxTotal += recvSpeed;
                hasRx = true;
            }
            if (sentSpeed != null) {
                txTotal += sentSpeed;
                hasTx = true;
            }
            list.add(new RNetworkSnapshot.Interface(name, recvSpeed, sentSpeed));
        }

        recorded.keySet().retainAll(seen);
        return new RNetworkSnapshot(hasRx ? rxTotal : null, hasTx ? txTotal : null, list);
    }

    private static List<Sample> readOshiSamples(SystemInfo systemInfo) {
        List<NetworkIF> nics = systemInfo.getHardware().getNetworkIFs(false);
        List<Sample> samples = new ArrayList<>(nics.size());
        for (NetworkIF nif : nics)
            samples.add(new Sample(nif.getName(), nif.getBytesRecv(), nif.getBytesSent()));
        return samples;
    }

    private static boolean isIgnoredInterface(String name) {
        return name.equals("lo")
                || name.startsWith("docker")
                || name.startsWith("br-")
                || name.startsWith("veth")
                || name.startsWith("virbr")
                || name.startsWith("cni")
                || name.startsWith("flannel")
                || name.startsWith("cali");
    }
}
