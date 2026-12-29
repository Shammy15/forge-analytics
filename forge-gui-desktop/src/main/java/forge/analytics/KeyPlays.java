package forge.analytics;

import forge.toolbox.FLabel;
import forge.toolbox.FPanel;
import net.miginfocom.swing.MigLayout;

import javax.swing.JButton;
import java.util.Comparator;
import java.util.List;

import static forge.analytics.AnalyticsStyle.*;

final class KeyPlays extends FPanel {
    record Row(int game, KeyPlay play, Runnable details, Runnable watch) {}

    private static final int PAGE_SIZE = 5;
    private final List<Row> rows;
    private final JButton previous = button("Previous", false);
    private final JButton next = button("Next", false);
    private int offset;

    KeyPlays(List<Row> plays, int unavailable) {
        super(new MigLayout("insets 14 18, fillx, wrap 3, gap 10 6", "[165!][grow,fill][140!]"));
        rows = plays.stream().sorted(Comparator.comparing(Row::play, KeyPlay.ORDER)
                .thenComparingInt(Row::game).thenComparingInt(row -> row.play().turn())).toList();
        previous.addActionListener(e -> showPage(offset - PAGE_SIZE, unavailable));
        next.addActionListener(e -> showPage(offset + PAGE_SIZE, unavailable));
        showPage(0, unavailable);
    }

    private void showPage(int start, int unavailable) {
        offset = start;
        removeAll();
        int end = Math.min(start + PAGE_SIZE, rows.size());
        String title = rows.isEmpty() ? "Key Plays" : "Key Plays  •  " + (start + 1) + "–" + end + " of " + rows.size();
        add(label(title, 16, TEXT), "span, growx");
        if (rows.isEmpty() && unavailable == 0) {
            add(label("No qualifying turns for this seat.", 14, MUTED), "span");
        }
        for (Row row : rows.subList(start, end)) {
            KeyPlay play = row.play();
            String location = (row.game() == 0 ? "" : "Game " + row.game() + "  •  ") + "Turn " + play.turn();
            FLabel link = new FLabel.ButtonBuilder().text(location).fontSize(14).build();
            link.setCommand(row.details());
            link.setToolTipText("Open turn activity");
            add(link, "growx, h 30!");
            var description = label(play.description(), 14, play.won() ? HIGHLIGHT : TEXT);
            description.setToolTipText(play.description());
            add(description, "wmin 0");
            JButton watch = button("Watch play", false);
            watch.setEnabled(row.watch() != null);
            if (row.watch() != null) {
                watch.addActionListener(e -> row.watch().run());
            }
            add(watch, "growx, h 30!");
        }
        if (unavailable > 0) {
            add(label("Turn activity unavailable for " + unavailable + (unavailable == 1 ? " game" : " games"),
                    13, MUTED), "span");
        }
        if (rows.size() > PAGE_SIZE) {
            previous.setEnabled(start > 0);
            next.setEnabled(end < rows.size());
            add(previous, "span, split 2, right, w 115!, h 28!");
            add(next, "w 90!, h 28!");
        }
        revalidate();
        repaint();
    }
}
