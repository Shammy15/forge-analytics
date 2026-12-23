package forge.ai;

import forge.ai.LifeLossPayoffs.CounterPayoff;
import forge.ai.LifeLossPayoffs.ReanimationPayoff;
import forge.game.ability.ApiType;
import forge.game.card.Card;
import forge.game.cost.CostPayLife;
import forge.game.cost.CostTap;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/** Spends otherwise unused mana activations when losing life improves a pending payoff. */
final class LifeLossPayoffAi {
    private LifeLossPayoffAi() {
    }

    static Collection<SpellAbility> orderPaymentSources(Player player, SpellAbility play,
                                                         Collection<SpellAbility> candidates) {
        var phase = player.getGame().getPhaseHandler();
        if (candidates.size() < 2 || !(phase.is(PhaseType.MAIN1, player) || phase.is(PhaseType.MAIN2, player))
                || !player.canLoseLife()) {
            return candidates;
        }
        List<ReanimationPayoff> reanimation = LifeLossPayoffs.reanimationPayoffs(player);
        CounterPayoff counter = LifeLossPayoffs.counterPayoff(player, play);
        if (reanimation.isEmpty() && counter == null) {
            return candidates;
        }

        // Count other available painful taps for the end-step plan, once per permanent.
        // A source spent on this payment cannot contribute a second tap later.
        List<PainfulSource> followUp = reanimation.isEmpty() ? List.of()
                : painfulSources(player, counter, ability -> false);
        SpellAbility preferred = null;
        int preferredLoss = player.getLife();
        for (SpellAbility candidate : candidates) {
            if (!isSimpleManaTap(candidate) || candidate.getHostCard().equals(play.getHostCard())) {
                continue;
            }
            int loss = ComputerUtilMana.lifeLostForStandaloneMana(player, candidate);
            if (loss <= 0 || loss >= preferredLoss) {
                continue;
            }
            int current = player.getLifeLostThisTurn();
            int otherLoss = followUp.stream().filter(source -> !source.ability().getHostCard().equals(candidate.getHostCard())
                            && !source.ability().getHostCard().equals(play.getHostCard()))
                    .mapToInt(PainfulSource::loss).sum();
            int reanimationLoss = LifeLossPayoffs.usefulReanimationLoss(player, reanimation,
                    Math.min(loss + otherLoss, player.getLife() - 1));
            boolean helpsCounters = counter != null && counter.improves(current, loss);
            if ((helpsCounters || reanimationLoss >= loss)
                    && !ComputerUtil.aiLifeInDanger(player, true, helpsCounters ? loss : reanimationLoss)) {
                preferred = candidate;
                preferredLoss = loss;
            }
        }
        if (preferred == null) {
            return candidates;
        }
        List<SpellAbility> ordered = new ArrayList<>(candidates);
        ordered.remove(preferred);
        ordered.add(0, preferred);
        return ordered;
    }

    static SpellAbility choose(Player player, SpellAbility normalPlay, Predicate<SpellAbility> failed) {
        var game = player.getGame();
        var phase = game.getPhaseHandler();
        boolean mainTwo = phase.is(PhaseType.MAIN2, player);
        if (normalPlay == null && !mainTwo || normalPlay != null
                && (!normalPlay.isActivatedAbility() || normalPlay.getApi() != ApiType.PutCounter
                    || !(mainTwo || phase.is(PhaseType.MAIN1, player)))) {
            return normalPlay;
        }
        if (!game.getStack().isEmpty() || !player.canLoseLife()) {
            return normalPlay;
        }

        CounterPayoff counter = LifeLossPayoffs.counterPayoff(player, normalPlay);
        if (normalPlay != null && counter == null) {
            return normalPlay;
        }

        List<ReanimationPayoff> reanimation = mainTwo ? LifeLossPayoffs.reanimationPayoffs(player) : List.of();
        if (normalPlay == null) {
            counter = findCounterPayoff(player, failed);
        }
        if (counter == null && reanimation.isEmpty()) {
            return normalPlay;
        }

        List<PainfulSource> sources = painfulSources(player, counter, failed);
        int currentLoss = player.getLifeLostThisTurn();
        int availableLoss = sources.stream().mapToInt(PainfulSource::loss).sum();
        // Keep enough life to survive the activations and check the next combat before spending it.
        int maxExtra = Math.min(availableLoss, player.getLife() - 1);
        int desired = LifeLossPayoffs.usefulReanimationLoss(player, reanimation, maxExtra);
        if (counter != null && counter.improves(currentLoss, maxExtra)) {
            desired = maxExtra;
        }

        if (desired > 0) {
            int targetLoss = desired;
            PainfulSource source = sources.stream().filter(s -> s.loss() <= maxExtra)
                    .min(Comparator.comparingInt(s -> s.loss() >= targetLoss
                            ? s.loss() - targetLoss : maxExtra + targetLoss - s.loss())).orElse(null);
            if (source != null && !ComputerUtil.aiLifeInDanger(player, true, Math.max(targetLoss, source.loss()))) {
                return source.ability();
            }
        }
        if (normalPlay == null && counter != null && Math.max(counter.floor(), currentLoss) > 0) {
            counter.ability().getTargets().add(counter.target());
            return counter.ability();
        }
        return normalPlay;
    }

    private static List<PainfulSource> painfulSources(Player player, CounterPayoff counter, Predicate<SpellAbility> failed) {
        List<PainfulSource> sources = new ArrayList<>();
        for (Card host : player.getCardsIn(ZoneType.Battlefield)) {
            if (host.isTapped() || counter != null && host.equals(counter.ability().getHostCard())) {
                continue;
            }
            PainfulSource best = null;
            for (SpellAbility ability : host.getManaAbilities()) {
                if (!isSimpleManaTap(ability)) {
                    continue;
                }
                SpellAbility tap = ability.copy(player);
                int loss = ComputerUtilMana.lifeLostForStandaloneMana(player, tap);
                if (loss > 0 && (best == null || loss > best.loss()) && !failed.test(tap)
                        && tap.canPlay() && ComputerUtilCost.canPayCost(tap, player, false)) {
                    best = new PainfulSource(tap, loss);
                }
            }
            if (best != null) {
                sources.add(best);
            }
        }
        return sources;
    }

    private static boolean isSimpleManaTap(SpellAbility ability) {
        return ability.getPayCosts() != null && ability.getPayCosts().hasTapCost()
                && ability.getPayCosts().getCostParts().stream()
                    .allMatch(part -> part instanceof CostTap || part instanceof CostPayLife);
    }

    private static CounterPayoff findCounterPayoff(Player player, Predicate<SpellAbility> failed) {
        for (Card host : player.getCardsIn(ZoneType.Battlefield)) {
            for (SpellAbility ability : host.getNonManaAbilities()) {
                CounterPayoff payoff = LifeLossPayoffs.counterPayoff(player, ability);
                if (payoff != null && !failed.test(payoff.ability()) && payoff.ability().canPlay()
                        && ComputerUtilCost.canPayCost(payoff.ability(), player, false)) {
                    return payoff;
                }
            }
        }
        return null;
    }

    private record PainfulSource(SpellAbility ability, int loss) {
    }

}
