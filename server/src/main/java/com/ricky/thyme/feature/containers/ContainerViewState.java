package com.ricky.thyme.feature.containers;

import java.time.Instant;
import java.util.List;

/**
 * Immutable UI view state rendered by {@link ContainerRenderer}.
 */
public record ContainerViewState(
        List<RContainerSnapshot> allContainers,
        List<RContainerSnapshot> filteredContainers,
        int selectedIndex,
        int scrollRow,
        boolean details,
        String pendingAction,
        String error,
        String message,
        String logs,
        int selectedLogLine,
        Instant lastSampleTime,
        boolean filtering,
        String filterQuery,
        boolean readOnly,
        boolean touchMode) {

    public ContainerViewState {
        allContainers = allContainers == null ? List.of() : List.copyOf(allContainers);
        filteredContainers = filteredContainers == null ? List.of() : List.copyOf(filteredContainers);
        filterQuery = filterQuery == null ? "" : filterQuery;
    }

    public RContainerSnapshot selectedContainer() {
        if (filteredContainers.isEmpty()) {
            return null;
        }
        int clamped = Math.max(0, Math.min(selectedIndex, filteredContainers.size() - 1));
        return filteredContainers.get(clamped);
    }
}
