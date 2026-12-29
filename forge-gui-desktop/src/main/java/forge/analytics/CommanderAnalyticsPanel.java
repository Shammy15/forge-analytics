package forge.analytics;

import forge.ai.AiProfileUtil;
import forge.analytics.engine.AiSearchMode;
import forge.analytics.metrics.GameResult;
import forge.deck.DeckProxy;
import forge.deck.DeckType;
import forge.deck.io.DeckStorage;
import forge.deckchooser.FDeckChooser;
import forge.game.GameType;
import forge.game.GameView;
import forge.game.event.GameEvent;
import forge.gamemodes.net.client.ReplayPlayer;
import forge.gui.GuiBase;
import forge.localinstance.properties.ForgeConstants;
import forge.screens.home.LblHeader;
import forge.toolbox.FLabel;
import forge.toolbox.FPanel;
import forge.toolbox.FSkin.SkinColor;
import forge.toolbox.FSkin.SkinnedLabel;
import forge.toolbox.FTextField;
import forge.util.Localizer;
import net.miginfocom.swing.MigLayout;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JPanel;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

import static forge.analytics.AnalyticsStyle.*;

/** The home screen owns this panel across navigation and while workers are running. */
public final class CommanderAnalyticsPanel extends JPanel {
    private record Saved<T>(Path path, T result) {}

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

    private final Path deckDirectory = Path.of(ForgeConstants.DECK_COMMANDER_DIR).toAbsolutePath().normalize();
    private final List<SeatPanel> players = new ArrayList<>();
    private final JPanel picker = new JPanel(new BorderLayout());
    private SeatPanel active;
    private final JComboBox<RunMode> runMode = combo(RunMode.values());
    private final JComboBox<String> searchMode = combo(new String[]{"Heuristic", "Flat Monte Carlo"});
    private final FTextField seed = new FTextField.Builder().build();
    private final JButton run = button("Run", true);
    private final JButton clear = button("Clear deck", false);
    private final JButton open = button("Open results", false);
    private final JButton setup = button("New run", false);
    private final JButton back = button("Back to results", false);
    private final SkinnedLabel status = label("", 13, MUTED);
    private final JPanel content = new JPanel(new BorderLayout());
    private final JPanel form;
    private final JFileChooser deckChooser = new JFileChooser(deckDirectory.toFile());
    private final JFileChooser openChooser = new JFileChooser();
    private final FTextField resultName = new FTextField.Builder().ghostText("Automatic name").build();
    private final SkinnedLabel nameLabel = label("Game name", 14, TEXT);
    private JButton saveBatch;

    private Component result;
    private String resultStatus;
    private boolean busy;

    public CommanderAnalyticsPanel() {
        super(new MigLayout("insets 0, fill, wrap, gap 0", "[grow,fill]", "[][grow,fill][]"));
        setOpaque(false);
        content.setOpaque(false);
        deckChooser.setFileFilter(new FileNameExtensionFilter("Commander decks", "dck", "txt"));
        openChooser.setFileFilter(new FileNameExtensionFilter("Game or batch results", "json"));
        openChooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        openChooser.setDialogTitle("Open a batch folder or a saved game");
        JPanel header = panel("insets 0, fillx, gap 5, hidemode 3", "[grow][][][]");
        header.add(new LblHeader("Analytics"), "growx, h 40!");
        header.add(back, "h 30!, w 155!");
        header.add(setup, "h 30!, w 150!");
        header.add(open, "h 30!, w 130!");
        add(header, "gapleft 10, gapright 10, gapbottom 15");
        add(content, "grow, gapleft 10, gapright 10");
        add(status, "gap 10 10 5 8, wmin 0");
        form = createForm();
        open.addActionListener(e -> showLibrary());
        setup.addActionListener(e -> showSetup());
        back.addActionListener(e -> display(result, resultStatus));
        run.addActionListener(e -> start());
        showSetup();
    }

    private JPanel createForm() {
        JPanel page = panel("insets 0, fill, wrap, gapy 8, hidemode 3");
        JPanel settings = panel("insets 0, fillx, wrap 3, gap 10 4", "[grow,fill][grow,fill][grow,fill]");
        settings.add(label("Run mode", 13, MUTED));
        settings.add(label("AI search", 13, MUTED));
        settings.add(label("Seed", 13, MUTED));
        settings.add(runMode, "h 32!, wmin 0");
        settings.add(searchMode, "h 32!, wmin 0");
        JPanel seedRow = panel("insets 0, fillx", "[grow,fill][]");
        seedRow.add(seed, "h 32!, wmin 0");
        JButton randomize = button("Randomize", false);
        randomize.addActionListener(e -> seed.setText(Long.toString(ThreadLocalRandom.current().nextLong())));
        seedRow.add(randomize, "w 110!, h 30!");
        settings.add(seedRow);
        seed.setText(Long.toString(ThreadLocalRandom.current().nextLong()));
        page.add(settings, "growx");

        JPanel seats = panel("insets 0, fillx, wrap, gapy 6, hidemode 3");
        String[] available = AiProfileUtil.getAvailableProfiles().toArray(String[]::new);
        for (int i = 0; i < 4; i++) {
            SeatPanel player = new SeatPanel(i, available);
            players.add(player);
            seats.add(player, "growx, h 76!");
        }
        JButton browse = button("Browse", false);
        browse.addActionListener(e -> {
            if (deckChooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                Path path = deckChooser.getSelectedFile().toPath().toAbsolutePath().normalize();
                active.select(path, path.getFileName().toString());
            }
        });
        clear.addActionListener(e -> active.select(null, null));
        seats.add(browse, "split 2, h 30!, w 110!");
        seats.add(clear, "h 30!, w 110!");
        picker.setOpaque(false);
        JPanel lobby = panel("insets 0, fill, gap 10", "[50%,fill][50%,fill]");
        lobby.add(seats, "top, wmin 0");
        lobby.add(picker, "grow, wmin 0, hmin 340");
        page.add(lobby, "grow, push");
        JPanel actions = panel("insets 0, fillx", "[][grow,fill][]");
        actions.add(nameLabel);
        resultName.setToolTipText("Saved in " + SavedResults.DIRECTORY);
        actions.add(resultName, "h 32!, wmin 0");
        actions.add(run, "w 180!, h 36!");
        page.add(actions, "growx");
        runMode.addActionListener(e -> updateMode());
        return page;
    }

    private final class SeatPanel extends FPanel {
        private final FLabel deckButton = new FLabel.ButtonBuilder().fontSize(14).build();
        private final JComboBox<String> profile;
        private FDeckChooser chooser;
        private Path deck;

        SeatPanel(int index, String[] profiles) {
            super(new MigLayout("insets 8 12, fillx, wrap 2", "[grow,fill][grow,fill]"));
            profile = combo(profiles);
            profile.setSelectedItem("Default");
            add(label(index == 0 ? "Target" : "Opponent " + index, 15, TEXT));
            add(profile, "h 26!, wmin 0");
            profile.setToolTipText("AI profile");
            deckButton.setCommand(() -> focus(this));
            add(deckButton, "span, growx, wmin 0, h 30!");
            select(null, null);
            setCommand(() -> focus(this));
        }

        void select(Path path, String name) {
            deck = path;
            deckButton.setText(name == null ? Localizer.getInstance().getMessage("lblSelectaDeck") : name);
            deckButton.setToolTipText(path == null ? null : path.toString());
        }

        void selectFromPicker() {
            DeckProxy proxy = chooser.getLstDecks().getSelectedItem();
            if (proxy == null) {
                select(null, null);
                return;
            }
            Path directory = chooser.getSelectedDeckType() == DeckType.PRECON_COMMANDER_DECK
                    ? Path.of(ForgeConstants.COMMANDER_PRECON_DIR) : deckDirectory;
            Path path = directory.resolve(proxy.getPath().replaceFirst("^/+", ""))
                    .resolve(proxy.getDeck().getBestFileName() + DeckStorage.FILE_EXTENSION);
            select(path.toAbsolutePath().normalize(), proxy.toString());
        }

        void configureSources() {
            // Analytics workers take file paths. Limit sources to file-backed Forge decks.
            chooser.getDecksComboBox().setModel(new DefaultComboBoxModel<>(new DeckType[]{
                    DeckType.COMMANDER_DECK, DeckType.PRECON_COMMANDER_DECK
            }));
            chooser.getDecksComboBox().setDeckType(chooser.getSelectedDeckType());
        }

        void refresh() {
            if (chooser == null) {
                return;
            }
            DeckProxy previous = chooser.getLstDecks().getSelectedItem();
            chooser.setDeckSelectionCommand(null);
            chooser.restoreSavedState();
            configureSources();
            if (previous != null) {
                chooser.getLstDecks().setSelectedString(previous.toString());
            }
            if (deck != null && !Files.isRegularFile(deck)) {
                select(null, null);
            }
            chooser.setDeckSelectionCommand(this::selectFromPicker);
        }
    }

    private void focus(SeatPanel player) {
        if (active == player) {
            return;
        }
        if (active != null) {
            active.setSelected(false);
        }
        active = player;
        active.setSelected(true);
        if (active.chooser == null) {
            active.chooser = new FDeckChooser(null, true, GameType.Commander, true);
            active.chooser.initialize(DeckType.COMMANDER_DECK);
            active.chooser.populate();
            // Size both columns even when the chooser is first populated before the Home screen is laid out.
            ((MigLayout) active.chooser.getLayout()).setColumnConstraints("[grow,fill][grow,fill]");
            active.configureSources();
            active.chooser.setDeckSelectionCommand(active::selectFromPicker);
            active.selectFromPicker();
        }
        picker.removeAll();
        picker.add(active.chooser);
        picker.revalidate();
        picker.repaint();
    }

    public void refreshDecks() {
        if (active == null) {
            focus(players.get(0));
        } else {
            players.forEach(SeatPanel::refresh);
        }
    }

    private void showSetup() {
        back.setText("Back to results");
        display(form, "");
        updateMode();
    }

    private void updateMode() {
        RunMode mode = (RunMode) runMode.getSelectedItem();
        for (int i = 1; i < players.size(); i++) {
            players.get(i).setVisible(mode != RunMode.RANDOM);
        }
        if (active != null && !active.isVisible()) {
            focus(players.get(0));
        }
        clear.setVisible(mode == RunMode.MIRRORS);
        nameLabel.setText(mode == RunMode.SINGLE ? "Game name" : "Batch name");
        if (!busy) {
            message(switch (mode) {
                case RANDOM -> "Each game draws three distinct opponents from saved decks using Default AI.";
                case MIRRORS -> "Choose up to four decks. Each deck plays all four seats in its own lineup.";
                default -> "Choose a target deck and three opponents.";
            }, MUTED);
        }
    }

    private void display(Component screen, String description) {
        content.removeAll();
        content.add(screen);
        content.revalidate();
        content.repaint();
        boolean library = screen instanceof ResultsLibrary;
        open.setVisible(!library);
        setup.setVisible(library || (screen == result && result != null));
        setup.setText(library ? "Back to setup" : "New run");
        back.setVisible(result != null && screen != result);
        message(description, MUTED);
    }

    private void message(String text, SkinColor color) {
        status.setText(text);
        status.setForeground(color);
        status.setToolTipText(text);
    }

    private void start() {
        long baseSeed;
        try {
            baseSeed = Long.parseLong(seed.getText().strip());
        } catch (NumberFormatException e) {
            message("Enter a signed 64-bit integer for the seed.", WARNING);
            return;
        }
        RunMode mode = (RunMode) runMode.getSelectedItem();
        List<CommanderAnalyticsBatch.Seat> seats = new ArrayList<>();
        int count = mode == RunMode.RANDOM ? 1 : 4;
        for (int i = 0; i < count; i++) {
            SeatPanel player = players.get(i);
            Path deck = player.deck;
            if (deck == null && mode == RunMode.MIRRORS) {
                continue;
            }
            if (deck == null || !Files.isRegularFile(deck)) {
                message("Select a deck for seat " + (i + 1) + ".", WARNING);
                return;
            }
            seats.add(new CommanderAnalyticsBatch.Seat(deck.toString(), (String) player.profile.getSelectedItem()));
        }
        if (seats.isEmpty()) {
            message("Select at least one deck for a mirror batch.", WARNING);
            return;
        }
        String assets = Path.of(ForgeConstants.ASSETS_DIR).toAbsolutePath().normalize().toString();
        String search = AiSearchMode.values()[searchMode.getSelectedIndex()].option();
        String name = resultName.getText();
        String deck = SavedResults.deckName(seats.get(0).deck());
        if (mode == RunMode.SINGLE) {
            new Task<Saved<GameResult>>("Running Commander game…", saved -> {
                resultName.setText("");
                showGame(saved.path(), saved.result());
            }) {
                @Override protected Saved<GameResult> doInBackground() throws Exception {
                    Path output = SavedResults.output(name, deck, false);
                    List<String> args = new ArrayList<>(List.of("--assets", assets, "--seed", Long.toString(baseSeed),
                            "--output", output.toString(), "--ai-search", search));
                    CommanderAnalyticsBatch.addSeats(args, seats);
                    AnalyticsWorker.runWorker(args);
                    return new Saved<>(output, AnalyticsResultViewer.read(output));
                }
            }.execute();
            return;
        }
        new Task<Saved<CommanderAnalyticsBatch.Summary>>("Starting Commander batch…", saved -> {
            resultName.setText("");
            showBatch(saved.path(), saved.result());
        }) {
            @Override protected Saved<CommanderAnalyticsBatch.Summary> doInBackground() throws Exception {
                Path folder = SavedResults.output(name, deck, true);
                var summary = mode == RunMode.RANDOM
                        ? CommanderAnalyticsBatch.runRandom(folder, assets, search, baseSeed, seats.get(0),
                                deckDirectory, Path.of(ForgeConstants.COMMANDER_PRECON_DIR), this::publish)
                        : CommanderAnalyticsBatch.run(folder, assets, search, baseSeed, seats,
                                mode == RunMode.MIRRORS, this::publish);
                return new Saved<>(folder, summary);
            }
        }.execute();
    }

    private void showLibrary() {
        new Task<List<SavedResults.Entry>>("Reading saved results…", entries -> {
            back.setText("Back to results");
            display(new ResultsLibrary(entries, this::openResult, this::chooseResult), "");
        }) {
            @Override protected List<SavedResults.Entry> doInBackground() throws IOException {
                return SavedResults.list();
            }
        }.execute();
    }

    private void chooseResult() {
        if (!busy && openChooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            openResult(openChooser.getSelectedFile().toPath().toAbsolutePath().normalize());
        }
    }

    private void openResult(Path path) {
        if (busy || path == null) {
            return;
        }
        if (Files.isDirectory(path) || path.getFileName().toString().equals(CommanderAnalyticsBatch.SUMMARY_FILE)) {
            Path folder = Files.isDirectory(path) ? path : path.getParent();
            new Task<CommanderAnalyticsBatch.Summary>("Reading batch…", summary -> showBatch(folder, summary)) {
                @Override protected CommanderAnalyticsBatch.Summary doInBackground() throws IOException {
                    return CommanderAnalyticsBatch.read(folder.resolve(CommanderAnalyticsBatch.SUMMARY_FILE));
                }
            }.execute();
        } else {
            loadGame(path, game -> showGame(path, game));
        }
    }

    private void loadGame(Path path, Consumer<GameResult> show) {
        new Task<GameResult>("Reading game…", show) {
            @Override protected GameResult doInBackground() throws IOException {
                return AnalyticsResultViewer.read(path);
            }
        }.execute();
    }

    private void showGame(Path path, GameResult game) {
        saveBatch = null;
        showResult(path, gameView(path, game, game.focusSeat(), 0));
    }

    private JPanel gameView(Path path, GameResult game, int seat, int turn) {
        Path recording = AnalyticsCommand.replayPath(path);
        boolean recorded = Files.isRegularFile(recording);
        JButton watch = button(recorded ? "Watch replay" : "Watch turns", true);
        watch.setEnabled(recorded || !game.turnStates().isEmpty());
        watch.setToolTipText(recorded ? "Step through the game from seat " + game.focusSeat()
                : game.turnStates().isEmpty() ? "This game has no recorded positions."
                : "Step through saved turn positions on the match screen.");
        watch.addActionListener(e -> watchGame(path, game, null));
        boolean canBuild = !recorded && !game.turnStates().isEmpty() && game.aiSearchMode() != null;
        return AnalyticsResultViewer.build(game, seat, watch,
                play -> watchGame(path, game, play.position(game, !Files.isRegularFile(recording))),
                watch.isEnabled() ? selected -> watchTurn(path, game, selected) : null,
                canBuild ? (build, selected) -> buildReplay(path, game, watch, build, selected) : null, turn);
    }

    private void buildReplay(Path path, GameResult game, JButton watch, JButton build, int turn) {
        if (busy || ReplayPlayer.isPlaying()) {
            return;
        }
        new Task<Void>("Rebuilding this game from its saved decks and seed…", unused -> {
            build.setVisible(false);
            watch.setText("Watch replay");
            watch.setToolTipText("Step through the game from seat " + game.focusSeat());
            watchTurn(path, game, turn);
        }) {
            @Override protected Void doInBackground() throws Exception {
                if (!Files.isRegularFile(AnalyticsCommand.replayPath(path))) {
                    ReplayBuilder.build(path, game);
                }
                return null;
            }
        }.execute();
    }

    private void watchTurn(Path path, GameResult game, int turn) {
        watchGame(path, game, turn == 0 ? null : (view, events) -> view.getTurn() >= turn);
    }

    private void watchGame(Path path, GameResult game, BiPredicate<GameView, List<GameEvent>> target) {
        if (busy || ReplayPlayer.isPlaying()) {
            return;
        }
        Path recording = AnalyticsCommand.replayPath(path);
        boolean recorded = Files.isRegularFile(recording);
        if (!recorded && game.turnStates().isEmpty()) {
            message("This game has no recorded positions.", WARNING);
            return;
        }
        new Task<Path>("Preparing replay…", file -> {
            try {
                ReplayPlayer.stepThrough(file.toFile(), GuiBase.getInterface().getNewGuiGame(), !recorded, target);
                message(path.getFileName().toString(), MUTED);
            } catch (IOException ex) {
                message(ex.getMessage(), WARNING);
            }
        }) {
            @Override protected Path doInBackground() throws IOException {
                return recorded ? recording : TurnReplay.create(game);
            }
        }.execute();
    }

    private void openBatchGame(Path folder, CommanderAnalyticsBatch.Game game, int seat, boolean watch, KeyPlay play) {
        if (busy) {
            return;
        }
        Path path = folder.resolve(game.replay()).normalize();
        if (!path.startsWith(folder)) {
            message("The replay path is outside the batch folder.", WARNING);
            return;
        }
        loadGame(path, replay -> {
            if (watch) {
                watchGame(path, replay, play == null ? null
                        : play.position(replay, !Files.isRegularFile(AnalyticsCommand.replayPath(path))));
            } else {
                back.setText("Back to batch");
                display(gameView(path, replay, seat, play == null ? 0 : play.turn()), "Game " + game.game() + "  •  " + path.getFileName());
            }
        });
    }

    private void showBatch(Path folder, CommanderAnalyticsBatch.Summary summary) {
        BatchDashboard dashboard = new BatchDashboard(folder, summary,
                (game, seat) -> openBatchGame(folder, game, seat, false, null),
                game -> openBatchGame(folder, game, 1, true, null),
                (game, play) -> openBatchGame(folder, game, play.seat(), false, play),
                (game, play) -> openBatchGame(folder, game, play.seat(), true, play));
        if (SavedResults.DIRECTORY.equals(folder.toAbsolutePath().normalize().getParent())) {
            saveBatch = null;
            showResult(folder, dashboard);
            return;
        }
        JPanel imported = new JPanel(new BorderLayout(0, 8));
        imported.setOpaque(false);
        JPanel actions = panel("insets 0, fillx", "[][grow,fill][]");
        FTextField name = new FTextField.Builder().text(folder.getFileName().toString()).build();
        actions.add(label("Batch name", 14, TEXT));
        actions.add(name, "h 30!, wmin 0");
        saveBatch = button("Save batch", false);
        saveBatch.setToolTipText("Copy this batch to " + SavedResults.DIRECTORY);
        actions.add(saveBatch, "w 135!, h 30!");
        saveBatch.addActionListener(e -> {
            String requested = name.getText();
            new Task<Path>("Saving batch…", saved -> showBatch(saved, summary)) {
                @Override protected Path doInBackground() throws IOException {
                    return SavedResults.saveBatch(folder, requested);
                }
            }.execute();
        });
        imported.add(actions, BorderLayout.NORTH);
        imported.add(dashboard);
        showResult(folder, imported);
    }

    private void showResult(Path path, Component screen) {
        result = screen;
        resultStatus = path.getFileName().toString();
        display(screen, resultStatus);
        status.setToolTipText(path.toString());
    }

    private abstract class Task<T> extends SwingWorker<T, String> {
        private final Consumer<T> success;

        Task(String description, Consumer<T> success) {
            this.success = success;
            busy = true;
            run.setEnabled(false);
            open.setEnabled(false);
            setup.setEnabled(false);
            back.setEnabled(false);
            if (saveBatch != null) {
                saveBatch.setEnabled(false);
            }
            resultName.setEnabled(false);
            message(description, MUTED);
        }

        @Override protected void process(List<String> updates) {
            message(updates.get(updates.size() - 1), MUTED);
        }

        @Override protected void done() {
            busy = false;
            run.setEnabled(true);
            open.setEnabled(true);
            setup.setEnabled(true);
            back.setEnabled(true);
            if (saveBatch != null) {
                saveBatch.setEnabled(true);
            }
            resultName.setEnabled(true);
            try {
                success.accept(get());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                message("Interrupted while retrieving results.", WARNING);
            } catch (ExecutionException e) {
                String error = e.getCause().getMessage();
                message(error == null ? "Could not complete the request." : error, WARNING);
            }
        }
    }
}
