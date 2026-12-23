package forge.ai;

import forge.game.player.Player;
import forge.game.spellability.SpellAbility;

import java.util.List;
import java.util.function.Predicate;

/** Optional pilot preferences, separate from shared AI heuristics and payment checks. */
interface CommanderPlayPolicy {
    CommanderPlayPolicy DEFAULT = (player, candidates, approved) -> null;

    static CommanderPlayPolicy forPlayer(Player player) {
        String face = AiProfileUtil.getProperty(player, AiProps.MODAL_COMMANDER_FACE_PREFERENCE).trim();
        if ("front".equalsIgnoreCase(face)) {
            return ModalCommanderFacePreference.FRONT;
        }
        if ("back".equalsIgnoreCase(face)) {
            return ModalCommanderFacePreference.BACK;
        }
        return DEFAULT;
    }

    SpellAbility choosePlay(Player player, List<SpellAbility> candidates, Predicate<SpellAbility> approved);

    default boolean defers(Player player, SpellAbility candidate) {
        return false;
    }
}
