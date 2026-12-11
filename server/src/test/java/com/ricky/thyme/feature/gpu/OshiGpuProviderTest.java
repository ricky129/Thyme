package com.ricky.thyme.feature.gpu;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import oshi.hardware.GpuStats;
import oshi.hardware.GraphicsCard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OshiGpuProviderTest {

    @TempDir
    Path tempDir;

    @Test
    void selectsVendorBackendByVendorNameAndHexId() {
        assertInstanceOf(NvidiaExtended.class,
                OshiGpuProvider.selectBackend(card("NVIDIA Corporation", "RTX 4090", "0x2684", 0)));
        assertInstanceOf(NvidiaExtended.class,
                OshiGpuProvider.selectBackend(card("0x10de", "GPU", "0x2684", 0)));
        assertInstanceOf(AmdExtended.class,
                OshiGpuProvider.selectBackend(card("Advanced Micro Devices (AMD)", "RX 7900", "0x744c", 0)));
        assertInstanceOf(AmdExtended.class,
                OshiGpuProvider.selectBackend(card("0x1002", "GPU", "0x744c", 0)));
        assertInstanceOf(IntelExtended.class,
                OshiGpuProvider.selectBackend(card("Intel Corporation", "Arc A770", "0x56a0", 0)));
        assertInstanceOf(IntelExtended.class,
                OshiGpuProvider.selectBackend(card("0x8086", "GPU", "0x56a0", 0)));
        assertSame(IGpuTelemetryBackend.UNSUPPORTED,
                OshiGpuProvider.selectBackend(card("Matrox", "G200e", "0x0522", 0)));
    }

    @Test
    void cardProviderMapsLiveMetricsAndSanitizesInvalidValues() {
        var stats = new FakeGpuStats(42.5, 4_000_000_000L, 63.0, 185.5, 2100L, 9501L);
        var backend = new FakeBackend(true, "0000:01:00.0", -1.0, 16_000_000_000L, -1L, -1L);
        try (var provider = OshiGpuProvider.testCreate(
                cardWithStats("NVIDIA Corporation", "RTX 4080", "0x2704", 0, stats), backend)) {
            List<RGpuSnapshot> devices = provider.read();

            assertEquals(1, devices.size());
            RGpuSnapshot gpu = devices.getFirst();
            assertEquals("NVIDIA", gpu.vendor());
            assertEquals("RTX 4080", gpu.name());
            assertEquals("0000:01:00.0", gpu.pciAddress());
            assertEquals(42.5, gpu.utilizationPercent());
            assertEquals(16_000_000_000L, gpu.memoryTotalBytes());
            assertEquals(4_000_000_000L, gpu.memoryUsedBytes());
            assertEquals(63.0, gpu.temperatureCelsius());
            assertEquals(185.5, gpu.powerWatts());
            assertNull(gpu.powerLimitWatts());
            assertEquals(2100L, gpu.graphicsClockMhz());
            assertEquals(9501L, gpu.memoryClockMhz());
        }
    }

    @Test
    void cardProviderConvertsSentinelsToNullAndFallsBackToCardVram() {
        var stats = new FakeGpuStats(150.0, 12_000_000_000L, -1.0, Double.NaN, -1L, -1L);
        var backend = new FakeBackend(true, "0000:02:00.0", 150.0, -1L, 12_000_000_000L, -1L);
        try (var provider = OshiGpuProvider.testCreate(
                cardWithStats("AMD", "RX 7600", "0x7480", 8_000_000_000L, stats), backend)) {
            List<RGpuSnapshot> devices = provider.read();

            RGpuSnapshot gpu = devices.getFirst();
            assertEquals("AMD", gpu.vendor());
            assertNull(gpu.utilizationPercent());
            assertEquals(8_000_000_000L, gpu.memoryTotalBytes());
            assertNull(gpu.memoryUsedBytes(), "used VRAM exceeding total must be discarded as null");
            assertNull(gpu.temperatureCelsius());
            assertNull(gpu.powerWatts());
            assertNull(gpu.graphicsClockMhz());
            assertNull(gpu.memoryClockMhz());
        }
    }

    @Test
    void cardProviderReturnsStaticSnapshotWhenBackendUnavailable() {
        var provider = OshiGpuProvider.testCreate(
                card("Unknown Vendor", "Basic Display", "0x0001", 2_000_000_000L),
                IGpuTelemetryBackend.UNSUPPORTED);

        List<RGpuSnapshot> devices = provider.read();

        assertEquals(1, devices.size());
        RGpuSnapshot gpu = devices.getFirst();
        assertEquals("Unknown Vendor", gpu.vendor());
        assertEquals("Basic Display", gpu.name());
        assertEquals("0x0001", gpu.pciAddress());
        assertEquals(2_000_000_000L, gpu.memoryTotalBytes());
        assertNull(gpu.utilizationPercent());
        assertNull(gpu.temperatureCelsius());
    }

    @Test
    void cardProviderThrowsWhenAllCardsFail() {
        IGpuTelemetryBackend failing = new IGpuTelemetryBackend() {
            @Override public boolean isAvailable() { return true; }
            @Override public String findDevice(String cardName) { throw new IllegalStateException("NVML error"); }
        };
        var provider = OshiGpuProvider.testCreate(card("NVIDIA", "RTX", "0x1", 0), failing);

        IllegalStateException thrown = assertThrows(IllegalStateException.class, provider::read);
        assertEquals("NVIDIA: NVML error", thrown.getMessage());
    }

    @Test
    void oshiGpuProviderKeepsWorkingCardsWhenAnotherCardFails() {
        var c1 = new OshiGpuProvider.TCard(
                card("NVIDIA", "RTX 4090", "0x1", 0),
                new FakeBackend(true, "0000:01:00.0", 50.0, 24_000_000_000L, 8_000_000_000L, 2200L));
        var c2 = new OshiGpuProvider.TCard(
                card("AMD", "RX 7900", "0x2", 0),
                new IGpuTelemetryBackend() {
                    @Override public boolean isAvailable() { return true; }
                    @Override public String findDevice(String cardName) { throw new IllegalStateException("unreadable"); }
                });

        List<RGpuSnapshot> devices = OshiGpuProvider.testCreate(List.of(c1, c2)).read();

        assertEquals(1, devices.size());
        assertEquals("RTX 4090", devices.getFirst().name());
    }

    @Test
    void nvidiaExtendedParsesBracketedNamesAndIndicesSafely() {
        assertEquals("GeForce RTX 4090",
                NvidiaExtended.extractBracketedName("NVIDIA Corporation AD102 [GeForce RTX 4090]"));
        assertNull(NvidiaExtended.extractBracketedName("GeForce GTX 1050"));
        assertTrue(NvidiaExtended.matchesDeviceName("NVIDIA GeForce RTX 4090", "GeForce RTX 4090"));
        assertFalse(NvidiaExtended.matchesDeviceName("NVIDIA GeForce GTX 1050", "RTX 4090"));
        assertEquals(0, NvidiaExtended.parseIndex("0"));
        assertEquals(2, NvidiaExtended.parseIndex(" 2 "));
        assertEquals(-1, NvidiaExtended.parseIndex(null));
        assertEquals(-1, NvidiaExtended.parseIndex("-1"));
        assertEquals(-1, NvidiaExtended.parseIndex("not-an-index"));
    }

    @Test
    void oshiGpuProviderCombinesGpuStatsWithExtendedBackendAndClosesSession() {
        var stats = new FakeGpuStats(15.0, 200_000_000L, 48.0, 32.5, 1390L, 3504L);
        GraphicsCard gpuCard = cardWithStats("NVIDIA Corporation", "GeForce GTX 1050", "0x1c81", 0, stats);
        IGpuTelemetryBackend extendedOnly = new IGpuTelemetryBackend() {
            @Override public boolean isAvailable() { return true; }
            @Override public String findDevice(String cardName) { return "0"; }
            @Override public long getVramTotal(String id) { return 2_147_483_648L; }
            @Override public double getPowerLimit(String id) { return 75.0; }
            @Override public double getMemoryUtilization(String id) { return 18.0; }
            @Override public double getEncoderUtilization(String id) { return 6.0; }
            @Override public double getDecoderUtilization(String id) { return 11.0; }
            @Override public long getPcieTxBytesPerSecond(String id) { return 249_856L; }
            @Override public long getPcieRxBytesPerSecond(String id) { return 599_040L; }
        };

        try (var provider = OshiGpuProvider.testCreate(gpuCard, extendedOnly)) {
            List<RGpuSnapshot> devices = provider.read();
            assertEquals(1, devices.size());
            RGpuSnapshot gpu = devices.getFirst();
            assertEquals("0x1c81", gpu.pciAddress(), "bare NVML index must not replace PCI device fallback");
            assertEquals(15.0, gpu.utilizationPercent());
            assertEquals(2_147_483_648L, gpu.memoryTotalBytes());
            assertEquals(200_000_000L, gpu.memoryUsedBytes());
            assertEquals(48.0, gpu.temperatureCelsius());
            assertEquals(32.5, gpu.powerWatts());
            assertEquals(75.0, gpu.powerLimitWatts());
            assertEquals(1390L, gpu.graphicsClockMhz());
            assertEquals(3504L, gpu.memoryClockMhz());
            assertEquals(18.0, gpu.memoryUtilizationPercent());
            assertEquals(6.0, gpu.encoderUtilizationPercent());
            assertEquals(11.0, gpu.decoderUtilizationPercent());
            assertEquals(249_856L, gpu.pcieTxBytesPerSecond());
            assertEquals(599_040L, gpu.pcieRxBytesPerSecond());
        }
        assertTrue(stats.isClosed());
    }

    @Test
    void cardProviderResolvesDeviceByCardNameAndCachesLookup() {
        AtomicInteger lookups = new AtomicInteger();
        IGpuTelemetryBackend nameOnly = new IGpuTelemetryBackend() {
            @Override public boolean isAvailable() { return true; }
            @Override public String findDevice(String cardName) {
                lookups.incrementAndGet();
                return "RTX 4090".equals(cardName) ? "nvml-by-name" : null;
            }
            @Override public double getGpuUtilization(String deviceId) { return 37.0; }
            @Override public long getVramTotal(String deviceId) { return 24_000_000_000L; }
            @Override public long getVramUsed(String deviceId) { return 2_000_000_000L; }
            @Override public long getCoreClockMhz(String deviceId) { return 1800L; }
        };

        try (var provider = OshiGpuProvider.testCreate(card("NVIDIA", "RTX 4090", "0x2684", 0), nameOnly)) {
            List<RGpuSnapshot> first = provider.read();
            provider.read();
            assertEquals(1, lookups.get(), "deviceId lookup must be cached across reads");
            assertEquals(1, first.size());
            assertEquals(37.0, first.getFirst().utilizationPercent());
            assertEquals("nvml-by-name", first.getFirst().pciAddress());
        }
    }

    @Test
    void intelExtendedComputesUtilizationAcrossI915MultiTileAndXeSysfs() throws Exception {
        var intel = new IntelExtended();

        Path i915 = tempDir.resolve("card0");
        Files.createDirectories(i915);
        Files.writeString(i915.resolve("gt_act_freq_mhz"), "600\n");
        Files.writeString(i915.resolve("gt_max_freq_mhz"), "1200\n");
        assertEquals(50.0, intel.getGpuUtilization(i915.toString()), 0.01);

        Files.writeString(i915.resolve("gt_act_freq_mhz"), "0\n");
        assertEquals(0.0, intel.getGpuUtilization(i915.toString()), 0.01);

        Files.writeString(i915.resolve("gt_act_freq_mhz"), "1500\n");
        assertEquals(100.0, intel.getGpuUtilization(i915.toString()), 0.01);

        Path multiTile = tempDir.resolve("card1");
        Files.createDirectories(multiTile.resolve("gt/gt0"));
        Files.writeString(multiTile.resolve("gt/gt0/rps_act_freq_mhz"), "300\n");
        Files.writeString(multiTile.resolve("gt/gt0/rps_max_freq_mhz"), "1200\n");
        assertEquals(25.0, intel.getGpuUtilization(multiTile.toString()), 0.01);

        Path xe = tempDir.resolve("card2");
        Files.createDirectories(xe.resolve("device/tile0/gt0/freq0"));
        Files.writeString(xe.resolve("device/tile0/gt0/freq0/act_freq"), "900\n");
        Files.writeString(xe.resolve("device/tile0/gt0/freq0/max_freq"), "1800\n");
        assertEquals(50.0, intel.getGpuUtilization(xe.toString()), 0.01);

        Path empty = tempDir.resolve("card3");
        Files.createDirectories(empty);
        assertEquals(-1.0, intel.getGpuUtilization(empty.toString()), 0.01);
        assertEquals(-1.0, intel.getGpuUtilization(null), 0.01);
    }

    @Test
    void amdExtendedReadsExtendedSysfsMetricsAndLeavesBaseMetricsToOshi() throws Exception {
        Path card = tempDir.resolve("amd-card0");
        Path device = card.resolve("device");
        Path hwmon = device.resolve("hwmon/hwmon0");
        Files.createDirectories(hwmon);
        Files.writeString(device.resolve("mem_busy_percent"), "18\n");
        Files.writeString(device.resolve("mem_info_vram_total"), "8589934592\n");
        Files.writeString(hwmon.resolve("power1_cap"), "220000000\n");

        var amd = new AmdExtended();
        String id = card.toString();

        assertEquals(18.0, amd.getMemoryUtilization(id), 0.01);
        assertEquals(8_589_934_592L, amd.getVramTotal(id));
        assertEquals(220.0, amd.getPowerLimit(id), 0.01);
        assertEquals(-1.0, amd.getGpuUtilization(id), 0.01);
        assertEquals(-1L, amd.getVramUsed(id));
        assertEquals(-1L, amd.getCoreClockMhz(id));
    }

    @Test
    void oshiGpuProviderMapsExtendedMetricsAndSanitizesSentinels() {
        IGpuTelemetryBackend extended = new IGpuTelemetryBackend() {
            @Override public boolean isAvailable() { return true; }
            @Override public String findDevice(String cardName) { return "0000:01:00.0"; }
            @Override public double getGpuUtilization(String id) { return 12.0; }
            @Override public long getVramTotal(String id) { return 2_147_483_648L; }
            @Override public long getVramUsed(String id) { return 166_723_584L; }
            @Override public double getPowerLimit(String id) { return 75.0; }
            @Override public long getCoreClockMhz(String id) { return 139L; }
            @Override public double getMemoryUtilization(String id) { return 18.0; }
            @Override public double getEncoderUtilization(String id) { return 0.0; }
            @Override public double getDecoderUtilization(String id) { return 150.0; }
            @Override public long getPcieTxBytesPerSecond(String id) { return 249_856L; }
            @Override public long getPcieRxBytesPerSecond(String id) { return -1L; }
        };

        List<RGpuSnapshot> devices = OshiGpuProvider.testCreate(
                card("NVIDIA", "GeForce GTX 1050", "0x1c81", 0), extended).read();

        RGpuSnapshot gpu = devices.getFirst();
        assertEquals(75.0, gpu.powerLimitWatts());
        assertEquals(18.0, gpu.memoryUtilizationPercent());
        assertEquals(0.0, gpu.encoderUtilizationPercent());
        assertNull(gpu.decoderUtilizationPercent(), "out-of-range percentage must become null");
        assertEquals(249_856L, gpu.pcieTxBytesPerSecond());
        assertNull(gpu.pcieRxBytesPerSecond(), "negative sentinel must become null");
    }

    private static GraphicsCard card(String vendor, String name, String deviceId, long vram) {
        return cardWithStats(vendor, name, deviceId, vram, null);
    }

    private static GraphicsCard cardWithStats(
            String vendor, String name, String deviceId, long vram, GpuStats stats) {
        return new GraphicsCard() {
            @Override public String getName() { return name; }
            @Override public String getDeviceId() { return deviceId; }
            @Override public String getVendor() { return vendor; }
            @Override public String getVersionInfo() { return ""; }
            @Override public long getVRam() { return vram; }
            @Override public GpuStats createStatsSession() {
                if (stats == null)
                    throw new UnsupportedOperationException();
                return stats;
            }
        };
    }

    private static final class FakeGpuStats implements GpuStats {
        private final double utilization;
        private final long vramUsed;
        private final double temperature;
        private final double powerDraw;
        private final long coreClockMhz;
        private final long memoryClockMhz;
        private boolean closed;

        FakeGpuStats(double utilization, long vramUsed, double temperature,
                double powerDraw, long coreClockMhz, long memoryClockMhz) {
            this.utilization = utilization;
            this.vramUsed = vramUsed;
            this.temperature = temperature;
            this.powerDraw = powerDraw;
            this.coreClockMhz = coreClockMhz;
            this.memoryClockMhz = memoryClockMhz;
        }

        @Override public void close() { closed = true; }
        @Override public boolean isClosed() { return closed; }
        @Override public oshi.hardware.GpuTicks getGpuTicks() { return new oshi.hardware.GpuTicks(0, 0); }
        @Override public double getGpuUtilization() { return utilization; }
        @Override public long getVramUsed() { return vramUsed; }
        @Override public long getSharedMemoryUsed() { return -1L; }
        @Override public double getTemperature() { return temperature; }
        @Override public double getPowerDraw() { return powerDraw; }
        @Override public long getCoreClockMhz() { return coreClockMhz; }
        @Override public long getMemoryClockMhz() { return memoryClockMhz; }
        @Override public double getFanSpeedPercent() { return -1.0; }
    }

    private record FakeBackend(
            boolean available,
            String deviceId,
            double utilization,
            long vramTotal,
            long vramUsed,
            long coreClockMhz) implements IGpuTelemetryBackend {
        @Override public boolean isAvailable() { return available; }
        @Override public String findDevice(String cardName) { return deviceId; }
        @Override public double getGpuUtilization(String id) { return utilization; }
        @Override public long getVramTotal(String id) { return vramTotal; }
        @Override public long getVramUsed(String id) { return vramUsed; }
        @Override public long getCoreClockMhz(String id) { return coreClockMhz; }
    }
}
