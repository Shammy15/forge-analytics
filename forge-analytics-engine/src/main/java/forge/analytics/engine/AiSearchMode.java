package forge.analytics.engine;

import forge.game.Game;

import java.util.Locale;

public enum AiSearchMode {
    HEURISTIC,
    FLAT_MONTE_CARLO;

    public static AiSearchMode parse(String value) {
        return switch (value) {
            case "heuristic" -> HEURISTIC;
            case "flat-monte-carlo" -> FLAT_MONTE_CARLO;
            default -> throw new IllegalArgumentException("Choose heuristic or flat-monte-carlo for --ai-search.");
        };
    }

    public String option() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    void configure(Game game) {
        game.AI_FLAT_MONTE_CARLO = this == FLAT_MONTE_CARLO;
        game.AI_FLAT_MONTE_CARLO_MAX = this == FLAT_MONTE_CARLO;
    }
}
