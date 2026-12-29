package forge.analytics;

import forge.Singletons;
import forge.analytics.engine.AiSearchMode;
import forge.analytics.metrics.GameResult;
import forge.ai.AiProfileUtil;
import forge.localinstance.properties.ForgeConstants;
import forge.util.FileUtil;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GridLayout;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class CommanderAnalyticsDialog {
    private static CommanderAnalyticsDialog instance;

    private final JDialog dialog = new JDialog(Singletons.getView().getFrame(), "Commander Analytics", false);
    private final JFileChooser decks = new JFileChooser(ForgeConstants.DECK_COMMANDER_DIR);
    private final JFileChooser results = new JFileChooser();
    private final List<JTextField> deckFields = new ArrayList<>();
    private final List<JComboBox<String>> profiles = new ArrayList<>();
    private final JTextField seed = new JTextField(Long.toString(ThreadLocalRandom.current().nextLong()));
    private final JComboBox<String> searchMode = new JComboBox<>(new String[] {"Heuristic", "Flat Monte Carlo"});
    private enum RunMode {
        SINGLE("Single game"),
        LINEUP("10 games with this lineup"),
        MIRRORS("10 mirrors per selected deck"),
        RANDOM(CommanderAnalyticsBatch.RANDOM_GAMES + " games vs random saved decks");

        private final String label;

        RunMode(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private final JComboBox<RunMode> runMode = new JComboBox<>(RunMode.values());
    private final List<Component> opponentControls = new ArrayList<>();
    private final JButton run = new JButton("Run");
    private final JFileChooser batchFolder = new JFileChooser();
    private final JFileChooser savedResults = new JFileChooser();
    private final JButton viewResult = new JButton("View result");
    private final JButton loadResult = new JButton("Load JSON...");
    private GameResult lastResult;
    private final JLabel status = new JLabel("Select a deck and AI profile for each seat.");

    public static void showDialog() {
        if (instance == null) {
            instance = new CommanderAnalyticsDialog();
        }
        instance.dialog.setVisible(true);
        instance.dialog.toFront();
    }

    private CommanderAnalyticsDialog() {
        decks.setFileFilter(new FileNameExtensionFilter("Commander decks and deck lists", "dck", "txt"));
        results.setFileFilter(new FileNameExtensionFilter("JSON results", "json"));
        savedResults.setFileFilter(new FileNameExtensionFilter("JSON results", "json"));
        results.setSelectedFile(new File("commander-result.json"));
        batchFolder.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        batchFolder.setDialogTitle("Choose where to save the batch");
        JPanel panel = new JPanel(new GridLayout(0, 1, 4, 4));
        String[] available = AiProfileUtil.getAvailableProfiles().toArray(String[]::new);
        for (int i = 0; i < 4; i++) {
            JPanel row = new JPanel();
            JTextField deck = new JTextField(26);
            deck.setEditable(false);
            deckFields.add(deck);
            JComboBox<String> profile = new JComboBox<>(available);
            profile.setSelectedItem("Default");
            profiles.add(profile);
            JButton browse = new JButton("Browse...");
            browse.addActionListener(e -> {
                if (decks.showOpenDialog(dialog) == JFileChooser.APPROVE_OPTION) {
                    deck.setText(decks.getSelectedFile().getAbsolutePath());
                    deck.setToolTipText(deck.getText());
                }
            });
            row.add(new JLabel(i == 0 ? "Target (seat 1)" : "Opponent (seat " + (i + 1) + ")"));
            row.add(deck);
            row.add(browse);
            row.add(profile);
            if (i > 0) {
                opponentControls.addAll(Arrays.asList(row.getComponents()));
            }
            panel.add(row);
        }
        JPanel controls = new JPanel();
        seed.setColumns(20);
        controls.add(new JLabel("Seed"));
        controls.add(seed);
        controls.add(new JLabel("AI search"));
        controls.add(searchMode);
        panel.add(controls);
        JPanel actions = new JPanel();
        runMode.addActionListener(e -> {
            boolean random = runMode.getSelectedItem() == RunMode.RANDOM;
            opponentControls.forEach(control -> control.setEnabled(!random));
            if (run.isEnabled()) {
                status.setText(random ? "Select a target deck. Each game draws three saved opponents with Default AI."
                        : "Select a deck and AI profile for each seat.");
            }
        });
        actions.add(runMode);
        actions.add(run);
        actions.add(viewResult);
        viewResult.setEnabled(false);
        viewResult.addActionListener(e -> AnalyticsResultViewer.show(dialog, lastResult));
        actions.add(loadResult);
        loadResult.addActionListener(e -> {
            if (savedResults.showOpenDialog(dialog) == JFileChooser.APPROVE_OPTION) {
                Path path = savedResults.getSelectedFile().toPath().toAbsolutePath().normalize();
                if (path.getFileName().toString().equals(CommanderAnalyticsBatch.SUMMARY_FILE)) {
                    loadSavedBatch(path);
                } else {
                    loadSavedResult(path);
                }
            }
        });
        panel.add(actions);
        panel.add(status);
        run.addActionListener(e -> start());
        dialog.setContentPane(panel);
        dialog.pack();
        dialog.setLocationRelativeTo(dialog.getOwner());
    }

    private void start() {
        String assets = Path.of(ForgeConstants.ASSETS_DIR).toAbsolutePath().normalize().toString();
        long baseSeed;
        try {
            baseSeed = Long.parseLong(seed.getText().strip());
        } catch (NumberFormatException e) {
            showError("Enter a signed 64-bit integer for the seed.");
            return;
        }
        RunMode mode = (RunMode) runMode.getSelectedItem();
        List<CommanderAnalyticsBatch.Seat> seats = new ArrayList<>();
        int seatsNeeded = mode == RunMode.RANDOM ? 1 : deckFields.size();
        for (int i = 0; i < seatsNeeded; i++) {
            String deck = deckFields.get(i).getText();
            if (deck.isEmpty()) {
                if (mode == RunMode.MIRRORS) {
                    continue;
                }
                showError("Select a deck for seat " + (i + 1) + ".");
                return;
            }
            seats.add(new CommanderAnalyticsBatch.Seat(deck, (String) profiles.get(i).getSelectedItem()));
        }
        if (seats.isEmpty()) {
            showError("Select at least one deck for a mirror batch.");
            return;
        }
        String search = AiSearchMode.values()[searchMode.getSelectedIndex()].option();
        if (mode != RunMode.SINGLE) {
            startBatch(assets, search, baseSeed, List.copyOf(seats), mode);
            return;
        }
        List<String> args = new ArrayList<>(List.of("--assets", assets, "--seed", Long.toString(baseSeed)));
        CommanderAnalyticsBatch.addSeats(args, seats);
        if (results.showSaveDialog(dialog) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path output = results.getSelectedFile().toPath().toAbsolutePath().normalize();
        args.addAll(List.of("--output", output.toString(), "--ai-search", search));
        run.setEnabled(false);
        status.setText("Running Commander game...");
        new SwingWorker<GameResult, Void>() {
            @Override
            protected GameResult doInBackground() throws Exception {
                runWorker(args);
                return AnalyticsResultViewer.read(output);
            }

            @Override
            protected void done() {
                run.setEnabled(true);
                try {
                    lastResult = get();
                    viewResult.setEnabled(true);
                    status.setText("Result saved to " + output.getFileName());
                    JOptionPane.showMessageDialog(dialog, "Result saved to:\n" + output);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    status.setText("Interrupted while retrieving result.");
                } catch (ExecutionException e) {
                    status.setText("Game failed.");
                    showError(e.getCause().getMessage());
                }
            }
        }.execute();
    }

    private void startBatch(String assets, String search, long baseSeed,
                            List<CommanderAnalyticsBatch.Seat> seats, RunMode mode) {
        if (batchFolder.showDialog(dialog, "Save batch here") != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path parent = batchFolder.getSelectedFile().toPath().toAbsolutePath().normalize();
        if (!Files.isDirectory(parent)) {
            showError("Select an existing folder for the batch, such as Desktop or Documents.");
            return;
        }
        Path directory = parent.resolve("commander-batch-" + UUID.randomUUID().toString().substring(0, 8));
        run.setEnabled(false);
        status.setText("Starting Commander batch...");
        new SwingWorker<CommanderAnalyticsBatch.Summary, String>() {
            @Override
            protected CommanderAnalyticsBatch.Summary doInBackground() throws Exception {
                if (mode == RunMode.RANDOM) {
                    return CommanderAnalyticsBatch.runRandom(directory, assets, search, baseSeed, seats.get(0),
                            Path.of(ForgeConstants.DECK_COMMANDER_DIR), Path.of(ForgeConstants.COMMANDER_PRECON_DIR),
                            this::publish);
                }
                return CommanderAnalyticsBatch.run(directory, assets, search, baseSeed, seats,
                        mode == RunMode.MIRRORS, this::publish);
            }

            @Override
            protected void process(List<String> updates) {
                status.setText(updates.get(updates.size() - 1));
            }

            @Override
            protected void done() {
                run.setEnabled(true);
                try {
                    CommanderAnalyticsBatch.Summary summary = get();
                    status.setText("Batch saved to " + directory.getFileName());
                    showBatch(directory, summary);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    status.setText("Interrupted while retrieving the batch.");
                } catch (ExecutionException e) {
                    status.setText("Batch stopped.");
                    showError("Batch output folder:\n" + directory + "\n" + e.getCause().getMessage());
                }
            }
        }.execute();
    }

    private void showBatch(Path directory, CommanderAnalyticsBatch.Summary summary) {
        JDialog viewer = new JDialog(dialog, "Commander Analytics Batch", false);
        viewer.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        StringBuilder text = new StringBuilder(directory.toString()).append('\n')
                .append(summary.games().size()).append(" of ").append(summary.plannedGames())
                .append(" games attempted in ").append(summary.wallMillis() / 1000).append(" seconds.\n");
        boolean random = CommanderAnalyticsBatch.RANDOM_OPPONENTS.equals(summary.mode());
        for (var lineup : summary.lineups()) {
            text.append(random ? "\nTarget deck " : "\nLineup ").append(lineup.lineup()).append("  ")
                    .append(lineup.seats().stream().map(seat -> Path.of(seat.deck()).getFileName().toString())
                            .distinct().collect(Collectors.joining(" / "))).append('\n')
                    .append(lineup.completed()).append(" completed, ").append(lineup.failed()).append(" failed, ")
                    .append(lineup.gamesWithCompleteMetrics()).append(" with complete metrics.\n")
                    .append("Commander casts: ").append(lineup.commanderCasts())
                    .append("   Spells: ").append(lineup.spells())
                    .append("   Tokens entered: ").append(lineup.tokenEntries())
                    .append("   Token combat damage: ").append(lineup.tokenCombatDamage()).append('\n')
                    .append("Token mana produced: ").append(lineup.tokenManaProduced())
                    .append("   Token mana paid for spells: ").append(lineup.tokenManaSpentOnSpells()).append('\n');
            if (random) {
                long wins = summary.games().stream().filter(g -> Integer.valueOf(1).equals(g.winner())).count();
                text.append("Target wins  ").append(wins).append(" / ").append(lineup.completed()).append('\n');
            }
            if (lineup.alternativeCasts() != null && !lineup.alternativeCasts().isEmpty()) {
                text.append("Alternative costs  ").append(lineup.alternativeCasts()).append('\n');
            }
            if (lineup.commanderWindows() != null) {
                appendWindow(text, "Before first entry", lineup.commanderWindows().get("beforeFirstEntry"));
                appendWindow(text, "Commander present at both boundaries", lineup.commanderWindows().get("presentAtBothBoundaries"));
                appendWindow(text, "Commander absent after entry", lineup.commanderWindows().get("absentAfterEntry"));
                appendWindow(text, "Commander transition", lineup.commanderWindows().get("transition"));
            }
        }
        for (var game : summary.games()) {
            if (random) {
                text.append("\nGame ").append(game.game()).append(" vs ")
                        .append(game.matchup().stream().skip(1)
                                .map(seat -> Path.of(seat.deck()).getFileName().toString())
                                .collect(Collectors.joining(" / "))).append('\n');
                if (game.error() == null) {
                    text.append(game.winner() == null ? "Draw" : game.winner() == 1 ? "Win" : "Loss");
                    if (!game.seats().isEmpty()) {
                        var target = game.seats().get(0);
                        text.append("   Damage ").append(target.damage())
                                .append("   Commander first entered ")
                                .append(target.firstCommanderOwnTurn() == null ? "never" : "on own turn " + target.firstCommanderOwnTurn())
                                .append("   Commander triggers ").append(target.commanderTriggers());
                    }
                    text.append('\n');
                }
            }
            if (game.error() != null) {
                text.append("\nLineup ").append(game.lineup()).append(", game ").append(game.game())
                        .append(", seed ").append(game.seed()).append("\n").append(game.error()).append('\n');
            }
        }
        List<CommanderAnalyticsBatch.Game> completed = summary.games().stream().filter(g -> g.replay() != null).toList();
        JComboBox<String> replays = new JComboBox<>(completed.stream()
                .map(g -> "Lineup " + g.lineup() + " • Game " + g.game() + " • Seed " + g.seed()).toArray(String[]::new));
        JButton open = new JButton("Open replay");
        open.setEnabled(!completed.isEmpty());
        open.addActionListener(e -> {
            Path replay = directory.resolve(completed.get(replays.getSelectedIndex()).replay()).normalize();
            if (replay.startsWith(directory)) {
                loadSavedResult(replay);
            }
        });
        JPanel controls = new JPanel();
        controls.add(replays);
        controls.add(open);
        JPanel content = new JPanel(new BorderLayout());
        content.add(scrollableText(text.toString(), 16, true), BorderLayout.CENTER);
        content.add(controls, BorderLayout.SOUTH);
        viewer.setContentPane(content);
        viewer.pack();
        viewer.setLocationRelativeTo(dialog);
        viewer.setVisible(true);
    }

    private static void appendWindow(StringBuilder text, String label, CommanderAnalyticsBatch.WindowTotals window) {
        if (window != null && window.ownTurns() > 0) {
            text.append(label).append("  ").append(window.ownTurns()).append(" own turns, ")
                    .append(String.format(java.util.Locale.ROOT, "%.2f", (double) window.damageDealt() / window.ownTurns()))
                    .append(" damage per turn, ").append(window.quietTurns()).append(" quiet turns\n");
        }
    }

    private void loadSavedBatch(Path path) {
        loadResult.setEnabled(false);
        new SwingWorker<CommanderAnalyticsBatch.Summary, Void>() {
            @Override
            protected CommanderAnalyticsBatch.Summary doInBackground() throws IOException {
                return CommanderAnalyticsBatch.read(path);
            }

            @Override
            protected void done() {
                loadResult.setEnabled(true);
                try {
                    showBatch(path.getParent(), get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    showError("Could not open " + path.getFileName() + ".\n" + e.getCause().getMessage());
                }
            }
        }.execute();
    }

    private void loadSavedResult(Path path) {
        loadResult.setEnabled(false);
        new SwingWorker<GameResult, Void>() {
            @Override
            protected GameResult doInBackground() throws IOException {
                return AnalyticsResultViewer.read(path);
            }

            @Override
            protected void done() {
                loadResult.setEnabled(true);
                try {
                    lastResult = get();
                    viewResult.setEnabled(true);
                    AnalyticsResultViewer.show(dialog, lastResult);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    showError("Could not open " + path.getFileName() + ".\n" + e.getCause().getMessage());
                }
            }
        }.execute();
    }

    private void showError(String message) {
        JOptionPane.showMessageDialog(dialog, scrollableText(message, 8, true),
                "Commander Analytics", JOptionPane.ERROR_MESSAGE);
    }

    private static JScrollPane scrollableText(String text, int rows, boolean wrap) {
        JTextArea area = new JTextArea(text, rows, 72);
        area.setEditable(false);
        area.setLineWrap(wrap);
        area.setWrapStyleWord(wrap);
        area.setCaretPosition(0);
        return new JScrollPane(area);
    }

    static void runWorker(List<String> args) throws IOException, InterruptedException {
        runWorker(args, 5);
    }

    static final class WorkerFailure extends IOException {
        private final int exitCode;

        WorkerFailure(int exitCode, String details) {
            super("Analytics worker exited with code " + exitCode + ".\n" + details);
            this.exitCode = exitCode;
        }

        boolean timedOut() {
            return exitCode == 124;
        }
    }

    static void runWorker(List<String> args, int processMinutes) throws IOException, InterruptedException {
        String classpath = Arrays.stream(System.getProperty("java.class.path").split(Pattern.quote(File.pathSeparator)))
                .map(entry -> Path.of(entry).toAbsolutePath().toString())
                .collect(Collectors.joining(File.pathSeparator));
        Path home = Files.createTempDirectory("forge-commander-analytics-");
        Path log = home.resolve("worker.log");
        try {
            String java = Path.of(System.getProperty("java.home"), "bin",
                    System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
            List<String> command = new ArrayList<>(List.of(java, "-Duser.home=" + home,
                    "-Dforge.analytics.isolatedProfile=true", "-cp", classpath, AnalyticsWorker.class.getName()));
            command.addAll(args);
            ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
            builder.environment().put("APPDATA", home.toString());
            builder.environment().put("LOCALAPPDATA", home.toString());
            Process worker = builder.start();
            try {
                if (!worker.waitFor(processMinutes, TimeUnit.MINUTES)) {
                    throw new IOException("The analytics worker exceeded its startup and game deadline.");
                }
                if (worker.exitValue() != 0) {
                    String details = Files.readString(log).strip();
                    throw new WorkerFailure(worker.exitValue(), details.substring(Math.max(0, details.length() - 6000)));
                }
            } finally {
                if (worker.isAlive()) {
                    worker.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
                }
            }
        } finally {
            FileUtil.deleteDirectory(home.toFile());
        }
    }
}
