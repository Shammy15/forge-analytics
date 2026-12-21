package forge.analytics.engine;

import forge.ai.ArthurAttackAi;
import forge.ai.ComputerUtilAbility;
import forge.ai.ComputerUtilCost;
import forge.ai.ability.ArthurBlinkAi;
import forge.ai.simulation.GameCopier;
import forge.game.Game;
import forge.game.GameEntity;
import forge.game.GameLogEntryType;
import forge.game.ability.ApiType;
import forge.game.card.Card;
import forge.game.card.CardCollection;
import forge.game.combat.Combat;
import forge.game.combat.CombatUtil;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.trigger.Trigger;
import forge.game.zone.ZoneType;
import forge.util.MyRandom;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

final class ArthurDiagnostics {
    private static final Set<String> BLINK_CARDS = Set.of("Cloudshift", "Ephemerate", "Essence Flux",
            "Parting Gust", "Twining Twins", "Restoration Angel");

    private final Game game;
    private final Set<Integer> observedReturns = new HashSet<>();
    private final Set<Integer> affordableReturns = new HashSet<>();
    private int missedAttacks;

    ArthurDiagnostics(Game game) {
        this.game = game;
    }

    void onPriority(Player player, PhaseType phase) {
        if (phase.ordinal() < PhaseType.COMBAT_DECLARE_ATTACKERS.ordinal()
                || phase.ordinal() > PhaseType.COMBAT_END.ordinal()) {
            return;
        }
        List<Trigger> returns = new ArrayList<>(game.getTriggerHandler().getPendingDelayedTriggers());
        for (var item : game.getStack()) {
            Trigger trigger = item.getSpellAbility().getTrigger();
            if (trigger != null) {
                returns.add(trigger);
            }
        }
        for (Trigger trigger : returns) {
            if (!ArthurBlinkAi.isArthurReturn(trigger) || !player.equals(trigger.getSpawningAbility().getActivatingPlayer())) {
                continue;
            }
            observedReturns.add(trigger.getId());
            if (affordableReturns.contains(trigger.getId())) {
                continue;
            }
            for (Object remembered : trigger.getTriggerRemembered()) {
                if (remembered instanceof Card previous) {
                    Card target = game.getCardState(previous, null);
                    if (target != null && target.equalsWithGameTimestamp(previous) && target.isInPlay()
                            && !target.isToken() && target.getController().equals(player) && target.getOwner().equals(player)) {
                        String blink = affordableBlink(player, target);
                        if (blink != null && affordableReturns.add(trigger.getId())) {
                            log(player + " could blink " + target + " with " + blink
                                    + " before Arthur's return trigger resolved (" + phase + ").");
                        }
                    }
                }
            }
        }
    }

    private String affordableBlink(Player player, Card target) {
        if (player.getCardsIn(ZoneType.Hand).stream().noneMatch(card -> BLINK_CARDS.contains(card.getName()))) {
            return null;
        }

        // The mana planner can alter reservations and consume randomness even in payment tests.
        Random liveRandom = MyRandom.getRandom();
        MyRandom.setRandom(new Random(0));
        try {
            GameCopier copier = new GameCopier(game).withStack(true);
            copier.makeCopy();
            return payableBlink(copier.find(player), copier.find(target));
        } finally {
            MyRandom.setRandom(liveRandom);
        }
    }

    private static String payableBlink(Player player, Card target) {
        CardCollection hand = new CardCollection();
        for (Card card : player.getCardsIn(ZoneType.Hand)) {
            if (BLINK_CARDS.contains(card.getName())) {
                hand.add(card);
            }
        }
        for (SpellAbility option : ComputerUtilAbility.getSpellAbilities(hand, player)) {
            SpellAbility spell = option.copy(player);
            if (!spell.isSpell() || spell.isGiftPromised()) {
                continue;
            }
            if ("Restoration Angel".equals(spell.getHostCard().getName())) {
                if (!target.isCreature() || target.getType().hasCreatureType("Angel")) {
                    continue;
                }
            } else {
                if (spell.getApi() != ApiType.ChangeZone || !spell.usesTargeting()
                        || !spell.canTarget(target)) {
                    continue;
                }
                spell.getTargets().add(target);
            }
            if (spell.canPlay() && ComputerUtilCost.canPayCost(spell, player, false)) {
                return spell.getCardState().getName();
            }
        }
        return null;
    }

    void onAttackersDeclared(Player player) {
        Combat combat = game.getCombat();
        if (combat == null) {
            return;
        }
        Map<Card, GameEntity> declared = combat.getAttackersAndDefenders();
        List<Card> chosen = declared.keySet().stream().filter(card -> card.getController().equals(player)).toList();
        List<Card> creatures = player.getCreaturesInPlay().stream().toList();
        int allowedViolations = combat.getAttackConstraints().countViolations(declared);
        if (allowedViolations < 0) {
            return;
        }
        for (Card arthur : creatures) {
            if (!ArthurAttackAi.hasArthurTrigger(arthur) || (chosen.contains(arthur) && chosen.size() > 1)) {
                continue;
            }
            for (Card partner : creatures) {
                if (!arthur.equals(partner) && canAddPair(combat, declared, arthur, partner, allowedViolations)) {
                    missedAttacks++;
                    log(player + " could have attacked with " + arthur + " and " + partner
                            + " to trigger Arthur. Declared attackers: " + chosen + ".");
                    break;
                }
            }
        }
    }

    private boolean canAddPair(Combat combat, Map<Card, GameEntity> declared, Card arthur, Card partner,
                               int allowedViolations) {
        for (GameEntity arthurDefender : combat.getDefenders()) {
            if (!canInclude(declared, arthur, arthurDefender)) {
                continue;
            }
            for (GameEntity partnerDefender : combat.getDefenders()) {
                if (!canInclude(declared, partner, partnerDefender)) {
                    continue;
                }
                Map<Card, GameEntity> alternative = new HashMap<>(declared);
                alternative.put(arthur, arthurDefender);
                alternative.put(partner, partnerDefender);
                int violations = combat.getAttackConstraints().countViolations(alternative);
                if (violations >= 0 && violations <= allowedViolations) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean canInclude(Map<Card, GameEntity> declared, Card card, GameEntity defender) {
        return declared.containsKey(card) ? defender.equals(declared.get(card))
                : CombatUtil.canAttack(card, defender) && CombatUtil.getAttackCost(game, card, defender) == null;
    }

    String summary() {
        return "Arthur diagnostics: " + affordableReturns.size() + " of " + observedReturns.size()
                + " observed Arthur returns had a legal, affordable supported blink from hand; "
                + missedAttacks + " Arthur attacks with a legal, untaxed partner were not declared.";
    }

    private void log(String message) {
        game.getGameLog().add(GameLogEntryType.INFORMATION, "Arthur diagnostics — turn "
                + game.getPhaseHandler().getTurn() + ": " + message);
    }
}
