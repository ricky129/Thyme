package com.ricky.thyme.feature.dashboard;

import com.ricky.thyme.feature.telemetry.TimeSeriesBuffer;

/**
 * Immutable carrier of time-series histories for the primary GPU.
 * All components are guaranteed non-null.
 */
public record RGpuSeries(
        TimeSeriesBuffer utilization,
        TimeSeriesBuffer vramPercent,
        TimeSeriesBuffer encoder,
        TimeSeriesBuffer decoder,
        TimeSeriesBuffer pcieTxKib,
        TimeSeriesBuffer pcieRxKib) {

    public RGpuSeries {
        utilization = safe(utilization);
        vramPercent = safe(vramPercent);
        encoder = safe(encoder);
        decoder = safe(decoder);
        pcieTxKib = safe(pcieTxKib);
        pcieRxKib = safe(pcieRxKib);
    }

    public static RGpuSeries empty() {
        return new RGpuSeries(null, null, null, null, null, null);
    }

    public static RGpuSeries ofUtilization(TimeSeriesBuffer utilization) {
        return new RGpuSeries(utilization, null, null, null, null, null);
    }

    private static TimeSeriesBuffer safe(TimeSeriesBuffer buffer) {
        return buffer == null ? new TimeSeriesBuffer() : buffer;
    }
}
