package com.ricky.thyme.server;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerMainTest {
    @TempDir Path tempDir;

    @Test
    void requiresTheHostRootAndAcceptsAValidRoot() throws IOException {
        // When THYME_HOST_ROOT is not set the method falls back to "/".
        assertEquals(Path.of("/").toAbsolutePath(), ServerMain.configuredHostRoot(null));

        Path root = tempDir.resolve("host");
        java.nio.file.Files.createDirectories(root.resolve("proc"));
        java.nio.file.Files.createDirectories(root.resolve("sys"));

        assertEquals(root.toAbsolutePath(), ServerMain.configuredHostRoot(root.toString()));
    }

    @Test
    void resolvesDockerSocketFromEnvOrFallsBackToHostRoot() {
        Path hostRoot = Path.of("/host");
        assertEquals(Path.of("/host/var/run/docker.sock"),
                ServerMain.configuredDockerSocket(hostRoot, null));
        assertEquals(Path.of("/host/var/run/docker.sock"),
                ServerMain.configuredDockerSocket(hostRoot, "   "));
        assertEquals(Path.of("/var/run/docker.sock"),
                ServerMain.configuredDockerSocket(hostRoot, " /var/run/docker.sock "));
    }

    @Test
    void parsesEmptyLaunchOptionsByDefault() {
        ServerMain.LaunchOptions options = ServerMain.parseLaunchOptions(new String[0], key -> null);
        assertFalse(options.shared());
        assertNull(options.viewerFile());
        assertFalse(options.readOnly());
        assertFalse(options.touch());
    }

    @Test
    void parsesCliFlagsForSharedModeAndViewerFile() {
        ServerMain.LaunchOptions separate = ServerMain.parseLaunchOptions(
                new String[] {"--shared", "--read-only", "--touch", "--viewer-file", "/tmp/viewers"},
                key -> null);
        assertTrue(separate.shared());
        assertTrue(separate.readOnly());
        assertTrue(separate.touch());
        assertEquals(Path.of("/tmp/viewers"), separate.viewerFile());

        ServerMain.LaunchOptions equalsForm = ServerMain.parseLaunchOptions(
                new String[] {"--viewer-file=/tmp/viewers-eq"},
                key -> null);
        assertFalse(equalsForm.shared());
        assertFalse(equalsForm.readOnly());
        assertEquals(Path.of("/tmp/viewers-eq"), equalsForm.viewerFile());
    }

    @Test
    void parsesEnvDefaultsAndAllowsCliOverride() {
        Map<String, String> env = Map.of(
                "THYME_SHARED", "true",
                "THYME_READ_ONLY", "1",
                "THYME_TOUCH", "yes",
                "THYME_VIEWER_FILE", "/run/thyme/env-viewers");

        ServerMain.LaunchOptions fromEnv = ServerMain.parseLaunchOptions(new String[0], env::get);
        assertTrue(fromEnv.shared());
        assertTrue(fromEnv.readOnly());
        assertTrue(fromEnv.touch());
        assertEquals(Path.of("/run/thyme/env-viewers"), fromEnv.viewerFile());

        ServerMain.LaunchOptions overridden = ServerMain.parseLaunchOptions(
                new String[] {"--viewer-file", "/run/thyme/cli-viewers"},
                env::get);
        assertTrue(overridden.shared());
        assertTrue(overridden.readOnly());
        assertEquals(Path.of("/run/thyme/cli-viewers"), overridden.viewerFile());
    }

    @Test
    void rejectsMissingViewerFileValueAndUnknownArguments() {
        assertThrows(IllegalArgumentException.class, () ->
                ServerMain.parseLaunchOptions(new String[] {"--viewer-file"}, key -> null));
        assertThrows(IllegalArgumentException.class, () ->
                ServerMain.parseLaunchOptions(new String[] {"--viewer-file="}, key -> null));
        assertThrows(IllegalArgumentException.class, () ->
                ServerMain.parseLaunchOptions(new String[] {"--viewer-file", "   "}, key -> null));
        assertThrows(IllegalArgumentException.class, () ->
                ServerMain.parseLaunchOptions(new String[] {"--unknown"}, key -> null));
    }
}
