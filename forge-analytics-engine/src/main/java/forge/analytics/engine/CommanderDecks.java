package forge.analytics.engine;

import forge.deck.Deck;
import forge.deck.DeckFormat;
import forge.deck.DeckRecognizer;
import forge.deck.io.DeckSerializer;
import forge.util.FileSection;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;

public final class CommanderDecks {
    private CommanderDecks() {}

    public static Deck read(Path path, byte[] contents) {
        String filename = path.getFileName().toString();
        String lowerName = filename.toLowerCase(Locale.ROOT);
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(contents)).toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Commander deck must be UTF-8: " + path, e);
        }
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }

        Deck deck;
        if (lowerName.endsWith(".dck")) {
            deck = DeckSerializer.fromSections(FileSection.parseSections(text.lines().toList()));
        } else if (lowerName.endsWith(".txt")) {
            deck = importText(path, filename.substring(0, filename.length() - 4), text);
        } else {
            throw new IllegalArgumentException("Expected a .dck or .txt Commander deck: " + path);
        }
        String problem = DeckFormat.Commander.getDeckConformanceProblem(deck);
        if (problem != null) {
            throw new IllegalArgumentException("Invalid Commander deck " + path + ": " + problem);
        }
        return deck;
    }

    private static Deck importText(Path path, String filename, String text) {
        String[] lines = text.lines().toArray(String[]::new);
        boolean commanderDeclared = text.lines().map(line -> line.strip().toLowerCase(Locale.ROOT)).anyMatch(line ->
                line.equals("commander") || line.equals("commander:") || line.equals("[commander]")
                        || line.startsWith("cm:") || line.endsWith("#!commander"));
        if (!commanderDeclared) {
            throw new IllegalArgumentException("Add an explicit Commander section to " + path);
        }
        DeckRecognizer recognizer = new DeckRecognizer();
        recognizer.setDeckFormatConstraint(DeckFormat.Commander);
        Deck deck = new Deck(filename);
        for (DeckRecognizer.Token token : recognizer.parseCardList(lines)) {
            switch (token.getType()) {
                case LEGAL_CARD -> deck.getOrCreate(token.getTokenSection()).add(token.getCard(), token.getQuantity());
                case DECK_NAME -> deck.setName(token.getText());
                case DECK_SECTION_NAME, COMMENT, CARD_TYPE, CARD_CMC, CARD_RARITY, MANA_COLOUR -> { }
                default -> throw new IllegalArgumentException("Could not import deck " + path + ": " + token.getText()
                        + " (" + token.getType() + ")");
            }
        }
        return deck;
    }
}
