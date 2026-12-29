package forge.analytics.engine;

import forge.ai.AiProfileUtil;
import forge.ai.LobbyPlayerAi;
import forge.analytics.metrics.GameResult;
import forge.deck.Deck;
import forge.game.Game;
import forge.game.GameRules;
import forge.game.GameType;
import forge.game.Match;
import forge.game.player.RegisteredPlayer;
import forge.gamemodes.replay.ReplaySession;
import forge.util.BuildInfo;
import forge.util.MyRandom;
import forge.util.TimeLimitedCodeBlock;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;

/** Forge-facing entry point for a single headless worker process. */
public final class ForgeCommander {
    public record SeatInput(Path deckFile, String aiProfile) {}

    record SeatMetadata(GameResult.DeckInput deck, String aiProfile, String aiProfileSha256) {}

    private final Path assets;

    public ForgeCommander(Path assets) {
        if (!Files.isDirectory(assets.resolve("res/cardsfolder"))) {
            throw new IllegalArgumentException("Expected a Forge assets directory containing res/cardsfolder: " + assets);
        }
        this.assets = assets;
    }

    public GameResult play(long seed, int focusSeat, List<SeatInput> inputs, AiSearchMode searchMode) throws Exception {
        return play(seed, focusSeat, inputs, searchMode, 120);
    }

    public GameResult play(long seed, int focusSeat, List<SeatInput> inputs, AiSearchMode searchMode,
                           int timeoutSeconds) throws Exception {
        return play(seed, focusSeat, inputs, searchMode, timeoutSeconds, null);
    }

    public GameResult play(long seed, int focusSeat, List<SeatInput> inputs, AiSearchMode searchMode,
                           int timeoutSeconds, Path recording) throws Exception {
        if (inputs.size() != 4 || focusSeat < 1 || focusSeat > 4) {
            throw new IllegalArgumentException("A Commander game requires four seats and a valid focus seat.");
        }
        List<String> profiles = AiProfileUtil.getAvailableProfiles();
        List<RegisteredPlayer> registrations = new ArrayList<>();
        List<SeatMetadata> metadata = new ArrayList<>();
        for (SeatInput input : inputs) {
            String profile = input.aiProfile();
            if (!profiles.contains(profile)) {
                throw new IllegalArgumentException("Unknown AI profile " + profile + ". Available profiles: " + profiles);
            }
            Path path = input.deckFile().toAbsolutePath().normalize();
            byte[] contents = Files.readAllBytes(path);
            Deck deck = CommanderDecks.read(path, contents);

            LobbyPlayerAi ai = new LobbyPlayerAi("Seat " + (registrations.size() + 1), null);
            ai.setAiProfile(profile);
            registrations.add(RegisteredPlayer.forCommander(deck).setPlayer(ai));
            Path profilePath = assets.resolve("res/ai").resolve(profile + ".ai");
            metadata.add(new SeatMetadata(new GameResult.DeckInput(path.toString(), deck.getName(), sha256(contents)),
                    profile, sha256(Files.readAllBytes(profilePath))));
        }

        GameRules rules = new GameRules(GameType.Commander);
        rules.setAppliedVariants(EnumSet.of(GameType.Commander));
        Match match = new Match(rules, registrations, "Commander analytics");
        MyRandom.setRandom(new Random(seed));
        Game game = match.createGame();
        searchMode.configure(game);
        if (recording == null) {
            game.setNoGUIUser();
        }
        ForgeGameMetrics metrics = new ForgeGameMetrics(game, metadata);
        game.subscribeToEvents(metrics);

        long started = System.nanoTime();
        TimeLimitedCodeBlock.runWithTimeout(() -> {
            if (recording == null) {
                match.startGame(game);
                return null;
            }
            ReplaySession replay = ReplaySession.beginSimulation(game, focusSeat, recording.toFile());
            try {
                match.startGame(game);
                replay.finish();
                if (replay.hasFailed()) {
                    Files.deleteIfExists(recording);
                }
            } catch (RuntimeException e) {
                replay.abort();
                throw e;
            }
            return null;
        }, timeoutSeconds, TimeUnit.SECONDS);
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        return metrics.result(seed, focusSeat, BuildInfo.getVersionString(), assets, elapsed, searchMode);
    }

    private static String sha256(byte[] contents) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contents));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
