package forge.analytics;

import forge.analytics.metrics.GameResult;
import forge.localinstance.properties.ForgeConstants;
import forge.util.FileUtil;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Reproduce one saved game in isolation and publish its recording only after checking the result. */
final class ReplayBuilder {
    private ReplayBuilder() {}

    static void build(Path gameFile, GameResult original) throws IOException, InterruptedException {
        Path work = Files.createTempDirectory("forge-analytics-rebuild-");
        try {
            Path output = work.resolve("game.json");
            List<String> args = new ArrayList<>(List.of("--assets", ForgeConstants.ASSETS_DIR,
                    "--seed", Long.toString(original.seed()), "--output", output.toString(),
                    "--target-seat", Integer.toString(original.focusSeat()), "--ai-search", original.aiSearchMode(),
                    "--game-timeout-seconds", "360"));
            for (var seat : original.seats()) {
                String role = seat.seat() == original.focusSeat() ? "--target" : "--opponent";
                Path deck = Path.of(seat.deck().path());
                if (!Files.isRegularFile(deck)) {
                    throw new IOException("Missing deck for seat " + seat.seat() + ". " + deck);
                }
                args.addAll(List.of(role + "-deck", deck.toString(), role + "-profile", seat.aiProfile()));
            }
            AnalyticsWorker.runWorker(args, 8);
            GameResult rebuilt = AnalyticsResultViewer.read(output);
            if (!matches(original, rebuilt)) {
                throw new IOException("The simulation differed from the saved game. Turn snapshots are still available.");
            }
            Path recording = AnalyticsCommand.replayPath(output);
            if (!Files.isRegularFile(recording)) {
                throw new IOException("Forge could not record this game.");
            }
            Files.move(recording, AnalyticsCommand.replayPath(gameFile));
        } finally {
            FileUtil.deleteDirectory(work.toFile());
        }
    }

    static boolean matches(GameResult original, GameResult rebuilt) {
        return original.seed() == rebuilt.seed()
                && original.focusSeat() == rebuilt.focusSeat()
                && Objects.equals(original.aiSearchMode(), rebuilt.aiSearchMode())
                && original.seats().equals(rebuilt.seats())
                && original.turnStates().equals(rebuilt.turnStates())
                && original.turnActivity().equals(rebuilt.turnActivity())
                && original.casts().equals(rebuilt.casts())
                && original.playerDamage().equals(rebuilt.playerDamage())
                && original.attacks().equals(rebuilt.attacks())
                && original.triggerResolutions().equals(rebuilt.triggerResolutions())
                && original.manaProduction().equals(rebuilt.manaProduction())
                && original.battlefieldEntries().equals(rebuilt.battlefieldEntries())
                && original.battlefieldExits().equals(rebuilt.battlefieldExits())
                && Objects.equals(original.winningSeat(), rebuilt.winningSeat())
                && Objects.equals(original.endReason(), rebuilt.endReason())
                && original.finalGameTurn() == rebuilt.finalGameTurn()
                && log(original).equals(log(rebuilt));
    }

    private static List<String> log(GameResult game) {
        return game.gameLog().stream().filter(line -> !line.startsWith("Game Outcome: Match Duration ")).toList();
    }
}
