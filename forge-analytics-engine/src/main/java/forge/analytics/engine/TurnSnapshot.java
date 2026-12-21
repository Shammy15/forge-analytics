package forge.analytics.engine;

import forge.game.card.Card;
import forge.game.mana.Mana;
import forge.game.player.Player;
import forge.game.zone.ZoneType;

import java.util.ArrayList;
import java.util.List;

final class TurnSnapshot {
    private TurnSnapshot() {}

    static String capture(List<Player> players) {
        StringBuilder snapshot = new StringBuilder();
        for (Player player : players) {
            snapshot.append("\n").append(player).append(" • ").append(player.getLife()).append(" life");
            if (player.hasLost()) {
                snapshot.append(" • eliminated");
            }
            List<String> battlefield = new ArrayList<>();
            List<String> sources = new ArrayList<>();
            for (Card card : player.getCardsIn(ZoneType.Battlefield)) {
                battlefield.add(permanent(card));
                List<String> abilities = card.getManaAbilities().stream()
                        .filter(ability -> !ability.getPayCosts().hasTapCost() || (!card.isTapped() && !card.isSick()))
                        .map(ability -> ability.getDescription().strip())
                        .filter(description -> !description.isEmpty())
                        .distinct()
                        .toList();
                if (!abilities.isEmpty()) {
                    sources.add(card + " [" + String.join(" / ", abilities) + "]");
                }
            }
            List<String> hand = player.getCardsIn(ZoneType.Hand).stream().map(Card::toString).toList();
            List<String> pool = new ArrayList<>();
            for (Mana mana : player.getManaPool()) {
                pool.add(mana + (mana.isRestricted() ? " (restricted)" : ""));
            }
            snapshot.append("\n  Battlefield (").append(battlefield.size()).append("): ").append(join(battlefield))
                    .append("\n  Hand (").append(hand.size()).append("): ").append(join(hand))
                    .append("\n  Mana pool (").append(pool.size()).append("): ").append(join(pool))
                    .append("\n  Potential battlefield mana sources (").append(sources.size()).append("): ").append(join(sources));
        }
        return snapshot.toString();
    }

    private static String permanent(Card card) {
        List<String> details = new ArrayList<>();
        details.add(card.isTapped() ? "tapped" : "untapped");
        if (card.isCreature()) {
            details.add(card.getNetPower() + "/" + card.getNetToughness());
            if (card.isSick()) {
                details.add("summoning sick");
            }
        }
        if (card.getDamage() > 0) {
            details.add(card.getDamage() + " damage marked");
        }
        card.getCounters().entrySet().stream()
                .map(counter -> counter.getCount() + " × " + counter.getElement().getName())
                .sorted()
                .forEach(details::add);
        if (card.getAttachedTo() != null) {
            details.add("attached to " + card.getAttachedTo());
        }
        return card + " [" + String.join(", ", details) + "]";
    }

    private static String join(List<String> items) {
        return items.isEmpty() ? "none" : String.join("; ", items);
    }
}
