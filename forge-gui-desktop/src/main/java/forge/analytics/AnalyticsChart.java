package forge.analytics;

import forge.toolbox.FSkin;
import forge.toolbox.FSkin.SkinColor;

import javax.swing.JComponent;
import javax.swing.ToolTipManager;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Locale;

import static forge.analytics.AnalyticsStyle.*;

/** Small charts for the overview. The underlying values are also available in the tables. */
final class AnalyticsChart extends JComponent {
    record Value(String label, long amount, SkinColor color) {}

    enum Type { BARS, COLUMNS, PIE }

    private final Type type;
    private final List<Value> values;
    private final long maximum;
    private final long total;

    AnalyticsChart(Type type, List<Value> values) {
        this.type = type;
        this.values = List.copyOf(values);
        maximum = values.stream().mapToLong(Value::amount).max().orElse(0);
        total = values.stream().mapToLong(Value::amount).sum();
        setPreferredSize(new Dimension(320, 180));
        setMinimumSize(new Dimension(210, 145));

        ToolTipManager.sharedInstance().registerComponent(this);
    }

    int columnAt(MouseEvent event) {
        if (type != Type.COLUMNS || values.isEmpty() || getWidth() <= 40) {
            return -1;
        }
        int index = (event.getX() - 36) * values.size() / (getWidth() - 40);
        return event.getX() < 36 || index >= values.size() ? -1 : index;
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        int index = columnAt(event);
        if (index < 0) {
            return null;
        }
        Value value = values.get(index);
        return value.amount() < 0 ? value.label() : value.label() + "  •  " + value.amount();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        FSkin.setGraphicsFont(g, FSkin.getRelativeFont(13));
        FSkin.setGraphicsColor(g, TEXT);
        if (values.isEmpty()) {
            g.drawString("No recorded data", 0, 24);
        } else {
            switch (type) {
                case BARS -> bars(g);
                case COLUMNS -> columns(g);
                case PIE -> pie(g);
            }
        }
        g.dispose();
    }

    private void bars(Graphics2D g) {
        FontMetrics metrics = g.getFontMetrics();
        int row = getHeight() / values.size();
        int labelWidth = Math.min(140, getWidth() / 3);
        int valueWidth = metrics.stringWidth(Long.toString(maximum)) + 14;
        int width = Math.max(0, getWidth() - labelWidth - valueWidth);
        for (int i = 0; i < values.size(); i++) {
            Value v = values.get(i);
            int y = i * row + row / 2;
            FSkin.setGraphicsColor(g, TEXT);
            g.drawString(fit(metrics, v.label(), labelWidth - 8), 0, y + 5);
            FSkin.setGraphicsColor(g, BORDER);
            g.fillRoundRect(labelWidth, y - 6, width, 12, 8, 8);
            FSkin.setGraphicsColor(g, v.color());
            int length = maximum == 0 ? 0 : (int) Math.round(width * (double) v.amount() / maximum);
            g.fillRoundRect(labelWidth, y - 6, length, 12, 8, 8);
            String number = Long.toString(v.amount());
            FSkin.setGraphicsColor(g, TEXT);
            g.drawString(number, getWidth() - metrics.stringWidth(number), y + 5);
        }
    }

    private void columns(Graphics2D g) {
        int bottom = getHeight() - 24;
        int height = bottom - 14;
        int width = getWidth() - 40;
        double step = (double) width / values.size();
        for (int i = 0; i <= 2; i++) {
            int y = bottom - i * height / 2;
            FSkin.setGraphicsColor(g, BORDER);
            g.drawLine(36, y, getWidth() - 4, y);
            FSkin.setGraphicsColor(g, MUTED);
            g.drawString(Long.toString(maximum * i / 2), 0, y + 4);
        }
        int tick = Math.max(1, (int) Math.ceil(28 / step));
        for (int i = 0; i < values.size(); i++) {
            Value value = values.get(i);
            int x = 36 + (int) (i * step);
            int bar = maximum == 0 || value.amount() < 0 ? 0 : (int) Math.round(height * (double) value.amount() / maximum);
            FSkin.setGraphicsColor(g, value.color());
            g.fillRoundRect(x + 1, bottom - bar, Math.max(1, (int) step - 3), bar, 4, 4);
            if (value.amount() < 0) {
                g.drawString("–", x + 1, bottom - 4);
            }
            if (i % tick == 0) {
                FSkin.setGraphicsColor(g, MUTED);
                g.drawString(Integer.toString(i + 1), x, bottom + 18);
            }
        }
    }

    private void pie(Graphics2D g) {
        int diameter = Math.min(getHeight() - 8, getWidth() / 2 - 8);
        int y = (getHeight() - diameter) / 2;
        long sum = 0;
        int start = 90;
        for (Value value : values) {
            sum += value.amount();
            int end = total == 0 ? 90 : 90 - (int) Math.round(360.0 * sum / total);
            FSkin.setGraphicsColor(g, value.color());
            g.fillArc(0, y, diameter, diameter, start, end - start);
            start = end;
        }
        int inset = diameter / 5;
        FSkin.setGraphicsColor(g, SURFACE);
        g.fillOval(inset, y + inset, diameter - 2 * inset, diameter - 2 * inset);
        String number = Long.toString(total);
        FSkin.setGraphicsFont(g, FSkin.getRelativeBoldFont(21));
        FSkin.setGraphicsColor(g, TEXT);
        g.drawString(number, (diameter - g.getFontMetrics().stringWidth(number)) / 2, getHeight() / 2 + 7);
        FSkin.setGraphicsFont(g, FSkin.getRelativeFont(13));
        int x = diameter + 16;
        int row = Math.min(30, getHeight() / values.size());
        int line = (getHeight() - row * values.size()) / 2 + row / 2;
        for (Value value : values) {
            FSkin.setGraphicsColor(g, value.color());
            g.fillOval(x, line - 5, 10, 10);
            FSkin.setGraphicsColor(g, TEXT);
            String text = String.format(Locale.ROOT, "%s  %d", value.label(), value.amount());
            g.drawString(fit(g.getFontMetrics(), text, getWidth() - x - 16), x + 16, line + 5);
            line += row;
        }
    }

    private static String fit(FontMetrics metrics, String text, int width) {
        if (metrics.stringWidth(text) <= width) {
            return text;
        }
        int end = text.length();
        while (end > 0 && metrics.stringWidth(text.substring(0, end) + "…") > width) {
            end--;
        }
        return text.substring(0, end) + "…";
    }
}
