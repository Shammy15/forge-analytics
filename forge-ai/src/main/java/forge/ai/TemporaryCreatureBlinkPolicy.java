package forge.ai;

import forge.ai.ability.TemporaryCreatureBlinkAi;
import forge.game.card.CardCollectionView;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;

import java.util.function.Predicate;

/** Preserves a creature in response to a delayed effect that tracks its battlefield identity. */
final class TemporaryCreatureBlinkPolicy {
    private TemporaryCreatureBlinkPolicy() {}

    static SpellAbility respondToOwnAbility(Player player, SpellAbility top, CardCollectionView availableCards,
                                             Predicate<SpellAbility> approved) {
        if (!top.isTrigger() || !TemporaryCreatureBlinkAi.isDelayedRemoval(top.getTrigger())) {
            return null;
        }
        for (SpellAbility candidate : ComputerUtilAbility.getSpellAbilities(availableCards, player)) {
            if (TemporaryCreatureBlinkAi.isReturnBlink(candidate) && approved.test(candidate)
                    && TemporaryCreatureBlinkAi.targetsReturningCreature(candidate, top.getTrigger())) {
                return candidate;
            }
        }
        return null;
    }

}
