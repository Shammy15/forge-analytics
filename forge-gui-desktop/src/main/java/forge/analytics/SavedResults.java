package forge.analytics;

import forge.localinstance.properties.ForgeConstants;
import forge.util.FileUtil;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class SavedResults {
    static final Path DIRECTORY = Path.of(ForgeConstants.USER_DIR, "analytics").toAbsolutePath().normalize();
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HHmmss");
    private static final Pattern INVALID = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]");

    record Entry(Path path, String name, boolean batch, LocalDateTime updated) {}

    private SavedResults() {}

    static String deckName(String path) {
        return Path.of(path).getFileName().toString().replaceFirst("(?i)\\.(dck|txt)$", "");
    }

    static Path output(String requested, String deck, boolean batch) throws IOException {
        String name = requested.strip();
        if (name.isEmpty()) {
            String prefix = INVALID.matcher(deck).replaceAll("-").replaceFirst("^\\.+", "");
            name = prefix + (batch ? " - Batch - " : " - Game - ") + LocalDateTime.now().format(TIMESTAMP);
        }
        if (!batch && name.toLowerCase(Locale.ROOT).endsWith(".json")) {
            name = name.substring(0, name.length() - 5).strip();
        }
        if (name.isEmpty() || name.startsWith(".") || name.endsWith(".")
                || INVALID.matcher(name).find()
                || name.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(\\..*)?")) {
            throw new IOException("Use a result name without path separators, reserved characters or leading dots.");
        }
        Files.createDirectories(DIRECTORY);
        Path output = DIRECTORY.resolve(batch ? name : name + ".json");
        if (Files.exists(output, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("A result with this name already exists. Choose a different name.");
        }
        return output;
    }

    /** Publish an imported batch only after its replay files and input decks have been copied. */
    static Path saveBatch(Path source, String name) throws IOException {
        Path destination = output(name, source.getFileName().toString(), true);
        Path staging = Files.createTempDirectory(DIRECTORY, ".import-");
        try {
            try (var folders = Files.newDirectoryStream(source, "{input,lineup}-*")) {
                for (Path folder : folders) {
                    if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) {
                        continue;
                    }
                    Path target = Files.createDirectory(staging.resolve(folder.getFileName()));
                    try (var files = Files.newDirectoryStream(folder)) {
                        for (Path file : files) {
                            if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                                Files.copy(file, target.resolve(file.getFileName()));
                            }
                        }
                    }
                }
            }
            Path summary = staging.resolve(CommanderAnalyticsBatch.SUMMARY_FILE);
            Files.copy(source.resolve(CommanderAnalyticsBatch.SUMMARY_FILE), summary);
            for (var game : CommanderAnalyticsBatch.read(summary).games()) {
                if (game.replay() != null) {
                    Path replay = staging.resolve(game.replay()).normalize();
                    if (!replay.startsWith(staging) || !Files.isRegularFile(replay)) {
                        throw new IOException("Cannot save the batch because a replay is missing: " + game.replay());
                    }
                }
            }
            return Files.move(staging, destination);
        } finally {
            if (Files.exists(staging)) {
                FileUtil.deleteDirectory(staging.toFile());
            }
        }
    }

    static List<Entry> list() throws IOException {
        Files.createDirectories(DIRECTORY);
        List<Entry> entries = new ArrayList<>();
        try (var paths = Files.newDirectoryStream(DIRECTORY)) {
            for (Path path : paths) {
                String name = path.getFileName().toString();
                if (name.startsWith(".")) {
                    continue;
                }
                boolean batch = Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS);
                Path file = batch ? path.resolve(CommanderAnalyticsBatch.SUMMARY_FILE) : path;
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                        || (!batch && !name.toLowerCase(Locale.ROOT).endsWith(".json"))) {
                    continue;
                }
                LocalDateTime updated = LocalDateTime.ofInstant(Files.getLastModifiedTime(file).toInstant(),
                        ZoneId.systemDefault());
                entries.add(new Entry(path, batch ? name : name.substring(0, name.length() - 5), batch, updated));
            }
        }
        entries.sort(Comparator.comparing(Entry::updated).reversed().thenComparing(Entry::name));
        return entries;
    }
}
