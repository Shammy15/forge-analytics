package forge.analytics;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import forge.analytics.engine.ForgeCommander;
import forge.analytics.metrics.GameResult;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

public final class AnalyticsCommand {
    private static final String USAGE = """
            Usage: forge-analytics --assets <assets-dir> --seed <number> --output <result.json>
              --target-deck <.dck or .txt> --opponent-deck <.dck or .txt>
              --opponent-deck <.dck or .txt> --opponent-deck <.dck or .txt>
              [--target-seat <1-4>] [--target-profile <name>] [--opponent-profile <name> ...]
              [--ai-search <heuristic or flat-monte-carlo>] [--game-timeout-seconds <1-360>]
            Repeat --opponent-profile three times to set profiles in opponent order.
            Defaults: target seat 1, Default AI for every seat, heuristic search.
            """;
    private static final Gson JSON = new GsonBuilder().serializeNulls().setPrettyPrinting().create();

    private AnalyticsCommand() {}

    public static int run(String[] args, Consumer<Path> initializeForge) {
        return run(args, initializeForge, false);
    }

    public static int run(String[] args, Consumer<Path> initializeForge, boolean record) {
        System.setProperty("java.awt.headless", "true");
        if (args.length == 1 && args[0].equals("--help")) {
            System.out.println(USAGE);
            return 0;
        }
        try {
            play(args, initializeForge, record);
            return 0;
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.err.println(USAGE);
            return 2;
        } catch (TimeoutException e) {
            System.err.println("Commander game exceeded its deadline.");
            return 124;
        } catch (Exception e) {
            e.printStackTrace(System.err);
            return 1;
        }
    }

    public static Path replayPath(Path output) {
        return output.resolveSibling(output.getFileName() + ".frp");
    }

    private static void play(String[] args, Consumer<Path> initializeForge, boolean record) throws Exception {
        GameArguments game = GameArguments.parse(args);
        Path output = game.output();
        if (Files.exists(output) || !Files.isDirectory(output.getParent())) {
            throw new IllegalArgumentException("Choose a new output file in an existing directory: " + output);
        }

        ForgeCommander commander = new ForgeCommander(game.assets());
        initializeForge.accept(game.assets());
        Path recording = record ? Files.createTempFile(output.getParent(), ".replay-", ".tmp") : null;
        try {
            GameResult result = commander.play(game.seed(), game.targetSeat(), game.seats(), game.searchMode(),
                    game.timeoutSeconds(), recording);
            writeResult(output, result);
            if (recording != null && Files.exists(recording)) {
                Files.move(recording, replayPath(output));
            }
        } finally {
            if (recording != null) {
                Files.deleteIfExists(recording);
            }
        }
        System.out.println("Game result written to " + output);
    }

    static void writeResult(Path output, GameResult result) throws IOException {
        try (Writer writer = Files.newBufferedWriter(output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            JSON.toJson(result, writer);
            writer.write('\n');
        }
    }
}
