package forge.analytics;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import forge.analytics.metrics.GameResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.stream.Collectors;

final class CommanderAnalyticsBatch {
    static final String SUMMARY_FILE = "batch-summary.json";
    static final String RANDOM_OPPONENTS = "random-opponents";
    static final int RANDOM_GAMES = 40;
    private static final int GAMES_PER_LINEUP = 10;
    private static final int WORKERS = 2;
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().serializeNulls().create();

    private CommanderAnalyticsBatch() {}

    record Seat(String deck, String profile) {}

    record SeatTotals(int seat, GameResult.DeckInput deck, String profile, String profileSha256,
                      boolean won, List<String> commanders, Integer firstCommanderCastTurn, Integer firstCommanderEntryTurn,
                      long commanderCasts, long commanderEntries, long spells, long tokens,
                      long tokenAttacks, long tokenCombatDamage, long tokenManaProduced, long tokenManaSpentOnSpells,
                      long resolvedTriggers, Integer draws,
                      Integer damage, Integer completedOwnTurns, Map<String, Long> alternativeCasts,
                      Map<String, WindowTotals> commanderWindows, Integer firstCommanderOwnTurn,
                      Map<String, Long> commanderTriggers) {}

    record WindowTotals(long ownTurns, long spellsCast, long damageDealt, long nonlandEntries,
                        long opposingObjectResolutions, long quietTurns) {
        WindowTotals plus(WindowTotals other) {
            return new WindowTotals(ownTurns + other.ownTurns, spellsCast + other.spellsCast,
                    damageDealt + other.damageDealt, nonlandEntries + other.nonlandEntries,
                    opposingObjectResolutions + other.opposingObjectResolutions, quietTurns + other.quietTurns);
        }
    }

    record Game(int lineup, int game, long seed, String replay, long workerMillis, Long engineMillis,
                String forgeVersion, String javaVersion, Integer winner, Long initialTimeoutMillis,
                List<String> incompleteMetrics,
                List<SeatTotals> seats, String error, List<Seat> matchup, List<KeyPlay> keyPlays) {}

    record Lineup(int lineup, List<Seat> seats, int completed, int failed, int gamesWithCompleteMetrics,
                  long commanderCasts, long spells, long tokenEntries, long tokenCombatDamage,
                  long tokenManaProduced, long tokenManaSpentOnSpells, Map<String, Long> alternativeCasts,
                  Map<String, WindowTotals> commanderWindows) {}

    record Summary(int batchSchemaVersion, String mode, String search, long baseSeed, List<Long> seeds,
                   int plannedGames, long wallMillis, List<Lineup> lineups, List<Game> games) {}

    static Summary read(Path path) throws IOException {
        try (var reader = Files.newBufferedReader(path)) {
            Summary summary = JSON.fromJson(reader, Summary.class);
            if (summary == null || (summary.batchSchemaVersion() < 1 || summary.batchSchemaVersion() > 3) || summary.lineups() == null
                    || summary.games() == null || summary.lineups().isEmpty()
                    || summary.lineups().stream().anyMatch(l -> l == null || l.seats() == null || l.seats().isEmpty())
                    || summary.games().stream().anyMatch(g -> g == null || g.seats() == null
                            || g.incompleteMetrics() == null)) {
                throw new IOException("Choose a supported Commander batch summary.");
            }
            return summary;
        } catch (JsonParseException | NullPointerException e) {
            throw new IOException("The file is not a valid Commander batch summary.", e);
        }
    }

    private record Job(int lineup, int game, long seed, List<Seat> seats) {}

    static Summary run(Path directory, String assets, String search, long baseSeed, List<Seat> selected,
                       boolean mirrors, Consumer<String> progress) throws Exception {
        List<List<Seat>> lineups = mirrors
                ? selected.stream().map(seat -> List.of(seat, seat, seat, seat)).toList()
                : List.of(List.copyOf(selected));
        return run(directory, assets, search, baseSeed, lineups, mirrors ? "mirrors" : "lineup",
                List.of(), progress);
    }

    static Summary runRandom(Path directory, String assets, String search, long baseSeed, Seat target,
                             Path saved, Path precons, Consumer<String> progress) throws Exception {
        List<Path> pool = SavedCommanderOpponents.eligible(saved, precons, Path.of(target.deck()));
        return run(directory, assets, search, baseSeed, List.of(List.of(target)), RANDOM_OPPONENTS,
                pool, progress);
    }

    private static Summary run(Path directory, String assets, String search, long baseSeed,
                               List<List<Seat>> lineups, String mode, List<Path> opponents,
                               Consumer<String> progress) throws Exception {
        Files.createDirectory(directory);
        Map<Path, String> copies = new LinkedHashMap<>();
        List<List<Seat>> savedLineups = new ArrayList<>();
        for (List<Seat> lineup : lineups) {
            List<Seat> seats = new ArrayList<>();
            for (Seat seat : lineup) {
                seats.add(copySeat(directory, copies, seat));
            }
            savedLineups.add(List.copyOf(seats));
        }
        List<Long> seeds = new ArrayList<>();
        Random random = new Random(baseSeed);
        int gameCount = RANDOM_OPPONENTS.equals(mode) ? RANDOM_GAMES : GAMES_PER_LINEUP;
        for (int i = 0; i < gameCount; i++) {
            seeds.add(i == 0 ? baseSeed : random.nextLong());
        }
        long started = System.nanoTime();
        List<Game> results = new ArrayList<>();
        Summary summary = save(directory, mode, search, baseSeed, seeds, savedLineups, results, started);
        ExecutorService pool = Executors.newFixedThreadPool(WORKERS);
        try {
            ExecutorCompletionService<Game> pending = new ExecutorCompletionService<>(pool);
            for (int n = 0; n < savedLineups.size(); n++) {
                Path folder = Files.createDirectory(directory.resolve("lineup-" + (n + 1)));
                for (int i = 0; i < seeds.size(); i++) {
                    long seed = seeds.get(i);
                    List<Seat> seats = new ArrayList<>(savedLineups.get(n));
                    if (RANDOM_OPPONENTS.equals(mode)) {
                        for (Path path : SavedCommanderOpponents.sample(opponents, seed)) {
                            seats.add(copySeat(directory, copies, new Seat(path.toString(), "Default")));
                        }
                    }
                    Job job = new Job(n + 1, i + 1, seed, List.copyOf(seats));
                    pending.submit(() -> play(directory, folder, assets, search, job));
                }
            }
            int planned = summary.plannedGames();
            for (int i = 0; i < planned; i++) {
                results.add(pending.take().get());
                summary = save(directory, mode, search, baseSeed, seeds, savedLineups, results, started);
                long failures = results.stream().filter(game -> game.error() != null).count();
                progress.accept("Batch " + results.size() + "/" + planned + " attempted, " + failures + " failed.");
            }
            return summary;
        } finally {
            pool.shutdownNow();
        }
    }

    private static Seat copySeat(Path directory, Map<Path, String> copies, Seat seat) throws IOException {
        Path source = Path.of(seat.deck()).toAbsolutePath().normalize();
        String copy = copies.get(source);
        if (copy == null) {
            Path input = Files.createDirectory(directory.resolve("input-" + (copies.size() + 1)));
            copy = Files.copy(source, input.resolve(source.getFileName())).toString();
            copies.put(source, copy);
        }
        return new Seat(copy, seat.profile());
    }

    private static Game play(Path directory, Path folder, String assets, String search, Job job)
            throws InterruptedException {
        Path output = folder.resolve("game-%02d.json".formatted(job.game()));
        List<String> args = new ArrayList<>(List.of("--assets", assets, "--ai-search", search,
                "--seed", Long.toString(job.seed()), "--output", output.toString()));
        addSeats(args, job.seats());
        long started = System.nanoTime();
        Long initialTimeoutMillis = null;
        try {
            try {
                AnalyticsWorker.runWorker(args);
            } catch (AnalyticsWorker.WorkerFailure failure) {
                if (!failure.timedOut()) {
                    throw failure;
                }
                initialTimeoutMillis = elapsed(started);
                args.addAll(List.of("--game-timeout-seconds", "360"));
                AnalyticsWorker.runWorker(args, 8);
            }
            GameResult result = AnalyticsResultViewer.read(output);
            if (result.seed() != job.seed() || result.schemaVersion() != GameResult.CURRENT_SCHEMA_VERSION
                    || !search.equals(result.aiSearchMode())) {
                throw new IOException("Worker result does not match the requested game.");
            }
            return new Game(job.lineup(), job.game(), job.seed(), directory.relativize(output).toString(),
                    elapsed(started), result.elapsedMillis(), result.forgeVersion(), result.javaVersion(),
                    result.winningSeat(), initialTimeoutMillis, result.incompleteMetricsReasons(), summarize(result),
                    null, job.seats(), KeyPlay.collect(result));
        } catch (IOException e) {
            return new Game(job.lineup(), job.game(), job.seed(), null, elapsed(started),
                    null, null, null, null, initialTimeoutMillis, List.of(), List.of(), e.getMessage(), job.seats(), List.of());
        }
    }

    static void addSeats(List<String> args, List<Seat> seats) {
        for (int i = 0; i < seats.size(); i++) {
            String role = i == 0 ? "--target" : "--opponent";
            Seat seat = seats.get(i);
            args.addAll(List.of(role + "-deck", seat.deck(), role + "-profile", seat.profile()));
        }
    }

    private static List<SeatTotals> summarize(GameResult result) {
        if (!result.incompleteMetricsReasons().isEmpty()) {
            return List.of();
        }
        return result.seats().stream().map(seat -> {
            int n = seat.seat();
            var commanderCasts = result.casts().stream().filter(c -> c.seat() == n && c.commander()).toList();
            var commanderEntries = result.battlefieldEntries().stream().filter(e -> e.seat() == n && e.commander()).toList();
            Map<String, Long> modes = result.casts().stream().filter(c -> c.seat() == n && c.alternativeCost() != null)
                    .collect(Collectors.groupingBy(GameResult.Cast::alternativeCost, LinkedHashMap::new, Collectors.counting()));
            Set<Integer> commanderIds = commanderEntries.stream().map(GameResult.BattlefieldEntry::cardId)
                    .collect(Collectors.toSet());
            Map<String, Long> commanderTriggers = result.triggerResolutions().stream()
                    .filter(t -> t.seat() == n && !t.fizzled() && commanderIds.contains(t.cardId()))
                    .collect(Collectors.groupingBy(t -> t.executeKey() == null ? t.triggerType() : t.executeKey(),
                            LinkedHashMap::new, Collectors.counting()));
            Integer firstOwnTurn = commanderEntries.isEmpty() ? null : (int) result.turnActivity().stream()
                    .filter(t -> t.activeSeat() == n && t.gameTurn() <= commanderEntries.get(0).gameTurn()).count();
            return new SeatTotals(n, seat.deck(), seat.aiProfile(), seat.aiProfileSha256(), seat.won(), seat.commanders(),
                    commanderCasts.isEmpty() ? null : commanderCasts.get(0).gameTurn(),
                    commanderEntries.isEmpty() ? null : commanderEntries.get(0).gameTurn(),
                    commanderCasts.size(), commanderEntries.size(),
                    result.casts().stream().filter(c -> c.seat() == n).count(),
                    result.battlefieldEntries().stream().filter(e -> e.seat() == n && e.token()).count(),
                    result.attacks().stream().filter(a -> a.seat() == n && a.token()).count(),
                    result.playerDamage().stream().filter(d -> d.sourceSeat() == n && d.combat() && d.token())
                            .mapToLong(GameResult.PlayerDamage::amount).sum(),
                    result.manaProduction().stream().filter(m -> m.seat() == n && m.token())
                            .mapToLong(GameResult.ManaProduction::amount).sum(),
                    result.casts().stream().filter(c -> c.seat() == n).mapToLong(GameResult.Cast::tokenManaSpent).sum(),
                    result.triggerResolutions().stream().filter(t -> t.seat() == n && !t.fizzled()).count(),
                    seat.cardsDrawn(), seat.damageDealt(), seat.completedOwnTurns(), modes, commanderWindows(result, n),
                    firstOwnTurn, commanderTriggers);
        }).toList();
    }

    private static Map<String, WindowTotals> commanderWindows(GameResult result, int seat) {
        Map<Integer, GameResult.TurnState> starts = new LinkedHashMap<>();
        Map<Integer, GameResult.TurnState> ends = new LinkedHashMap<>();
        for (var state : result.turnStates()) {
            if ("START".equals(state.boundary())) {
                starts.put(state.gameTurn(), state);
                if (state.precedingCompletedTurn() != null) {
                    ends.put(state.precedingCompletedTurn(), state);
                }
            }
        }
        Map<String, WindowTotals> windows = new LinkedHashMap<>();
        Set<Integer> commanderIds = result.turnStates().stream().flatMap(state -> state.seats().stream())
                .flatMap(state -> state.command().stream())
                .filter(card -> card.commander() && card.ownerSeat() == seat)
                .map(GameResult.CardState::cardId).collect(Collectors.toSet());
        result.turnStates().stream().flatMap(state -> state.seats().stream()).flatMap(state -> state.battlefield().stream())
                .map(GameResult.PermanentState::card).filter(card -> card.commander() && card.ownerSeat() == seat)
                .map(GameResult.CardState::cardId).forEach(commanderIds::add);
        List<GameResult.BattlefieldEntry> commanderEntries = result.battlefieldEntries().stream()
                .filter(e -> e.commander() && commanderIds.contains(e.cardId())).toList();
        int firstEntry = commanderEntries.stream().filter(e -> e.seat() == seat)
                .mapToInt(GameResult.BattlefieldEntry::gameTurn).min().orElse(Integer.MAX_VALUE);
        Set<Integer> zoneChangeTurns = commanderEntries.stream().map(GameResult.BattlefieldEntry::gameTurn)
                .collect(Collectors.toSet());
        result.battlefieldExits().stream().filter(e -> e.commander() && commanderIds.contains(e.cardId()))
                .map(GameResult.BattlefieldExit::gameTurn).forEach(zoneChangeTurns::add);
        for (var turn : result.turnActivity()) {
            var start = starts.get(turn.gameTurn());
            var end = ends.get(turn.gameTurn());
            if (turn.activeSeat() != seat || !turn.completed() || start == null || end == null
                    || end.seats().get(seat - 1).eliminated()) {
                continue;
            }
            Set<Integer> before = commandersInPlay(start, seat);
            Set<Integer> after = commandersInPlay(end, seat);
            String window;
            if (zoneChangeTurns.contains(turn.gameTurn()) || !before.equals(after)) {
                window = "transition";
            } else if (!before.isEmpty()) {
                window = "presentAtBothBoundaries";
            } else {
                window = turn.gameTurn() < firstEntry ? "beforeFirstEntry" : "absentAfterEntry";
            }
            var row = turn.seats().get(seat - 1);
            boolean quiet = row.spellsCast() == 0 && row.damageDealt() == 0 && row.nonlandEntries() == 0
                    && row.opposingObjectResolutions() == 0;
            windows.merge(window, new WindowTotals(1, row.spellsCast(), row.damageDealt(), row.nonlandEntries(),
                    row.opposingObjectResolutions(), quiet ? 1 : 0), WindowTotals::plus);
        }
        return windows;
    }

    private static Set<Integer> commandersInPlay(GameResult.TurnState state, int seat) {
        return state.seats().get(seat - 1).battlefield().stream()
                .filter(permanent -> !permanent.phasedOut() && permanent.card().commander()
                        && permanent.card().ownerSeat() == seat)
                .map(permanent -> permanent.card().cardId()).collect(Collectors.toSet());
    }

    private static Summary save(Path directory, String mode, String search, long baseSeed,
                                List<Long> seeds, List<List<Seat>> lineups, List<Game> games, long started)
            throws IOException {
        List<Lineup> totals = new ArrayList<>();
        for (int i = 0; i < lineups.size(); i++) {
            int lineup = i + 1;
            List<Game> completed = games.stream().filter(g -> g.lineup() == lineup && g.error() == null).toList();
            List<SeatTotals> seats = completed.stream().flatMap(g -> g.seats().stream())
                    .filter(seat -> !RANDOM_OPPONENTS.equals(mode) || seat.seat() == 1).toList();
            Map<String, Long> modes = new LinkedHashMap<>();
            Map<String, WindowTotals> windows = new LinkedHashMap<>();
            for (SeatTotals seat : seats) {
                seat.alternativeCasts().forEach((cost, count) -> modes.merge(cost, count, Long::sum));
                seat.commanderWindows().forEach((window, counts) -> windows.merge(window, counts, WindowTotals::plus));
            }
            totals.add(new Lineup(lineup, lineups.get(i), completed.size(),
                    (int) games.stream().filter(g -> g.lineup() == lineup && g.error() != null).count(),
                    (int) completed.stream().filter(g -> g.incompleteMetrics().isEmpty()).count(),
                    seats.stream().mapToLong(SeatTotals::commanderCasts).sum(),
                    seats.stream().mapToLong(SeatTotals::spells).sum(),
                    seats.stream().mapToLong(SeatTotals::tokens).sum(),
                    seats.stream().mapToLong(SeatTotals::tokenCombatDamage).sum(),
                    seats.stream().mapToLong(SeatTotals::tokenManaProduced).sum(),
                    seats.stream().mapToLong(SeatTotals::tokenManaSpentOnSpells).sum(), modes, windows));
        }
        Summary summary = new Summary(3, mode, search, baseSeed, List.copyOf(seeds),
                lineups.size() * seeds.size(), elapsed(started), totals,
                games.stream().sorted(Comparator.comparingInt(Game::lineup).thenComparingInt(Game::game)).toList());
        Path temporary = directory.resolve("batch-summary.tmp");
        Files.writeString(temporary, JSON.toJson(summary) + "\n");
        Files.move(temporary, directory.resolve(SUMMARY_FILE), StandardCopyOption.REPLACE_EXISTING);
        return summary;
    }

    private static long elapsed(long started) {
        return (System.nanoTime() - started) / 1_000_000;
    }
}
