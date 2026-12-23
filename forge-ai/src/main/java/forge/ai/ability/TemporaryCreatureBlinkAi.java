package forge.ai.ability;

import forge.ai.ComputerUtilCard;
import forge.game.ability.ApiType;
import forge.game.card.Card;
import forge.game.card.CardCollection;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.trigger.Trigger;
import forge.game.trigger.TriggerType;

import java.util.Comparator;

public final class TemporaryCreatureBlinkAi {
    private TemporaryCreatureBlinkAi() {}

    private static boolean isEndOfCombatReturn(Trigger trigger) {
        SpellAbility spawning = trigger.getSpawningAbility();
        SpellAbility bounce = trigger.getOverridingAbility();
        return spawning != null && spawning.getApi() == ApiType.DelayedTrigger
                && "EndCombat".equals(spawning.getParam("Phase"))
                && "Remembered".equals(spawning.getParam("RememberObjects"))
                && bounce != null && bounce.getApi() == ApiType.ChangeZone
                && "DelayTriggerRememberedLKI".equals(bounce.getParam("Defined"))
                && "Hand".equals(bounce.getParam("Destination"));
    }

    public static boolean isDelayedRemoval(Trigger trigger) {
        if (isEndOfCombatReturn(trigger)) {
            return true;
        }
        SpellAbility effect = trigger.getOverridingAbility();
        return trigger.getMode() == TriggerType.Phase && trigger.getSpawningAbility() != null
                && effect != null && effect.getApi() == ApiType.SacrificeAll
                && "DelayTriggerRememberedLKI".equals(effect.getParam("Defined"))
                && !effect.hasParam("ConditionCheckSVar") && !trigger.hasParam("OptionalDecider");
    }

    public static Card choose(Player ai, SpellAbility blink, CardCollection legalTargets) {
        if (!isReturnBlink(blink)) {
            return null;
        }
        CardCollection returning = new CardCollection();
        for (var item : ai.getGame().getStack()) {
            Trigger trigger = item.getSpellAbility().getTrigger();
            if (trigger == null || !isDelayedRemoval(trigger)
                    || !ai.equals(trigger.getSpawningAbility().getActivatingPlayer())) {
                continue;
            }
            for (Object remembered : trigger.getTriggerRemembered()) {
                if (remembered instanceof Card previous) {
                    Card live = ai.getGame().getCardState(previous, null);
                    if (live != null && live.equalsWithGameTimestamp(previous) && legalTargets.contains(live)
                            && live.isCreature() && !live.isToken() && ai.equals(live.getController())
                            && ai.equals(live.getOwner())
                            && (trigger.getOverridingAbility().getApi() != ApiType.SacrificeAll
                            || live.canBeSacrificedBy(trigger.getOverridingAbility(), true))) {
                        returning.add(live);
                    }
                }
            }
        }
        // Wait for the delayed trigger so a surviving creature can deal its combat damage first.
        return returning.stream()
                .filter(card -> card.getCMC() >= blink.getPayCosts().getTotalMana().getCMC())
                .max(Comparator.comparingInt(ComputerUtilCard::evaluateCreature)).orElse(null);
    }

    public static boolean targetsReturningCreature(SpellAbility blink, Trigger trigger) {
        return blink.getTargets().getTargetCards().stream().anyMatch(target ->
                trigger.getTriggerRemembered().stream().anyMatch(remembered ->
                        remembered instanceof Card previous && target.equalsWithGameTimestamp(previous)));
    }

    public static boolean isReturnBlink(SpellAbility blink) {
        if (blink.getApi() != ApiType.ChangeZone || blink.isGiftPromised()
                || !"Exile".equals(blink.getParam("Destination"))) {
            return false;
        }
        SpellAbility effect = blink.getSubAbility();
        if (effect != null && effect.getApi() == ApiType.DelayedTrigger) {
            effect = effect.getAdditionalAbility("Execute");
        }
        return effect != null && effect.getApi() == ApiType.ChangeZone
                && "Battlefield".equals(effect.getParam("Destination"))
                && effect.getParamOrDefault("Defined", "").contains("Remembered");
    }
}
