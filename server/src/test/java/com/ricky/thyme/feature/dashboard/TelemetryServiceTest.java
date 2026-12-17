package com.ricky.thyme.feature.dashboard;

import com.ricky.thyme.exec.ICommandRunner;
import com.ricky.thyme.feature.cpu.RCpuSnapshot;
import com.ricky.thyme.feature.disk.RDiskSnapshot;
import com.ricky.thyme.feature.gpu.RGpuSnapshot;
import com.ricky.thyme.feature.memory.RMemorySnapshot;
import com.ricky.thyme.feature.network.RNetworkSnapshot;
import com.ricky.thyme.feature.services.ServiceProvider;
import com.ricky.thyme.feature.telemetry.EventLogBuffer;
import com.ricky.thyme.feature.telemetry.TimeSeriesBuffer;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TelemetryServiceTest {

    @Test
    void lightMetricsSampleEverySecondWhileIdleAndGpuStaysPaused() {
        AtomicBoolean active = new AtomicBoolean(false);
        AtomicInteger cpuCalls = new AtomicInteger();
        AtomicInteger memoryCalls = new AtomicInteger();
        AtomicInteger diskCalls = new AtomicInteger();
        AtomicInteger networkCalls = new AtomicInteger();
        AtomicInteger gpuCalls = new AtomicInteger();
        AtomicInteger serviceCalls = new AtomicInteger();

        try (TelemetryService service = new TelemetryService(
                new TelemetryService.Providers(
                        () -> {
                            cpuCalls.incrementAndGet();
                            return sampleCpu(35.0);
                        },
                        () -> {
                            memoryCalls.incrementAndGet();
                            return new RMemorySnapshot(1000L, 400L, 0L, 0L);
                        },
                        () -> {
                            gpuCalls.incrementAndGet();
                            return List.of(sampleGpu(50.0));
                        },
                        null,
                        () -> {
                            diskCalls.incrementAndGet();
                            return new RDiskSnapshot(List.of(), List.of());
                        },
                        new ServiceProvider((command, timeout) -> {
                            serviceCalls.incrementAndGet();
                            return new ICommandRunner.Result(0, "[]", "");
                        }),
                        null,
                        () -> {
                            networkCalls.incrementAndGet();
                            return new RNetworkSnapshot(100.0, 200.0, List.of());
                        }),
                active::get,
                TelemetryService.DEFAULT_IDLE_SERVICES_SECONDS)) {

            for (int tick = 1; tick <= 10; tick++) {
                service.testTickNow();
            }

            assertEquals(10, cpuCalls.get());
            assertEquals(10, memoryCalls.get());
            assertEquals(10, diskCalls.get());
            assertEquals(10, networkCalls.get());
            assertEquals(10, service.cpuHistory().samples(TimeSeriesBuffer.Range.FIFTEEN_MINUTES).length);
            assertEquals(0, gpuCalls.get());
            assertEquals(0, serviceCalls.get());
            assertTrue(Double.isNaN(
                    service.gpuSeries().utilization().current(TimeSeriesBuffer.Range.FIFTEEN_MINUTES)));
        }
    }

    @Test
    void servicesSampleAtSlowIdleCadenceAndLogTransientFailures() {
        AtomicBoolean active = new AtomicBoolean(false);
        AtomicInteger serviceCalls = new AtomicInteger();
        AtomicReference<ICommandRunner.Result> nextResult = new AtomicReference<>(new ICommandRunner.Result(
                0,
                """
                [{"unit":"worker.service","load":"loaded","active":"failed","sub":"failed","description":"Worker"}]
                """,
                ""));

        try (TelemetryService service = new TelemetryService(
                new TelemetryService.Providers(
                        null,
                        null,
                        null,
                        null,
                        null,
                        new ServiceProvider((command, timeout) -> {
                            serviceCalls.incrementAndGet();
                            return nextResult.get();
                        }),
                        null,
                        null),
                active::get,
                TelemetryService.DEFAULT_IDLE_SERVICES_SECONDS)) {

            for (int tick = 1; tick <= 59; tick++) {
                service.testTickNow();
            }
            assertEquals(0, serviceCalls.get());

            service.testTickNow();
            assertEquals(1, serviceCalls.get());
            assertEquals(1, service.eventLog().size());
            assertEquals(EventLogBuffer.Severity.CRITICAL, service.eventLog().snapshot().get(0).severity());
            assertEquals("Service worker.service failed", service.eventLog().snapshot().get(0).message());

            nextResult.set(new ICommandRunner.Result(
                    0,
                    """
                    [{"unit":"worker.service","load":"loaded","active":"active","sub":"running","description":"Worker"}]
                    """,
                    ""));

            for (int tick = 61; tick <= 119; tick++) {
                service.testTickNow();
            }
            assertEquals(1, serviceCalls.get());

            service.testTickNow();
            assertEquals(2, serviceCalls.get());
            assertEquals(2, service.eventLog().size());
            assertEquals(EventLogBuffer.Severity.GOOD, service.eventLog().snapshot().get(1).severity());
            assertEquals("Service worker.service recovered", service.eventLog().snapshot().get(1).message());
        }
    }

    @Test
    void gpuSamplesEverySecondAndServicesSampleEveryFiveSecondsWhenActive() {
        AtomicBoolean active = new AtomicBoolean(true);
        AtomicInteger gpuCalls = new AtomicInteger();
        AtomicInteger serviceCalls = new AtomicInteger();

        try (TelemetryService service = new TelemetryService(
                new TelemetryService.Providers(
                        null,
                        null,
                        () -> {
                            gpuCalls.incrementAndGet();
                            return List.of(sampleGpu(42.0));
                        },
                        null,
                        null,
                        new ServiceProvider((command, timeout) -> {
                            serviceCalls.incrementAndGet();
                            return new ICommandRunner.Result(0, "[]", "");
                        }),
                        null,
                        null),
                active::get,
                TelemetryService.DEFAULT_IDLE_SERVICES_SECONDS)) {

            for (int tick = 1; tick <= 4; tick++) {
                service.testTickNow();
            }
            assertEquals(4, gpuCalls.get());
            assertEquals(0, serviceCalls.get());

            service.testTickNow();
            assertEquals(5, gpuCalls.get());
            assertEquals(1, serviceCalls.get());

            for (int tick = 6; tick <= 10; tick++) {
                service.testTickNow();
            }
            assertEquals(10, gpuCalls.get());
            assertEquals(2, serviceCalls.get());
        }
    }

    @Test
    void triggerImmediateHeavyRefreshSamplesGpuAndServicesOnWakeup() {
        AtomicBoolean active = new AtomicBoolean(false);
        AtomicInteger gpuCalls = new AtomicInteger();
        AtomicInteger serviceCalls = new AtomicInteger();

        try (TelemetryService service = new TelemetryService(
                new TelemetryService.Providers(
                        null,
                        null,
                        () -> {
                            gpuCalls.incrementAndGet();
                            return List.of(sampleGpu(77.0));
                        },
                        null,
                        null,
                        new ServiceProvider((command, timeout) -> {
                            serviceCalls.incrementAndGet();
                            return new ICommandRunner.Result(0, "[]", "");
                        }),
                        null,
                        null),
                active::get,
                TelemetryService.DEFAULT_IDLE_SERVICES_SECONDS)) {

            for (int tick = 1; tick <= 5; tick++) {
                service.testTickNow();
            }
            assertEquals(0, gpuCalls.get());
            assertEquals(0, serviceCalls.get());

            active.set(true);
            service.triggerImmediateHeavyRefresh(Runnable::run);

            assertEquals(1, gpuCalls.get());
            assertEquals(1, serviceCalls.get());
            assertEquals(77.0,
                    service.gpuSeries().utilization().current(TimeSeriesBuffer.Range.FIFTEEN_MINUTES),
                    0.01);
        }
    }

    @Test
    void sharedDashboardPageKeepsTelemetryRunningOnHideUntilClose() {
        try (TelemetryService sharedTelemetry = new TelemetryService(
                TelemetryService.Providers.empty(), () -> false,
                TelemetryService.DEFAULT_IDLE_SERVICES_SECONDS)) {
            DashboardPage sharedPage = new DashboardPage(sharedTelemetry, true);
            sharedPage.onShow(Runnable::run);
            assertTrue(sharedTelemetry.isRunning());

            sharedPage.onHide();
            assertTrue(sharedTelemetry.isRunning());

            sharedPage.close();
            assertFalse(sharedTelemetry.isRunning());
        }

        try (TelemetryService privateTelemetry = new TelemetryService(
                TelemetryService.Providers.empty(), () -> false,
                TelemetryService.DEFAULT_IDLE_SERVICES_SECONDS)) {
            DashboardPage privatePage = new DashboardPage(privateTelemetry, false);
            privatePage.onShow(Runnable::run);
            assertTrue(privateTelemetry.isRunning());

            privatePage.onHide();
            assertFalse(privateTelemetry.isRunning());

            privatePage.close();
            assertFalse(privateTelemetry.isRunning());
        }
    }

    private static RCpuSnapshot sampleCpu(double totalUsage) {
        return new RCpuSnapshot("test cpu", "x86_64", 1, totalUsage, 45.0,
                List.of(new RCpuSnapshot.Core(0, totalUsage, 2_000_000_000L)));
    }

    private static RGpuSnapshot sampleGpu(double utilization) {
        return new RGpuSnapshot("NVIDIA", "RTX 4090", "0000:01:00.0",
                utilization, 1_000_000_000L, 250_000_000L, 55.0,
                null, null, null, null);
    }
}
