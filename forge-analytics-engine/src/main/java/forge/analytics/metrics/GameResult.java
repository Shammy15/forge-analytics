package forge.analytics.metrics;

import java.util.List;

/** JSON result for one rules-completed game. Seat numbers are one-based. */
public record GameResult(int schemaVersion, long seed, int focusSeat, String forgeVersion,
                         String javaVersion, String assetsDirectory, Integer startingSeat,
                         String endReason, boolean draw, Integer winningSeat, int finalGameTurn,
                         long elapsedMillis, List<String> incompleteMetricsReasons, List<SeatResult> seats,
                         List<String> gameLog, String aiSearchMode, List<TurnActivity> turnActivity,
                         List<Cast> casts, List<BattlefieldEntry> battlefieldEntries) {
    public static final int CURRENT_SCHEMA_VERSION = 4;

    public GameResult {
        incompleteMetricsReasons = List.copyOf(incompleteMetricsReasons);
        seats = List.copyOf(seats);
        gameLog = gameLog == null ? List.of() : List.copyOf(gameLog);
        turnActivity = turnActivity == null ? List.of() : List.copyOf(turnActivity);
        casts = casts == null ? List.of() : List.copyOf(casts);
        battlefieldEntries = battlefieldEntries == null ? List.of() : List.copyOf(battlefieldEntries);
    }

    public record SeatResult(int seat, DeckInput deck, String aiProfile, String aiProfileSha256,
                             boolean won, String lossReason, Integer lossGameTurn, int mulligans,
                             Integer ownTurns, Integer extraTurns, Integer cardsDrawn, Integer damageDealt,
                             Integer damageTaken, Integer landsPlayed, Integer completedOwnTurns,
                             Integer ownTurnsWithoutLandPlay, Integer ownTurnsEndingWithEmptyHand) {}

    public record TurnActivity(int gameTurn, int activeSeat, boolean completed, List<SeatActivity> seats) {
        public TurnActivity {
            seats = List.copyOf(seats);
        }
    }

    public record SeatActivity(int seat, Integer cardsDrawn, int spellsCast, int landsPlayed, int damageDealt,
                               int damageTaken, int nonlandEntries, int tokenEntries, int nonlandExits,
                               int opposingObjectResolutions, Integer endHandSize) {}

    public record Cast(int gameTurn, int seat, int cardId, String card, String origin, boolean commander,
                       boolean creature, int manaValue, int manaSpent, String alternativeCost) {}

    public record BattlefieldEntry(int gameTurn, int seat, int cardId, String card, boolean token) {}

    public record DeckInput(String path, String name, String sha256) {}
}
