package forge.ai;

import forge.game.GameEntity;
import forge.game.card.Card;
import forge.game.combat.Combat;
import forge.game.combat.CombatUtil;
import forge.game.player.Player;
import forge.game.trigger.TriggerType;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Weighs the attack trigger against the additional creatures committed to combat. */
public final class ArthurAttackAi {
    private static final int TRIGGER_VALUE = 150;

    private ArthurAttackAi() {}

    public static boolean hasArthurTrigger(Card card) {
        return card.getTriggers().stream().anyMatch(trigger -> trigger.getMode() == TriggerType.Attacks
                && trigger.getParamOrDefault("TriggerDescription", "")
                .contains("and at least one other creature attack, look at the top six cards"));
    }

    static void consider(Player attacker, Combat combat) {
        Map<Card, GameEntity> declared = combat.getAttackersAndDefenders();
        List<Card> chosen = declared.keySet().stream().filter(c -> c.getController().equals(attacker)).collect(Collectors.toList());
        List<Card> creatures = attacker.getCreaturesInPlay().stream().collect(Collectors.toList());
        List<Card> arthurs = creatures.stream().filter(ArthurAttackAi::hasArthurTrigger).collect(Collectors.toList());
        if (arthurs.isEmpty() || chosen.size() > 1 && chosen.stream().anyMatch(arthurs::contains)) {
            return;
        }

        var constraints = combat.getAttackConstraints();
        int allowed = constraints.countViolations(declared);
        if (allowed < 0) {
            return;
        }
        int bestScore = 0;
        Map<Card, GameEntity> best = Map.of();
        for (Card arthur : arthurs) {
            for (Card partner : creatures) {
                if (arthur.equals(partner)) {
                    continue;
                }
                for (GameEntity a : combat.getDefenders()) {
                    if (!canInclude(arthur, a, declared)) {
                        continue;
                    }
                    for (GameEntity b : combat.getDefenders()) {
                        if (!canInclude(partner, b, declared)) {
                            continue;
                        }
                        Map<Card, GameEntity> alternative = new LinkedHashMap<>(declared);
                        alternative.put(arthur, a);
                        alternative.put(partner, b);
                        int violations = constraints.countViolations(alternative);
                        if (violations < 0 || violations > allowed) {
                            continue;
                        }
                        int score = TRIGGER_VALUE - extraAttackCost(arthur, a, declared, combat)
                                - extraAttackCost(partner, b, declared, combat)
                                - defenseCost(attacker, creatures, alternative);
                        if (score > bestScore) {
                            bestScore = score;
                            best = alternative;
                        }
                    }
                }
            }
        }
        for (var entry : best.entrySet()) {
            if (!combat.isAttacking(entry.getKey())) {
                combat.addAttacker(entry.getKey(), entry.getValue());
            }
        }
    }

    private static boolean canInclude(Card card, GameEntity defender, Map<Card, GameEntity> declared) {
        if (declared.containsKey(card)) {
            return defender.equals(declared.get(card));
        }
        return defender instanceof Player && CombatUtil.canAttack(card, defender)
                && CombatUtil.getAttackCost(card.getGame(), card, defender) == null;
    }

    private static int extraAttackCost(Card card, GameEntity defender, Map<Card, GameEntity> declared, Combat combat) {
        if (declared.containsKey(card)) {
            return 0;
        }
        Player opponent = (Player) defender;
        List<Card> blockers = opponent.getCreaturesInPlay().stream()
                .filter(blocker -> CombatUtil.canBlock(card, blocker)).collect(Collectors.toList());
        if (!CombatUtil.canBeBlocked(card, blockers, combat)) {
            return 0;
        }
        int blockPower = blockers.stream().mapToInt(Card::getNetCombatDamage).sum();
        boolean mayDie = blockers.stream().anyMatch(blocker ->
                ComputerUtilCombat.canDestroyAttacker(card.getController(), card, blocker, combat, false))
                || blockPower >= ComputerUtilCombat.getDamageToKill(card, false);
        return mayDie ? ComputerUtilCard.evaluateCreature(card) : 0;
    }

    private static int defenseCost(Player attacker, List<Card> creatures, Map<Card, GameEntity> attack) {
        Player next = attacker.getGame().getNextPlayerAfter(attacker);
        if (next.equals(attacker) || !next.isOpponentOf(attacker)) {
            return 0;
        }
        int incoming = next.getCreaturesInPlay().stream().mapToInt(Card::getNetCombatDamage).sum();
        boolean hasBlocker = creatures.stream().anyMatch(card -> !card.isTapped()
                && (!attack.containsKey(card) || card.attackVigilance()));
        return !hasBlocker && incoming >= attacker.getLife() ? TRIGGER_VALUE : 0;
    }
}
