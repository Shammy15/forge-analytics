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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeoutException;

public final class AnalyticsMain {
    private static final String USAGE = "Usage: forge-analytics <assets-dir> <seed> <focus-seat 1-4> <output.json> "
            + "<deck1.dck> <deck2.dck> <deck3.dck> <deck4.dck> [profile1 profile2 profile3 profile4]";
    private static final Gson JSON = new GsonBuilder().serializeNulls().setPrettyPrinting().create();

    private AnalyticsMain() {}

    public static void main(String[] args) {
        System.setProperty("java.awt.headless", "true");
        if (args.length == 1 && args[0].equals("--help")) {
            System.out.println(USAGE);
            return;
        }
        try {
            run(args);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.err.println(USAGE);
            System.exit(2);
        } catch (TimeoutException e) {
            System.err.println("Commander game exceeded the 120-second deadline.");
            System.exit(124);
        } catch (Exception e) {
            e.printStackTrace(System.err);
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception {
        if (args.length != 8 && args.length != 12) {
            throw new IllegalArgumentException("Supply four decks and either zero or four AI profiles.");
        }
        long seed = Long.parseLong(args[1]);
        int focusSeat = Integer.parseInt(args[2]);
        if (focusSeat < 1 || focusSeat > 4) {
            throw new IllegalArgumentException("Focus seat must be between 1 and 4.");
        }
        Path assets = Path.of(args[0]).toAbsolutePath().normalize();
        Path output = Path.of(args[3]).toAbsolutePath().normalize();
        if (Files.exists(output) || !Files.isDirectory(output.getParent())) {
            throw new IllegalArgumentException("Choose a new output file in an existing directory: " + output);
        }

        List<ForgeCommander.SeatInput> seats = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            seats.add(new ForgeCommander.SeatInput(Path.of(args[4 + i]), args.length == 12 ? args[8 + i] : "Default"));
        }
        GameResult result = new ForgeCommander(assets).play(seed, focusSeat, seats);
        writeResult(output, result);
        System.out.println("Game result written to " + output);
    }

    static void writeResult(Path output, GameResult result) throws IOException {
        try (Writer writer = Files.newBufferedWriter(output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            JSON.toJson(result, writer);
            writer.write('\n');
        }
    }
}
