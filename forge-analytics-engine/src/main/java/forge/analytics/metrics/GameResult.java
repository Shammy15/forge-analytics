package forge.analytics.metrics;

import java.util.List;

/** JSON result for one rules-completed game. Seat numbers are one-based. */
public record GameResult(int schemaVersion, long seed, int focusSeat, String forgeVersion,
                         String javaVersion, String assetsDirectory, Integer startingSeat,
                         String endReason, boolean draw, Integer winningSeat, int finalGameTurn,
                         long elapsedMillis, List<String> incompleteMetricsReasons, List<SeatResult> seats,
                         List<String> gameLog, String aiSearchMode) {
    public static final int CURRENT_SCHEMA_VERSION = 3;

    public GameResult {
        incompleteMetricsReasons = List.copyOf(incompleteMetricsReasons);
        seats = List.copyOf(seats);
        gameLog = gameLog == null ? List.of() : List.copyOf(gameLog);
    }

    public record SeatResult(int seat, DeckInput deck, String aiProfile, String aiProfileSha256,
                             boolean won, String lossReason, Integer lossGameTurn, int mulligans,
                             Integer ownTurns, Integer extraTurns, Integer cardsDrawn, Integer damageDealt,
                             Integer damageTaken, Integer landsPlayed, Integer completedOwnTurns,
                             Integer ownTurnsWithoutLandPlay, Integer ownTurnsEndingWithEmptyHand) {}

    public record DeckInput(String path, String name, String sha256) {}
}
