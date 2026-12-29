package forge.analytics;

import forge.toolbox.FTextField;

import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import static forge.analytics.AnalyticsStyle.*;

final class ResultsLibrary extends JPanel {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    ResultsLibrary(List<SavedResults.Entry> entries, Consumer<Path> open, Runnable browse) {
        super(new net.miginfocom.swing.MigLayout("insets 0, fill, wrap, gapy 10", "[grow,fill]"));
        setOpaque(false);
        JPanel header = panel("insets 0, fillx", "[grow][][]");
        header.add(label("Saved results", 18, TEXT));
        FTextField search = new FTextField.Builder().ghostText("Search by name").build();
        header.add(search, "w 240!, h 30!");
        JButton external = button("Browse files", false);
        external.addActionListener(e -> browse.run());
        header.add(external, "w 130!, h 30!");
        add(header);

        DefaultTableModel model = new DefaultTableModel(new String[]{"Name", "Type", "Last updated"}, 0) {
            @Override public boolean isCellEditable(int row, int column) { return false; }
        };
        for (SavedResults.Entry entry : entries) {
            model.addRow(new Object[]{entry.name(), entry.batch() ? "Batch" : "Single game", DATE.format(entry.updated())});
        }
        JTable table = table(model);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(0).setPreferredWidth(480);
        table.getColumnModel().getColumn(1).setPreferredWidth(110);
        table.getColumnModel().getColumn(2).setPreferredWidth(190);
        TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(model);
        table.setRowSorter(sorter);
        add(scroll(table), "grow, push");

        JButton show = button("Open", true);
        show.setEnabled(false);
        table.getSelectionModel().addListSelectionListener(e -> show.setEnabled(table.getSelectedRow() >= 0));
        show.addActionListener(e -> {
            int row = table.getSelectedRow();
            if (row >= 0) {
                open.accept(entries.get(table.convertRowIndexToModel(row)).path());
            }
        });
        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && table.rowAtPoint(e.getPoint()) >= 0) {
                    show.doClick();
                }
            }
        });
        search.addActionListener(e -> show.doClick());
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { filter(); }
            @Override public void removeUpdate(DocumentEvent e) { filter(); }
            @Override public void changedUpdate(DocumentEvent e) { filter(); }

            private void filter() {
                sorter.setRowFilter(RowFilter.regexFilter("(?i)" + Pattern.quote(search.getText().strip()), 0));
                if (table.getRowCount() > 0) {
                    table.setRowSelectionInterval(0, 0);
                }
            }
        });
        if (table.getRowCount() > 0) {
            table.setRowSelectionInterval(0, 0);
        }
        JPanel footer = panel("insets 0, fillx", "[grow,fill][]");
        var location = label(entries.isEmpty() ? "No saved results yet. Run a game or browse for an existing result."
                : SavedResults.DIRECTORY.toString(), 13, MUTED);
        location.setToolTipText(SavedResults.DIRECTORY.toString());
        footer.add(location, "wmin 0");
        footer.add(show, "w 140!, h 34!");
        add(footer);
    }
}
