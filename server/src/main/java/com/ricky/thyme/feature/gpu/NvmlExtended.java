package com.ricky.thyme.feature.gpu;

import com.sun.jna.Function;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import java.util.concurrent.atomic.AtomicBoolean;

interface INvmlExtended {

    INvmlExtended UNSUPPORTED = new INvmlExtended() {};

    default double getMemoryUtilization(String deviceId) {
        return -1.0;
    }

    default double getEncoderUtilization(String deviceId) {
        return -1.0;
    }

    default double getDecoderUtilization(String deviceId) {
        return -1.0;
    }

    default long getPcieTxBytesPerSecond(String deviceId) {
        return -1L;
    }

    default long getPcieRxBytesPerSecond(String deviceId) {
        return -1L;
    }

    default double getPowerLimit(String deviceId) {
        return -1.0;
    }
}

/**
 * Direct JNA bindings to {@code libnvidia-ml} for metrics OSHI's {@code NvmlUtilJNA}
 * does not expose (memory controller utilization, encoder/decoder, PCIe TX/RX, power limit).
 *
 * <p>Uses {@link NativeLibrary} and {@link Function} directly with primitive buffers
 * so zero JNA {@code Structure} reflection or JPMS {@code opens} directives are needed.</p>
 */
final class NvmlExtended implements INvmlExtended {

    private static final int NVML_SUCCESS = 0;
    private static final int NVML_PCIE_UTIL_TX_BYTES = 0;
    private static final int NVML_PCIE_UTIL_RX_BYTES = 1;
    private static final NvmlExtended DEFAULT = new NvmlExtended();

    private final AtomicBoolean initialized = new AtomicBoolean();
    private final AtomicBoolean unavailable = new AtomicBoolean();
    private Function fnGetHandleByPciBusId;
    private Function fnGetUtilizationRates;
    private Function fnGetEncoderUtilization;
    private Function fnGetDecoderUtilization;
    private Function fnGetPcieThroughput;
    private Function fnGetPowerManagementLimit;

    private NvmlExtended() {
        // Singleton accessed via defaultInstance().
    }

    static INvmlExtended defaultInstance() {
        return DEFAULT;
    }

    @Override
    public double getMemoryUtilization(String deviceId) {
        Pointer handle = resolveHandle(deviceId);
        if (handle == null || fnGetUtilizationRates == null) {
            return -1.0;
        }
        int[] rates = new int[2];
        int rc = invokeInt(fnGetUtilizationRates, handle, rates);
        return rc == NVML_SUCCESS && rates[1] >= 0 && rates[1] <= 100 ? rates[1] : -1.0;
    }

    @Override
    public double getEncoderUtilization(String deviceId) {
        return readVideoUtilization(deviceId, true);
    }

    @Override
    public double getDecoderUtilization(String deviceId) {
        return readVideoUtilization(deviceId, false);
    }

    @Override
    public long getPcieTxBytesPerSecond(String deviceId) {
        return readPcieThroughput(deviceId, NVML_PCIE_UTIL_TX_BYTES);
    }

    @Override
    public long getPcieRxBytesPerSecond(String deviceId) {
        return readPcieThroughput(deviceId, NVML_PCIE_UTIL_RX_BYTES);
    }

    @Override
    public double getPowerLimit(String deviceId) {
        Pointer handle = resolveHandle(deviceId);
        if (handle == null || fnGetPowerManagementLimit == null) {
            return -1.0;
        }
        IntByReference limitMw = new IntByReference();
        int rc = invokeInt(fnGetPowerManagementLimit, handle, limitMw);
        if (rc != NVML_SUCCESS) {
            return -1.0;
        }
        long mw = Integer.toUnsignedLong(limitMw.getValue());
        return mw > 0 ? mw / 1000.0 : -1.0;
    }

    private double readVideoUtilization(String deviceId, boolean encoder) {
        Pointer handle = resolveHandle(deviceId);
        Function fn = encoder ? fnGetEncoderUtilization : fnGetDecoderUtilization;
        if (handle == null || fn == null) {
            return -1.0;
        }
        IntByReference util = new IntByReference();
        IntByReference periodUs = new IntByReference();
        int rc = invokeInt(fn, handle, util, periodUs);
        int value = util.getValue();
        return rc == NVML_SUCCESS && value >= 0 && value <= 100 ? value : -1.0;
    }

    private long readPcieThroughput(String deviceId, int counter) {
        Pointer handle = resolveHandle(deviceId);
        if (handle == null || fnGetPcieThroughput == null) {
            return -1L;
        }
        IntByReference kbPerSec = new IntByReference();
        int rc = invokeInt(fnGetPcieThroughput, handle, counter, kbPerSec);
        if (rc != NVML_SUCCESS) {
            return -1L;
        }
        return Integer.toUnsignedLong(kbPerSec.getValue()) * 1024L;
    }

    private Pointer resolveHandle(String deviceId) {
        if (deviceId == null || deviceId.isBlank() || !ensureInitialized() || fnGetHandleByPciBusId == null) {
            return null;
        }
        PointerByReference ref = new PointerByReference();
        int rc = invokeInt(fnGetHandleByPciBusId, deviceId, ref);
        if (rc == NVML_SUCCESS && ref.getValue() != null) {
            return ref.getValue();
        }
        if (deviceId.length() == 12 && deviceId.charAt(4) == ':') {
            int extendedRc = invokeInt(fnGetHandleByPciBusId, "0000" + deviceId, ref);
            if (extendedRc == NVML_SUCCESS && ref.getValue() != null) {
                return ref.getValue();
            }
        }
        return null;
    }

    private synchronized boolean ensureInitialized() {
        if (initialized.get()) {
            return true;
        }
        if (unavailable.get()) {
            return false;
        }
        try {
            NativeLibrary lib = loadLibrary();
            if (lib == null) {
                unavailable.set(true);
                return false;
            }
            Function fnInit = lookup(lib, "nvmlInit_v2");
            if (fnInit == null || invokeInt(fnInit) != NVML_SUCCESS) {
                unavailable.set(true);
                return false;
            }
            fnGetHandleByPciBusId = lookup(lib, "nvmlDeviceGetHandleByPciBusId_v2");
            fnGetUtilizationRates = lookup(lib, "nvmlDeviceGetUtilizationRates");
            fnGetEncoderUtilization = lookup(lib, "nvmlDeviceGetEncoderUtilization");
            fnGetDecoderUtilization = lookup(lib, "nvmlDeviceGetDecoderUtilization");
            fnGetPcieThroughput = lookup(lib, "nvmlDeviceGetPcieThroughput");
            fnGetPowerManagementLimit = lookup(lib, "nvmlDeviceGetPowerManagementLimit");
            initialized.set(true);
            return true;
        } catch (UnsatisfiedLinkError | RuntimeException ignored) {
            // NVML library missing or incompatible on this host.
            unavailable.set(true);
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
            // Older drivers may omit optional NVML symbols.
            return null;
        }
    }

    private static int invokeInt(Function fn, Object... args) {
        try {
            return fn.invokeInt(args);
        } catch (RuntimeException ignored) {
            // Treat native invocation errors as unavailable telemetry.
            return -1;
        }
    }
}
