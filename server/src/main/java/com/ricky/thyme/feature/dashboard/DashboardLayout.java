package com.ricky.thyme.feature.dashboard;

import com.googlecode.lanterna.TerminalSize;
import com.ricky.thyme.ui.PageChrome;
import java.util.List;

/**
 * Computed dashboard geometry and hit-testing for a given terminal size and layout flags.
 */
final class DashboardLayout {

    private final TerminalSize size;
    private final List<DashboardOverviewRenderer.TileRect> tiles;
    private final DashboardOverviewRenderer.EventsRect eventsRect;
    private final PageChrome.OverlayRect overlayRect;
    private final boolean touchMode;

    private DashboardLayout(
            TerminalSize size,
            List<DashboardOverviewRenderer.TileRect> tiles,
            DashboardOverviewRenderer.EventsRect eventsRect,
            PageChrome.OverlayRect overlayRect,
            boolean touchMode) {
        this.size = size;
        this.tiles = tiles;
        this.eventsRect = eventsRect;
        this.overlayRect = overlayRect;
        this.touchMode = touchMode;
    }

    static DashboardLayout compute(
            TerminalSize size, int cardCount, boolean showEvents, boolean touchMode) {
        if (size == null) {
            return new DashboardLayout(null, List.of(), null, null, touchMode);
        }
        return new DashboardLayout(
                size,
                DashboardOverviewRenderer.computeTiles(size, cardCount, showEvents),
                DashboardOverviewRenderer.computeEventsRect(size, showEvents),
                PageChrome.computeOverlayRect(size),
                touchMode);
    }

    List<DashboardOverviewRenderer.TileRect> tiles() {
        return tiles;
    }

    DashboardOverviewRenderer.EventsRect eventsRect() {
        return eventsRect;
    }

    PageChrome.OverlayRect overlayRect() {
        return overlayRect;
    }

    boolean hasEventsSidebar() {
        return eventsRect != null;
    }

    int hitTestTile(int col, int row) {
        for (DashboardOverviewRenderer.TileRect tile : tiles) {
            if (tile.contains(col, row)) {
                return tile.cardIndex();
            }
        }
        return -1;
    }

    boolean hitTestEvents(int col, int row) {
        return eventsRect != null && eventsRect.contains(col, row);
    }

    boolean hitTestEventsHide(int col, int row) {
        if (eventsRect == null) {
            return false;
        }
        return DashboardOverviewRenderer.hitTestEventsHide(size, col, row, true, touchMode);
    }

    DashboardOverviewRenderer.DrillInControlHit hitTestDrillInControl(
            ROverviewCard card, int col, int row) {
        if (size == null) {
            return null;
        }
        return DashboardOverviewRenderer.hitTestDrillInControl(size, card, col, row, touchMode);
    }

    EventsOverlayRenderer.ControlHit hitTestEventsOverlayControl(
            boolean hasFilter, int col, int row) {
        if (size == null) {
            return null;
        }
        return EventsOverlayRenderer.hitTestControl(size, hasFilter, col, row, touchMode);
    }
}
