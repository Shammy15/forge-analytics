package forge.ai;

import forge.game.GameEntity;
import forge.game.ability.ApiType;
import forge.game.card.Card;
import forge.game.combat.Combat;
import forge.game.combat.CombatUtil;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.staticability.StaticAbilityMode;
import forge.game.trigger.Trigger;
import forge.game.trigger.TriggerType;
import forge.game.zone.ZoneType;

import java.util.LinkedHashMap;
import java.util.Map;

/** Plans for play permissions earned in combat without inspecting the library. */
final class ExileCombatAi {
    private ExileCombatAi() {}

    static boolean waitForCombat(Player player, SpellAbility play) {
        if (!player.getGame().getPhaseHandler().is(PhaseType.MAIN1, player)
                || !player.getGame().getStack().isEmpty()) {
            return false;
        }
        if (play.isEquip()) {
            // Haste equipment can enable the trigger or a different attack.
            Card target = play.getTargetCard();
            if (target == null || target.isSick() || !play.getPayCosts().hasManaCost()) {
                return false;
            }
            int reserve = reserveForCombat(player);
            return reserve > 0 && ComputerUtilMana.getAvailableManaEstimate(player)
                    - play.getPayCosts().getTotalMana().getCMC() < reserve;
        }
        return play.isSpell() && ExilePlayAi.offersExilePlay(play)
                && benefitsFromDamage(player, play)
                && player.getCreaturesInPlay().anyMatch(c -> c.getNetCombatDamage() > 0
                        && CombatUtil.canAttack(c) && ComputerUtilCard.doesCreatureAttackAI(player, c));
    }

    private static boolean benefitsFromDamage(Player player, SpellAbility play) {
        if (play.getPayCosts().getTotalMana().getGenericCost() <= player.getOpponentLostLifeThisTurn()) {
            return false;
        }
        return play.getHostCard().getStaticAbilities().stream().anyMatch(st ->
                st.checkMode(StaticAbilityMode.ReduceCost) && "Card.Self".equals(st.getParam("ValidCard"))
                        && "Count$LifeOppsLostThisTurn".equals(st.getSVar(st.getParamOrDefault("Amount", ""))));
    }

    private static int reserveForCombat(Player player) {
        int reserve = 0;
        for (Card source : player.getCardsIn(ZoneType.Battlefield)) {
            if (source.isPhasedOut()) {
                continue;
            }
            for (Trigger trigger : source.getTriggers()) {
                boolean beginning = trigger.getMode() == TriggerType.Phase
                        && "BeginCombat".equals(trigger.getParam("Phase")) && "You".equals(trigger.getParam("ValidPlayer"));
                boolean attacks = trigger.getMode() == TriggerType.Attacks
                        && "Card.Self".equals(trigger.getParam("ValidCard")) && CombatUtil.canAttack(source);
                if (beginning || attacks) {
                    SpellAbility effect = trigger.ensureAbility();
                    if (effect != null && effect.getApi() == ApiType.Scry) {
                        effect = effect.getSubAbility();
                    }
                    if (ExilePlayAi.offersExilePlay(effect)) {
                        return 2;
                    }
                } else if (countsDefenders(trigger) && player.getCreaturesInPlay().anyMatch(CombatUtil::canAttack)) {
                    // A single defender already discounts the exiled spell by one.
                    reserve = 1;
                }
            }
        }
        return reserve;
    }

    private static boolean countsDefenders(Trigger trigger) {
        if (trigger.getMode() != TriggerType.AttackersDeclared || !"You".equals(trigger.getParam("AttackingPlayer"))) {
            return false;
        }
        SpellAbility dig = trigger.ensureAbility();
        return ExilePlayAi.offersExilePlay(dig) && "X".equals(dig.getParam("DigNum"))
                && "TriggeredPlayersAttackedTarget$Amount".equals(dig.getSVar("X"));
    }

    /** Preserve lethal attacks and open lanes while looking for additional safe defenders. */
    static void spreadAttack(Player player, Combat combat, AiAttackController attacks, AiController controller) {
        if (player.getOpponents().size() < 2 || combat.getAttackers().size() < 2
                || !player.getCardsIn(ZoneType.Battlefield).anyMatch(c -> !c.isPhasedOut()
                        && c.getTriggers().anyMatch(ExileCombatAi::countsDefenders))) {
            return;
        }
        Map<Card, GameEntity> plan = new LinkedHashMap<>(combat.getAttackersAndDefenders());
        int violations = combat.getAttackConstraints().countViolations(plan);
        if (violations < 0) {
            return;
        }
        for (Player other : player.getOpponents()) {
            if (plan.containsValue(other)) {
                continue;
            }
            for (Card card : plan.keySet()) {
                if (!(plan.get(card) instanceof Player current) || card.getController() != player
                        || combat.getBandOfAttacker(card).getAttackers().size() != 1
                        || !CombatUtil.canAttack(card, other) || CombatUtil.getAttackCost(card.getGame(), card, other) != null
                        || plan.values().stream().filter(current::equals).count() < 2
                        || !safeRedirect(controller, combat, card, current, other)
                        || attacks.isAttackLethal(card, combat, current)
                        || card.isCommander() && current.getCommanderDamage(card) + ComputerUtilCombat.getAttack(card) >= 21) {
                    continue;
                }
                plan.put(card, other);
                if (combat.getAttackConstraints().countViolations(plan) != violations) {
                    plan.put(card, current);
                    continue;
                }
                combat.removeFromCombat(card);
                combat.addAttacker(card, other);
                break;
            }
        }
    }

    private static boolean safeRedirect(AiController controller, Combat combat, Card attacker,
                                        Player current, Player other) {
        if (CombatUtil.canBeBlocked(attacker, other.getCreaturesInPlay(), null)
                && !CombatUtil.canBeBlocked(attacker, current.getCreaturesInPlay(), null)) {
            return false;
        }
        return controller.safeAgainstEveryBlock(attacker, other, combat);
    }
}
