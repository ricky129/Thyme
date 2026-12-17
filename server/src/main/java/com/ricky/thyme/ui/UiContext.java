package com.ricky.thyme.ui;

import java.util.function.Consumer;

/**
 * UI environment context injected by {@link Shell} across the page seam.
 */
public record UiContext(boolean touchMode, Consumer<String> terminalControlOut) {

    public static final UiContext DEFAULT = new UiContext(false, seq -> {
        // no-op
    });

    public UiContext {
        terminalControlOut = terminalControlOut == null ? seq -> {
            // no-op
        } : terminalControlOut;
    }

    public static UiContext touch(Consumer<String> terminalControlOut) {
        return new UiContext(true, terminalControlOut);
    }

    public void emitControl(String sequence) {
        if (sequence != null && !sequence.isEmpty()) {
            terminalControlOut.accept(sequence);
        }
    }
}
