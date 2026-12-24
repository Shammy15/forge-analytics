package forge.analytics.engine;

import forge.analytics.metrics.GameResult;
import forge.game.Game;
import forge.game.card.Card;
import forge.game.event.GameEvent;
import forge.game.event.GameEventCardChangeZone;
import forge.game.event.GameEventLandPlayed;
import forge.game.event.GameEventPlayerDamaged;
import forge.game.event.GameEventSpellAbilityCast;
import forge.game.event.GameEventSpellResolved;
import forge.game.event.GameEventTurnBegan;
import forge.game.player.Player;
import forge.game.player.PlayerView;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Counts game events without evaluating the merits of the underlying decisions. */
final class TurnActivityCollector {
    private final Game game;
    private final List<Player> players;
    private final Map<Integer, Integer> seatNumbers = new HashMap<>();
    private final Map<Integer, Integer> opposingActions = new HashMap<>();
    private final List<GameResult.TurnActivity> turns = new ArrayList<>();
    private final List<GameResult.Cast> casts = new ArrayList<>();
    private final List<GameResult.BattlefieldEntry> entries = new ArrayList<>();
    private final List<Counts> counts = new ArrayList<>();
    private int gameTurn;
    private int activeSeat;

    TurnActivityCollector(Game game, List<Player> players) {
        this.game = game;
        this.players = players;
        for (Player player : players) {
            seatNumbers.put(player.getId(), seatNumbers.size() + 1);
            counts.add(new Counts());
        }
    }

    void observe(GameEvent event) {
        if (event instanceof GameEventTurnBegan turn) {
            if (activeSeat != 0) {
                turns.add(snapshot(true, true));
            }
            counts.replaceAll(ignored -> new Counts());
            gameTurn = turn.turnNumber();
            activeSeat = number(turn.turnOwner());
        } else if (activeSeat == 0) {
            return;
        } else if (event instanceof GameEventLandPlayed land) {
            counts.get(number(land.player()) - 1).lands++;
        } else if (event instanceof GameEventPlayerDamaged damage) {
            int target = number(damage.target());
            counts.get(target - 1).damageTaken += damage.amount();
            int source = damage.source() == null ? 0 : number(damage.source().getController());
            if (source != 0 && source != target) {
                counts.get(source - 1).damageDealt += damage.amount();
            }
        } else if (event instanceof GameEventCardChangeZone change && change.card() != null
                && !change.card().getCurrentState().isLand()) {
            boolean enters = change.to() != null && change.to().zoneType() == ZoneType.Battlefield;
            boolean exits = change.from() != null && change.from().zoneType() == ZoneType.Battlefield;
            int seat = number(change.card().getController());
            if (seat != 0 && enters != exits) {
                Counts activity = counts.get(seat - 1);
                if (enters) {
                    activity.entries++;
                    if (change.card().isToken()) {
                        activity.tokens++;
                    }
                    entries.add(new GameResult.BattlefieldEntry(gameTurn, seat, change.card().getId(),
                            change.card().getName(), change.card().isToken()));
                } else {
                    activity.exits++;
                }
            }
        } else if (event instanceof GameEventSpellAbilityCast cast && !game.getStack().isEmpty()) {
            SpellAbility ability = game.getStack().peekAbility();
            if (ability.getId() == cast.sa().getId()) {
                recordCast(ability);
            }
        } else if (event instanceof GameEventSpellResolved resolved) {
            Integer seat = opposingActions.remove(resolved.spell().getId());
            if (seat != null && !resolved.hasFizzled()) {
                counts.get(seat - 1).opposingResolutions++;
            }
        }
    }

    private void recordCast(SpellAbility ability) {
        Player player = ability.getActivatingPlayer();
        int seat = player == null ? 0 : number(player.getView());
        if (seat == 0) {
            return;
        }
        if (ability.getAllTargetChoices().stream().anyMatch(targets ->
                targets.getTargetCards().stream().anyMatch(card -> card.getController().isOpponentOf(player))
                || targets.getTargetSpells().iterator().hasNext()
                    && java.util.stream.StreamSupport.stream(targets.getTargetSpells().spliterator(), false)
                        .anyMatch(spell -> spell.getActivatingPlayer().isOpponentOf(player)))) {
            opposingActions.put(ability.getId(), seat);
        }
        if (ability.isSpell() && !ability.isCopied()) {
            counts.get(seat - 1).spells++;
            Card card = ability.getHostCard();
            casts.add(new GameResult.Cast(gameTurn, seat, card.getId(), ability.getCardState().getName(),
                    card.getCastFrom() == null ? null : card.getCastFrom().getZoneType().name(),
                    card.isCommander(), ability.getCardState().getType().isCreature(), card.getCMC(),
                    ability.getTotalManaSpent(), ability.getAlternativeCost() == null ? null : ability.getAlternativeCost().name()));
        }
    }

    List<GameResult.TurnActivity> result(boolean finalDrawCountUncertain) {
        List<GameResult.TurnActivity> result = new ArrayList<>(turns);
        if (activeSeat != 0) {
            result.add(snapshot(false, !finalDrawCountUncertain));
        }
        return result;
    }

    List<GameResult.Cast> casts() {
        return casts;
    }

    List<GameResult.BattlefieldEntry> entries() {
        return entries;
    }

    private GameResult.TurnActivity snapshot(boolean completed, boolean drawsKnown) {
        List<GameResult.SeatActivity> result = new ArrayList<>();
        for (int index = 0; index < players.size(); index++) {
            Player player = players.get(index);
            Counts c = counts.get(index);
            Integer draws = drawsKnown ? (completed ? player.getNumDrawnLastTurn() : player.getNumDrawnThisTurn()) : null;
            result.add(new GameResult.SeatActivity(index + 1, draws, c.spells, c.lands, c.damageDealt,
                    c.damageTaken, c.entries, c.tokens, c.exits, c.opposingResolutions,
                    completed && !player.hasLost() ? player.getCardsIn(ZoneType.Hand).size() : null));
        }
        return new GameResult.TurnActivity(gameTurn, activeSeat, completed, result);
    }

    private int number(PlayerView player) {
        return player == null ? 0 : seatNumbers.getOrDefault(player.getId(), 0);
    }

    private static final class Counts {
        int spells;
        int lands;
        int damageDealt;
        int damageTaken;
        int entries;
        int tokens;
        int exits;
        int opposingResolutions;
    }
}
