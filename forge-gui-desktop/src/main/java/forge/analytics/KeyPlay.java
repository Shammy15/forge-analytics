package forge.analytics;

import forge.analytics.metrics.GameResult;
import forge.game.GameView;
import forge.game.event.GameEvent;
import forge.game.event.GameEventPlayerDamaged;
import forge.game.event.GameEventSpellAbilityCast;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.function.BiPredicate;

/** One seat's activity during a game turn, including actions on an opponent's turn. */
record KeyPlay(int seat, int turn, Integer drawn, int spells, int damage, boolean won) {
    static final Comparator<KeyPlay> ORDER = Comparator.comparing(KeyPlay::won).reversed()
            .thenComparing(Comparator.comparingInt(KeyPlay::damage).reversed())
            .thenComparing(Comparator.comparingInt(KeyPlay::spells).reversed())
            .thenComparing(Comparator.comparingInt(KeyPlay::drawCount).reversed());

    static List<KeyPlay> collect(GameResult game) {
        List<KeyPlay> plays = new ArrayList<>();
        if (!game.incompleteMetricsReasons().isEmpty()) {
            return plays;
        }
        for (var turn : game.turnActivity()) {
            for (var seat : turn.seats()) {
                boolean won = turn.gameTurn() == game.finalGameTurn()
                        && game.winningSeat() != null && seat.seat() == game.winningSeat();
                if (won || seat.damageDealt() >= 10 || seat.spellsCast() >= 3
                        || seat.cardsDrawn() != null && seat.cardsDrawn() >= 3) {
                    plays.add(new KeyPlay(seat.seat(), turn.gameTurn(), seat.cardsDrawn(),
                            seat.spellsCast(), seat.damageDealt(), won));
                }
            }
        }
        return plays;
    }

    int drawCount() {
        return drawn == null ? 0 : drawn;
    }

    /** Seek to the first recorded event that reaches a milestone on this turn. */
    BiPredicate<GameView, List<GameEvent>> position(GameResult game, boolean snapshots) {
        if (snapshots || won) {
            return (view, events) -> view.getTurn() >= turn;
        }
        Set<Integer> sources = game.playerDamage().stream()
                .filter(hit -> hit.gameTurn() == turn && hit.sourceSeat() == seat)
                .map(GameResult.PlayerDamage::cardId).collect(Collectors.toSet());
        Set<Integer> spellsCast = game.casts().stream()
                .filter(cast -> cast.gameTurn() == turn && cast.seat() == seat)
                .map(GameResult.Cast::cardId).collect(Collectors.toSet());
        return new BiPredicate<>() {
            private int dealt;
            private int cast;

            @Override public boolean test(GameView view, List<GameEvent> events) {
                if (view.getTurn() != turn) {
                    return view.getTurn() > turn;
                }
                var player = view.getPlayers().get(seat - 1);
                for (GameEvent event : events) {
                    if (event instanceof GameEventPlayerDamaged hit && hit.source() != null
                            && sources.contains(hit.source().getId())) {
                        dealt += hit.amount();
                    } else if (event instanceof GameEventSpellAbilityCast spell && spell.sa() != null
                            && spell.sa().isSpell() && spell.sa().getHostCard() != null
                            && spellsCast.contains(spell.sa().getHostCard().getId())) {
                        cast++;
                    }
                }
                return damage >= 10 && dealt >= 10 || spells >= 3 && cast >= 3
                        || drawCount() >= 3 && player.getNumDrawnThisTurn() >= 3;
            }
        };
    }

    String description() {
        List<String> reasons = new ArrayList<>();
        if (won) {
            reasons.add("Game won");
        }
        if (drawCount() >= 3) {
            reasons.add(drawn + " cards drawn");
        }
        if (spells >= 3) {
            reasons.add(spells + " spells cast");
        }
        if (damage >= 10) {
            reasons.add(damage + " damage dealt");
        }
        return String.join("  •  ", reasons);
    }
}
