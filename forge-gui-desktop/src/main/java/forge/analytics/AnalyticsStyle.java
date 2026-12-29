package forge.analytics;

import forge.toolbox.FButton;
import forge.toolbox.FComboBox;
import forge.toolbox.FPanel;
import forge.toolbox.FScrollPane;
import forge.toolbox.FSkin;
import forge.toolbox.FSkin.SkinColor;
import net.miginfocom.swing.MigLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableModel;
import java.awt.Component;
import java.awt.Dimension;

import static forge.toolbox.FSkin.Colors.*;

final class AnalyticsStyle {
    static final SkinColor SURFACE = FSkin.getColor(CLR_THEME);
    static final SkinColor BORDER = FSkin.getColor(CLR_BORDERS);
    static final SkinColor TEXT = FSkin.getColor(CLR_TEXT);
    static final SkinColor MUTED = TEXT.alphaColor(210);
    static final SkinColor ACCENT = FSkin.getColor(CLR_ACTIVE).getContrastColor(90);
    static final SkinColor HIGHLIGHT = FSkin.getColor(CLR_PHASE_ACTIVE_ENABLED);
    static final SkinColor SECONDARY = TEXT.alphaColor(155);
    static final SkinColor WARNING = FSkin.getColor(CLR_COMBAT_TARGETING_ARROW).getContrastColor(150);

    private AnalyticsStyle() {}

    static JPanel panel(String layout) {
        return panel(layout, "");
    }

    static JPanel panel(String layout, String columns) {
        JPanel panel = new JPanel(new MigLayout(layout, columns));
        panel.setOpaque(false);
        return panel;
    }

    static JTabbedPane tabs() {
        FSkin.SkinnedTabbedPane tabs = new FSkin.SkinnedTabbedPane();
        tabs.setFont(FSkin.getRelativeBoldFont(14));
        tabs.setForeground(TEXT);
        tabs.setBackground(SURFACE);
        return tabs;
    }

    static <T> JComboBox<T> combo(T[] items) {
        FComboBox<T> box = new FComboBox<>(items);
        box.setSkinFont(FSkin.getRelativeFont(14));
        return box;
    }

    static JPanel card(String layout) {
        return card(layout, "");
    }

    static JPanel card(String layout, String columns) {
        return new FPanel(new MigLayout(layout, columns));
    }

    static FSkin.SkinnedLabel label(String text, int size, SkinColor color) {
        FSkin.SkinnedLabel label = new FSkin.SkinnedLabel(text);
        label.putClientProperty("html.disable", true);
        label.setForeground(color);
        label.setFont(size >= 15 ? FSkin.getRelativeBoldFont(size) : FSkin.getRelativeFont(size));
        return label;
    }

    static JButton button(String text, boolean primary) {
        FButton button = new FButton(text);
        button.setFont(FSkin.getRelativeBoldFont(primary ? 16 : 14));
        return button;
    }

    static JScrollPane scroll(JComponent component) {
        FScrollPane pane = new FScrollPane(component, component instanceof JTable || component instanceof JTextArea);
        if (component instanceof JTable table) {
            pane.setColumnHeaderView(table.getTableHeader());
        }
        return pane;
    }

    static JTable table(TableModel model) {
        FSkin.SkinnedTable table = new FSkin.SkinnedTable() {
            @Override
            public Component prepareRenderer(TableCellRenderer renderer, int row, int column) {
                Component cell = super.prepareRenderer(renderer, row, column);
                // Keep the whole selected row visible across numeric and checkbox renderers, even off focus.
                boolean selected = isRowSelected(row);
                cell.setBackground(selected ? getSelectionBackground() : getBackground());
                cell.setForeground(selected ? getSelectionForeground() : getForeground());
                return cell;
            }
        };
        table.setModel(model);
        table.setBackground(FSkin.getColor(CLR_THEME2));
        table.setForeground(TEXT);
        table.setSelectionBackground(FSkin.getColor(CLR_ACTIVE));
        table.setSelectionForeground(TEXT);
        table.setGridColor(BORDER);
        table.setFillsViewportHeight(true);
        table.setShowVerticalLines(false);
        table.setIntercellSpacing(new Dimension(10, 1));
        table.setRowHeight(30);
        table.setFont(FSkin.getRelativeFont(13));
        FSkin.SkinnedTableHeader header = new FSkin.SkinnedTableHeader(table.getColumnModel());
        header.setBackground(SURFACE);
        header.setForeground(TEXT);
        header.setFont(FSkin.getRelativeBoldFont(13));
        header.setReorderingAllowed(false);
        header.setPreferredSize(new Dimension(0, 30));
        table.setTableHeader(header);
        return table;
    }

    static JTextArea text(String value) {
        FSkin.SkinnedTextArea area = new FSkin.SkinnedTextArea();
        area.setText(value);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBackground(SURFACE);
        area.setForeground(TEXT);
        area.setFont(FSkin.getRelativeFont(13));
        area.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        area.setCaretPosition(0);
        return area;
    }
}
