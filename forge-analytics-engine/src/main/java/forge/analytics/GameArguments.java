package forge.analytics;

import forge.analytics.engine.AiSearchMode;
import forge.analytics.engine.ForgeCommander.SeatInput;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

record GameArguments(Path assets, long seed, Path output, int targetSeat, List<SeatInput> seats, AiSearchMode searchMode, int timeoutSeconds) {
    private static final String DEFAULT_PROFILE = "Default";

    static GameArguments parse(String[] args) {
        Map<String, String> options = new HashMap<>();
        List<String> opponents = new ArrayList<>();
        List<String> profiles = new ArrayList<>();
        for (int i = 0; i < args.length; i += 2) {
            String option = args[i];
            if (i + 1 == args.length || args[i + 1].startsWith("--") || args[i + 1].isBlank()) {
                throw new IllegalArgumentException("Missing value for " + option);
            }
            String value = args[i + 1];
            switch (option) {
                case "--opponent-deck" -> opponents.add(value);
                case "--opponent-profile" -> profiles.add(value);
                case "--assets", "--seed", "--output", "--target-deck", "--target-seat", "--target-profile", "--ai-search", "--game-timeout-seconds" -> {
                    if (options.putIfAbsent(option, value) != null) {
                        throw new IllegalArgumentException("Specify " + option + " only once.");
                    }
                }
                default -> throw new IllegalArgumentException("Unknown option: " + option);
            }
        }

        Path assets = Path.of(required(options, "--assets")).toAbsolutePath().normalize();
        Path output = Path.of(required(options, "--output")).toAbsolutePath().normalize();
        long seed = Long.parseLong(required(options, "--seed"));
        int targetSeat = Integer.parseInt(options.getOrDefault("--target-seat", "1"));
        if (targetSeat < 1 || targetSeat > 4) {
            throw new IllegalArgumentException("Target seat must be between 1 and 4.");
        }
        SeatInput target = new SeatInput(Path.of(required(options, "--target-deck")),
                options.getOrDefault("--target-profile", DEFAULT_PROFILE));
        if (opponents.size() != 3) {
            throw new IllegalArgumentException("Specify --opponent-deck exactly three times.");
        }
        if (!profiles.isEmpty() && profiles.size() != 3) {
            throw new IllegalArgumentException("Specify --opponent-profile three times or omit it for Default AI.");
        }

        List<SeatInput> seats = new ArrayList<>();
        for (int i = 0; i < opponents.size(); i++) {
            seats.add(new SeatInput(Path.of(opponents.get(i)), profiles.isEmpty() ? DEFAULT_PROFILE : profiles.get(i)));
        }
        seats.add(targetSeat - 1, target);
        int timeout = Integer.parseInt(options.getOrDefault("--game-timeout-seconds", "120"));
        if (timeout < 1 || timeout > 360) {
            throw new IllegalArgumentException("Game timeout must be between 1 and 360 seconds.");
        }
        return new GameArguments(assets, seed, output, targetSeat, List.copyOf(seats),
                AiSearchMode.parse(options.getOrDefault("--ai-search", "heuristic")), timeout);
    }

    private static String required(Map<String, String> options, String option) {
        String value = options.get(option);
        if (value == null) {
            throw new IllegalArgumentException("Required option: " + option);
        }
        return value;
    }
}
