package com.ricky.thyme.feature.dashboard;

import com.ricky.thyme.feature.telemetry.EventLogBuffer;
import com.ricky.thyme.feature.telemetry.TimeSeriesBuffer;
import java.util.List;

/**
 * Immutable telemetry projection passed across the {@link TelemetryService} to
 * {@link DashboardOverviewRenderer} seam.
 */
public record TelemetryView(
        RDashboardSnapshot snapshot,
        TimeSeriesBuffer cpuHistory,
        TimeSeriesBuffer memoryHistory,
        TimeSeriesBuffer swapHistory,
        TimeSeriesBuffer networkRxHistory,
        TimeSeriesBuffer networkTxHistory,
        RGpuSeries gpuSeries,
        TimeSeriesBuffer diskIoHistory,
        List<TimeSeriesBuffer> coreHistories,
        List<RFilesystemSeries> filesystemSeries,
        EventLogBuffer eventLog,
        String pageError) {

    public TelemetryView {
        gpuSeries = gpuSeries == null ? RGpuSeries.empty() : gpuSeries;
        coreHistories = coreHistories == null ? List.of() : List.copyOf(coreHistories);
        filesystemSeries = filesystemSeries == null ? List.of() : List.copyOf(filesystemSeries);
        eventLog = eventLog == null ? new EventLogBuffer() : eventLog;
    }

    public static TelemetryView of(RDashboardSnapshot snapshot) {
        return builder(snapshot).build();
    }

    public static Builder builder(RDashboardSnapshot snapshot) {
        return new Builder(snapshot);
    }

    public static final class Builder {
        private final RDashboardSnapshot snapshot;
        private TimeSeriesBuffer cpuHistory;
        private TimeSeriesBuffer memoryHistory;
        private TimeSeriesBuffer swapHistory;
        private TimeSeriesBuffer networkRxHistory;
        private TimeSeriesBuffer networkTxHistory;
        private RGpuSeries gpuSeries;
        private TimeSeriesBuffer diskIoHistory;
        private List<TimeSeriesBuffer> coreHistories;
        private List<RFilesystemSeries> filesystemSeries;
        private EventLogBuffer eventLog;
        private String pageError;

        private Builder(RDashboardSnapshot snapshot) {
            this.snapshot = snapshot;
        }

        public Builder cpuHistory(TimeSeriesBuffer cpuHistory) {
            this.cpuHistory = cpuHistory;
            return this;
        }

        public Builder memoryHistory(TimeSeriesBuffer memoryHistory) {
            this.memoryHistory = memoryHistory;
            return this;
        }

        public Builder swapHistory(TimeSeriesBuffer swapHistory) {
            this.swapHistory = swapHistory;
            return this;
        }

        public Builder networkRxHistory(TimeSeriesBuffer networkRxHistory) {
            this.networkRxHistory = networkRxHistory;
            return this;
        }

        public Builder networkTxHistory(TimeSeriesBuffer networkTxHistory) {
            this.networkTxHistory = networkTxHistory;
            return this;
        }

        public Builder gpuHistory(TimeSeriesBuffer gpuHistory) {
            this.gpuSeries = gpuHistory == null ? RGpuSeries.empty() : RGpuSeries.ofUtilization(gpuHistory);
            return this;
        }

        public Builder gpuSeries(RGpuSeries gpuSeries) {
            this.gpuSeries = gpuSeries;
            return this;
        }

        public Builder diskIoHistory(TimeSeriesBuffer diskIoHistory) {
            this.diskIoHistory = diskIoHistory;
            return this;
        }

        public Builder coreHistories(List<TimeSeriesBuffer> coreHistories) {
            this.coreHistories = coreHistories;
            return this;
        }

        public Builder filesystemSeries(List<RFilesystemSeries> filesystemSeries) {
            this.filesystemSeries = filesystemSeries;
            return this;
        }

        public Builder eventLog(EventLogBuffer eventLog) {
            this.eventLog = eventLog;
            return this;
        }

        public Builder pageError(String pageError) {
            this.pageError = pageError;
            return this;
        }

        public TelemetryView build() {
            return new TelemetryView(snapshot, cpuHistory, memoryHistory, swapHistory,
                    networkRxHistory, networkTxHistory, gpuSeries, diskIoHistory,
                    coreHistories, filesystemSeries, eventLog, pageError);
        }
    }
}
