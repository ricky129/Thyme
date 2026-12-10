package com.ricky.thyme.feature.gpu;

import java.util.List;

public record RGpuReading(List<RGpuSnapshot> devices, List<String> errors) {
    public RGpuReading {
        devices = List.copyOf(devices);
        errors = List.copyOf(errors);
    }
}
