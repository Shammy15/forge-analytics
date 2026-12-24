package forge.ai;

import forge.ai.simulation.DecisionPreview;
import forge.game.ability.AbilityKey;
import forge.game.card.Card;
import forge.game.card.CardCollectionView;
import forge.game.card.CardCollection;
import forge.game.cost.CostDiscard;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;

import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/** Looks for a discard that can immediately become a free permanent through mayhem. */
final class DiscardCastAi {
    private DiscardCastAi() {
    }

    static SpellAbility nextPlay(Player player, List<SpellAbility> candidates, Predicate<SpellAbility> approved,
                                 Function<SpellAbility, CardCollection> discardPayment) {
        if (!canPlan(player) || !player.getGame().getStack().isEmpty()) {
            return null;
        }
        for (SpellAbility candidate : candidates) {
            if (isFreeMayhem(candidate, player) && approved.test(candidate)) {
                return candidate;
            }
        }
        if (!hasCandidateDiscard(player, player.getCardsIn(ZoneType.Hand))) {
            return null;
        }
        for (SpellAbility candidate : candidates) {
            if (!candidate.isActivatedAbility() || candidate.usesTargeting()
                    || !candidate.getHostCard().isInPlay() || !player.equals(candidate.getHostCard().getController())
                    || candidate.getPayCosts() == null
                    || candidate.getPayCosts().getCostParts().size() != 1
                    || !(candidate.getPayCosts().getCostParts().get(0) instanceof CostDiscard discard)
                    || !"Card".equals(discard.getType()) || discard.getAbilityAmount(candidate) != 1) {
                continue;
            }
            SpellAbility activation = candidate.copy(player);
            if (!activation.canPlay() || !ComputerUtilCost.canPayCost(activation, player, false)) {
                continue;
            }
            CardCollection payment = discardPayment.apply(activation);
            if (payment != null && payment.size() == 1) {
                return activation;
            }
        }
        return null;
    }

    static Card chooseDiscard(Player player, CardCollectionView cards, SpellAbility cause, boolean effect) {
        if (!canPlan(player)) {
            return null;
        }
        boolean grantsMayhem = grantsMayhem(player);
        for (Card card : cards) {
            if ((grantsMayhem || card.hasKeyword(forge.game.keyword.Keyword.MAYHEM))
                    && isCheapPermanent(card) && !card.hasSVar("DoNotDiscardIfAble")
                    && (cause == null || !card.equals(cause.getHostCard()))
                    && card.canBeDiscardedBy(cause, effect)
                    && canCastAfterDiscard(player, card, cause, effect)) {
                return card;
            }
        }
        return null;
    }

    private static boolean hasCandidateDiscard(Player player, CardCollectionView cards) {
        boolean granted = grantsMayhem(player);
        return cards.stream().anyMatch(card -> isCheapPermanent(card)
                && (granted || card.hasKeyword(forge.game.keyword.Keyword.MAYHEM)));
    }

    private static boolean grantsMayhem(Player player) {
        return player.getCardsIn(ZoneType.Battlefield).stream()
                .flatMap(card -> card.getStaticAbilities().stream())
                .anyMatch(ability -> ability.getParamOrDefault("AddKeyword", "").contains("Mayhem:"));
    }

    private static boolean canPlan(Player player) {
        var game = player.getGame();
        var phase = game.getPhaseHandler();
        return !game.isSimulationCopy() && (phase.is(PhaseType.MAIN1, player) || phase.is(PhaseType.MAIN2, player));
    }

    private static boolean isCheapPermanent(Card card) {
        return card.isPermanent() && !card.isLand() && card.getManaCost().isPureGeneric()
                && !card.getManaCost().isNoCost() && card.getManaCost().getGenericCost() <= 2;
    }

    private static boolean isFreeMayhem(SpellAbility spell, Player player) {
        if (!spell.isSpell() || !spell.isMayhem() || spell.usesTargeting() || !isCheapPermanent(spell.getHostCard())
                || !spell.getPayCosts().isOnlyManaCost()) {
            return false;
        }
        spell.setActivatingPlayer(player);
        return ComputerUtilMana.calculateManaCost(spell.getPayCosts(), spell, player, true, 0, false).isPaid();
    }

    private static boolean canCastAfterDiscard(Player player, Card card, SpellAbility cause, boolean effect) {
        return DecisionPreview.run(player.getGame(), (game, copier) -> {
            var pilot = copier.find(player);
            SpellAbility copiedCause = cause == null ? null : cause.copy(copier.find(cause.getHostCard()),
                    cause.getActivatingPlayer() == null ? pilot : copier.find(cause.getActivatingPlayer()), false);
            var discarded = pilot.discard(copier.find(card), copiedCause, effect, AbilityKey.newMap());
            if (discarded == null || !discarded.isInZone(ZoneType.Graveyard)) {
                return false;
            }
            game.getAction().checkStaticAbilities(false);
            for (SpellAbility spell : discarded.getAllPossibleAbilities(pilot, false)) {
                if (isFreeMayhem(spell, pilot) && spell.canPlay() && ComputerUtilCost.canPayCost(spell, pilot, false)) {
                    return true;
                }
            }
            return false;
        });
    }
}
