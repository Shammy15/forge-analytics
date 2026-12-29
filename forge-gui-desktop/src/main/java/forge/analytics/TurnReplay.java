package forge.analytics;

import com.google.common.collect.HashMultiset;
import forge.StaticData;
import forge.ai.LobbyPlayerAi;
import forge.analytics.metrics.GameResult;
import forge.card.CardType;
import forge.card.MagicColor;
import forge.deck.Deck;
import forge.game.Game;
import forge.game.GameRules;
import forge.game.GameType;
import forge.game.Match;
import forge.game.card.CardFactory;
import forge.game.card.CardView;
import forge.game.card.CounterType;
import forge.game.phase.PhaseType;
import forge.game.player.PlayerView;
import forge.game.player.RegisteredPlayer;
import forge.game.zone.ZoneType;
import forge.gamemodes.replay.ReplaySession;
import forge.trackable.TrackableCollection;
import forge.trackable.TrackableProperty;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Older results contain positions at turn boundaries. Convert those views without rerunning the AI. */
final class TurnReplay {
    private final Game game;
    private final GameResult result;
    private final Map<Integer, CardView> cards = new HashMap<>();

    private TurnReplay(GameResult result) {
        this.result = result;
        var players = result.seats().stream().map(seat -> RegisteredPlayer.forCommander(new Deck(seat.deck().name()))
                .setPlayer(new LobbyPlayerAi("Seat " + seat.seat(), null))).toList();
        GameRules rules = new GameRules(GameType.Commander);
        rules.setAppliedVariants(EnumSet.of(GameType.Commander));
        game = new Match(rules, players, "Commander turn snapshots").createGame();
    }

    static Path create(GameResult result) throws IOException {
        TurnReplay replay = new TurnReplay(result);
        Path file = Files.createTempFile("forge-analytics-turns-", ".frp");
        file.toFile().deleteOnExit();
        ReplaySession session = ReplaySession.beginSimulation(replay.game, result.focusSeat(), file.toFile());
        try {
            for (var turn : result.turnStates()) {
                replay.position(turn);
                session.recordPosition();
            }
        } finally {
            session.finish();
        }
        if (session.hasFailed()) {
            Files.deleteIfExists(file);
            throw new IOException("Could not prepare the saved turns for playback.");
        }
        return file;
    }

    private PlayerView player(int seat) {
        return game.getRegisteredPlayers().get(seat - 1).getView();
    }

    private void position(GameResult.TurnState turn) {
        var view = game.getView();
        view.set(TrackableProperty.Turn, turn.gameTurn());
        view.set(TrackableProperty.PlayerTurn, player(turn.activeSeat()));
        boolean last = "GAME_END".equals(turn.boundary());
        view.set(TrackableProperty.Phase, last ? PhaseType.CLEANUP : PhaseType.UNTAP);
        if (last && result.winningSeat() != null) {
            view.set(TrackableProperty.WinningPlayerName, player(result.winningSeat()).getName());
        }
        for (var state : turn.seats()) {
            PlayerView player = player(state.seat());
            player.set(TrackableProperty.Life, state.life());
            Map<Integer, Integer> damage = new HashMap<>();
            state.commanderDamage().forEach(d -> damage.put(d.commanderId(), d.amount()));
            player.set(TrackableProperty.CommanderDamage, damage);
            player.set(TrackableProperty.HasLost, state.eliminated());
            Map<Byte, Integer> mana = new HashMap<>();
            state.manaPool().forEach(m -> mana.merge(MagicColor.fromName(m.symbol()), 1, Integer::sum));
            player.set(TrackableProperty.Mana, mana);
            player.set(TrackableProperty.Hand, zone(state.hand(), player, ZoneType.Hand));
            player.set(TrackableProperty.Graveyard, zone(state.graveyard(), player, ZoneType.Graveyard));
            player.set(TrackableProperty.Command, zone(state.command(), player, ZoneType.Command));
            var board = new TrackableCollection<CardView>();
            for (var permanent : state.battlefield()) {
                CardView card = card(permanent.card(), player, ZoneType.Battlefield);
                card.set(TrackableProperty.Tapped, permanent.tapped());
                card.set(TrackableProperty.Sickness, permanent.summoningSick());
                card.set(TrackableProperty.PhasedOut, permanent.phasedOut());
                card.set(TrackableProperty.Damage, permanent.markedDamage());
                if (permanent.power() != null) {
                    card.getCurrentState().set(TrackableProperty.Power, permanent.power());
                    card.getCurrentState().set(TrackableProperty.Toughness, permanent.toughness());
                }
                var counters = HashMultiset.<CounterType>create();
                permanent.counters().forEach((name, count) -> counters.add(CounterType.getType(name), count));
                card.set(TrackableProperty.Counters, counters);
                board.add(card);
            }
            player.set(TrackableProperty.Battlefield, board);
        }
        for (var state : turn.seats()) {
            for (var permanent : state.battlefield()) {
                CardView card = cards.get(permanent.card().cardId());
                card.set(TrackableProperty.EntityAttachedTo, cards.get(permanent.attachedToId()));
            }
        }
    }

    private TrackableCollection<CardView> zone(List<GameResult.CardState> states, PlayerView player, ZoneType zone) {
        return new TrackableCollection<>(states.stream().map(state -> card(state, player, zone)).toList());
    }

    private CardView card(GameResult.CardState state, PlayerView controller, ZoneType zone) {
        PlayerView owner = state.ownerSeat() == 0 ? controller : player(state.ownerSeat());
        CardView card = cards.computeIfAbsent(state.cardId(), id -> {
            var paper = StaticData.instance().getCommonCards().getCard(state.name());
            if (paper != null && !state.token()) {
                return CardFactory.getCard(paper, game.getPlayer(owner), id, game).getView();
            }
            return new CardView(id, game.getTracker(), state.name());
        });
        card.set(TrackableProperty.Owner, owner);
        card.set(TrackableProperty.Controller, controller);
        card.set(TrackableProperty.Zone, zone);
        card.set(TrackableProperty.IsCommander, state.commander());
        card.set(TrackableProperty.Token, state.token());
        card.getCurrentState().set(TrackableProperty.Type, CardType.parse(state.type(), false));
        return card;
    }
}
