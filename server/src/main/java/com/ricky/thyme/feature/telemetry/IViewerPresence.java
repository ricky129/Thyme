package com.ricky.thyme.feature.telemetry;

/**
 * Reports whether at least one interactive viewer is currently attached to the TUI session.
 */
@FunctionalInterface
public interface IViewerPresence {
    IViewerPresence ALWAYS_ACTIVE = () -> true;

    boolean hasActiveViewers();
}
