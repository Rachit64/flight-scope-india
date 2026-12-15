package flight;

import javax.swing.*;
import javax.swing.border.*;
import javax.swing.table.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.*;
import java.util.List;

final class Style {
    static final Color NAVY = new Color(0x12273c), MUTED = new Color(0x526980),
            TEAL = new Color(0x087b74), AQUA = new Color(0x66e3bd), PAPER = new Color(0xf1f5f8),
            LINE = new Color(0xdde6ec), WHITE = Color.WHITE, AMBER = new Color(0x975018);

    static Font font(int size, boolean bold) {
        return new Font(Font.SANS_SERIF, bold ? Font.BOLD : Font.PLAIN, size);
    }

    static JLabel label(String text, int size, Color color, boolean bold) {
        JLabel result = new JLabel(text);
        result.setFont(font(size, bold));
        result.setForeground(color);
        return result;
    }

    static JPanel panel(LayoutManager layout, Color background) {
        JPanel panel = new JPanel(layout);
        panel.setBackground(background);
        return panel;
    }

    static JPanel card(LayoutManager layout) {
        JPanel panel = panel(layout, WHITE);
        panel.setBorder(new CompoundBorder(new LineBorder(LINE), new EmptyBorder(12, 16, 12, 16)));
        return panel;
    }

    static JButton button(String text, Runnable action) {
        JButton b = new JButton(text);
        b.setFont(font(13, true));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addActionListener(event -> action.run());
        return b;
    }

    static JPanel field(String title, JComponent control) {
        JPanel p = panel(new BorderLayout(0, 4), WHITE);
        p.add(label(title, 11, MUTED, true), BorderLayout.NORTH);
        control.setFont(font(13, false));
        control.setPreferredSize(new Dimension(130, 30));
        p.add(control);
        return p;
    }

    static JPanel metric(String title, String value) {
        JPanel p = card(new BorderLayout(0, 2));
        p.add(label(title, 11, MUTED, true), BorderLayout.NORTH);
        p.add(label(value, 23, NAVY, true));
        return p;
    }

    static JScrollPane table(String[] labels, List<Object[]> rows) {
        var model = new DefaultTableModel(rows.toArray(Object[][]::new), labels) {
            public boolean isCellEditable(int row, int col) { return false; }
            public Class<?> getColumnClass(int col) {
                return getRowCount() > 0 ? getValueAt(0, col).getClass() : String.class;
            }
        };
        var table = new JTable(model) {
            public Component prepareRenderer(TableCellRenderer renderer, int row, int col) {
                Component c = super.prepareRenderer(renderer, row, col);
                if (!isRowSelected(row)) c.setBackground(row % 2 == 0 ? WHITE : new Color(0xf5f9fa));
                if (c instanceof JLabel l) {
                    l.setHorizontalAlignment(SwingConstants.LEFT);
                    l.setBorder(new EmptyBorder(0, 14, 0, 4));
                }
                return c;
            }
        };
        table.setAutoCreateRowSorter(true);
        table.setRowHeight(28);
        table.setFont(font(13, false));
        table.setForeground(NAVY);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setSelectionBackground(new Color(0xc9ece4));
        table.setSelectionForeground(NAVY);
        JTableHeader header = table.getTableHeader();
        header.setPreferredSize(new Dimension(0, 32));
        header.setFont(font(12, true));
        header.setForeground(MUTED);
        header.setReorderingAllowed(false);
        table.setFillsViewportHeight(true);
        var scroll = new JScrollPane(table);
        scroll.setColumnHeaderView(header);
        scroll.setBorder(new LineBorder(LINE));
        return scroll;
    }

    static String decimal(double v) { return String.format(Locale.ROOT, "%.1f", v); }

    static final class HourChart extends JPanel {
        private final Map<Integer, Observations.Stats> values;
        private static final int LEFT = 40;

        HourChart(List<Observations.Leg> rows) {
            values = Observations.byHour(rows);
            setPreferredSize(new Dimension(740, 153));
            setBackground(WHITE);
            setToolTipText("");
        }

        private double slot() { return (getWidth() - LEFT - 6) / 24.0; }

        @Override public String getToolTipText(MouseEvent event) {
            int hour = (int)Math.floor((event.getX() - LEFT) / slot());
            var s = values.get(hour);
            if (s == null) return "No observations";
            return String.format(Locale.ROOT, "%02d:00 IST  |  %d legs  |  Median %.1f min  |  P90 %.1f min",
                                 hour, s.count(), s.median(), s.p90());
        }

        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D)graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            double max = values.values().stream().mapToDouble(Observations.Stats::median).max().orElse(1);
            int scale = Math.max(30, (int)Math.ceil((max + 5) / 30) * 30);
            int baseline = getHeight() - 35;
            int chartHeight = baseline - 17;
            g.setFont(font(11, false));
            for (int i = 0; i <= 3; ++i) {
                int y = baseline - chartHeight * i / 3;
                g.setColor(LINE);
                g.drawLine(LEFT, y, getWidth() - 6, y);
                g.setColor(MUTED);
                g.drawString(String.valueOf(scale * i / 3), 4, y + 4);
            }
            for (int h = 0; h < 24; ++h) {
                int x = LEFT + (int)((h + .5) * slot());
                var s = values.get(h);
                if (s != null) {
                    int height = (int)Math.round(chartHeight * s.median() / scale);
                    int w = (int)(slot() * .62);
                    g.setColor(s.count() < 10 ? new Color(0x91b3b6) : TEAL);
                    g.fillRoundRect(x-w/2, baseline-height, w, height, 5, 5);
                    g.setColor(NAVY);
                    centered(g, String.valueOf(Math.round(s.median())), x, baseline-height-4);
                }
                g.setColor(MUTED);
                centered(g, String.format(Locale.ROOT, "%02d", h), x, baseline + 15);
                g.setColor(TEAL);
                centered(g, s == null ? "-" : Integer.toString(s.count()), x, baseline + 30);
            }
            g.setColor(MUTED);
            g.drawString("Hour", 4, baseline + 15);
            g.drawString("Legs", 4, baseline + 30);
            g.dispose();
        }

        private void centered(Graphics2D g, String text, int x, int y) {
            g.drawString(text, x - g.getFontMetrics().stringWidth(text)/2, y);
        }
    }
}
