package com.ricky.thyme.feature.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ricky.thyme.feature.network.LinuxNetworkProvider.Sample;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class LinuxNetworkProviderTest {

    @Test
    void rejectsNullHostRoot() {
        assertThrows(IllegalArgumentException.class, () -> new LinuxNetworkProvider(null));
    }

    @Test
    void returnsNullRatesOnFirstReadAndComputesDeltasOnSecondRead() throws IOException {
        AtomicLong clock = new AtomicLong(1_000_000_000L);
        AtomicReference<List<Sample>> samples = new AtomicReference<>(List.of(
                new Sample("eth0", 1_000L, 500L),
                new Sample("wg0", 2_000L, 1_000L)));
        LinuxNetworkProvider provider = LinuxNetworkProvider.testCreate(samples::get, clock::get);

        RNetworkSnapshot first = provider.read();
        assertNull(first.rxBytesPerSecond());
        assertNull(first.txBytesPerSecond());
        assertEquals(2, first.interfaces().size());
        assertEquals("eth0", first.interfaces().get(0).name());
        assertNull(first.interfaces().get(0).rxBytesPerSecond());
        assertNull(first.interfaces().get(0).txBytesPerSecond());

        clock.addAndGet(2_000_000_000L); // +2s
        samples.set(List.of(
                new Sample("eth0", 5_000L, 1_500L),  // +2000 rx/s, +500 tx/s
                new Sample("wg0", 3_000L, 2_000L))); // +500 rx/s, +500 tx/s

        RNetworkSnapshot second = provider.read();
        assertEquals(2_500.0, second.rxBytesPerSecond(), 1e-6);
        assertEquals(1_000.0, second.txBytesPerSecond(), 1e-6);
        assertEquals(2_000.0, second.interfaces().get(0).rxBytesPerSecond(), 1e-6);
        assertEquals(500.0, second.interfaces().get(0).txBytesPerSecond(), 1e-6);
        assertEquals(500.0, second.interfaces().get(1).rxBytesPerSecond(), 1e-6);
        assertEquals(500.0, second.interfaces().get(1).txBytesPerSecond(), 1e-6);
    }

    @Test
    void filtersLoopbackAndVirtualContainerInterfaces() throws IOException {
        AtomicLong clock = new AtomicLong(1_000_000_000L);
        AtomicReference<List<Sample>> samples = new AtomicReference<>(List.of(
                new Sample("lo", 10_000L, 10_000L),
                new Sample("docker0", 20_000L, 20_000L),
                new Sample("br-1234abcd", 30_000L, 30_000L),
                new Sample("veth9f8e7d", 40_000L, 40_000L),
                new Sample("virbr0", 50_000L, 50_000L),
                new Sample("enp3s0", 1_000L, 2_000L)));
        LinuxNetworkProvider provider = LinuxNetworkProvider.testCreate(samples::get, clock::get);

        RNetworkSnapshot snapshot = provider.read();
        assertEquals(1, snapshot.interfaces().size());
        assertEquals("enp3s0", snapshot.interfaces().getFirst().name());
    }

    @Test
    void returnsNullForRegressedCountersAndRecoversOnNextRead() throws IOException {
        AtomicLong clock = new AtomicLong(1_000_000_000L);
        AtomicReference<List<Sample>> samples = new AtomicReference<>(List.of(
                new Sample("eth0", 10_000L, 5_000L)));
        LinuxNetworkProvider provider = LinuxNetworkProvider.testCreate(samples::get, clock::get);
        provider.read();

        clock.addAndGet(1_000_000_000L);
        samples.set(List.of(new Sample("eth0", 2_000L, 6_000L))); // rx regressed, tx increased
        RNetworkSnapshot regressed = provider.read();
        assertNull(regressed.rxBytesPerSecond());
        assertEquals(1_000.0, regressed.txBytesPerSecond(), 1e-6);
        assertNull(regressed.interfaces().getFirst().rxBytesPerSecond());
        assertEquals(1_000.0, regressed.interfaces().getFirst().txBytesPerSecond(), 1e-6);

        clock.addAndGet(1_000_000_000L);
        samples.set(List.of(new Sample("eth0", 3_500L, 6_500L)));
        RNetworkSnapshot recovered = provider.read();
        assertEquals(1_500.0, recovered.rxBytesPerSecond(), 1e-6);
        assertEquals(500.0, recovered.txBytesPerSecond(), 1e-6);
    }

    @Test
    void returnsNullWhenElapsedTimeIsNotPositive() throws IOException {
        AtomicLong clock = new AtomicLong(1_000_000_000L);
        AtomicReference<List<Sample>> samples = new AtomicReference<>(List.of(
                new Sample("eth0", 1_000L, 1_000L)));
        LinuxNetworkProvider provider = LinuxNetworkProvider.testCreate(samples::get, clock::get);
        provider.read();

        samples.set(List.of(new Sample("eth0", 2_000L, 2_000L)));
        RNetworkSnapshot sameTick = provider.read();
        assertNull(sameTick.rxBytesPerSecond());
        assertNull(sameTick.txBytesPerSecond());
        assertNull(sameTick.interfaces().getFirst().rxBytesPerSecond());
        assertNull(sameTick.interfaces().getFirst().txBytesPerSecond());
    }

    @Test
    void prunesVanishedInterfacesAndHandlesEmptyList() throws IOException {
        AtomicLong clock = new AtomicLong(1_000_000_000L);
        AtomicReference<List<Sample>> samples = new AtomicReference<>(List.of(
                new Sample("eth0", 1_000L, 1_000L)));
        LinuxNetworkProvider provider = LinuxNetworkProvider.testCreate(samples::get, clock::get);
        provider.read();

        clock.addAndGet(1_000_000_000L);
        samples.set(List.of());
        RNetworkSnapshot empty = provider.read();
        assertNull(empty.rxBytesPerSecond());
        assertNull(empty.txBytesPerSecond());
        assertTrue(empty.interfaces().isEmpty());

        // Reappearing interface starts fresh with null rates instead of stale baseline
        clock.addAndGet(1_000_000_000L);
        samples.set(List.of(new Sample("eth0", 5_000L, 5_000L)));
        RNetworkSnapshot reappeared = provider.read();
        assertNull(reappeared.rxBytesPerSecond());
        assertNull(reappeared.txBytesPerSecond());
        assertNull(reappeared.interfaces().getFirst().rxBytesPerSecond());
    }
}
