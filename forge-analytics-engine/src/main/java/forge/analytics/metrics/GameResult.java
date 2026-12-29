package forge.analytics.metrics;

import java.util.List;
import java.util.Map;

/** JSON result for one rules-completed game. Seat numbers are one-based. */
public record GameResult(int schemaVersion, long seed, int focusSeat, String forgeVersion,
                         String javaVersion, String assetsDirectory, Integer startingSeat,
                         String endReason, boolean draw, Integer winningSeat, int finalGameTurn,
                         long elapsedMillis, List<String> incompleteMetricsReasons, List<SeatResult> seats,
                         List<String> gameLog, String aiSearchMode, List<TurnActivity> turnActivity,
                         List<Cast> casts, List<BattlefieldEntry> battlefieldEntries,
                         List<BattlefieldExit> battlefieldExits, List<PlayerDamage> playerDamage,
                         List<Attack> attacks, List<TriggerResolution> triggerResolutions, List<ManaProduction> manaProduction,
                         List<TurnState> turnStates) {
    public static final int CURRENT_SCHEMA_VERSION = 6;

    public GameResult {
        incompleteMetricsReasons = List.copyOf(incompleteMetricsReasons);
        seats = List.copyOf(seats);
        gameLog = gameLog == null ? List.of() : List.copyOf(gameLog);
        turnActivity = turnActivity == null ? List.of() : List.copyOf(turnActivity);
        casts = casts == null ? List.of() : List.copyOf(casts);
        battlefieldEntries = battlefieldEntries == null ? List.of() : List.copyOf(battlefieldEntries);
        battlefieldExits = battlefieldExits == null ? List.of() : List.copyOf(battlefieldExits);
        playerDamage = playerDamage == null ? List.of() : List.copyOf(playerDamage);
        attacks = attacks == null ? List.of() : List.copyOf(attacks);
        manaProduction = manaProduction == null ? List.of() : List.copyOf(manaProduction);
        turnStates = turnStates == null ? List.of() : List.copyOf(turnStates);
        triggerResolutions = triggerResolutions == null ? List.of() : List.copyOf(triggerResolutions);
    }

    public record SeatResult(int seat, DeckInput deck, String aiProfile, String aiProfileSha256,
                             boolean won, String lossReason, Integer lossGameTurn, int mulligans,
                             Integer ownTurns, Integer extraTurns, Integer cardsDrawn, Integer damageDealt,
                             Integer damageTaken, Integer landsPlayed, Integer completedOwnTurns,
                             Integer ownTurnsWithoutLandPlay, Integer ownTurnsEndingWithEmptyHand,
                             List<String> commanders) {
        public SeatResult {
            commanders = commanders == null ? List.of() : List.copyOf(commanders);
        }
    }

    public record TurnActivity(int gameTurn, int activeSeat, boolean completed, List<SeatActivity> seats) {
        public TurnActivity {
            seats = List.copyOf(seats);
        }
    }

    public record SeatActivity(int seat, Integer cardsDrawn, int spellsCast, int landsPlayed, int damageDealt,
                               int damageTaken, int nonlandEntries, int tokenEntries, int nonlandExits,
                               int opposingObjectResolutions, Integer endHandSize) {}

    public record Cast(int gameTurn, int seat, int cardId, String card, String origin, boolean commander,
                       boolean creature, int manaValue, int manaSpent, String alternativeCost, int tokenManaSpent, String phase) {}

    public record BattlefieldEntry(int gameTurn, int seat, int cardId, String card, boolean token, boolean commander, String phase) {}

    public record BattlefieldExit(int gameTurn, int seat, int cardId, String card, boolean token,
                                  boolean commander, String destination, String phase) {}

    public record PlayerDamage(int gameTurn, int sourceSeat, int targetSeat, int cardId, int amount,
                               boolean combat, boolean token, boolean commander, String phase) {}

    public record Attack(int gameTurn, int seat, int cardId, boolean token, boolean commander,
                         Integer defendingSeat, String phase) {}

    public record TriggerResolution(int gameTurn, int seat, int cardId, String card, String triggerType,
                                    String description, boolean fizzled, String phase, String scriptedDescription,
                                    String executeKey) {}

    public record ManaProduction(int gameTurn, int seat, int cardId, String card, boolean token, int amount, String phase) {}

    public record TurnState(int gameTurn, int activeSeat, String boundary, Integer precedingCompletedTurn,
                            List<SeatState> seats) {
        public TurnState {
            seats = List.copyOf(seats);
        }
    }

    public record SeatState(int seat, int life, boolean eliminated, List<PermanentState> battlefield,
                            List<CardState> hand, List<CardState> graveyard, List<CardState> command,
                            List<FloatingMana> manaPool, List<CommanderDamage> commanderDamage) {
        public SeatState {
            battlefield = List.copyOf(battlefield);
            hand = List.copyOf(hand);
            graveyard = List.copyOf(graveyard);
            command = List.copyOf(command);
            manaPool = List.copyOf(manaPool);
            commanderDamage = List.copyOf(commanderDamage);
        }
    }

    public record CardState(int cardId, String name, String type, String manaCost, int manaValue,
                            int ownerSeat, boolean commander, boolean token, List<String> types, List<String> subtypes) {
        public CardState {
            types = List.copyOf(types);
            subtypes = List.copyOf(subtypes);
        }
    }

    public record PermanentState(CardState card, boolean tapped, boolean summoningSick, boolean phasedOut,
                                 Integer power, Integer toughness, int markedDamage, Map<String, Integer> counters,
                                 Integer attachedToId, String attachedToLabel, List<String> potentialManaAbilities) {
        public PermanentState {
            counters = Map.copyOf(counters);
            potentialManaAbilities = List.copyOf(potentialManaAbilities);
        }
    }

    public record FloatingMana(String symbol, boolean restricted, Integer sourceCardId, boolean tokenSource) {}

    public record CommanderDamage(int commanderId, String commander, int ownerSeat, int amount) {}

    public record DeckInput(String path, String name, String sha256) {}
}
