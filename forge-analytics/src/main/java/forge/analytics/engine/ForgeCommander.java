package forge.analytics.engine;

import forge.GuiDesktop;
import forge.ai.AiProfileUtil;
import forge.ai.LobbyPlayerAi;
import forge.analytics.metrics.GameResult;
import forge.deck.Deck;
import forge.deck.DeckFormat;
import forge.deck.io.DeckSerializer;
import forge.game.Game;
import forge.game.GameRules;
import forge.game.GameType;
import forge.game.Match;
import forge.game.player.RegisteredPlayer;
import forge.gui.GuiBase;
import forge.model.FModel;
import forge.util.BuildInfo;
import forge.util.FileSection;
import forge.util.MyRandom;
import forge.view.TimeLimitedCodeBlock;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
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
        // Forge's console simulation uses this adapter for desktop resources too.
        GuiBase.setInterface(new GuiDesktop() {
            @Override
            public String getAssetsDir() {
                return assets + File.separator;
            }
        });
        FModel.initialize(null, null);
    }

    public GameResult play(long seed, int focusSeat, List<SeatInput> inputs) throws Exception {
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
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(contents)).toString();
            if (text.startsWith("\uFEFF")) {
                text = text.substring(1);
            }
            Deck deck = DeckSerializer.fromSections(FileSection.parseSections(text.lines().toList()));
            String problem = DeckFormat.Commander.getDeckConformanceProblem(deck);
            if (problem != null) {
                throw new IllegalArgumentException("Invalid Commander deck " + path + ": " + problem);
            }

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
        game.setNoGUIUser();
        ForgeGameMetrics metrics = new ForgeGameMetrics(game, metadata);
        game.subscribeToEvents(metrics);

        long started = System.nanoTime();
        TimeLimitedCodeBlock.runWithTimeout(() -> match.startGame(game), 120, TimeUnit.SECONDS);
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        return metrics.result(seed, focusSeat, BuildInfo.getVersionString(), assets, elapsed);
    }

    private static String sha256(byte[] contents) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contents));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
