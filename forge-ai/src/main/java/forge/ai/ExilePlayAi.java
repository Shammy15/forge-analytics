package forge.ai;

import forge.game.ability.AbilityFactory;
import forge.game.ability.ApiType;
import forge.game.card.Card;
import forge.game.card.CardCollection;
import forge.game.card.CardLists;
import forge.game.card.CardPredicates;
import forge.game.cost.CostDiscard;
import forge.game.keyword.Keyword;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.trigger.TriggerType;
import forge.game.zone.ZoneType;

/** Values short-lived permissions to play cards from exile without looking at the library. */
final class ExilePlayAi {
    private ExilePlayAi() {}

    static boolean offersExilePlay(SpellAbility dig) {
        if (dig == null || dig.getApi() != ApiType.Dig
                || !"Exile".equals(dig.getParam("DestinationZone"))
                || !"All".equals(dig.getParam("ChangeNum")) || !dig.hasParam("RememberChanged")) {
            return false;
        }
        SpellAbility effect = dig.getSubAbility();
        if (effect != null && effect.getApi() == ApiType.ChooseCard) {
            effect = effect.getSubAbility();
        }
        if (effect == null || effect.getApi() != ApiType.Effect || !effect.hasParam("StaticAbilities")) {
            return false;
        }
        for (String key : effect.getParam("StaticAbilities").split(",")) {
            String script = effect.getSVar(key.trim());
            if (!script.isEmpty()) {
                var params = AbilityFactory.getMapParams(script);
                if ("True".equals(params.get("MayPlay")) && "Exile".equals(params.get("AffectedZone"))) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean hasExileAccess(Player player, SpellAbility spell) {
        Card source = spell.getHostCard();
        return spell.isSpell() && source.isInZone(ZoneType.Exile)
                && (source.isForetold() || source.isPlotted()
                || source.mayPlay(player).stream().anyMatch(option -> option.grantsZonePermissions()));
    }

    // A variable-size impulse draw can use DigAi's existing X and end-step checks.
    static boolean supportsVariableExileDraw(SpellAbility spell) {
        return spell.isSpell() && !spell.usesTargeting() && "X".equals(spell.getParam("DigNum"))
                && "Count$xPaid".equals(spell.getSVar("X")) && offersExilePlay(spell);
    }

    private static boolean rewardsExilePlay(Card card) {
        return card.getTriggers().anyMatch(t -> t.getMode() == TriggerType.SpellCast
                && "You".equals(t.getParam("ValidActivatingPlayer"))
                && t.getParamOrDefault("ValidCard", "").contains("wasCastFromExile"))
                || card.getStaticAbilities().stream().anyMatch(s ->
                        s.getParamOrDefault("Affected", "").contains("wasCastFromExile"));
    }

    private static boolean hasPayoff(Player player) {
        return player.getCommanders().stream().anyMatch(ExilePlayAi::rewardsExilePlay)
                || player.getCardsIn(ZoneType.Battlefield).stream().anyMatch(ExilePlayAi::rewardsExilePlay)
                || player.getCardsIn(ZoneType.Hand).stream().anyMatch(ExilePlayAi::rewardsExilePlay);
    }

    private static boolean providesUpkeepAccess(Card card) {
        return card.isPermanent() && card.getTriggers().anyMatch(t ->
                t.getMode() == TriggerType.Phase && "Upkeep".equals(t.getParam("Phase"))
                        && "You".equals(t.getParam("ValidPlayer")) && offersExilePlay(t.ensureAbility()));
    }

    static boolean prioritizeUpkeep(Player player, SpellAbility spell) {
        // A turn spent waiting costs an entire upkeep. Two cards can replace a skipped draw
        // when the pilot has mana to use them and a payoff for playing them from exile.
        return spell.isSpell() && providesUpkeepAccess(spell.getHostCard()) && hasPayoff(player);
    }

    static boolean isDiscardForExilePlay(SpellAbility ability) {
        if (ability == null || !ability.isTrigger() || !"2".equals(ability.getParam("DigNum"))
                || !offersExilePlay(ability)
                || ability.getPayCosts() == null || ability.getPayCosts().getCostParts().size() != 1
                || !(ability.getPayCosts().getCostParts().get(0) instanceof CostDiscard discard)) {
            return false;
        }
        return "Card".equals(discard.getType()) && discard.getAbilityAmount(ability) == 1;
    }

    static Card chooseDiscard(Player player, SpellAbility ability, CardCollection choices) {
        if (choices.size() < 2 || player.getCardsIn(ZoneType.Library).size() < 2) {
            return null;
        }
        CardCollection candidates = CardLists.filter(choices, c -> !c.hasSVar("DoNotDiscardIfAble")
                && !c.isCommander() && !c.hasKeyword(Keyword.MADNESS));
        Card preferred = ComputerUtil.getCardPreference(player, ability.getHostCard(), "DiscardCost", candidates);
        if (preferred != null) {
            return preferred;
        }
        int mana = ComputerUtilMana.getAvailableManaEstimate(player);
        if (mana < 2) {
            return null;
        }
        int lands = CardLists.count(player.getCardsIn(ZoneType.Battlefield), CardPredicates.LANDS_PRODUCING_MANA);
        int manaAfterLandDrop = mana + (CardLists.count(choices, CardPredicates.LANDS) > 0 ? 1 : 0);
        CardCollection expendable = CardLists.filter(candidates, c -> !c.isLand() && !c.isInstant()
                && !rewardsExilePlay(c) && !providesUpkeepAccess(c) && (c.getCMC() > manaAfterLandDrop
                || (lands >= 4 && c.isArtifact() && !c.isCreature() && !c.getManaAbilities().isEmpty())));
        return expendable.isEmpty() ? null : ComputerUtilCard.getWorstAI(expendable);
    }
}
