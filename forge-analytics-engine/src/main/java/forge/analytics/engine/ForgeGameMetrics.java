package forge.analytics.engine;

import com.google.common.eventbus.Subscribe;
import forge.analytics.metrics.GameResult;
import forge.game.Game;
import forge.game.GameLogEntry;
import forge.game.GameLogEntryType;
import forge.game.GameOutcome;
import forge.game.event.GameEvent;
import forge.game.event.GameEventGameRestarted;
import forge.game.event.GameEventGameStarted;
import forge.game.event.GameEventLandPlayed;
import forge.game.event.GameEventPlayerDamaged;
import forge.game.event.GameEventSnapshotRestored;
import forge.game.event.GameEventTurnBegan;
import forge.game.event.GameEventTurnEnded;
import forge.game.player.GameLossReason;
import forge.game.player.Player;
import forge.game.player.PlayerView;
import forge.game.player.RegisteredPlayer;
import forge.game.zone.ZoneType;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reads the live game's events and counters. It never submits an action to the engine. */
public final class ForgeGameMetrics {
    private final Game game;
    private final Map<Integer, Seat> seats = new LinkedHashMap<>();
    private final Set<String> incompleteReasons = new LinkedHashSet<>();
    private final List<GameResult.TurnState> turnStates = new ArrayList<>();
    private final List<TurnLogEntry> turnLog = new ArrayList<>();
    private final List<Player> players;
    private final TurnActivityCollector activity;
    private Seat activeSeat;
    private int activeGameTurn;
    private Integer startingSeat;
    private boolean cleanupEventSeen;
    private RuntimeException eventFailure;

    ForgeGameMetrics(Game game, List<ForgeCommander.SeatMetadata> metadata) {
        this.game = game;
        players = List.copyOf(game.getRegisteredPlayers());
        activity = new TurnActivityCollector(game, players);
        for (Player player : players) {
            int index = seats.size();
            seats.put(player.getId(), new Seat(index + 1, player, metadata.get(index)));
        }
    }

    @Subscribe
    public void observe(GameEvent event) {
        if (eventFailure != null) {
            return;
        }
        try {
            collect(event);
        } catch (RuntimeException failure) {
            // Guava logs subscriber exceptions and lets the game continue. Reject the partial metrics at export.
            eventFailure = failure;
        }
    }

    private void collect(GameEvent event) {
        activity.observe(event);
        // Forge publishes TurnBegan before the new turn's actions. A loss first visible there
        // happened before that boundary, even if removing the seat emitted no event of its own.
        int observedLossTurn = activeGameTurn;
        if (event instanceof GameEventGameRestarted) {
            incompleteReasons.add("game_restarted");
        } else if (event instanceof GameEventSnapshotRestored) {
            incompleteReasons.add("snapshot_restored");
        }
        if (event instanceof GameEventGameRestarted || event instanceof GameEventSnapshotRestored) {
            int size = game.getGameLog().size();
            turnLog.removeIf(entry -> entry.logPosition() >= size);
            // The restored timeline need not continue the previously observed turn.
            cleanupEventSeen = false;
        }
        if (event instanceof GameEventGameStarted started && startingSeat == null) {
            startingSeat = seat(started.firstTurn()).number;
        }
        if (event instanceof GameEventTurnBegan began) {
            if (activeSeat != null && incompleteReasons.isEmpty()) {
                completeTurn();
            }
            List<GameResult.SeatState> state = TurnSnapshot.capture(players);
            String snapshot = TurnSnapshot.format(state, players);
            if (incompleteReasons.isEmpty()) {
                turnStates.add(new GameResult.TurnState(began.turnNumber(), seat(began.turnOwner()).number,
                        "START", activeSeat == null ? null : activeGameTurn, state));
            }
            List<GameLogEntry> entries = game.getGameLog().getAllEntries();
            int position = entries.size();
            if (activeSeat != null && cleanupEventSeen) {
                // The normal log writes the new turn header before this subscriber runs.
                int endPosition = position;
                if (!entries.isEmpty() && entries.get(position - 1).type() == GameLogEntryType.TURN) {
                    endPosition--;
                }
                turnLog.add(new TurnLogEntry(endPosition, turnLabel("End", activeGameTurn, activeSeat) + snapshot));
            }
            cleanupEventSeen = false;
            activeSeat = seat(began.turnOwner());
            turnLog.add(new TurnLogEntry(position, turnLabel("Start", began.turnNumber(), activeSeat)
                    + " • before turn actions" + snapshot));
            activeGameTurn = began.turnNumber();
        } else if (event instanceof GameEventTurnEnded) {
            cleanupEventSeen = true;
        } else if (event instanceof GameEventLandPlayed land) {
            Seat player = seat(land.player());
            player.landsPlayed++;
            if (player == activeSeat) {
                player.playedLandThisTurn = true;
            }
        } else if (event instanceof GameEventPlayerDamaged damage) {
            Seat target = seat(damage.target());
            PlayerView controller = damage.source() == null ? null : damage.source().getController();
            Seat source = controller == null ? null : seats.get(controller.getId());
            target.damageTaken += damage.amount();
            if (source != null && source != target) {
                source.damageDealt += damage.amount();
            }
        }

        for (Seat seat : seats.values()) {
            if (seat.lossTurn == null && seat.player.hasLost()
                    && seat.player.getOutcome().lossState != GameLossReason.IntentionalDraw) {
                seat.lossTurn = observedLossTurn;
            }
        }
    }

    private Seat seat(PlayerView player) {
        Seat seat = seats.get(player.getId());
        if (seat == null) {
            throw new IllegalStateException("Event references a player outside this game: " + player.getId());
        }
        return seat;
    }

    private void completeTurn() {
        // The next turn boundary is reached after all cleanup passes. Repeated cleanup events are not counted.
        for (Seat seat : seats.values()) {
            seat.draws += seat.player.getNumDrawnLastTurn();
        }
        if (!activeSeat.player.hasLost()) {
            activeSeat.completedOwnTurns++;
            if (!activeSeat.playedLandThisTurn) {
                activeSeat.ownTurnsWithoutLandPlay++;
            }
            if (activeSeat.player.getCardsIn(ZoneType.Hand).isEmpty()) {
                activeSeat.ownTurnsEndingWithEmptyHand++;
            }
        }
        activeSeat.playedLandThisTurn = false;
    }

    GameResult result(long seed, int focusSeat, String version, Path assets, long elapsedMillis, AiSearchMode searchMode) {
        if (eventFailure != null) {
            throw new IllegalStateException("A game event could not be collected", eventFailure);
        }
        GameOutcome outcome = game.getOutcome();
        if (outcome == null) {
            throw new IllegalStateException("Forge returned without a game outcome");
        }
        List<String> reasons = new ArrayList<>(incompleteReasons);
        boolean reliable = reasons.isEmpty();
        // The cleanup event alone cannot tell us whether Forge rolled over the final turn's draw counters.
        boolean drawCountReliable = reliable && !cleanupEventSeen;
        if (reliable && !drawCountReliable) {
            reasons.add("game_ended_after_cleanup_event");
        }
        Integer winner = null;
        List<GameResult.SeatResult> results = new ArrayList<>();
        for (Seat seat : seats.values()) {
            Player player = seat.player;
            RegisteredPlayer registration = player.getRegisteredPlayer();
            boolean won = outcome.isWinner(registration);
            if (won) {
                winner = seat.number;
            }
            GameLossReason loss = player.hasLost() ? player.getOutcome().lossState : null;
            String lossReason = loss == null || loss == GameLossReason.IntentionalDraw ? null : loss.name();
            results.add(new GameResult.SeatResult(seat.number, seat.metadata.deck(), seat.metadata.aiProfile(),
                    seat.metadata.aiProfileSha256(), won, lossReason,
                    reliable ? seat.lossTurn : null, player.getStats().getMulliganCount(),
                    reliable ? player.getStats().getTurnsPlayed() : null,
                    reliable ? player.getStats().getExtraTurnsPlayed() : null,
                    drawCountReliable ? seat.draws + player.getNumDrawnThisTurn() : null,
                    reliable ? seat.damageDealt : null, reliable ? seat.damageTaken : null,
                    reliable ? seat.landsPlayed : null, reliable ? seat.completedOwnTurns : null,
                    reliable ? seat.ownTurnsWithoutLandPlay : null,
                    reliable ? seat.ownTurnsEndingWithEmptyHand : null,
                    registration.getCommanders().stream().map(forge.item.PaperCard::getName).toList()));
        }
        List<GameResult.SeatState> finalState = activeSeat == null ? List.of() : TurnSnapshot.capture(players);
        List<GameResult.TurnState> states = new ArrayList<>();
        if (reliable) {
            states.addAll(turnStates);
            if (activeSeat != null) {
                states.add(new GameResult.TurnState(activeGameTurn, activeSeat.number, "GAME_END", null, finalState));
            }
        }
        List<String> gameLog = gameLog(finalState);
        return new GameResult(GameResult.CURRENT_SCHEMA_VERSION, seed, focusSeat, version, System.getProperty("java.version"), assets.toString(),
                startingSeat, outcome.getWinCondition().name(), outcome.isDraw(), winner, outcome.getLastTurnNumber(),
                elapsedMillis, reasons, results, gameLog, searchMode.option(), reliable ? activity.result(cleanupEventSeen) : List.of(),
                reliable ? activity.casts() : List.of(), reliable ? activity.entries() : List.of(),
                reliable ? activity.exits() : List.of(), reliable ? activity.playerDamage() : List.of(),
                reliable ? activity.attacks() : List.of(), reliable ? activity.triggerResolutions() : List.of(), reliable ? activity.manaProduction() : List.of(), states);
    }

    private List<String> gameLog(List<GameResult.SeatState> finalState) {
        List<GameLogEntry> entries = game.getGameLog().getAllEntries();
        List<String> combined = new ArrayList<>(entries.size() + turnLog.size() + 1);
        int index = 0;
        for (TurnLogEntry snapshot : turnLog) {
            while (index < snapshot.logPosition() && index < entries.size()) {
                combined.add(entries.get(index++).toString());
            }
            combined.add(snapshot.text());
        }
        while (index < entries.size()) {
            combined.add(entries.get(index++).toString());
        }
        if (activeSeat != null) {
            combined.add(turnLabel("Game ends on", activeGameTurn, activeSeat) + TurnSnapshot.format(finalState, players));
        }
        return combined;
    }

    private static String turnLabel(String boundary, int turn, Seat seat) {
        return boundary + " turn " + turn + " • Seat " + seat.number + " (" + seat.metadata.deck().name() + ")";
    }

    private record TurnLogEntry(int logPosition, String text) {}

    private static final class Seat {
        final int number;
        final Player player;
        final ForgeCommander.SeatMetadata metadata;
        int draws;
        int damageDealt;
        int damageTaken;
        int landsPlayed;
        Integer lossTurn;
        boolean playedLandThisTurn;
        int completedOwnTurns;
        int ownTurnsWithoutLandPlay;
        int ownTurnsEndingWithEmptyHand;

        Seat(int number, Player player, ForgeCommander.SeatMetadata metadata) {
            this.number = number;
            this.player = player;
            this.metadata = metadata;
        }
    }
}
