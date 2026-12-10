package com.ricky.thyme.feature.cpu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import java.util.List;
import org.junit.jupiter.api.Test;

class CpuSnapshotTest {
    @Test
    void preservesPerCoreMetrics() {
        var snapshot = new RCpuSnapshot(
                "Example CPU",
                "amd64",
                2,
                null,
                58.5,
                List.of(
                        new RCpuSnapshot.Core(0, null, 2_400_000_000L),
                        new RCpuSnapshot.Core(1, 42.5, null)));

        assertEquals(2, snapshot.logicalProcessors());
        assertEquals(58.5, snapshot.temperatureCelsius());
        assertEquals(42.5, snapshot.cores().get(1).usagePercent());
        assertEquals(2_400_000_000L, snapshot.cores().getFirst().frequencyHz());
        assertNull(snapshot.cores().getFirst().temperatureCelsius());
        assertNull(snapshot.packagePowerWatts());
        assertNull(snapshot.loadAverage());
        assertEquals(2_400_000_000L, snapshot.highestFrequencyHz());
    }

    @Test
    void computesHighestFrequencyAndPreservesExtendedMetrics() {
        var snapshot = new RCpuSnapshot(
                "i3-9100F",
                "amd64",
                2,
                8.0,
                26.0,
                List.of(
                        new RCpuSnapshot.Core(0, 11.0, 2_100_000_000L, 25.0),
                        new RCpuSnapshot.Core(1, 5.0, 2_600_000_000L, 26.5)),
                7.13,
                new RCpuSnapshot.LoadAverage(0.39, 0.63, 0.61));

        assertEquals(2_600_000_000L, snapshot.highestFrequencyHz());
        assertEquals(25.0, snapshot.cores().getFirst().temperatureCelsius());
        assertEquals(7.13, snapshot.packagePowerWatts());
        assertEquals(0.39, snapshot.loadAverage().oneMinute());
        assertEquals(0.63, snapshot.loadAverage().fiveMinutes());
        assertEquals(0.61, snapshot.loadAverage().fifteenMinutes());
    }

    @Test
    void returnsNullHighestFrequencyWhenNoCoreReportsFrequency() {
        var snapshot = new RCpuSnapshot(
                "CPU",
                "amd64",
                1,
                10.0,
                null,
                List.of(new RCpuSnapshot.Core(0, 10.0, null)));

        assertNull(snapshot.highestFrequencyHz());
    }

    @Test
    void rejectsCoreCountsAndPercentagesOutsideTheirValidRanges() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new RCpuSnapshot("CPU", "amd64", 2, 30.0, null,
                        List.of(new RCpuSnapshot.Core(0, 30.0, null))));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RCpuSnapshot("CPU", "amd64", 1, 101.0, null,
                        List.of(new RCpuSnapshot.Core(0, 30.0, null))));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RCpuSnapshot("CPU", "amd64", 1, 30.0, Double.NaN,
                        List.of(new RCpuSnapshot.Core(0, 30.0, null))));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RCpuSnapshot.Core(0, 10.0, null, -1.0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RCpuSnapshot("CPU", "amd64", 1, 30.0, null,
                        List.of(new RCpuSnapshot.Core(0, 30.0, null)), -0.5, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RCpuSnapshot.LoadAverage(-0.1, 0.5, 0.5));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RCpuSnapshot.LoadAverage(Double.NaN, 0.5, 0.5));
    }
}
