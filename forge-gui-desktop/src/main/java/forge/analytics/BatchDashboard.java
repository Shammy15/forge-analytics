package forge.analytics;

import forge.analytics.CommanderAnalyticsBatch.Game;
import forge.analytics.CommanderAnalyticsBatch.Lineup;
import forge.analytics.CommanderAnalyticsBatch.SeatTotals;
import forge.analytics.CommanderAnalyticsBatch.Summary;
import forge.analytics.metrics.GameResult;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.ToLongFunction;

import static forge.analytics.AnalyticsStyle.*;

final class BatchDashboard extends JPanel {
    private final Summary summary;
    private final BiConsumer<Game, Integer> openReplay;
    private final BiConsumer<Game, KeyPlay> openPlay;
    private final BiConsumer<Game, KeyPlay> watchPlay;
    private Map<Game, List<KeyPlay>> legacyPlays = Map.of();
    private boolean loading;
    private final JComboBox<String> lineups = combo(new String[0]);
    private final JComboBox<String> seats = combo(new String[0]);
    private final JTabbedPane tabs = tabs();
    private final JPanel overview = new JPanel(new BorderLayout());
    private AnalyticsOverview currentOverview;
    private final DefaultTableModel model = new DefaultTableModel(new String[]{
            "Game", "Result", "Winner", "Damage", "Spells", "Draws", "Turns", "Tokens", "Commander casts"
    }, 0) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
        @Override public Class<?> getColumnClass(int column) {
            return switch (column) {
                case 1, 2 -> String.class;
                case 4, 7, 8 -> Long.class;
                default -> Integer.class;
            };
        }
    };
    private final JTable table = table(model);
    private final JButton detailsButton = button("Game details", false);
    private final JButton replay = button("Watch replay", true);
    private final javax.swing.JLabel details = label("", 13, MUTED);
    private List<Game> games = List.of();

    BatchDashboard(Path folder, Summary summary, BiConsumer<Game, Integer> openReplay, Consumer<Game> watch,
                   BiConsumer<Game, KeyPlay> openPlay, BiConsumer<Game, KeyPlay> watchPlay) {
        super(new BorderLayout(0, 12));
        overview.setOpaque(false);
        this.summary = summary;
        this.openReplay = openReplay;
        this.openPlay = openPlay;
        this.watchPlay = watchPlay;
        setOpaque(false);
        JPanel filters = panel("insets 0, fillx", "[grow][][]");
        filters.add(label("Batch results", 18, TEXT), "growx");
        for (Lineup lineup : summary.lineups()) {
            var first = lineup.seats().get(0);
            lineups.addItem("Lineup " + lineup.lineup() + "  •  " + SavedResults.deckName(first.deck()));
        }
        if (lineups.getItemCount() > 1) {
            filters.add(lineups, "wmax 270");
        }
        if (CommanderAnalyticsBatch.RANDOM_OPPONENTS.equals(summary.mode())) {
            filters.add(label("Target  •  " + SavedResults.deckName(summary.lineups().get(0).seats().get(0).deck()), 14, ACCENT));
        } else {
            filters.add(seats, "wmax 280");
        }
        add(filters, BorderLayout.NORTH);
        tabs.addTab("Overview", overview);
        tabs.addTab("Games", gamesPanel(watch));
        add(tabs);
        lineups.addActionListener(e -> selectLineup());
        seats.addActionListener(e -> refresh());
        loadLegacyPlays(folder);
        selectLineup();
    }

    private void loadLegacyPlays(Path folder) {
        List<Game> legacy = summary.games().stream().filter(g -> g.keyPlays() == null && g.replay() != null).toList();
        if (legacy.isEmpty()) {
            return;
        }
        loading = true;
        new SwingWorker<Map<Game, List<KeyPlay>>, Void>() {
            @Override protected Map<Game, List<KeyPlay>> doInBackground() {
                Map<Game, List<KeyPlay>> plays = new HashMap<>();
                for (Game game : legacy) {
                    Path path = folder.resolve(game.replay()).normalize();
                    if (!path.startsWith(folder)) {
                        continue;
                    }
                    try {
                        GameResult result = AnalyticsResultViewer.read(path);
                        if (result.seed() == game.seed() && !result.turnActivity().isEmpty()) {
                            plays.put(game, KeyPlay.collect(result));
                        }
                    } catch (IOException ignored) {
                        // The summary still works if an older game file is missing.
                    }
                }
                return plays;
            }

            @Override protected void done() {
                loading = false;
                try {
                    legacyPlays = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (java.util.concurrent.ExecutionException ignored) {
                    // Leave the unavailable count visible.
                }
                refreshPlays();
            }
        }.execute();
    }

    private void selectLineup() {
        Lineup lineup = summary.lineups().get(lineups.getSelectedIndex());
        games = summary.games().stream().filter(g -> g.lineup() == lineup.lineup()).toList();
        seats.removeAllItems();
        boolean random = CommanderAnalyticsBatch.RANDOM_OPPONENTS.equals(summary.mode());
        for (int i = 0; i < lineup.seats().size(); i++) {
            String name = SavedResults.deckName(lineup.seats().get(i).deck());
            seats.addItem((random ? "Target" : "Seat " + (i + 1)) + "  •  " + name);
        }

    }

    private JPanel gamesPanel(Consumer<Game> watch) {
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.setOpaque(false);

        table.setAutoCreateRowSorter(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(0).setPreferredWidth(55);
        table.getColumnModel().getColumn(2).setPreferredWidth(180);
        table.getColumnModel().getColumn(8).setPreferredWidth(140);
        table.getSelectionModel().addListSelectionListener(e -> updateSelection());
        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() == 2 && replay.isEnabled()) {
                    detailsButton.doClick();
                }
            }
        });
        replay.setEnabled(false);
        detailsButton.setEnabled(false);
        detailsButton.addActionListener(e -> openReplay.accept(selectedGame(), seats.getSelectedIndex() + 1));
        replay.addActionListener(e -> watch.accept(selectedGame()));
        JPanel actions = panel("insets 0, fillx", "[grow,fill][]");
        actions.add(details, "wmin 0");
        actions.add(detailsButton, "w 140!, h 32!");
        actions.add(replay, "w 150!, h 32!");
        panel.add(scroll(table));
        panel.add(actions, BorderLayout.SOUTH);
        return panel;
    }

    private Game selectedGame() {
        int selected = table.getSelectedRow();
        return selected < 0 ? null : games.get(table.convertRowIndexToModel(selected));
    }

    private void updateSelection() {
        Game game = selectedGame();
        replay.setEnabled(game != null && game.replay() != null);
        detailsButton.setEnabled(replay.isEnabled());
        String text = "Select a game to see the matchup.";
        if (game != null) {
            if (game.error() != null) {
                text = game.error().lines().findFirst().orElse("Game failed");
            } else {
                text = String.join("  •  ", game.seats().stream().map(s -> s.deck().name()).toList())
                        + "  •  Seed " + game.seed();
            }
        }
        details.setText(text);
        details.setToolTipText(game != null && game.error() != null ? game.error() : text);
    }

    private void refresh() {
        int index = seats.getSelectedIndex();
        if (index < 0) {
            return;
        }
        model.setRowCount(0);
        List<SeatTotals> recorded = new ArrayList<>();
        int wins = 0;
        int losses = 0;
        int draws = 0;
        int failed = 0;
        for (Game game : games) {
            if (game.error() != null || game.seats().size() <= index) {
                failed++;
                model.addRow(new Object[]{game.game(), "Failed"});
                continue;
            }
            SeatTotals seat = game.seats().get(index);
            String outcome;
            if (seat.won()) {
                wins++;
                outcome = "Win";
            } else if (game.winner() == null) {
                draws++;
                outcome = "Draw";
            } else {
                losses++;
                outcome = "Loss";
            }
            String winner = game.seats().stream().filter(SeatTotals::won).map(s -> s.deck().name())
                    .findFirst().orElse("—");
            if (game.incompleteMetrics().isEmpty()) {
                recorded.add(seat);
                model.addRow(new Object[]{game.game(), outcome, winner, seat.damage(), seat.spells(),
                        seat.draws(), seat.completedOwnTurns(), seat.tokens(), seat.commanderCasts()});
            } else {
                model.addRow(new Object[]{game.game(), outcome + " · partial", winner});
            }
        }
        int completed = wins + losses + draws;
        AnalyticsOverview view = new AnalyticsOverview();
        view.metric("Completed games", completed, TEXT);
        view.metric("Win rate", completed == 0 ? null : String.format(Locale.ROOT, "%.1f%%", wins * 100.0 / completed), ACCENT);
        view.metric("Avg. damage", average(recorded, s -> s.damage()), HIGHLIGHT);
        view.metric("Avg. spells", average(recorded, SeatTotals::spells), SECONDARY);
        JComboBox<String> metric = combo(new String[]{"Damage dealt", "Spells cast", "Cards drawn", "Tokens", "Commander casts"});
        view.charts("By game", metric, "Outcomes", List.of(
                new AnalyticsChart.Value("Wins", wins, ACCENT), new AnalyticsChart.Value("Losses", losses, SECONDARY),
                new AnalyticsChart.Value("Draws", draws, HIGHLIGHT)));
        Runnable plot = () -> {
            List<AnalyticsChart.Value> values = new ArrayList<>();
            for (Game game : games) {
                if (game.error() != null || !game.incompleteMetrics().isEmpty() || game.seats().size() <= index) {
                    values.add(new AnalyticsChart.Value("Game " + game.game() + " · unavailable", -1, MUTED));
                    continue;
                }
                SeatTotals seat = game.seats().get(index);
                long amount = switch (metric.getSelectedIndex()) {
                    case 1 -> seat.spells();
                    case 2 -> seat.draws();
                    case 3 -> seat.tokens();
                    case 4 -> seat.commanderCasts();
                    default -> seat.damage();
                };
                values.add(new AnalyticsChart.Value("Game " + game.game(), amount, seat.won() ? ACCENT : SECONDARY));
            }
            AnalyticsChart chart = new AnalyticsChart(AnalyticsChart.Type.COLUMNS, values);
            chart.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            chart.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent event) {
                    int column = chart.columnAt(event);
                    if (column >= 0) {
                        tabs.setSelectedIndex(1);
                        int row = table.convertRowIndexToView(column);
                        table.setRowSelectionInterval(row, row);
                        table.scrollRectToVisible(table.getCellRect(row, 0, true));
                    }
                }
            });
            view.plot(chart);
        };
        metric.addActionListener(e -> plot.run());
        plot.run();
        if (recorded.size() != games.size()) {
            view.highlight(recorded.size() + " games with complete metrics  •  " + failed + " failed  •  "
                    + (completed - recorded.size()) + " partial");
        }
        if (!recorded.isEmpty()) {
            var damage = recorded.stream().mapToInt(SeatTotals::damage).sorted().toArray();
            double median = (damage[(damage.length - 1) / 2] + (double) damage[damage.length / 2]) / 2;
            view.highlight("Median damage " + String.format(Locale.ROOT, "%.1f", median)
                    + "  •  Peak damage " + damage[damage.length - 1]
                    + "  •  Peak spells " + recorded.stream().mapToLong(SeatTotals::spells).max().orElse(0)
                    + "  •  Average turns " + average(recorded, s -> s.completedOwnTurns()));
            view.highlight("Commander cast in " + recorded.stream().filter(s -> s.commanderCasts() > 0).count()
                    + " games  •  " + recorded.stream().mapToLong(SeatTotals::tokens).sum() + " tokens entered"
                    + "  •  " + recorded.stream().mapToLong(SeatTotals::tokenCombatDamage).sum() + " token combat damage");
        }
        overview.removeAll();
        currentOverview = view;
        overview.add(scroll(view));
        refreshPlays();
        overview.revalidate();
        overview.repaint();
        if (!games.isEmpty()) {
            table.setRowSelectionInterval(0, 0);
        }
    }

    private void refreshPlays() {
        if (currentOverview == null) {
            return;
        }
        if (loading) {
            currentOverview.keyPlaysLoading();
            return;
        }
        int selected = seats.getSelectedIndex() + 1;
        int unavailable = 0;
        List<KeyPlays.Row> rows = new ArrayList<>();
        for (Game game : games) {
            if (game.replay() == null || !game.incompleteMetrics().isEmpty()) {
                continue;
            }
            List<KeyPlay> plays = game.keyPlays() == null ? legacyPlays.get(game) : game.keyPlays();
            if (plays == null) {
                unavailable++;
                continue;
            }
            for (KeyPlay play : plays) {
                if (play.seat() == selected) {
                    rows.add(new KeyPlays.Row(game.game(), play, () -> openPlay.accept(game, play),
                            () -> watchPlay.accept(game, play)));
                }
            }
        }
        currentOverview.keyPlays(rows, unavailable);
    }

    private static String average(List<SeatTotals> seats, ToLongFunction<SeatTotals> metric) {
        return seats.isEmpty() ? "—" : String.format(Locale.ROOT, "%.1f", seats.stream().mapToLong(metric).average().orElseThrow());
    }
}
