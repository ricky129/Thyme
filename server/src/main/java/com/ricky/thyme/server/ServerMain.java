package com.ricky.thyme.server;

import com.ricky.thyme.exec.ProcessCommandRunner;
import com.ricky.thyme.feature.containers.ContainerIconCache;
import com.ricky.thyme.feature.containers.ContainerPage;
import com.ricky.thyme.feature.containers.DockerContainerProvider;
import com.ricky.thyme.feature.cpu.OshiCpuProvider;
import com.ricky.thyme.feature.dashboard.DashboardPage;
import com.ricky.thyme.feature.dashboard.TelemetryService;
import com.ricky.thyme.feature.disk.OshiDiskProvider;
import com.ricky.thyme.feature.gpu.OshiGpuProvider;
import com.ricky.thyme.feature.host.OshiHostProvider;
import com.ricky.thyme.feature.memory.OshiMemoryProvider;
import com.ricky.thyme.feature.network.LinuxNetworkProvider;
import com.ricky.thyme.feature.services.ServiceProvider;
import com.ricky.thyme.feature.telemetry.FileViewerPresence;
import com.ricky.thyme.feature.telemetry.IViewerPresence;
import com.ricky.thyme.ui.Shell;
import com.ricky.thyme.ui.PageRegistry;
import com.ricky.thyme.ui.UiContext;
import oshi.util.GlobalConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

public final class ServerMain {
    private ServerMain() {
    }

    public static void main(String[] args) {
        if (args.length == 1 && "--sync-icons".equals(args[0])) {
            try {
                syncContainerIcons();
            } catch (IOException e) {
                System.err.println("thyme-server: could not sync container icons: " + e.getMessage());
                System.exit(1);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                System.err.println("thyme-server: icon sync interrupted.");
                System.exit(1);
            }
            return;
        }
        LaunchOptions options;
        try {
            options = parseLaunchOptions(args, System::getenv);
        } catch (IllegalArgumentException e) {
            System.err.println("thyme-server: " + e.getMessage());
            System.exit(2);
            return;
        }
        try {
            runDashboard(options);
        } catch (IOException e) {
            System.err.println("thyme-server: could not start the dashboard: " + e.getMessage());
            System.exit(1);
        }
    }

    private static void syncContainerIcons() throws IOException, InterruptedException {
        Path hostRoot = configuredHostRoot(System.getenv("THYME_HOST_ROOT"));
        Path dockerSocket = configuredDockerSocket(hostRoot, System.getenv("THYME_DOCKER_SOCKET"));
        var provider = new DockerContainerProvider(dockerSocket);
        ContainerIconCache.defaultCache().sync(provider.list());
    }

    private static void runDashboard(LaunchOptions options) throws IOException {
        Path hostRoot = configuredHostRoot(System.getenv("THYME_HOST_ROOT"));
        Path sysRoot = Path.of("/sys");
        GlobalConfig.set(GlobalConfig.OSHI_UTIL_PROC_PATH, hostRoot.resolve("proc"));
        GlobalConfig.set(GlobalConfig.OSHI_UTIL_SYS_PATH, sysRoot);

        IViewerPresence viewerPresence = options.viewerFile() == null
                ? IViewerPresence.ALWAYS_ACTIVE
                : new FileViewerPresence(options.viewerFile());

        var runner = new ProcessCommandRunner();
        var diskProvider = new OshiDiskProvider(hostRoot, sysRoot);
        var gpuProvider = new OshiGpuProvider();
        var serviceProvider = new ServiceProvider(runner);
        var telemetry = new TelemetryService(
                TelemetryService.Providers.of(
                        new OshiCpuProvider(),
                        new OshiMemoryProvider(),
                        gpuProvider,
                        diskProvider,
                        serviceProvider,
                        new OshiHostProvider(),
                        new LinuxNetworkProvider(hostRoot)),
                viewerPresence);
        var dashboard = new DashboardPage(telemetry, options.shared());
        var containers = new ContainerPage(
                new DockerContainerProvider(configuredDockerSocket(hostRoot, System.getenv("THYME_DOCKER_SOCKET"))),
                ContainerIconCache.defaultCache(),
                viewerPresence,
                options.readOnly());
        var uiContext = new UiContext(options.touch(), seq -> {
            System.out.print(seq);
            System.out.flush();
        });
        var shellOptions = new Shell.Options(
                !options.shared(),
                viewerPresence,
                background -> {
                    telemetry.triggerImmediateHeavyRefresh(background);
                    containers.onViewerAttached();
                },
                uiContext);
        new Shell(new PageRegistry(List.of(
                new PageRegistry.Entry("overview", dashboard),
                new PageRegistry.Entry("containers", containers))), shellOptions).run();
    }

    static Path configuredHostRoot(String hostRootValue) throws IOException {
        // If the environment variable is missing, fall back to the real filesystem root ("/")
        // which always contains the host's "proc" and "sys" directories. This preserves the
        // original behaviour when the server was started via the wrapper scripts that
        // exported THYME_HOST_ROOT=$(pwd).
        if (hostRootValue == null || hostRootValue.isBlank())
            hostRootValue = "/";
        Path hostRoot = Path.of(hostRootValue).toAbsolutePath().normalize();
        Path proc = hostRoot.resolve("proc");
        Path sys = hostRoot.resolve("sys");
        // Verify that the required proc and sys directories are present.
        if (!Files.isDirectory(proc)
                || !Files.isDirectory(sys)
                || !Files.isDirectory(Path.of("/sys")))
            throw new IOException("THYME_HOST_ROOT does not expose the host's proc and sys: " + hostRoot);
        return hostRoot;
    }

    static Path configuredDockerSocket(Path hostRoot, String dockerSocketValue) {
        if (dockerSocketValue != null && !dockerSocketValue.isBlank())
            return Path.of(dockerSocketValue.trim()).toAbsolutePath().normalize();
        return hostRoot.resolve("var/run/docker.sock");
    }

    record LaunchOptions(boolean shared, Path viewerFile, boolean readOnly, boolean touch) {
    }

    static LaunchOptions parseLaunchOptions(String[] args, Function<String, String> env) {
        boolean shared = isTruthyEnv(env.apply("THYME_SHARED"));
        boolean readOnly = isTruthyEnv(env.apply("THYME_READ_ONLY"));
        boolean touch = isTruthyEnv(env.apply("THYME_TOUCH"));
        String envViewerFile = env.apply("THYME_VIEWER_FILE");
        Path viewerFile = envViewerFile == null || envViewerFile.isBlank()
                ? null
                : Path.of(envViewerFile.trim());

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--shared".equals(arg)) {
                shared = true;
            } else if ("--read-only".equals(arg)) {
                readOnly = true;
            } else if ("--touch".equals(arg)) {
                touch = true;
            } else if ("--viewer-file".equals(arg)) {
                if (i + 1 >= args.length || args[i + 1] == null || args[i + 1].isBlank()) {
                    throw new IllegalArgumentException("Missing value for --viewer-file");
                }
                i++;
                viewerFile = Path.of(args[i].trim());
            } else if (arg != null && arg.startsWith("--viewer-file=")) {
                String value = arg.substring("--viewer-file=".length());
                if (value.isBlank()) {
                    throw new IllegalArgumentException("Missing value for --viewer-file");
                }
                viewerFile = Path.of(value.trim());
            } else {
                throw new IllegalArgumentException("Unknown argument: " + arg);
            }
        }
        return new LaunchOptions(shared, viewerFile, readOnly, touch);
    }

    private static boolean isTruthyEnv(String value) {
        if (value == null) {
            return false;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return "1".equals(normalized) || "true".equals(normalized) || "yes".equals(normalized);
    }
}
