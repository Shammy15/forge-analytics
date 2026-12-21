package forge.analytics;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import forge.analytics.metrics.GameResult;
import forge.analytics.metrics.GameResult.SeatResult;

import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.Function;

final class AnalyticsResultViewer {
    private AnalyticsResultViewer() {}

    static GameResult read(Path path) throws IOException {
        try (Reader reader = Files.newBufferedReader(path)) {
            GameResult result = new Gson().fromJson(reader, GameResult.class);
            if (result == null || result.schemaVersion() < 1
                    || result.schemaVersion() > GameResult.CURRENT_SCHEMA_VERSION) {
                throw new IOException("Choose a supported Forge Commander analytics result.");
            }
            if (result.seats().size() != 4 || result.seats().stream().anyMatch(seat -> seat.deck() == null)) {
                throw new IOException("The result must include four seats with deck information.");
            }
            return result;
        } catch (JsonParseException e) {
            throw new IOException("The file is not a valid Forge Commander analytics result.", e);
        }
    }

    static void show(JDialog owner, GameResult result) {
        JDialog viewer = new JDialog(owner, "Commander Analytics Result", false);
        viewer.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Stats", stats(result));
        JTextArea log = new JTextArea(result.gameLog().isEmpty()
                ? "This result contains no game log."
                : String.join("\n", result.gameLog()));
        log.setEditable(false);
        log.setLineWrap(true);
        log.setWrapStyleWord(true);
        log.setCaretPosition(0);
        tabs.addTab("Game log", new JScrollPane(log));
        tabs.setPreferredSize(new Dimension(940, 500));
        viewer.setContentPane(tabs);
        viewer.pack();
        viewer.setLocationRelativeTo(owner);
        viewer.setVisible(true);
    }

    private static JPanel stats(GameResult result) {
        String outcome = result.draw() ? "Draw" : result.seats().stream()
                .filter(SeatResult::won)
                .map(seat -> seat.deck().name() + " won")
                .findFirst().orElse("Winner unavailable");
        JLabel summary = new JLabel(String.format(Locale.ROOT,
                "%s  •  %s  •  Turn %d  •  Starting seat %s  •  Seed %d  •  %.1f seconds",
                outcome, readable(result.endReason()), result.finalGameTurn(), display(result.startingSeat()),
                result.seed(), result.elapsedMillis() / 1000.0));
        summary.putClientProperty("html.disable", true);

        DefaultTableModel model = new DefaultTableModel() {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        model.addColumn("Statistic");
        for (SeatResult seat : result.seats()) {
            model.addColumn("Seat " + seat.seat() + (seat.seat() == result.focusSeat() ? " (target)" : ""));
        }
        addRow(model, result, "Deck", seat -> seat.deck().name());
        addRow(model, result, "AI profile", SeatResult::aiProfile);
        addRow(model, result, "Outcome", seat -> seat.won() ? "Won"
                : seat.lossReason() == null && result.draw() ? "Draw" : readable(seat.lossReason()));
        addRow(model, result, "Eliminated on turn", SeatResult::lossGameTurn);
        addRow(model, result, "Mulligans", SeatResult::mulligans);
        addRow(model, result, "Turns played", SeatResult::ownTurns);
        addRow(model, result, "Extra turns", SeatResult::extraTurns);
        addRow(model, result, "Cards drawn", SeatResult::cardsDrawn);
        addRow(model, result, "Damage dealt", SeatResult::damageDealt);
        addRow(model, result, "Damage taken", SeatResult::damageTaken);
        addRow(model, result, "Lands played", SeatResult::landsPlayed);
        addRow(model, result, "Completed turns", SeatResult::completedOwnTurns);
        addRow(model, result, "Completed turns without a land play", SeatResult::ownTurnsWithoutLandPlay);
        addRow(model, result, "Completed turns ending with an empty hand", SeatResult::ownTurnsEndingWithEmptyHand);
        JTable table = new JTable(model);
        table.setRowHeight(24);
        table.getColumnModel().getColumn(0).setPreferredWidth(300);

        JPanel panel = new JPanel(new BorderLayout(0, 8));
        JPanel header = new JPanel(new BorderLayout(0, 4));
        header.add(summary, BorderLayout.NORTH);
        String mode = result.aiSearchMode();
        header.add(new JLabel("AI search  •  " + (mode == null ? "Unrecorded"
                : readable(mode.replace('-', '_')))), BorderLayout.SOUTH);
        panel.add(header, BorderLayout.NORTH);
        panel.add(new JScrollPane(table), BorderLayout.CENTER);
        if (!result.incompleteMetricsReasons().isEmpty()) {
            String reasons = String.join(", ", result.incompleteMetricsReasons().stream()
                    .map(AnalyticsResultViewer::readable).toList());
            panel.add(new JLabel("Some metrics are unavailable. " + reasons + "."), BorderLayout.SOUTH);
        }
        return panel;
    }

    private static void addRow(DefaultTableModel model, GameResult result, String label,
                               Function<SeatResult, ?> value) {
        Object[] row = new Object[result.seats().size() + 1];
        row[0] = label;
        for (int i = 0; i < result.seats().size(); i++) {
            row[i + 1] = display(value.apply(result.seats().get(i)));
        }
        model.addRow(row);
    }

    private static String display(Object value) {
        return value == null ? "—" : value.toString();
    }

    private static String readable(String value) {
        if (value == null || value.isBlank()) {
            return "—";
        }
        String words = value.replaceAll("([a-z])([A-Z])", "$1 $2").replace('_', ' ')
                .strip().toLowerCase(Locale.ROOT);
        return words.isEmpty() ? "—" : Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }
}
