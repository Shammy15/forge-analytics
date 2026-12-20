import forge.GuiDesktop;
import forge.ai.LobbyPlayerAi;
import forge.deck.Deck;
import forge.deck.io.DeckSerializer;
import forge.game.Game;
import forge.game.GameOutcome;
import forge.game.GameRules;
import forge.game.GameType;
import forge.game.Match;
import forge.game.player.RegisteredPlayer;
import forge.gui.GuiBase;
import forge.model.FModel;
import forge.util.MyRandom;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;

public class CommanderGame {
    public static void main(String[] args) {
        if (args.length != 2) {
            System.err.println("Usage: CommanderGame.java <assets-dir> <seed>");
            System.exit(2);
        }
        Path assets = Path.of(args[0]).toAbsolutePath();
        long seed = Long.parseLong(args[1]);
        List<String> deckNames = List.of("Heavenly Inferno", "Devour for Power", "Political Puppets", "Counterpunch");

        // The desktop adapter supplies Forge's resource paths during headless startup.
        GuiBase.setInterface(new GuiDesktop() {
            @Override
            public String getAssetsDir() {
                return assets + File.separator;
            }
        });
        FModel.initialize(null, null);

        Path precons = assets.resolve("res/quest/commanderprecons");
        List<RegisteredPlayer> seats = new ArrayList<>();
        for (String deckName : deckNames) {
            Path path = precons.resolve(deckName + " [COM] [2011].dck");
            Deck deck = DeckSerializer.fromFile(path.toFile());
            if (deck == null || deck.getCommanders().isEmpty()) {
                throw new IllegalArgumentException("Expected a Commander deck at " + path);
            }
            LobbyPlayerAi ai = new LobbyPlayerAi("Seat " + (seats.size() + 1), null);
            ai.setAiProfile("Default");
            seats.add(RegisteredPlayer.forCommander(deck).setPlayer(ai));
        }

        GameRules rules = new GameRules(GameType.Commander);
        rules.setAppliedVariants(EnumSet.of(GameType.Commander));
        Match match = new Match(rules, seats, "Commander POC");
        MyRandom.setRandom(new Random(seed));
        Game game = match.createGame();
        game.setNoGUIUser();
        match.startGame(game);

        GameOutcome result = game.getOutcome();
        RegisteredPlayer winner = result.getWinningPlayer();
        String winnerName = winner == null ? "none" : winner.getPlayer().getName();
        System.out.printf("Seed %d | Total game turns %d | Outcome %s | Winner %s%n",
                seed, result.getLastTurnNumber(), result.getWinCondition(), winnerName);
    }
}
