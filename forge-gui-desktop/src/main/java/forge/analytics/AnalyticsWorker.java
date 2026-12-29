package forge.analytics;

import forge.GuiDesktop;
import forge.gui.GuiBase;
import forge.model.FModel;
import forge.util.FileUtil;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class AnalyticsWorker {
    private AnalyticsWorker() {}

    public static void main(String[] args) {
        System.exit(AnalyticsCommand.run(args, AnalyticsWorker::initializeForge,
                Boolean.getBoolean("forge.analytics.recordReplay")));
    }

    public static void initializeForge(Path assets) {
        GuiBase.setUsingAppDirectory(Boolean.getBoolean("forge.analytics.isolatedProfile"));
        GuiBase.setInterface(new GuiDesktop() {
            @Override
            public String getAssetsDir() {
                return assets + File.separator;
            }
        });
        FModel.initialize(null, null);
    }

    static void runWorker(List<String> args) throws IOException, InterruptedException {
        runWorker(args, 5);
    }

    static final class WorkerFailure extends IOException {
        private final int exitCode;

        WorkerFailure(int exitCode, String details) {
            super("Analytics worker exited with code " + exitCode + ".\n" + details);
            this.exitCode = exitCode;
        }

        boolean timedOut() {
            return exitCode == 124;
        }
    }

    static void runWorker(List<String> args, int processMinutes) throws IOException, InterruptedException {
        String classpath = Arrays.stream(System.getProperty("java.class.path").split(Pattern.quote(File.pathSeparator)))
                .map(entry -> Path.of(entry).toAbsolutePath().toString())
                .collect(Collectors.joining(File.pathSeparator));
        Path home = Files.createTempDirectory("forge-commander-analytics-");
        Path log = home.resolve("worker.log");
        try {
            String java = Path.of(System.getProperty("java.home"), "bin",
                    System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
            List<String> command = new ArrayList<>(List.of(java, "-Duser.home=" + home,
                    "-Dforge.analytics.isolatedProfile=true", "-Dforge.analytics.recordReplay=true",
                    "-cp", classpath, AnalyticsWorker.class.getName()));
            command.addAll(args);
            ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
            builder.environment().put("APPDATA", home.toString());
            builder.environment().put("LOCALAPPDATA", home.toString());
            Process worker = builder.start();
            try {
                if (!worker.waitFor(processMinutes, TimeUnit.MINUTES)) {
                    throw new IOException("The analytics worker exceeded its startup and game deadline.");
                }
                if (worker.exitValue() != 0) {
                    String details = Files.readString(log).strip();
                    throw new WorkerFailure(worker.exitValue(), details.substring(Math.max(0, details.length() - 6000)));
                }
            } finally {
                if (worker.isAlive()) {
                    worker.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
                }
            }
        } finally {
            FileUtil.deleteDirectory(home.toFile());
        }
    }
}
