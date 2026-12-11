package com.ricky.thyme.feature.gpu;

public interface IGpuTelemetryBackend {

    IGpuTelemetryBackend UNSUPPORTED = new IGpuTelemetryBackend() {};

    default boolean isAvailable() {
        return false;
    }

    default String findDevice(String cardName) {
        return null;
    }

    default double getGpuUtilization(String deviceId) {
        return -1.0;
    }

    default long getVramTotal(String deviceId) {
        return -1L;
    }

    default long getVramUsed(String deviceId) {
        return -1L;
    }

    default double getPowerLimit(String deviceId) {
        return -1.0;
    }

    default long getCoreClockMhz(String deviceId) {
        return -1L;
    }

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
}
