package com.ricky.thyme.feature.gpu;

public interface IGPUProvider {
    RGpuReading read() throws InterruptedException;
}
