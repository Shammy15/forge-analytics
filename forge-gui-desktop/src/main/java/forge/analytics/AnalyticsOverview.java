package forge.analytics;

import forge.analytics.metrics.GameResult;
import forge.analytics.metrics.GameResult.SeatResult;

import forge.toolbox.FSkin.SkinColor;

import javax.swing.JComboBox;
import javax.swing.JPanel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static forge.analytics.AnalyticsStyle.*;

/** Shared layout for the single-game and batch views. */
final class AnalyticsOverview extends JPanel {
    private final JPanel metrics = panel("insets 0, fillx, gap 12", "[grow,fill]".repeat(4));
    private final JPanel comparison = card("insets 16 18, fill, wrap 2", "[grow,fill][]");
    private final JPanel breakdown = card("insets 16 18, fill, wrap");
    private final JPanel highlights = card("insets 16 18, fillx, wrap, gapy 8", "[grow,fill]");
    private final JPanel plays = panel("insets 0, fillx");

    AnalyticsOverview() {
        super(new net.miginfocom.swing.MigLayout("insets 12 0 0 0, fillx, wrap 2, gap 14", "[grow 60,fill][grow 40,fill]"));
        setOpaque(false);
        add(metrics, "span, growx");
        add(comparison, "grow, h 256!");
        add(breakdown, "grow, h 256!");
        add(highlights, "span, growx");
        add(plays, "span, growx, wmin 0");
    }

    void metric(String title, Object value, SkinColor color) {
        JPanel tile = card("insets 12 16, wrap, gapy 5");
        tile.add(label(title, 13, MUTED));
        tile.add(label(value == null ? "—" : value.toString(), 24, color));
        metrics.add(tile, "growx");
    }

    void charts(String title, JComboBox<String> choice, String pieTitle, List<AnalyticsChart.Value> slices) {
        comparison.add(label(title, 16, TEXT), "growx");
        comparison.add(choice, "right");
        breakdown.add(label(pieTitle, 16, TEXT), "growx");
        breakdown.add(new AnalyticsChart(AnalyticsChart.Type.PIE, slices), "grow, push");
    }

    void plot(AnalyticsChart chart) {
        if (comparison.getComponentCount() > 2) {
            comparison.remove(2);
        }
        comparison.add(chart, "span, grow, push");
        comparison.revalidate();
        comparison.repaint();
    }

    void highlight(String text) {
        if (highlights.getComponentCount() == 0) {
            highlights.add(label("Highlights", 16, TEXT));
        }
        var line = label(text, 14, TEXT);
        line.setToolTipText(text);
        highlights.add(line);
    }

    void keyPlaysLoading() {
        plays.add(label("Loading Key Plays…", 14, MUTED));
    }

    void keyPlays(List<KeyPlays.Row> rows, int unavailable) {
        plays.removeAll();
        plays.add(new KeyPlays(rows, unavailable), "growx");
        revalidate();
        repaint();
    }

    private static String count(long value, String noun) {
        return value + " " + noun + (value == 1 ? "" : "s");
    }

    static AnalyticsOverview game(GameResult result, int seatNumber) {
        AnalyticsOverview view = new AnalyticsOverview();
        SeatResult seat = result.seats().get(seatNumber - 1);
        List<GameResult.Cast> casts = result.casts().stream().filter(c -> c.seat() == seatNumber).toList();
        boolean hasCasts = result.schemaVersion() >= 4 && result.incompleteMetricsReasons().isEmpty();
        view.metric("Result", seat.won() ? "Win" : result.draw() ? "Draw" : "Loss", seat.won() ? ACCENT : TEXT);
        view.metric("Turns played", seat.ownTurns(), TEXT);
        view.metric("Damage dealt", seat.damageDealt(), HIGHLIGHT);
        view.metric("Spells cast", hasCasts ? casts.size() : null, SECONDARY);
        JComboBox<String> choice = combo(new String[]{"Damage dealt", "Cards drawn", "Lands played", "Spells cast"});
        List<AnalyticsChart.Value> slices = new ArrayList<>();
        if (hasCasts) {
            Map<String, Long> origins = casts.stream().collect(Collectors.groupingBy(
                    c -> c.origin() == null ? "Unknown" : c.origin(), Collectors.counting()));
            SkinColor[] colors = {ACCENT, SECONDARY, HIGHLIGHT, WARNING, MUTED};
            origins.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()
                    .thenComparing(Map.Entry.comparingByKey())).forEach(e ->
                    slices.add(new AnalyticsChart.Value(e.getKey(), e.getValue(), colors[slices.size() % colors.length])));
        }
        view.charts("By seat", choice, "Spell origins", slices);
        Runnable refresh = () -> {
            List<AnalyticsChart.Value> bars = new ArrayList<>();
            for (SeatResult player : result.seats()) {
                Number number = switch (choice.getSelectedIndex()) {
                    case 1 -> player.cardsDrawn();
                    case 2 -> player.landsPlayed();
                    case 3 -> hasCasts ? result.casts().stream().filter(c -> c.seat() == player.seat()).count() : null;
                    default -> player.damageDealt();
                };
                if (number != null) {
                    bars.add(new AnalyticsChart.Value(player.deck().name(), number.longValue(),
                            player.seat() == seatNumber ? ACCENT : SECONDARY));
                }
            }
            view.plot(new AnalyticsChart(AnalyticsChart.Type.BARS, bars));
        };
        choice.addActionListener(e -> refresh.run());
        refresh.run();
        String winner = result.seats().stream().filter(SeatResult::won).map(s -> s.deck().name())
                .findFirst().orElse("No winner");
        String outcome = result.draw() ? "Draw" : winner + " won";
        if (seat.lossReason() != null) {
            outcome += "  •  " + AnalyticsResultViewer.readable(seat.lossReason());
        }
        view.highlight(outcome + "  •  Game ended on turn " + result.finalGameTurn());
        if (hasCasts) {
            long fromExile = casts.stream().filter(c -> "Exile".equals(c.origin())).count();
            long fromGraveyard = casts.stream().filter(c -> "Graveyard".equals(c.origin())).count();
            view.highlight(fromExile + " spells from exile  •  " + fromGraveyard + " from the graveyard  •  "
                    + count(casts.stream().filter(GameResult.Cast::commander).count(), "commander cast"));
        }
        if (seat.ownTurnsWithoutLandPlay() != null && seat.ownTurnsEndingWithEmptyHand() != null) {
            view.highlight(count(seat.ownTurnsWithoutLandPlay(), "turn") + " without a land play  •  "
                    + count(seat.ownTurnsEndingWithEmptyHand(), "turn") + " ending with an empty hand");
        }
        if (!result.incompleteMetricsReasons().isEmpty()) {
            view.highlight("Some metrics are unavailable for this game.");
        }
        return view;
    }
}
