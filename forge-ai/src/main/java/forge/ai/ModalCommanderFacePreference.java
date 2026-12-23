package forge.ai;

import forge.card.CardStateName;
import forge.game.card.Card;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;

import java.util.List;
import java.util.function.Predicate;

enum ModalCommanderFacePreference implements CommanderPlayPolicy {
    FRONT(CardStateName.Original),
    BACK(CardStateName.Backside);

    private final CardStateName face;

    ModalCommanderFacePreference(CardStateName face) {
        this.face = face;
    }

    @Override
    public SpellAbility choosePlay(Player player, List<SpellAbility> candidates, Predicate<SpellAbility> approved) {
        var phase = player.getGame().getPhaseHandler();
        if (!player.getGame().getStack().isEmpty()
                || !(phase.is(PhaseType.MAIN1, player) || phase.is(PhaseType.MAIN2, player))) {
            return null;
        }
        for (SpellAbility candidate : candidates) {
            if (isModalCommanderSpell(player, candidate) && candidate.getCardState().getStateName() == face) {
                SpellAbility copy = candidate.copy(player);
                if (approved.test(copy)) {
                    return copy;
                }
            }
        }
        return null;
    }

    @Override
    public boolean defers(Player player, SpellAbility candidate) {
        if (!isModalCommanderSpell(player, candidate) || candidate.getCardState().getStateName() == face) {
            return false;
        }
        var preferredState = candidate.getHostCard().getState(face);
        return preferredState != null && !preferredState.getType().isLand();
    }

    private static boolean isModalCommanderSpell(Player player, SpellAbility candidate) {
        Card host = candidate.getHostCard();
        return candidate.isSpell() && host.isModal() && host.isInZone(ZoneType.Command)
                && player.getCommanders().contains(host);
    }
}
