package forge.analytics;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import forge.analytics.metrics.GameResult;
import forge.analytics.metrics.GameResult.SeatResult;

import static forge.analytics.AnalyticsStyle.*;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;

final class AnalyticsResultViewer {
    private AnalyticsResultViewer() {}

    static GameResult read(Path path) throws IOException {
        try (Reader reader = Files.newBufferedReader(path)) {
            GameResult result = new Gson().fromJson(reader, GameResult.class);
            if (result == null || result.schemaVersion() < 1
                    || result.schemaVersion() > GameResult.CURRENT_SCHEMA_VERSION) {
                throw new IOException("Choose a supported Forge Commander analytics result.");
            }
            if (result.focusSeat() < 1 || result.focusSeat() > 4 || result.seats().size() != 4
                    || result.seats().stream().anyMatch(seat -> seat.deck() == null)) {
                throw new IOException("The result must include four seats with deck information.");
            }
            return result;
        } catch (JsonParseException | NullPointerException e) {
            throw new IOException("The file is not a valid Forge Commander analytics result.", e);
        }
    }

    static JPanel build(GameResult result, int seat, JButton watch, Consumer<KeyPlay> playReplay,
                        IntConsumer watchTurn, BiConsumer<JButton, Integer> buildReplay, int turn) {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setOpaque(false);
        JPanel heading = panel("insets 0, fillx, hidemode 3", "[grow,fill][][][]");
        heading.add(label("Game results", 18, TEXT));
        JComboBox<String> seatChoice = combo(result.seats().stream()
                .map(player -> "Seat " + player.seat() + " • " + player.deck().name()).toArray(String[]::new));
        seatChoice.setSelectedIndex(seat - 1);
        heading.add(seatChoice, "wmax 280");
        JTable activityTable = table(new DefaultTableModel());
        if (buildReplay != null) {
            JButton build = button("Build replay", false);
            build.setToolTipText("Rerun this game from its saved decks and seed for step-by-step playback.");
            build.addActionListener(e -> {
                int row = activityTable.getSelectedRow();
                buildReplay.accept(build, row < 0 ? 0 : (int) activityTable.getValueAt(row, 0));
            });
            heading.add(build, "w 145!, h 32!");
        }
        heading.add(watch, "w 160!, h 32!");
        panel.add(heading, BorderLayout.NORTH);

        JTabbedPane tabs = tabs();
        JPanel overview = new JPanel(new BorderLayout());
        overview.setOpaque(false);
        tabs.addTab("Overview", overview);
        JTextArea log = text(result.gameLog().isEmpty()
                ? "This result contains no game log."
                : String.join("\n", result.gameLog()));
        tabs.addTab("Stats", stats(result));
        tabs.addTab("Turn activity", activity(result, tabs, log, seatChoice, activityTable, watchTurn));
        tabs.addTab("Game log", scroll(log));
        var plays = KeyPlay.collect(result);
        Runnable refresh = () -> {
            overview.removeAll();
            int selected = seatChoice.getSelectedIndex() + 1;
            AnalyticsOverview view = AnalyticsOverview.game(result, selected);
            var rows = plays.stream().filter(play -> play.seat() == selected)
                    .map(play -> new KeyPlays.Row(0, play, () -> selectTurn(tabs, activityTable, play.turn()),
                            watch.isEnabled() ? () -> playReplay.accept(play) : null)).toList();
            view.keyPlays(rows, result.turnActivity().isEmpty() || !result.incompleteMetricsReasons().isEmpty() ? 1 : 0);
            overview.add(scroll(view));
            overview.revalidate();
            overview.repaint();
        };
        seatChoice.addActionListener(event -> refresh.run());
        refresh.run();
        if (turn > 0) {
            selectTurn(tabs, activityTable, turn);
        }
        panel.add(tabs);
        return panel;
    }

    private static void selectTurn(JTabbedPane tabs, JTable table, int turn) {
        tabs.setSelectedIndex(tabs.indexOfTab("Turn activity"));
        for (int row = 0; row < table.getRowCount(); row++) {
            if (Integer.valueOf(turn).equals(table.getValueAt(row, 0))) {
                table.setRowSelectionInterval(row, row);
                table.scrollRectToVisible(table.getCellRect(row, 0, true));
                break;
            }
        }
    }

    private static JPanel activity(GameResult result, JTabbedPane tabs, JTextArea log, JComboBox<String> seatChoice,
                                   JTable table, IntConsumer watchTurn) {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setOpaque(false);
        if (result.turnActivity().isEmpty()) {
            panel.add(label("Turn activity is unavailable for this result.", 14, TEXT), BorderLayout.NORTH);
            return panel;
        }
        DefaultTableModel model = new DefaultTableModel(new String[]{"Turn", "Active seat", "Drawn", "Spells", "Lands",
                "Damage dealt", "Damage taken", "Entries", "Tokens", "Exits", "Interaction", "Hand at end", "Complete"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }

            @Override
            public Class<?> getColumnClass(int column) {
                return column == 12 ? Boolean.class : Integer.class;
            }
        };
        table.setModel(model);
        table.setRowSelectionAllowed(true);
        table.setColumnSelectionAllowed(false);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setIntercellSpacing(new Dimension(0, 1));
        table.setAutoCreateRowSorter(true);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        for (int i = 0; i < table.getColumnCount(); i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(Math.max(70,
                    table.getTableHeader().getFontMetrics(table.getTableHeader().getFont())
                            .stringWidth(table.getColumnName(i)) + 30));
        }
        table.getTableHeader().setToolTipText("Entries and exits exclude lands. Tokens are a subset of entries. "
                + "Interaction counts non-fizzled actions targeting an opponent's permanent or spell.");
        JTextArea highlights = text("");
        highlights.setEditable(false);
        highlights.setLineWrap(true);
        highlights.setWrapStyleWord(true);
        highlights.setRows(3);

        Runnable refresh = () -> {
            int seat = result.seats().get(seatChoice.getSelectedIndex()).seat();
            model.setRowCount(0);
            int[] longest = new int[3];
            int[] streak = new int[3];
            int[] peak = new int[4];
            int[] peakTurn = new int[4];
            for (GameResult.TurnActivity turn : result.turnActivity()) {
                for (GameResult.SeatActivity row : turn.seats()) {
                    if (row.seat() != seat) {
                        continue;
                    }
                    model.addRow(new Object[]{turn.gameTurn(), turn.activeSeat(), row.cardsDrawn(), row.spellsCast(),
                            row.landsPlayed(), row.damageDealt(), row.damageTaken(), row.nonlandEntries(),
                            row.tokenEntries(), row.nonlandExits(), row.opposingObjectResolutions(), row.endHandSize(),
                            turn.completed()});
                    int[] activity = {row.damageDealt(), row.cardsDrawn() == null ? 0 : row.cardsDrawn(),
                            row.nonlandEntries(), row.opposingObjectResolutions()};
                    for (int i = 0; i < activity.length; i++) {
                        if (activity[i] > peak[i]) {
                            peak[i] = activity[i];
                            peakTurn[i] = turn.gameTurn();
                        }
                    }
                    if (turn.completed() && turn.activeSeat() == seat && row.endHandSize() != null) {
                        boolean[] quiet = {row.landsPlayed() == 0, row.spellsCast() == 0, row.endHandSize() == 0};
                        for (int i = 0; i < quiet.length; i++) {
                            streak[i] = quiet[i] ? streak[i] + 1 : 0;
                            longest[i] = Math.max(longest[i], streak[i]);
                        }
                    }
                }
            }
            highlights.setText("Peaks  •  " + peakLabel("Damage", peak, peakTurn, 0) + "  •  "
                    + peakLabel("Cards drawn", peak, peakTurn, 1) + "  •  "
                    + peakLabel("Nonland entries", peak, peakTurn, 2) + "  •  "
                    + peakLabel("Interaction", peak, peakTurn, 3)
                    + "\nLongest streaks on completed own turns  •  No land play " + longest[0]
                    + "  •  No spells " + longest[1] + "  •  Empty hand at end " + longest[2]);
        };
        JButton replayTurn = button("Watch selected turn", true);
        JButton openTurn = button("View selected turn in log", false);
        replayTurn.setEnabled(false);
        openTurn.setEnabled(false);
        table.getSelectionModel().addListSelectionListener(event -> {
            boolean selected = table.getSelectedRow() >= 0;
            openTurn.setEnabled(selected);
            replayTurn.setEnabled(selected && watchTurn != null);
        });
        replayTurn.addActionListener(event -> watchTurn.accept((int) table.getValueAt(table.getSelectedRow(), 0)));
        openTurn.addActionListener(event -> {
            int row = table.getSelectedRow();
            if (row >= 0) {
                int turn = (int) table.getValueAt(row, 0);
                int offset = ("\n" + log.getText()).indexOf("\nStart turn " + turn + " •");
                if (offset >= 0) {
                    tabs.setSelectedIndex(tabs.indexOfTab("Game log"));
                    log.setCaretPosition(offset);
                }
            }
        });
        seatChoice.addActionListener(event -> refresh.run());
        refresh.run();
        JPanel controls = panel("insets 0, fillx");
        controls.add(openTurn, "right, pushx, w 250!, h 32!");
        controls.add(replayTurn, "w 220!, h 32!");
        panel.add(controls, BorderLayout.NORTH);
        panel.add(scroll(table), BorderLayout.CENTER);
        panel.add(highlights, BorderLayout.SOUTH);
        return panel;
    }

    private static String peakLabel(String label, int[] peaks, int[] turns, int index) {
        return label + " " + peaks[index] + (turns[index] == 0 ? "" : " (turn " + turns[index] + ")");
    }

    private static JPanel stats(GameResult result) {
        String outcome = result.draw() ? "Draw" : result.seats().stream()
                .filter(SeatResult::won)
                .map(seat -> "Seat " + seat.seat() + " (" + seat.deck().name() + ") won")
                .findFirst().orElse("Winner unavailable");
        JLabel summary = label(String.format(Locale.ROOT,
                "%s  •  %s  •  Turn %d  •  Starting seat %s  •  Seed %d  •  %.1f seconds",
                outcome, readable(result.endReason()), result.finalGameTurn(), display(result.startingSeat()),
                result.seed(), result.elapsedMillis() / 1000.0), 14, TEXT);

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
        JTable table = table(model);

        table.getColumnModel().getColumn(0).setPreferredWidth(300);

        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setOpaque(false);
        JPanel header = new JPanel(new BorderLayout(0, 4));
        header.setOpaque(false);
        header.add(summary, BorderLayout.NORTH);
        String mode = result.aiSearchMode();
        header.add(label("AI search  •  " + (mode == null ? "Unrecorded"
                : readable(mode.replace('-', '_'))), 13, MUTED), BorderLayout.SOUTH);
        panel.add(header, BorderLayout.NORTH);
        panel.add(scroll(table), BorderLayout.CENTER);
        if (!result.incompleteMetricsReasons().isEmpty()) {
            String reasons = String.join(", ", result.incompleteMetricsReasons().stream()
                    .map(AnalyticsResultViewer::readable).toList());
            panel.add(label("Some metrics are unavailable. " + reasons + ".", 14, TEXT), BorderLayout.SOUTH);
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

    static String readable(String value) {
        if (value == null || value.isBlank()) {
            return "—";
        }
        String words = value.replaceAll("([a-z])([A-Z])", "$1 $2").replace('_', ' ')
                .strip().toLowerCase(Locale.ROOT);
        return words.isEmpty() ? "—" : Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }
}
