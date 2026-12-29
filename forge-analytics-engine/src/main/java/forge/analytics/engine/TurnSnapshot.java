package forge.analytics.engine;

import forge.analytics.metrics.GameResult;
import forge.game.card.Card;
import forge.game.mana.Mana;
import forge.game.player.Player;
import forge.game.zone.ZoneType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;

final class TurnSnapshot {
    private TurnSnapshot() {}

    static List<GameResult.SeatState> capture(List<Player> players) {
        List<GameResult.SeatState> states = new ArrayList<>();
        for (int i = 0; i < players.size(); i++) {
            Player player = players.get(i);
            List<GameResult.FloatingMana> pool = new ArrayList<>();
            for (Mana mana : player.getManaPool()) {
                Card source = mana.getSourceCard();
                pool.add(new GameResult.FloatingMana(mana.toString(), mana.isRestricted(),
                        source == null ? null : source.getId(), source != null && source.isToken()));
            }
            List<GameResult.CommanderDamage> damage = new ArrayList<>();
            for (var hit : player.getCommanderDamage()) {
                Card commander = hit.getKey();
                damage.add(new GameResult.CommanderDamage(commander.getId(), commander.getName(),
                        seat(players, commander.getOwner()), hit.getValue()));
            }
            damage.sort(Comparator.comparingInt(GameResult.CommanderDamage::commanderId));
            states.add(new GameResult.SeatState(i + 1, player.getLife(), player.hasLost(),
                    player.getCardsIn(ZoneType.Battlefield).stream().map(card -> permanent(card, players)).toList(),
                    cards(player, ZoneType.Hand, players), cards(player, ZoneType.Graveyard, players),
                    cards(player, ZoneType.Command, players), pool, damage));
        }
        return states;
    }

    static String format(List<GameResult.SeatState> states, List<Player> players) {
        StringBuilder snapshot = new StringBuilder();
        for (var state : states) {
            snapshot.append("\n").append(players.get(state.seat() - 1)).append(" • ").append(state.life()).append(" life");
            if (state.eliminated()) {
                snapshot.append(" • eliminated");
            }
            List<String> battlefield = state.battlefield().stream().map(TurnSnapshot::label).toList();
            List<String> sources = state.battlefield().stream().filter(card -> !card.potentialManaAbilities().isEmpty())
                    .map(card -> label(card.card()) + " [" + String.join(" / ", card.potentialManaAbilities()) + "]").toList();
            List<String> hand = state.hand().stream().map(TurnSnapshot::label).toList();
            List<String> pool = state.manaPool().stream()
                    .map(mana -> mana.symbol() + (mana.restricted() ? " (restricted)" : "")).toList();
            snapshot.append("\n  Battlefield (").append(battlefield.size()).append("): ").append(join(battlefield))
                    .append("\n  Hand (").append(hand.size()).append("): ").append(join(hand))
                    .append("\n  Mana pool (").append(pool.size()).append("): ").append(join(pool))
                    .append("\n  Potential battlefield mana sources (").append(sources.size()).append("): ").append(join(sources));
        }
        return snapshot.toString();
    }

    private static List<GameResult.CardState> cards(Player player, ZoneType zone, List<Player> players) {
        return player.getCardsIn(zone).stream().map(card -> identity(card, players)).toList();
    }

    private static GameResult.CardState identity(Card card, List<Player> players) {
        return new GameResult.CardState(card.getId(), card.getName(), card.getType().toString(),
                card.getManaCost().toString(), card.getCMC(), seat(players, card.getOwner()),
                card.isCommander(), card.isToken(), card.getType().getCoreTypes().stream().map(Enum::name).toList(),
                List.copyOf(card.getType().getSubtypes()));
    }

    private static GameResult.PermanentState permanent(Card card, List<Player> players) {
        var counters = new TreeMap<String, Integer>();
        card.getCounters().entrySet().forEach(counter -> counters.put(counter.getElement().getName(), counter.getCount()));
        List<String> mana = card.isPhasedOut() ? List.of() : card.getManaAbilities().stream()
                .filter(ability -> !ability.getPayCosts().hasTapCost() || (!card.isTapped() && !card.isSick()))
                .map(ability -> ability.getDescription().strip())
                .filter(description -> !description.isEmpty()).distinct().toList();
        var attachment = card.getAttachedTo();
        return new GameResult.PermanentState(identity(card, players), card.isTapped(), card.isCreature() && card.isSick(),
                card.isPhasedOut(), card.isCreature() ? card.getNetPower() : null,
                card.isCreature() ? card.getNetToughness() : null, card.getDamage(), counters,
                attachment == null ? null : attachment.getId(), attachment == null ? null : attachment.toString(), mana);
    }

    private static int seat(List<Player> players, Player player) {
        return player == null ? 0 : players.indexOf(player) + 1;
    }

    private static String label(GameResult.PermanentState state) {
        List<String> details = new ArrayList<>();
        details.add(state.tapped() ? "tapped" : "untapped");
        if (state.power() != null) {
            details.add(state.power() + "/" + state.toughness());
        }
        if (state.summoningSick()) {
            details.add("summoning sick");
        }
        if (state.phasedOut()) {
            details.add("phased out");
        }
        if (state.markedDamage() > 0) {
            details.add(state.markedDamage() + " damage marked");
        }
        state.counters().entrySet().stream()
                .map(counter -> counter.getValue() + " × " + counter.getKey())
                .sorted().forEach(details::add);
        if (state.attachedToLabel() != null) {
            details.add("attached to " + state.attachedToLabel());
        }
        return label(state.card()) + " [" + String.join(", ", details) + "]";
    }

    private static String label(GameResult.CardState card) {
        return card.name() + " (" + card.cardId() + ")";
    }

    private static String join(List<String> items) {
        return items.isEmpty() ? "none" : String.join("; ", items);
    }
}
