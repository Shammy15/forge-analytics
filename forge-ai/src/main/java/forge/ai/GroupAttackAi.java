package forge.ai;

import forge.game.GameEntity;
import forge.game.ability.ApiType;
import forge.game.card.Card;
import forge.game.combat.Combat;
import forge.game.combat.CombatUtil;
import forge.game.player.Player;
import forge.game.trigger.Trigger;
import forge.game.trigger.TriggerType;
import forge.game.zone.ZoneType;
import forge.util.AITimeoutTracker;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Weighs the attack trigger against the additional creatures committed to combat. */
final class GroupAttackAi {
    private static final int TRIGGER_VALUE = 150;
    private static final int MAX_ADDITIONS = 3;

    private GroupAttackAi() {}

    static void consider(Player attacker, Combat combat) {
        Map<Card, GameEntity> declared = combat.getAttackersAndDefenders();
        List<Card> chosen = declared.keySet().stream()
                .filter(c -> c.getController().equals(attacker)).collect(Collectors.toList());
        List<Card> creatures = attacker.getCreaturesInPlay().stream().collect(Collectors.toList());
        List<AttackGoal> goals = new ArrayList<>();
        for (Card source : attacker.getCardsIn(ZoneType.Battlefield)) {
            for (Trigger trigger : source.getTriggers()) {
                Requirement requirement = Requirement.read(trigger);
                if (requirement != null) {
                    int value = payoffValue(trigger);
                    if (value > 0) {
                        goals.add(new AttackGoal(source, requirement, value));
                    }
                }
            }
        }
        if (goals.isEmpty()) {
            return;
        }

        int allowed = combat.getAttackConstraints().countViolations(declared);
        if (allowed < 0) {
            return;
        }
        AttackSearch search = new AttackSearch(attacker, combat, declared, creatures, allowed, goals);
        for (AttackGoal goal : goals) {
            Card source = goal.source();
            Requirement requirement = goal.requirement();
            int existing = goal.count(chosen);
            if (goal.satisfied(chosen) || (requirement.exact() && existing > requirement.count())) {
                continue;
            }

            int needed = Math.max(0, requirement.count() - existing);
            List<Card> available = creatures.stream().filter(card -> !declared.containsKey(card)
                    && requirement.matches(card, source)).collect(Collectors.toList());
            int sourceAddition = requirement.sourceMustAttack() && !declared.containsKey(source) ? 1 : 0;
            if (available.size() < needed || needed + sourceAddition > MAX_ADDITIONS) {
                continue;
            }
            if (!requirement.sourceMustAttack()) {
                search.complete(new LinkedHashMap<>(declared), available, 0, needed, 0);
                continue;
            }
            for (GameEntity defender : combat.getDefenders()) {
                if (defender instanceof Player && canIncludeUntaxedAttacker(source, defender, declared)) {
                    Map<Card, GameEntity> alternative = new LinkedHashMap<>(declared);
                    alternative.put(source, defender);
                    search.complete(alternative, available, 0, needed,
                            extraAttackCost(source, defender, declared, combat));
                }
            }
        }
        for (var entry : search.best.entrySet()) {
            if (!combat.isAttacking(entry.getKey())) {
                combat.addAttacker(entry.getKey(), entry.getValue());
            }
        }
    }

    private static int payoffValue(Trigger trigger) {
        if (!trigger.requirementsCheck(trigger.getHostCard().getGame())) {
            return 0;
        }
        var effect = trigger.ensureAbility();
        if (effect.getApi() == ApiType.Draw && !effect.usesTargeting()) {
            return 120;
        }
        if (effect.getApi() == ApiType.Dig && "Battlefield".equals(effect.getParam("DestinationZone"))
                && effect.hasParam("Attacking")) {
            return TRIGGER_VALUE;
        }
        return 0;
    }

    private record AttackGoal(Card source, Requirement requirement, int value) {
        int count(Iterable<Card> attackers) {
            int others = 0;
            for (Card card : attackers) {
                if (card.getController().equals(source.getController()) && requirement.matches(card, source)) {
                    others++;
                }
            }
            return others;
        }

        boolean satisfied(Collection<Card> attackers) {
            return (!requirement.sourceMustAttack() || attackers.contains(source))
                    && requirement.satisfied(count(attackers));
        }
    }

    private record Requirement(String type, int count, boolean exact, boolean sourceMustAttack) {
        static Requirement read(Trigger trigger) {
            String type;
            String compare;
            boolean sourceMustAttack = trigger.getMode() == TriggerType.Attacks;
            if (sourceMustAttack && "Card.Self".equals(trigger.getParam("ValidCard"))) {
                String present = trigger.getParamOrDefault("IsPresent", "");
                String suffix = ".attacking+Other";
                if (!present.endsWith(suffix)) {
                    return null;
                }
                type = present.substring(0, present.length() - suffix.length());
                compare = trigger.getParamOrDefault("PresentCompare", "GE1");
            } else if (trigger.getMode() == TriggerType.AttackersDeclared
                    && "You".equals(trigger.getParam("AttackingPlayer")) && !trigger.hasParam("AttackedTarget")
                    && !trigger.hasParam("GameActivationLimit")) {
                type = trigger.getParamOrDefault("ValidAttackers", "");
                compare = trigger.getParamOrDefault("ValidAttackersAmount", "");
                if ("GE1".equals(compare) || "EQ1".equals(compare)) {
                    return null;
                }
            } else {
                return null;
            }
            // Only literal group sizes and card restrictions evaluable before declaration.
            if (!type.matches("[A-Za-z]+(?:\\.[A-Za-z]+)?") || !compare.matches("(GE|EQ)[1-9]")) {
                return null;
            }
            return new Requirement(type, compare.charAt(2) - '0', compare.startsWith("EQ"), sourceMustAttack);
        }

        boolean matches(Card card, Card source) {
            return (!sourceMustAttack || !card.equals(source))
                    && card.isValid(type, source.getController(), source, null);
        }

        boolean satisfied(int others) {
            return exact ? others == count : others >= count;
        }
    }

    private static final class AttackSearch {
        private final Player attacker;
        private final Combat combat;
        private final Map<Card, GameEntity> declared;
        private final List<Card> creatures;
        private final int allowed;
        private final List<AttackGoal> goals;
        private final int originalTriggerValue;
        private final int maxTriggerGain;
        private int bestScore;
        private Map<Card, GameEntity> best = Map.of();

        AttackSearch(Player attacker, Combat combat, Map<Card, GameEntity> declared,
                     List<Card> creatures, int allowed, List<AttackGoal> goals) {
            this.attacker = attacker;
            this.combat = combat;
            this.declared = declared;
            this.creatures = creatures;
            this.allowed = allowed;
            this.goals = goals;
            this.originalTriggerValue = triggerValue(declared.keySet());
            this.maxTriggerGain = goals.stream().mapToInt(AttackGoal::value).sum() - originalTriggerValue;
        }

        void complete(Map<Card, GameEntity> alternative, List<Card> available, int start, int needed, int cost) {
            AITimeoutTracker.check();
            if (maxTriggerGain - cost <= bestScore) {
                return;
            }
            if (needed == 0) {
                int violations = combat.getAttackConstraints().countViolations(alternative);
                if (violations < 0 || violations > allowed) {
                    return;
                }
                int defense = defenseCost(attacker, creatures, alternative);
                if (defense >= TRIGGER_VALUE) {
                    return;
                }
                int score = triggerValue(alternative.keySet()) - originalTriggerValue - cost - defense;
                if (score > bestScore) {
                    bestScore = score;
                    best = new LinkedHashMap<>(alternative);
                }
                return;
            }
            for (int i = start; i <= available.size() - needed; i++) {
                Card partner = available.get(i);
                for (GameEntity defender : combat.getDefenders()) {
                    if (defender instanceof Player && canIncludeUntaxedAttacker(partner, defender, declared)) {
                        alternative.put(partner, defender);
                        complete(alternative, available, i + 1, needed - 1,
                                cost + extraAttackCost(partner, defender, declared, combat));
                        alternative.remove(partner);
                    }
                }
            }
        }

        private int triggerValue(Collection<Card> attackers) {
            int value = 0;
            for (AttackGoal goal : goals) {
                if (goal.satisfied(attackers)) {
                    value += goal.value();
                }
            }
            return value;
        }
    }

    private static boolean canIncludeUntaxedAttacker(Card card, GameEntity defender, Map<Card, GameEntity> declared) {
        if (declared.containsKey(card)) {
            return defender.equals(declared.get(card));
        }
        return CombatUtil.canAttack(card, defender)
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
