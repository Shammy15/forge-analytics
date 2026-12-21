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
import java.awt.GridLayout;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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
    private final JButton run = new JButton("Run one game");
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
            panel.add(row);
        }
        JPanel controls = new JPanel();
        seed.setColumns(20);
        controls.add(new JLabel("Seed"));
        controls.add(seed);
        controls.add(new JLabel("AI search"));
        controls.add(searchMode);
        controls.add(run);
        controls.add(viewResult);
        viewResult.setEnabled(false);
        viewResult.addActionListener(e -> AnalyticsResultViewer.show(dialog, lastResult));
        controls.add(loadResult);
        loadResult.addActionListener(e -> {
            if (savedResults.showOpenDialog(dialog) == JFileChooser.APPROVE_OPTION) {
                loadSavedResult(savedResults.getSelectedFile().toPath());
            }
        });
        panel.add(controls);
        panel.add(status);
        run.addActionListener(e -> start());
        dialog.setContentPane(panel);
        dialog.pack();
        dialog.setLocationRelativeTo(dialog.getOwner());
    }

    private void start() {
        List<String> args = new ArrayList<>(List.of("--assets",
                Path.of(ForgeConstants.ASSETS_DIR).toAbsolutePath().normalize().toString()));
        try {
            args.addAll(List.of("--seed", Long.toString(Long.parseLong(seed.getText().strip()))));
        } catch (NumberFormatException e) {
            showError("Enter a signed 64-bit integer for the seed.");
            return;
        }
        for (int i = 0; i < deckFields.size(); i++) {
            String deck = deckFields.get(i).getText();
            if (deck.isEmpty()) {
                showError("Select a deck for seat " + (i + 1) + ".");
                return;
            }
            String role = i == 0 ? "--target" : "--opponent";
            args.addAll(List.of(role + "-deck", deck, role + "-profile", (String) profiles.get(i).getSelectedItem()));
        }
        if (results.showSaveDialog(dialog) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path output = results.getSelectedFile().toPath().toAbsolutePath().normalize();
        args.addAll(List.of("--output", output.toString(), "--ai-search",
                AiSearchMode.values()[searchMode.getSelectedIndex()].option()));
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

    private static void runWorker(List<String> args) throws IOException, InterruptedException {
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
                if (!worker.waitFor(5, TimeUnit.MINUTES)) {
                    throw new IOException("The analytics worker exceeded its five-minute startup and game deadline.");
                }
                if (worker.exitValue() != 0) {
                    String details = Files.readString(log).strip();
                    throw new IOException("Analytics worker exited with code " + worker.exitValue() + ".\n"
                            + details.substring(Math.max(0, details.length() - 6000)));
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
