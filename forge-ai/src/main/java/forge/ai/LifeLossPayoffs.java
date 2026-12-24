package forge.ai;

import forge.game.ability.AbilityKey;
import forge.game.ability.ApiType;
import forge.game.card.Card;
import forge.game.card.CardLists;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.trigger.TriggerType;
import forge.game.zone.ZoneType;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Recognizes supported effect shapes and evaluates their projected life-loss thresholds. */
final class LifeLossPayoffs {
    private static final String LIFE_LOST = "Count$LifeYouLostThisTurn";
    private static final String LIFE_GAINED = "Count$LifeYouGainedThisTurn";
    private static final Pattern LIFE_LIMIT = Pattern.compile("(?:^|\\.)cmcLE([A-Za-z_][A-Za-z_0-9]*)(?:[+.].*)?$");
    private static final Pattern MAXIMUM = Pattern.compile("SVar\\$(\\w+)/LimitMin\\.(\\w+)");

    private LifeLossPayoffs() {}

    static int usefulReanimationLoss(Player player, List<ReanimationPayoff> payoffs, int budget) {
        return payoffs.stream().mapToInt(payoff -> payoff.extraLifeForBestTarget(player, budget)).max().orElse(0);
    }

    static List<ReanimationPayoff> reanimationPayoffs(Player player) {
        List<ReanimationPayoff> payoffs = new ArrayList<>();
        if (player.getCardsIn(ZoneType.Graveyard).isEmpty()) {
            return payoffs;
        }
        for (Card host : player.getCardsIn(ZoneType.Battlefield)) {
            for (var trigger : host.getTriggers()) {
                if (trigger.getMode() != TriggerType.Phase || !"End of Turn".equals(trigger.getParam("Phase"))
                        || !trigger.performTest(AbilityKey.mapFromPlayer(player))
                        || !trigger.requirementsCheck(player.getGame())) {
                    continue;
                }
                for (SpellAbility part = trigger.ensureAbility(); part != null; part = part.getSubAbility()) {
                    if (part.getApi() != ApiType.ChangeZone || !part.usesTargeting()
                            || !"Graveyard".equals(part.getParam("Origin"))
                            || !"Battlefield".equals(part.getParam("Destination"))) {
                        continue;
                    }
                    for (String restriction : part.getTargetRestrictions().getValidTgts()) {
                        var limit = LIFE_LIMIT.matcher(restriction);
                        if (limit.find() && LIFE_LOST.equals(part.getSVar(limit.group(1)))) {
                            payoffs.add(new ReanimationPayoff(part, limit.group(1)));
                            break;
                        }
                    }
                }
            }
        }
        return payoffs;
    }

    static CounterPayoff counterPayoff(Player player, SpellAbility ability) {
        if (ability == null || !ability.isActivatedAbility() || ability.getApi() != ApiType.PutCounter
                || !"P1P1".equals(ability.getParam("CounterType")) || !ability.usesTargeting()) {
            return null;
        }
        String expression = ability.getSVar(ability.getParamOrDefault("CounterNum", "1"));
        int floor = 0;
        if (!LIFE_LOST.equals(expression)) {
            var maximum = MAXIMUM.matcher(expression);
            if (!maximum.matches() || !LIFE_GAINED.equals(ability.getSVar(maximum.group(1)))
                    || !LIFE_LOST.equals(ability.getSVar(maximum.group(2)))) {
                return null;
            }
            floor = player.getLifeGainedThisTurn();
        }
        SpellAbility candidate = ability.copy(player);
        candidate.resetTargets();
        Card target = ComputerUtilCard.getBestCreatureAI(CardLists.filter(player.getCreaturesInPlay(), candidate::canTarget));
        return target == null ? null : new CounterPayoff(candidate, target, floor);
    }

    record CounterPayoff(SpellAbility ability, Card target, int floor) {
        boolean improves(int alreadyLost, int additionalLoss) {
            return alreadyLost + additionalLoss > Math.max(floor, alreadyLost);
        }
    }

    record ReanimationPayoff(SpellAbility effect, String limit) {
        int extraLifeForBestTarget(Player player, int maxExtra) {
            int current = player.getLifeLostThisTurn();
            SpellAbility preview = effect.copy(player);
            int bestValue = Integer.MIN_VALUE;
            int extraLife = 0;
            for (Card card : player.getCardsIn(ZoneType.Graveyard)) {
                int extra = Math.max(0, card.getCMC() - current);
                if (!card.isCreature() || extra > maxExtra) {
                    continue;
                }
                preview.setSVar(limit, "Number$" + (current + extra));
                if (!preview.canTarget(card)) {
                    continue;
                }
                int value = ComputerUtilCard.evaluateCreature(card);
                if (value > bestValue || value == bestValue && extra < extraLife) {
                    bestValue = value;
                    extraLife = extra;
                }
            }
            return extraLife;
        }
    }
}
