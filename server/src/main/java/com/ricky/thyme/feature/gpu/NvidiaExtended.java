package com.ricky.thyme.feature.gpu;

import com.sun.jna.Function;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Extended NVIDIA GPU telemetry via direct JNA bindings to {@code libnvidia-ml}.
 *
 * <p>This class supplements the extended NVML metrics such as VRAM total, power limit,
 * memory controller utilization, ENC/DEC PCIe TX/RX using primitive JNA buffers so zero
 * {@code Structure} reflection or JPMS {@code opens} directives are needed.</p>
 */
public class NvidiaExtended implements IGpuTelemetryBackend {

    private static final int NVML_SUCCESS = 0;
    private static final int NVML_PCIE_UTIL_TX_BYTES = 0;
    private static final int NVML_PCIE_UTIL_RX_BYTES = 1;
    private static final int NVML_NAME_BUFFER_SIZE = 96;

    private static NativeLibrary library;
    private static final AtomicBoolean UNAVAILABLE = new AtomicBoolean();
    private static Function fnGetCount;
    private static Function fnGetHandleByIndex;
    private static Function fnGetName;
    private static Function fnGetMemoryInfo;
    private static Function fnGetUtilizationRates;
    private static Function fnGetEncoderUtilization;
    private static Function fnGetDecoderUtilization;
    private static Function fnGetPcieThroughput;
    private static Function fnGetPowerManagementLimit;

    @Override
    public boolean isAvailable() {
        return ensureInitialized() && deviceCount() > 0;
    }

    @Override
    public String findDevice(String cardName) {
        int count = deviceCount();
        if (count <= 0)
            return null;
        if (cardName != null && !cardName.isBlank()) {
            String trimmed = cardName.trim();
            String bracketed = extractBracketedName(trimmed);
            for (int index = 0; index < count; index++) {
                String nvmlName = deviceName(index);
                if (matchesDeviceName(nvmlName, trimmed)
                        || (bracketed != null && matchesDeviceName(nvmlName, bracketed)))
                    return Integer.toString(index);
            }
        }
        return "0";
    }

    @Override
    public double getGpuUtilization(String deviceId) {
        return readUtilizationRate(parseIndex(deviceId), 0);
    }

    @Override
    public long getVramTotal(String deviceId) {
        return readMemoryInfoField(parseIndex(deviceId), 0);
    }

    @Override
    public long getVramUsed(String deviceId) {
        return readMemoryInfoField(parseIndex(deviceId), 2);
    }

    @Override
    public double getPowerLimit(String deviceId) {
        Pointer handle = resolveHandle(parseIndex(deviceId));
        if (handle == null || fnGetPowerManagementLimit == null)
            return -1.0;
        IntByReference limitMw = new IntByReference();
        if (invokeInt(fnGetPowerManagementLimit, handle, limitMw) != NVML_SUCCESS)
            return -1.0;
        long mw = Integer.toUnsignedLong(limitMw.getValue());
        return mw > 0 ? mw / 1000.0 : -1.0;
    }

    @Override
    public double getMemoryUtilization(String deviceId) {
        return readUtilizationRate(parseIndex(deviceId), 1);
    }

    @Override
    public double getEncoderUtilization(String deviceId) {
        return readVideoUtilization(parseIndex(deviceId), true);
    }

    @Override
    public double getDecoderUtilization(String deviceId) {
        return readVideoUtilization(parseIndex(deviceId), false);
    }

    @Override
    public long getPcieTxBytesPerSecond(String deviceId) {
        return readPcieThroughput(parseIndex(deviceId), NVML_PCIE_UTIL_TX_BYTES);
    }

    @Override
    public long getPcieRxBytesPerSecond(String deviceId) {
        return readPcieThroughput(parseIndex(deviceId), NVML_PCIE_UTIL_RX_BYTES);
    }

    static int parseIndex(String deviceId) {
        if (deviceId == null || deviceId.isBlank())
            return -1;
        try {
            int parsed = Integer.parseInt(deviceId.trim());
            return parsed >= 0 ? parsed : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    static boolean matchesDeviceName(String nvmlName, String query) {
        if (nvmlName == null || nvmlName.isBlank() || query == null || query.isBlank())
            return false;
        String nvmlLower = nvmlName.trim().toLowerCase(Locale.ROOT);
        String queryLower = query.trim().toLowerCase(Locale.ROOT);
        return nvmlLower.equals(queryLower)
                || nvmlLower.contains(queryLower)
                || queryLower.contains(nvmlLower);
    }

    static String extractBracketedName(String cardName) {
        int open = cardName.indexOf('[');
        int close = cardName.indexOf(']', open + 1);
        if (open >= 0 && close > open + 1) {
            String inside = cardName.substring(open + 1, close).trim();
            return inside.isEmpty() ? null : inside;
        }
        return null;
    }

    private static int deviceCount() {
        if (!ensureInitialized() || fnGetCount == null)
            return 0;
        IntByReference count = new IntByReference();
        int rc = invokeInt(fnGetCount, count);
        return rc == NVML_SUCCESS && count.getValue() > 0 ? count.getValue() : 0;
    }

    private static String deviceName(int index) {
        Pointer handle = resolveHandle(index);
        if (handle == null || fnGetName == null)
            return null;
        byte[] buffer = new byte[NVML_NAME_BUFFER_SIZE];
        if (invokeInt(fnGetName, handle, buffer, buffer.length) != NVML_SUCCESS)
            return null;
        int len = 0;
        while (len < buffer.length && buffer[len] != 0)
            len++;
        String name = new String(buffer, 0, len, StandardCharsets.UTF_8).trim();
        return name.isEmpty() ? null : name;
    }

    private static double readUtilizationRate(int index, int field) {
        Pointer handle = resolveHandle(index);
        if (handle == null || fnGetUtilizationRates == null)
            return -1.0;
        int[] rates = new int[2];
        int rc = invokeInt(fnGetUtilizationRates, handle, rates);
        return rc == NVML_SUCCESS && rates[field] >= 0 && rates[field] <= 100 ? rates[field] : -1.0;
    }

    private static long readMemoryInfoField(int index, int field) {
        Pointer handle = resolveHandle(index);
        if (handle == null || fnGetMemoryInfo == null)
            return -1L;
        long[] memory = new long[3];
        int rc = invokeInt(fnGetMemoryInfo, handle, memory);
        return rc == NVML_SUCCESS && memory[field] >= 0 ? memory[field] : -1L;
    }

    private static double readVideoUtilization(int index, boolean encoder) {
        Pointer handle = resolveHandle(index);
        Function fn = encoder ? fnGetEncoderUtilization : fnGetDecoderUtilization;
        if (handle == null || fn == null)
            return -1.0;
        IntByReference util = new IntByReference();
        IntByReference periodUs = new IntByReference();
        int rc = invokeInt(fn, handle, util, periodUs);
        int value = util.getValue();
        return rc == NVML_SUCCESS && value >= 0 && value <= 100 ? value : -1.0;
    }

    private static long readPcieThroughput(int index, int counter) {
        Pointer handle = resolveHandle(index);
        if (handle == null || fnGetPcieThroughput == null)
            return -1L;
        IntByReference kbPerSec = new IntByReference();
        if (invokeInt(fnGetPcieThroughput, handle, counter, kbPerSec) != NVML_SUCCESS)
            return -1L;
        return Integer.toUnsignedLong(kbPerSec.getValue()) * 1024L;
    }

    private static Pointer resolveHandle(int index) {
        if (index < 0 || !ensureInitialized() || fnGetHandleByIndex == null)
            return null;
        PointerByReference ref = new PointerByReference();
        return invokeInt(fnGetHandleByIndex, index, ref) == NVML_SUCCESS ? ref.getValue() : null;
    }

    private static synchronized boolean ensureInitialized() {
        if (library != null)
            return true;
        if (UNAVAILABLE.get())
            return false;
        try {
            library = loadLibrary();
            if (library == null) {
                UNAVAILABLE.set(true);
                return false;
            }
            Function fnInit = lookup(library, "nvmlInit_v2");
            if (fnInit == null || invokeInt(fnInit) != NVML_SUCCESS) {
                library.close();
                library = null;
                UNAVAILABLE.set(true);
                return false;
            }
            fnGetCount = lookup(library, "nvmlDeviceGetCount_v2");
            fnGetHandleByIndex = lookup(library, "nvmlDeviceGetHandleByIndex_v2");
            fnGetName = lookup(library, "nvmlDeviceGetName");
            fnGetMemoryInfo = lookup(library, "nvmlDeviceGetMemoryInfo");
            fnGetUtilizationRates = lookup(library, "nvmlDeviceGetUtilizationRates");
            fnGetEncoderUtilization = lookup(library, "nvmlDeviceGetEncoderUtilization");
            fnGetDecoderUtilization = lookup(library, "nvmlDeviceGetDecoderUtilization");
            fnGetPcieThroughput = lookup(library, "nvmlDeviceGetPcieThroughput");
            fnGetPowerManagementLimit = lookup(library, "nvmlDeviceGetPowerManagementLimit");
            return true;
        } catch (UnsatisfiedLinkError | RuntimeException ignored) {
            UNAVAILABLE.set(true);
            return false;
        }
    }

    private static NativeLibrary loadLibrary() {
        for (String name : new String[]{"nvidia-ml", "libnvidia-ml.so.1"}) {
            try {
                return NativeLibrary.getInstance(name);
            } catch (UnsatisfiedLinkError ignored) {
                // Try the next candidate soname.
            }
        }
        return null;
    }

    private static Function lookup(NativeLibrary lib, String symbol) {
        try {
            return lib.getFunction(symbol);
        } catch (UnsatisfiedLinkError ignored) {
            return null;
        }
    }

    private static int invokeInt(Function fn, Object... args) {
        try {
            return fn.invokeInt(args);
        } catch (RuntimeException ignored) {
            return -1;
        }
    }
}
