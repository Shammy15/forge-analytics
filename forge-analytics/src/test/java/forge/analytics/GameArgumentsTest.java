package forge.analytics;

import forge.analytics.engine.ForgeCommander.SeatInput;
import org.testng.annotations.Test;

import java.nio.file.Path;
import java.util.List;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertThrows;

public class GameArgumentsTest {
    private static final String[] REQUIRED = {
            "--assets", "forge-gui", "--seed", "-123", "--output", "result.json", "--target-deck", "my deck.txt"
    };

    @Test
    public void insertsTargetInRequestedSeatAndPreservesOpponentOrder() {
        GameArguments result = GameArguments.parse(args(
                "--opponent-deck", "first.dck", "--opponent-deck", "second.dck", "--opponent-deck", "third.txt",
                "--opponent-profile", "Default", "--opponent-profile", "Cautious", "--opponent-profile", "Default",
                "--target-seat", "2", "--target-profile", "Reckless"));

        assertEquals(result.seed(), -123L);
        assertEquals(result.targetSeat(), 2);
        assertEquals(result.seats(), List.of(new SeatInput(Path.of("first.dck"), "Default"),
                new SeatInput(Path.of("my deck.txt"), "Reckless"), new SeatInput(Path.of("second.dck"), "Cautious"),
                new SeatInput(Path.of("third.txt"), "Default")));
    }

    @Test
    public void allowsTheSameDeckAtMultipleSeatsUsingDefaultProfiles() {
        GameArguments result = GameArguments.parse(args(
                "--opponent-deck", "same.dck", "--opponent-deck", "same.dck", "--opponent-deck", "same.dck"));
        assertEquals(result.targetSeat(), 1);
        assertEquals(result.seats().get(0), new SeatInput(Path.of("my deck.txt"), "Default"));
        assertEquals(result.seats().subList(1, 4), List.of(new SeatInput(Path.of("same.dck"), "Default"),
                new SeatInput(Path.of("same.dck"), "Default"), new SeatInput(Path.of("same.dck"), "Default")));
    }

    @Test
    public void rejectsIncompleteOrAmbiguousLineups() {
        assertThrows(IllegalArgumentException.class, () -> GameArguments.parse(args(
                "--opponent-deck", "one.dck", "--opponent-deck", "two.dck")));
        assertThrows(IllegalArgumentException.class, () -> GameArguments.parse(args(
                "--opponent-deck", "one.dck", "--opponent-deck", "two.dck", "--opponent-deck", "three.dck",
                "--opponent-profile", "Reckless")));
        assertThrows(IllegalArgumentException.class, () -> GameArguments.parse(args(
                "--opponent-deck", "one.dck", "--opponent-deck", "two.dck", "--opponent-deck", "three.dck",
                "--target-deck", "other.dck")));
    }

    private static String[] args(String... extra) {
        String[] result = new String[REQUIRED.length + extra.length];
        System.arraycopy(REQUIRED, 0, result, 0, REQUIRED.length);
        System.arraycopy(extra, 0, result, REQUIRED.length, extra.length);
        return result;
    }
}
