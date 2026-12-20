import com.google.common.eventbus.Subscribe;
import forge.GuiDesktop;
import forge.ai.LobbyPlayerAi;
import forge.deck.Deck;
import forge.deck.io.DeckSerializer;
import forge.game.Game;
import forge.game.GameLogEntry;
import forge.game.GameLogEntryType;
import forge.game.GameOutcome;
import forge.game.GameRules;
import forge.game.GameType;
import forge.game.Match;
import forge.game.card.Card;
import forge.game.event.GameEvent;
import forge.game.event.GameEventCardChangeZone;
import forge.game.event.GameEventGameOutcome;
import forge.game.event.GameEventPlayerDamaged;
import forge.game.event.GameEventTurnBegan;
import forge.game.event.GameEventTurnEnded;
import forge.game.player.GameLossReason;
import forge.game.player.Player;
import forge.game.player.PlayerOutcome;
import forge.game.player.RegisteredPlayer;
import forge.game.zone.ZoneType;
import forge.game.zone.ZoneView;
import forge.gui.GuiBase;
import forge.model.FModel;
import forge.util.MyRandom;
import forge.view.TimeLimitedCodeBlock;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class CommanderStats {
    private static final Path LOG_DIRECTORY = Path.of("docs/Analytics/POC");
    private static final List<String> PRECONS = List.of(
            "Heavenly Inferno [COM] [2011].dck", "Devour for Power [COM] [2011].dck",
            "Political Puppets [COM] [2011].dck", "Counterpunch [COM] [2011].dck");

    public static void main(String[] args) throws Exception {
        if (args.length != 2 && args.length != 6) {
            System.err.println("Usage: CommanderStats.java <assets-dir> <seed> [deck1.dck deck2.dck deck3.dck deck4.dck]");
            System.exit(2);
        }
        Path assets = Path.of(args[0]).toAbsolutePath();
        long seed = Long.parseLong(args[1]);
        if (!Files.isDirectory(LOG_DIRECTORY)) {
            throw new IllegalStateException("Run from the Forge repository root to export the game log.");
        }
        List<Path> deckPaths = args.length == 2
                ? PRECONS.stream().map(assets.resolve("res/quest/commanderprecons")::resolve).toList()
                : List.of(Path.of(args[2]), Path.of(args[3]), Path.of(args[4]), Path.of(args[5]));

        long setupStarted = System.nanoTime();
        // Forge's desktop resource adapter is also used by its headless CLI.
        GuiBase.setInterface(new GuiDesktop() {
            @Override
            public String getAssetsDir() {
                return assets + File.separator;
            }
        });
        FModel.initialize(null, null);
        List<RegisteredPlayer> seats = new ArrayList<>();
        for (Path path : deckPaths) {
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
        Match match = new Match(rules, seats, "Commander stats POC");
        MyRandom.setRandom(new Random(seed));
        Game game = match.createGame();
        game.setNoGUIUser();
        Collector collector = new Collector(game);
        game.subscribeToEvents(collector);
        long simulationStarted = System.nanoTime();
        try {
            TimeLimitedCodeBlock.runWithTimeout(() -> match.startGame(game), 120, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            System.err.println("Simulation timed out after " + elapsedSeconds(System.nanoTime() - simulationStarted) + ".");
            System.exit(124);
        }
        long simulationNanos = System.nanoTime() - simulationStarted;
        long setupNanos = simulationStarted - setupStarted;
        collector.print(seed, deckPaths, game.getOutcome());
        String timing = "Simulation " + elapsedSeconds(simulationNanos) + " · Forge setup " + elapsedSeconds(setupNanos);
        System.out.println(timing);
        System.out.println("Game log: " + collector.exportLog(seed, deckPaths, timing).toAbsolutePath());
    }

    private static String elapsedSeconds(long nanos) {
        return String.format(Locale.ROOT, "%.3f s", nanos / 1_000_000_000.0);
    }

    public static final class Collector {
        private final Game game;
        private final Map<Integer, SeatStats> seats = new LinkedHashMap<>();
        private final List<TurnLog> turns = new ArrayList<>();
        private TurnLog currentTurn;
        private Integer startingSeat;
        private int lastCleanupTurn;

        Collector(Game game) {
            this.game = game;
            for (Player player : game.getRegisteredPlayers()) {
                seats.put(player.getId(), new SeatStats(seats.size() + 1, player));
            }
        }

        @Subscribe
        public void observe(GameEvent event) {
            int turn = game.getPhaseHandler().getTurn();
            if (event instanceof GameEventTurnBegan began) {
                int activeSeat = seats.get(began.turnOwner().getId()).number;
                if (startingSeat == null) {
                    startingSeat = activeSeat;
                }
                currentTurn = new TurnLog(began.turnNumber(), activeSeat, snapshotSeats());
                turns.add(currentTurn);
            }
            if (event instanceof GameEventTurnEnded && turn > lastCleanupTurn) {
                // Cleanup has moved the in-play draw counts into the last-turn counters.
                for (SeatStats seat : seats.values()) {
                    seat.draws += seat.player.getNumDrawnLastTurn();
                }
                lastCleanupTurn = turn;
            }
            if (currentTurn != null) {
                if (event instanceof GameEventTurnEnded || event instanceof GameEventGameOutcome) {
                    currentTurn.closingSeats = snapshotSeats();
                    currentTurn.draws = seats.values().stream().map(seat -> seat.player.getNumDrawnThisTurn()
                            + (lastCleanupTurn == turn ? seat.player.getNumDrawnLastTurn() : 0)).toList();
                }
                if (event instanceof GameEventCardChangeZone move && move.card() != null) {
                    recordHandMove(move, move.from(), move.to(), "left", "for");
                    recordHandMove(move, move.to(), move.from(), "entered", "from");
                }
            }
            if (event instanceof GameEventPlayerDamaged damage) {
                SeatStats target = seats.get(damage.target().getId());
                target.damageTaken += damage.amount();
                var controller = damage.source() == null ? null : damage.source().getController();
                SeatStats source = controller == null ? null : seats.get(controller.getId());
                if (source != null && source != target) {
                    source.damageDealt += damage.amount();
                }
            }
            for (SeatStats seat : seats.values()) {
                PlayerOutcome outcome = seat.player.getOutcome();
                if (seat.lossTurn == null && outcome != null && seat.player.hasLost()
                        && outcome.lossState != GameLossReason.IntentionalDraw) {
                    seat.lossTurn = turn;
                    if (currentTurn != null) {
                        currentTurn.eliminations.add("Seat " + seat.number + " lost (" + outcome.lossState + ").");
                    }
                }
            }
        }

        private void recordHandMove(GameEventCardChangeZone move, ZoneView hand, ZoneView other,
                                    String direction, String preposition) {
            if (hand == null || hand.zoneType() != ZoneType.Hand || hand.player() == null) {
                return;
            }
            SeatStats seat = seats.get(hand.player().getId());
            if (seat != null) {
                String zone = other == null ? "an unspecified zone" : other.zoneType().toString();
                currentTurn.handChanges.add(move.card().getName() + " " + direction + " seat " + seat.number
                        + "’s hand " + preposition + " " + zone + ".");
            }
        }

        private List<SeatSnapshot> snapshotSeats() {
            var battlefield = game.getCardsIn(ZoneType.Battlefield);
            return seats.values().stream().map(seat -> {
                Player player = seat.player;
                if (game.getLostPlayers().contains(player)) {
                    return new SeatSnapshot(player.getLife(), "Eliminated", List.of(), null);
                }
                List<String> hand = player.getCardsIn(ZoneType.Hand).stream().map(Card::getName).toList();
                String handText = hand.isEmpty() ? "Empty" : hand.size() + " — " + String.join(" · ", hand);
                List<Integer> zones = List.of(hand.size(), player.getCardsIn(ZoneType.Library).size(),
                        player.getCardsIn(ZoneType.Graveyard).size(), player.getCardsIn(ZoneType.Exile).size(),
                        player.getCardsIn(ZoneType.Command).size());
                List<Card> board = battlefield.stream().filter(card -> player.equals(card.getController())).toList();
                BattlefieldSnapshot permanents = new BattlefieldSnapshot(board.stream().filter(Card::isLand).count(),
                        board.stream().filter(Card::isCreature)
                                .map(card -> card.getName() + " (" + card.getNetPower() + ")").toList(),
                        board.stream().filter(card -> !card.isCreature() && !card.isLand())
                                .map(Card::getName).toList());
                return new SeatSnapshot(player.getLife(), handText, zones, permanents);
            }).toList();
        }

        Path exportLog(long seed, List<Path> deckPaths, String timing) throws IOException {
            GameOutcome outcome = game.getOutcome();
            StringBuilder log = new StringBuilder("# Commander game log\n\n");
            log.append("Seed **").append(seed).append("** · ").append(outcome.getLastTurnNumber())
                    .append(" game turns · ").append(outcome.getWinCondition()).append("\n\n");
            log.append(timing).append("\n\n");
            RegisteredPlayer winner = outcome.getWinningPlayer();
            for (SeatStats seat : seats.values()) {
                log.append("- **Seat ").append(seat.number).append("** — ")
                        .append(markdown(deckPaths.get(seat.number - 1).getFileName().toString()));
                if (seat.player.getRegisteredPlayer().equals(winner)) {
                    log.append(" (winner)");
                }
                log.append('\n');
            }
            log.append("\nHands show private cards for analysis. The action lists include choices and consequences "
                    + "that Forge recorded, such as casts, targets and combat. AI reasoning and routine passes "
                    + "are not captured. Life and card-zone counts read **start → end**. Battlefield snapshots follow current control. "
                    + "The number after each creature name is its current power. A dash means the seat has left the game "
                    + "or the snapshot is unavailable. Expand **Full Forge log** for all native entries.\n");

            // The native TURN entry marks the same boundary as GameEventTurnBegan.
            List<GameLogEntry> entries = game.getGameLog().getAllEntries();
            long loggedTurns = entries.stream().filter(entry -> entry.type() == GameLogEntryType.TURN).count();
            if (loggedTurns != turns.size()) {
                log.append("\nTurn markers differ between the event trace and the native log. "
                        + "The native entries are shown together below.\n");
                for (TurnLog turn : turns) {
                    appendSection(log, turn, List.of());
                }
                log.append("\n## Native Forge log\n\n");
                for (GameLogEntry entry : entries) {
                    appendEntry(log, entry);
                }
                return writeLog(seed, log);
            }
            List<GameLogEntry> section = new ArrayList<>();
            int nextTurn = 0;
            for (GameLogEntry entry : entries) {
                if (entry.type() == GameLogEntryType.TURN) {
                    appendSection(log, nextTurn == 0 ? null : turns.get(nextTurn - 1), section);
                    section.clear();
                    nextTurn++;
                }
                section.add(entry);
            }
            appendSection(log, nextTurn == 0 ? null : turns.get(nextTurn - 1), section);
            return writeLog(seed, log);
        }

        private static Path writeLog(long seed, StringBuilder log) throws IOException {
            String timestamp = Instant.now().toString().replace(':', '-');
            Path output = LOG_DIRECTORY.resolve("game-log-seed-" + seed + "-" + timestamp + ".md");
            Files.writeString(output, log, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            return output;
        }

        private void appendSection(StringBuilder log, TurnLog turn, List<GameLogEntry> entries) {
            if (turn == null) {
                log.append("\n## Setup and mulligans\n");
            } else {
                log.append("\n## Turn ").append(turn.number).append(" — Seat ").append(turn.activeSeat).append('\n');
                appendSnapshots(log, turn);
            }
            log.append("\n### Actions and outcomes\n\n");
            List<GameLogEntry> actions = entries.stream().filter(entry -> switch (entry.type()) {
                case PHASE, MANA, TURN, GAME_OUTCOME, MATCH_RESULTS -> false;
                default -> !entry.message().isBlank();
            }).toList();
            if (actions.isEmpty() && (turn == null || turn.eliminations.isEmpty())) {
                log.append("No actions recorded.\n");
            }
            for (GameLogEntry action : actions) {
                appendEntry(log, action);
            }
            if (turn != null) {
                for (String elimination : turn.eliminations) {
                    log.append("- **Elimination** — ").append(markdown(elimination)).append('\n');
                }
                if (!turn.handChanges.isEmpty()) {
                    log.append("\n### Hand changes\n\n");
                    for (String change : turn.handChanges) {
                        log.append("- ").append(markdown(change)).append('\n');
                    }
                }
            }
            log.append("\n<details>\n<summary>Full Forge log</summary>\n\n");
            for (GameLogEntry entry : entries) {
                appendEntry(log, entry);
            }
            log.append("\n</details>\n");
        }

        private static void appendSnapshots(StringBuilder log, TurnLog turn) {
            log.append("\n### Life and cards\n\n"
                    + "| Seat | Life | Drawn this turn | Hand | Library | Graveyard | Exile | Command objects |\n"
                    + "| --- | --- | --- | --- | --- | --- | --- | --- |\n");
            for (int i = 0; i < turn.openingSeats.size(); i++) {
                SeatSnapshot opening = turn.openingSeats.get(i);
                SeatSnapshot closing = turn.closingSeats == null ? null : turn.closingSeats.get(i);
                log.append("| ").append(i + 1).append(" | ")
                        .append(change(opening.life(), closing == null ? null : closing.life())).append(" | ")
                        .append(turn.draws == null ? "—" : turn.draws.get(i));
                appendCounts(log, opening.zones(), closing == null ? List.of() : closing.zones(), 5);
            }
            log.append("\n### Battlefield\n\n"
                    + "| Seat | Snapshot | Lands | Creatures (power) | Other permanents |\n"
                    + "| --- | --- | ---: | --- | --- |\n");
            for (int i = 0; i < turn.openingSeats.size(); i++) {
                SeatSnapshot opening = turn.openingSeats.get(i);
                SeatSnapshot closing = turn.closingSeats == null ? null : turn.closingSeats.get(i);
                appendBattlefield(log, i + 1, "Start", opening.board());
                appendBattlefield(log, i + 1, "End", closing == null ? null : closing.board());
            }
            log.append("\n### Hands\n\n| Seat | Start of turn | End of turn or game |\n| --- | --- | --- |\n");
            for (int i = 0; i < turn.openingSeats.size(); i++) {
                String closing = turn.closingSeats == null ? "Unavailable" : turn.closingSeats.get(i).hand();
                log.append("| ").append(i + 1).append(" | ").append(markdown(turn.openingSeats.get(i).hand()))
                        .append(" | ").append(markdown(closing)).append(" |\n");
            }
        }

        private static void appendBattlefield(StringBuilder log, int seat, String boundary, BattlefieldSnapshot board) {
            log.append("| ").append(seat).append(" | ").append(boundary).append(" | ");
            if (board == null) {
                log.append("— | — | — |\n");
                return;
            }
            log.append(board.lands()).append(" | ").append(permanentNames(board.creatures()))
                    .append(" | ").append(permanentNames(board.otherPermanents())).append(" |\n");
        }

        private static String permanentNames(List<String> names) {
            return names.isEmpty() ? "None" : markdown(String.join(" · ", names));
        }

        private static void appendCounts(StringBuilder log, List<? extends Number> start,
                                         List<? extends Number> end, int columns) {
            for (int i = 0; i < columns; i++) {
                log.append(" | ").append(change(start.isEmpty() ? null : start.get(i), end.isEmpty() ? null : end.get(i)));
            }
            log.append(" |\n");
        }

        private static String change(Number start, Number end) {
            return (start == null ? "—" : start.toString()) + " → " + (end == null ? "—" : end.toString());
        }

        private static void appendEntry(StringBuilder log, GameLogEntry entry) {
            log.append("- **").append(entry.type().getCaption()).append("** — ")
                    .append(markdown(entry.message())).append('\n');
        }

        private static String markdown(String text) {
            return text.replace("&", "&amp;")
                    .replace("<", "&lt;").replace(">", "&gt;").replace("|", "&#124;")
                    .replace("`", "&#96;").replace("*", "&#42;").replace("_", "&#95;")
                    .replace("[", "&#91;").replace("]", "&#93;").replaceAll("\\R+", " / ");
        }

        void print(long seed, List<Path> deckPaths, GameOutcome outcome) {
            System.out.printf("%nSeed %d | Starting seat %s | Total game turns %d | Outcome %s%n",
                    seed, startingSeat, outcome.getLastTurnNumber(), outcome.getWinCondition());
            RegisteredPlayer winner = outcome.getWinningPlayer();
            if (winner != null) {
                for (SeatStats seat : seats.values()) {
                    if (seat.player.getRegisteredPlayer().equals(winner)) {
                        System.out.printf("Winning seat %d took %d turns of its own%n",
                                seat.number, seat.player.getStats().getTurnsPlayed());
                        break;
                    }
                }
            }
            for (SeatStats seat : seats.values()) {
                System.out.printf("Seat %d — %s%n", seat.number, deckPaths.get(seat.number - 1).getFileName());
            }
            System.out.println("seat\tresult\tdraws\tdamage_dealt\tdamage_taken\tloss_game_turn\tmulligans\town_turns\textra_turns");
            for (SeatStats seat : seats.values()) {
                Player player = seat.player;
                boolean won = outcome.isWinner(player.getRegisteredPlayer());
                String result = won ? "win" : seat.lossTurn != null ? "loss" : "draw";
                System.out.printf("%d\t%s\t%d\t%d\t%d\t%s\t%d\t%d\t%d%n", seat.number, result,
                        seat.draws + player.getNumDrawnThisTurn(), seat.damageDealt, seat.damageTaken,
                        seat.lossTurn == null ? "-" : seat.lossTurn.toString(),
                        player.getStats().getMulliganCount(), player.getStats().getTurnsPlayed(),
                        player.getStats().getExtraTurnsPlayed());
            }
        }
    }

    private record BattlefieldSnapshot(long lands, List<String> creatures, List<String> otherPermanents) {}

    private record SeatSnapshot(int life, String hand, List<Integer> zones, BattlefieldSnapshot board) {}

    private static final class TurnLog {
        final int number;
        final int activeSeat;
        final List<SeatSnapshot> openingSeats;
        final List<String> handChanges = new ArrayList<>();
        final List<String> eliminations = new ArrayList<>();
        List<SeatSnapshot> closingSeats;
        List<Integer> draws;

        TurnLog(int number, int activeSeat, List<SeatSnapshot> openingSeats) {
            this.number = number;
            this.activeSeat = activeSeat;
            this.openingSeats = openingSeats;
        }
    }

    private static final class SeatStats {
        final int number;
        final Player player;
        int draws;
        int damageDealt;
        int damageTaken;
        Integer lossTurn;

        SeatStats(int number, Player player) {
            this.number = number;
            this.player = player;
        }
    }
}
