package com.ricky.thyme.feature.gpu;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import oshi.hardware.GpuStats;
import oshi.hardware.GraphicsCard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OshiGpuProviderTest {

    @TempDir
    Path tempDir;

    @Test
    void selectsVendorBackendByVendorNameAndHexId() {
        assertInstanceOf(NvidiaGPUProvider.class,
                OshiGpuProvider.selectBackend(card("NVIDIA Corporation", "RTX 4090", "0x2684", 0)));
        assertInstanceOf(NvidiaGPUProvider.class,
                OshiGpuProvider.selectBackend(card("0x10de", "GPU", "0x2684", 0)));
        assertInstanceOf(AMDGPUProvider.class,
                OshiGpuProvider.selectBackend(card("Advanced Micro Devices (AMD)", "RX 7900", "0x744c", 0)));
        assertInstanceOf(AMDGPUProvider.class,
                OshiGpuProvider.selectBackend(card("0x1002", "GPU", "0x744c", 0)));
        assertInstanceOf(IntelGPUProvider.class,
                OshiGpuProvider.selectBackend(card("Intel Corporation", "Arc A770", "0x56a0", 0)));
        assertInstanceOf(IntelGPUProvider.class,
                OshiGpuProvider.selectBackend(card("0x8086", "GPU", "0x56a0", 0)));
        assertSame(IGpuTelemetryBackend.UNSUPPORTED,
                OshiGpuProvider.selectBackend(card("Matrox", "G200e", "0x0522", 0)));
    }

    @Test
    void cardProviderMapsLiveMetricsAndSanitizesInvalidValues() {
        var backend = new FakeBackend(true, "0000:01:00.0", 42.5, 16_000_000_000L, 4_000_000_000L,
                63.0, 185.5, 2100L, 9501L);
        var provider = OshiGpuProvider.testCreate(card("NVIDIA Corporation", "RTX 4080", "0x2704", 0), backend);

        RGpuReading reading = provider.read();

        assertTrue(reading.errors().isEmpty());
        assertEquals(1, reading.devices().size());
        RGpuSnapshot gpu = reading.devices().getFirst();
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

    @Test
    void cardProviderConvertsSentinelsToNullAndFallsBackToCardVram() {
        var backend = new FakeBackend(true, "0000:02:00.0", 150.0, -1L, 12_000_000_000L,
                -1.0, Double.NaN, -1L, -1L);
        var provider = OshiGpuProvider.testCreate(card("AMD", "RX 7600", "0x7480", 8_000_000_000L), backend);

        RGpuReading reading = provider.read();

        RGpuSnapshot gpu = reading.devices().getFirst();
        assertEquals("AMD", gpu.vendor());
        assertNull(gpu.utilizationPercent());
        assertEquals(8_000_000_000L, gpu.memoryTotalBytes());
        assertNull(gpu.memoryUsedBytes(), "used VRAM exceeding total must be discarded as null");
        assertNull(gpu.temperatureCelsius());
        assertNull(gpu.powerWatts());
        assertNull(gpu.graphicsClockMhz());
        assertNull(gpu.memoryClockMhz());
    }

    @Test
    void cardProviderReturnsStaticSnapshotWhenBackendUnavailable() {
        var provider = OshiGpuProvider.testCreate(
                card("Unknown Vendor", "Basic Display", "0x0001", 2_000_000_000L),
                IGpuTelemetryBackend.UNSUPPORTED);

        RGpuReading reading = provider.read();

        assertTrue(reading.errors().isEmpty());
        assertEquals(1, reading.devices().size());
        RGpuSnapshot gpu = reading.devices().getFirst();
        assertEquals("Unknown Vendor", gpu.vendor());
        assertEquals("Basic Display", gpu.name());
        assertEquals("0x0001", gpu.pciAddress());
        assertEquals(2_000_000_000L, gpu.memoryTotalBytes());
        assertNull(gpu.utilizationPercent());
        assertNull(gpu.temperatureCelsius());
    }

    @Test
    void cardProviderCapturesRuntimeFailuresAsReadingErrors() {
        IGpuTelemetryBackend failing = new IGpuTelemetryBackend() {
            @Override public boolean isAvailable() { return true; }
            @Override public String findDevice(String pciBusId) { throw new IllegalStateException("NVML error"); }
            @Override public double getGpuUtilization(String deviceId) { return -1; }
            @Override public long getVramTotal(String deviceId) { return -1; }
            @Override public long getVramUsed(String deviceId) { return -1; }
            @Override public double getTemperature(String deviceId) { return -1; }
            @Override public double getPowerDraw(String deviceId) { return -1; }
            @Override public long getCoreClockMhz(String deviceId) { return -1; }
            @Override public long getMemoryClockMhz(String deviceId) { return -1; }
        };
        var provider = OshiGpuProvider.testCreate(card("NVIDIA", "RTX", "0x1", 0), failing);

        RGpuReading reading = provider.read();

        assertTrue(reading.devices().isEmpty());
        assertEquals(List.of("NVIDIA: NVML error"), reading.errors());
    }

    @Test
    void oshiGpuProviderAggregatesDevicesAndErrorsAcrossCards() {
        var c1 = new OshiGpuProvider.TCard(
                card("NVIDIA", "RTX 4090", "0x1", 0),
                new FakeBackend(true, "0000:01:00.0", 50.0, 24_000_000_000L, 8_000_000_000L, 60.0, 200.0, 2200L, 10000L));
        var c2 = new OshiGpuProvider.TCard(
                card("AMD", "RX 7900", "0x2", 0),
                new IGpuTelemetryBackend() {
                    @Override public boolean isAvailable() { return true; }
                    @Override public String findDevice(String pciBusId) { throw new IllegalStateException("unreadable"); }
                });

        RGpuReading reading = OshiGpuProvider.testCreate(List.of(c1, c2)).read();

        assertEquals(1, reading.devices().size());
        assertEquals("RTX 4090", reading.devices().getFirst().name());
        assertEquals(List.of("AMD: unreadable"), reading.errors());
    }

    @Test
    void nvidiaProviderDiscoversFromProcAndRetriesWithoutPciDomain() throws Exception {
        Path procRoot = tempDir.resolve("proc/driver/nvidia/gpus");
        Path gpuDir = procRoot.resolve("0000:01:00.0");
        Files.createDirectories(gpuDir);
        Files.writeString(gpuDir.resolve("information"), "Model:\tNVIDIA GeForce RTX 4070\nBus Location:\t0000:01:00.0\n");

        var provider = NvidiaGPUProvider.testCreate(
                procRoot,
                tempDir.resolve("sys/bus/pci/devices"),
                busId -> "01:00.0".equals(busId) ? "nvml-0" : null,
                name -> null);

        assertEquals("nvml-0", provider.findDevice(null));
    }

    @Test
    void nvidiaProviderDiscoversFromPciDevicesWhenProcMissing() throws Exception {
        Path pciRoot = tempDir.resolve("sys/bus/pci/devices");
        Path gpuDir = pciRoot.resolve("0000:02:00.0");
        Files.createDirectories(gpuDir);
        Files.writeString(gpuDir.resolve("vendor"), "0x10de\n");
        Files.writeString(gpuDir.resolve("class"), "0x030000\n");

        var provider = NvidiaGPUProvider.testCreate(
                tempDir.resolve("missing-proc"),
                pciRoot,
                busId -> "0000:02:00.0".equals(busId) ? "nvml-pci" : null,
                name -> null);

        assertEquals("nvml-pci", provider.findDevice(null));
    }

    @Test
    void nvidiaProviderFindDeviceByNameFallsBackToBracketedModel() {
        var provider = NvidiaGPUProvider.testCreate(
                tempDir.resolve("missing-proc"),
                tempDir.resolve("missing-pci"),
                busId -> null,
                name -> "GeForce RTX 4090".equals(name) ? "nvml-name" : null);

        assertEquals("nvml-name", provider.findDeviceByName("NVIDIA Corporation AD102 [GeForce RTX 4090]"));
    }

    @Test
    void cardProviderResolvesDeviceByNameWhenBusLookupReturnsNull() {
        IGpuTelemetryBackend nameOnly = new IGpuTelemetryBackend() {
            @Override public boolean isAvailable() { return true; }
            @Override public String findDevice(String pciBusId) { return null; }
            @Override public String findDeviceByName(String cardName) { return "RTX 4090".equals(cardName) ? "nvml-by-name" : null; }
            @Override public double getGpuUtilization(String deviceId) { return 37.0; }
            @Override public long getVramTotal(String deviceId) { return 24_000_000_000L; }
            @Override public long getVramUsed(String deviceId) { return 2_000_000_000L; }
            @Override public double getTemperature(String deviceId) { return 55.0; }
            @Override public double getPowerDraw(String deviceId) { return 120.0; }
            @Override public long getCoreClockMhz(String deviceId) { return 1800L; }
            @Override public long getMemoryClockMhz(String deviceId) { return 9000L; }
        };

        RGpuReading reading = OshiGpuProvider.testCreate(card("NVIDIA", "RTX 4090", "0x2684", 0), nameOnly).read();

        assertEquals(1, reading.devices().size());
        assertEquals(37.0, reading.devices().getFirst().utilizationPercent());
        assertEquals("nvml-by-name", reading.devices().getFirst().pciAddress());
    }

    @Test
    void intelProviderComputesUtilizationAcrossI915MultiTileAndXeSysfs() throws Exception {
        var intel = new IntelGPUProvider();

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
    void amdProviderReadsSysfsMetricsAndReturnsSentinelsWhenMissing() throws Exception {
        Path card = tempDir.resolve("amd-card0");
        Path device = card.resolve("device");
        Path hwmon = device.resolve("hwmon/hwmon0");
        Files.createDirectories(hwmon);
        Files.writeString(device.resolve("gpu_busy_percent"), "63\n");
        Files.writeString(device.resolve("mem_busy_percent"), "18\n");
        Files.writeString(device.resolve("mem_info_vram_total"), "8589934592\n");
        Files.writeString(device.resolve("mem_info_vram_used"), "1073741824\n");
        Files.writeString(hwmon.resolve("temp1_input"), "54000\n");
        Files.writeString(hwmon.resolve("power1_average"), "125000000\n");
        Files.writeString(hwmon.resolve("power1_cap"), "220000000\n");
        Files.writeString(device.resolve("pp_dpm_sclk"), "0: 500Mhz\n1: 2400Mhz *\n");

        var amd = new AMDGPUProvider();
        String id = card.toString();

        assertEquals(63.0, amd.getGpuUtilization(id), 0.01);
        assertEquals(18.0, amd.getMemoryUtilization(id), 0.01);
        assertEquals(8_589_934_592L, amd.getVramTotal(id));
        assertEquals(1_073_741_824L, amd.getVramUsed(id));
        assertEquals(54.0, amd.getTemperature(id), 0.01);
        assertEquals(125.0, amd.getPowerDraw(id), 0.01);
        assertEquals(220.0, amd.getPowerLimit(id), 0.01);
        assertEquals(2400L, amd.getCoreClockMhz(id));
        assertEquals(-1L, amd.getMemoryClockMhz(id));
    }

    @Test
    void nvidiaProviderDelegatesExtendedMetricsToNvmlExtendedSeam() {
        INvmlExtended fakeExtended = new INvmlExtended() {
            @Override public double getMemoryUtilization(String deviceId) { return 18.0; }
            @Override public double getEncoderUtilization(String deviceId) { return 4.0; }
            @Override public double getDecoderUtilization(String deviceId) { return 9.0; }
            @Override public long getPcieTxBytesPerSecond(String deviceId) { return 244L * 1024L; }
            @Override public long getPcieRxBytesPerSecond(String deviceId) { return 585L * 1024L; }
            @Override public double getPowerLimit(String deviceId) { return 75.0; }
        };
        var nvidia = NvidiaGPUProvider.testCreate(
                tempDir.resolve("missing-proc"),
                tempDir.resolve("missing-pci"),
                busId -> null,
                name -> null,
                fakeExtended);

        assertEquals(18.0, nvidia.getMemoryUtilization("0000:01:00.0"), 0.01);
        assertEquals(4.0, nvidia.getEncoderUtilization("0000:01:00.0"), 0.01);
        assertEquals(9.0, nvidia.getDecoderUtilization("0000:01:00.0"), 0.01);
        assertEquals(249_856L, nvidia.getPcieTxBytesPerSecond("0000:01:00.0"));
        assertEquals(599_040L, nvidia.getPcieRxBytesPerSecond("0000:01:00.0"));
        assertEquals(75.0, nvidia.getPowerLimit("0000:01:00.0"), 0.01);
    }

    @Test
    void oshiGpuProviderMapsExtendedMetricsAndSanitizesSentinels() {
        IGpuTelemetryBackend extended = new IGpuTelemetryBackend() {
            @Override public boolean isAvailable() { return true; }
            @Override public String findDevice(String pciBusId) { return "0000:01:00.0"; }
            @Override public double getGpuUtilization(String id) { return 12.0; }
            @Override public long getVramTotal(String id) { return 2_147_483_648L; }
            @Override public long getVramUsed(String id) { return 166_723_584L; }
            @Override public double getTemperature(String id) { return 24.0; }
            @Override public double getPowerDraw(String id) { return 28.4; }
            @Override public double getPowerLimit(String id) { return 75.0; }
            @Override public long getCoreClockMhz(String id) { return 139L; }
            @Override public long getMemoryClockMhz(String id) { return 405L; }
            @Override public double getMemoryUtilization(String id) { return 18.0; }
            @Override public double getEncoderUtilization(String id) { return 0.0; }
            @Override public double getDecoderUtilization(String id) { return 150.0; }
            @Override public long getPcieTxBytesPerSecond(String id) { return 249_856L; }
            @Override public long getPcieRxBytesPerSecond(String id) { return -1L; }
        };

        RGpuReading reading = OshiGpuProvider.testCreate(
                card("NVIDIA", "GeForce GTX 1050", "0x1c81", 0), extended).read();

        RGpuSnapshot gpu = reading.devices().getFirst();
        assertEquals(75.0, gpu.powerLimitWatts());
        assertEquals(18.0, gpu.memoryUtilizationPercent());
        assertEquals(0.0, gpu.encoderUtilizationPercent());
        assertNull(gpu.decoderUtilizationPercent(), "out-of-range percentage must become null");
        assertEquals(249_856L, gpu.pcieTxBytesPerSecond());
        assertNull(gpu.pcieRxBytesPerSecond(), "negative sentinel must become null");
    }

    private static GraphicsCard card(String vendor, String name, String deviceId, long vram) {
        return new GraphicsCard() {
            @Override public String getName() { return name; }
            @Override public String getDeviceId() { return deviceId; }
            @Override public String getVendor() { return vendor; }
            @Override public String getVersionInfo() { return ""; }
            @Override public long getVRam() { return vram; }
            @Override public GpuStats createStatsSession() { throw new UnsupportedOperationException(); }
        };
    }

    private record FakeBackend(
            boolean available,
            String deviceId,
            double utilization,
            long vramTotal,
            long vramUsed,
            double temperature,
            double powerDraw,
            long coreClockMhz,
            long memoryClockMhz) implements IGpuTelemetryBackend {
        @Override public boolean isAvailable() { return available; }
        @Override public String findDevice(String pciBusId) { return deviceId; }
        @Override public double getGpuUtilization(String id) { return utilization; }
        @Override public long getVramTotal(String id) { return vramTotal; }
        @Override public long getVramUsed(String id) { return vramUsed; }
        @Override public double getTemperature(String id) { return temperature; }
        @Override public double getPowerDraw(String id) { return powerDraw; }
        @Override public long getCoreClockMhz(String id) { return coreClockMhz; }
        @Override public long getMemoryClockMhz(String id) { return memoryClockMhz; }
    }
}
