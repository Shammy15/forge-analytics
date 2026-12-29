package forge.analytics;

import forge.analytics.engine.CommanderDecks;
import forge.deck.Deck;
import forge.deck.DeckSection;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** Sample saved decklists, including nested folders, independently of the game's RNG. */
final class SavedCommanderOpponents {
    private SavedCommanderOpponents() {}

    static List<Path> eligible(Path saved, Path precons, Path target) throws IOException {
        Set<Map<String, Integer>> excluded = new HashSet<>();
        excluded.add(contents(CommanderDecks.read(target, Files.readAllBytes(target))));
        if (Files.isDirectory(precons)) {
            for (Path path : deckFiles(precons)) {
                addIfValid(path, excluded);
            }
        }
        List<Path> opponents = new ArrayList<>();
        for (Path path : deckFiles(saved)) {
            if (!path.startsWith(precons) && addIfValid(path, excluded)) {
                opponents.add(path);
            }
        }
        if (opponents.size() < 3) {
            throw new IOException("Random opponents require three distinct saved Commander decks besides the target. "
                    + "Found " + opponents.size() + " eligible decks in " + saved + ".");
        }
        return List.copyOf(opponents);
    }

    private static List<Path> deckFiles(Path directory) throws IOException {
        try (var paths = Files.walk(directory)) {
            return paths.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .filter(path -> {
                        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                        return name.endsWith(".dck") || name.endsWith(".txt");
                    }).sorted().toList();
        }
    }

    private static boolean addIfValid(Path path, Set<Map<String, Integer>> seen) throws IOException {
        try {
            return seen.add(contents(CommanderDecks.read(path, Files.readAllBytes(path))));
        } catch (IllegalArgumentException invalidDeck) {
            return false;
        }
    }

    // Ignore filenames, metadata, ordering and printings when identifying copies of the same list.
    private static Map<String, Integer> contents(Deck deck) {
        Map<String, Integer> cards = new HashMap<>();
        for (var section : deck) {
            if (section.getKey() == DeckSection.Main || section.getKey() == DeckSection.Commander) {
                for (var card : section.getValue()) {
                    cards.merge(section.getKey() + "/" + card.getKey().getName(), card.getValue(), Integer::sum);
                }
            }
        }
        return cards;
    }

    static List<Path> sample(List<Path> opponents, long seed) {
        List<Path> shuffled = new ArrayList<>(opponents);
        Collections.shuffle(shuffled, new Random(seed));
        return List.copyOf(shuffled.subList(0, 3));
    }
}
