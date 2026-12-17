package com.ricky.thyme.feature.dashboard;

import com.ricky.thyme.feature.telemetry.TimeSeriesBuffer;

/**
 * Immutable UI view state owned by {@link DashboardPage} and rendered by
 * {@link DashboardOverviewRenderer}.
 */
public record DashboardViewState(
        int selectedCard,
        boolean details,
        TimeSeriesBuffer.Range range,
        int cursor,
        boolean perCore,
        boolean explainer,
        int selectedCore,
        int[] coreCursors,
        DashboardOverviewRenderer.FilesystemIoMode filesystemIoMode,
        boolean filteringEvents,
        String eventFilter,
        int selectedFilesystem,
        boolean eventsFocused,
        boolean eventsOpen,
        int selectedEventIndex,
        boolean eventsSidebarHidden,
        boolean touchMode) {

    public DashboardViewState {
        range = range == null ? TimeSeriesBuffer.Range.FIFTEEN_MINUTES : range;
        coreCursors = coreCursors == null ? new int[0] : coreCursors.clone();
        filesystemIoMode = filesystemIoMode == null
                ? DashboardOverviewRenderer.FilesystemIoMode.BOTH
                : filesystemIoMode;
        eventFilter = eventFilter == null ? "" : eventFilter;
    }

    @Override
    public int[] coreCursors() {
        return coreCursors.clone();
    }

    public static DashboardViewState initial() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private int selectedCard;
        private boolean details;
        private TimeSeriesBuffer.Range range = TimeSeriesBuffer.Range.FIFTEEN_MINUTES;
        private int cursor = -1;
        private boolean perCore;
        private boolean explainer;
        private int selectedCore;
        private int[] coreCursors = new int[0];
        private DashboardOverviewRenderer.FilesystemIoMode filesystemIoMode =
                DashboardOverviewRenderer.FilesystemIoMode.BOTH;
        private boolean filteringEvents;
        private String eventFilter = "";
        private int selectedFilesystem;
        private boolean eventsFocused;
        private boolean eventsOpen;
        private int selectedEventIndex;
        private boolean eventsSidebarHidden;
        private boolean touchMode;

        private Builder() {
        }

        public Builder selectedCard(int selectedCard) {
            this.selectedCard = selectedCard;
            return this;
        }

        public Builder details(boolean details) {
            this.details = details;
            return this;
        }

        public Builder range(TimeSeriesBuffer.Range range) {
            this.range = range;
            return this;
        }

        public Builder cursor(int cursor) {
            this.cursor = cursor;
            return this;
        }

        public Builder perCore(boolean perCore) {
            this.perCore = perCore;
            return this;
        }

        public Builder explainer(boolean explainer) {
            this.explainer = explainer;
            return this;
        }

        public Builder selectedCore(int selectedCore) {
            this.selectedCore = selectedCore;
            return this;
        }

        public Builder coreCursors(int[] coreCursors) {
            this.coreCursors = coreCursors;
            return this;
        }

        public Builder filesystemIoMode(DashboardOverviewRenderer.FilesystemIoMode filesystemIoMode) {
            this.filesystemIoMode = filesystemIoMode;
            return this;
        }

        public Builder filteringEvents(boolean filteringEvents) {
            this.filteringEvents = filteringEvents;
            return this;
        }

        public Builder eventFilter(String eventFilter) {
            this.eventFilter = eventFilter;
            return this;
        }

        public Builder selectedFilesystem(int selectedFilesystem) {
            this.selectedFilesystem = selectedFilesystem;
            return this;
        }

        public Builder eventsFocused(boolean eventsFocused) {
            this.eventsFocused = eventsFocused;
            return this;
        }

        public Builder eventsOpen(boolean eventsOpen) {
            this.eventsOpen = eventsOpen;
            return this;
        }

        public Builder selectedEventIndex(int selectedEventIndex) {
            this.selectedEventIndex = selectedEventIndex;
            return this;
        }

        public Builder eventsSidebarHidden(boolean eventsSidebarHidden) {
            this.eventsSidebarHidden = eventsSidebarHidden;
            return this;
        }

        public Builder touchMode(boolean touchMode) {
            this.touchMode = touchMode;
            return this;
        }

        public DashboardViewState build() {
            return new DashboardViewState(
                    selectedCard, details, range, cursor, perCore, explainer,
                    selectedCore, coreCursors, filesystemIoMode, filteringEvents,
                    eventFilter, selectedFilesystem, eventsFocused, eventsOpen,
                    selectedEventIndex, eventsSidebarHidden, touchMode);
        }
    }
}
