package flight;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.Consumer;

import static flight.Style.*;

public final class FlightScope extends JPanel {
    private static final String ALL = "All airlines";
    private final Cluster cluster;
    private final Snapshot data;
    private final JPanel body = panel(new BorderLayout(0, 12), PAPER);
    private final JLabel status = label("", 12, TEAL, true);
    private final JLabel note = label("", 12, MUTED, false);
    private final List<JButton> tabs = new ArrayList<>();
    private final ExecutorService queries = Executors.newSingleThreadExecutor();
    private int generation;
    private String start = "BLR", end = "BOM", carrier = ALL, first, last;
    private boolean estimates;
    private String report = "T:2026-06", period = "C:2025-12-31";

    FlightScope(Cluster cluster, Cluster.Result initial) {
        super(new BorderLayout());
        this.cluster = cluster;
        this.data = cluster.snapshot;
        first = data.days.get(0);
        last = data.days.get(data.days.size() - 1);
        setBackground(PAPER);
        JPanel header = panel(new BorderLayout(24, 0), NAVY);
        header.setBorder(new EmptyBorder(16, 24, 16, 24));
        JPanel brand = panel(new FlowLayout(FlowLayout.LEFT, 5, 0), NAVY);
        brand.add(label("FlightScope", 23, WHITE, true));
        brand.add(label(" INDIA", 12, AQUA, true));
        header.add(brand, BorderLayout.WEST);
        JPanel links = panel(new FlowLayout(FlowLayout.RIGHT, 8, 0), NAVY);
        String[] titles = {"Route times", "Airline punctuality", "Cancellations", "Sources & nodes"};
        for (int i = 0; i < titles.length; ++i) {
            int tab = i;
            JButton b = button(titles[i], () -> showPage(tab, null));
            b.setContentAreaFilled(false);
            b.setOpaque(false);
            b.setBorder(new EmptyBorder(7, 10, 7, 10));
            tabs.add(b);
            links.add(b);
        }
        header.add(links);
        add(header, BorderLayout.NORTH);
        body.setBorder(new EmptyBorder(16, 24, 12, 24));
        add(body);
        JPanel footer = panel(new BorderLayout(8, 0), PAPER);
        footer.setBorder(new EmptyBorder(0, 24, 14, 24));
        footer.add(note);
        footer.add(status, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);
        showPage(0, initial);
    }

    private void showPage(int tab, Cluster.Result initial) {
        ++generation;
        for (int i = 0; i < tabs.size(); ++i) tabs.get(i).setForeground(i == tab ? AQUA : WHITE);
        body.removeAll();
        status.setText("");
        note.setText("");
        switch (tab) {
            case 0 -> routes(initial);
            case 1 -> national(true);
            case 2 -> national(false);
            case 3 -> diagnostics();
            default -> throw new IllegalArgumentException();
        }
        body.revalidate();
        body.repaint();
    }

    private void lookup(String key, Cluster.Result initial, Consumer<List<String>> display) {
        int token = ++generation;
        status.setText("Reading snapshot...");
        status.setForeground(MUTED);
        Consumer<Cluster.Result> done = result -> {
            if (token != generation) return;
            status.setText(result.status());
            status.setForeground(result.complete() && result.retries() == 0 ? TEAL : AMBER);
            if (result.complete()) display.accept(result.rows());
            else {
                body.add(label("Missing data. Check Sources & nodes, then try again.", 17, AMBER, true));
                note.setText(String.join(", ", result.missing()));
            }
            body.revalidate();
            body.repaint();
        };
        if (initial != null) done.accept(initial);
        else CompletableFuture.supplyAsync(() -> cluster.query(key), queries)
                .thenAccept(result -> SwingUtilities.invokeLater(() -> done.accept(result)));
    }

    private JComboBox<String> airports(Collection<String> keys, String selected) {
        var box = new JComboBox<>(keys.stream().map(k -> k + "   " + data.cities.get(k)).toArray(String[]::new));
        box.setSelectedItem(selected + "   " + data.cities.get(selected));
        return box;
    }

    private void routes(Cluster.Result initial) {
        var from = airports(data.routes.keySet(), start);
        var to = airports(data.routes.get(start), end);
        var airline = new JComboBox<>(new String[]{ALL});
        JComboBox<String> since = new JComboBox<>(data.days.toArray(String[]::new));
        JComboBox<String> until = new JComboBox<>(data.days.toArray(String[]::new));
        since.setSelectedItem(first);
        until.setSelectedItem(last);
        var boxes = card(new GridLayout(1, 5, 10, 0));
        boxes.add(field("FROM", from));
        boxes.add(field("TO", to));
        boxes.add(field("AIRLINE", airline));
        boxes.add(field("FROM DATE  /  IST", since));
        boxes.add(field("THROUGH  /  IST", until));
        var filters = panel(new BorderLayout(0, 6), PAPER);
        filters.add(boxes);
        var row = panel(new BorderLayout(), PAPER);
        var include = new JCheckBox("Include inferred endpoints", estimates);
        include.setOpaque(false);
        include.setForeground(NAVY);
        include.setFont(font(13, true));
        row.add(include, BorderLayout.WEST);
        row.add(label("ADS-B estimates of airborne time only. No scheduled delay or cancellation data by route.",
                      12, MUTED, false), BorderLayout.EAST);
        filters.add(row, BorderLayout.SOUTH);
        body.add(filters, BorderLayout.NORTH);
        note.setText("RouteGap / adsb.lol  ·  1 Oct – 13 Dec 2026 IST  ·  Partial coverage");
        from.addActionListener(e -> {
            start = from.getSelectedItem().toString().substring(0, 3);
            if (!data.routes.get(start).contains(end)) end = data.routes.get(start).first();
            carrier = ALL;
            showPage(0, null);
        });
        to.addActionListener(e -> {
            end = to.getSelectedItem().toString().substring(0, 3);
            carrier = ALL;
            showPage(0, null);
        });
        lookup("R:" + start + "-" + end, initial, rows -> {
            rows.stream().map(Observations.Leg::parse).map(Observations.Leg::airline)
                    .distinct().sorted().forEach(airline::addItem);
            airline.setSelectedItem(carrier);
            JPanel results = panel(new BorderLayout(0, 11), PAPER);
            body.add(results);
            Runnable filter = () -> {
                first = since.getSelectedItem().toString();
                last = until.getSelectedItem().toString();
                carrier = airline.getSelectedItem().toString();
                estimates = include.isSelected();
                results.removeAll();
                showRoute(results, Observations.select(rows, first, last, carrier, estimates));
                results.revalidate();
                results.repaint();
            };
            for (JComboBox<String> box : List.of(airline, since, until)) box.addActionListener(e -> filter.run());
            include.addActionListener(e -> filter.run());
            filter.run();
        });
    }

    private void showRoute(JPanel results, List<Observations.Leg> legs) {
        if (legs.isEmpty()) {
            String reason = first.compareTo(last) > 0 ? "The start date must be on or before the end date."
                : "No matching observations. Widen the dates or include inferred endpoints.";
            JPanel empty = card(new GridLayout(2, 1, 4, 8));
            empty.add(label(reason, 15, NAVY, true));
            empty.add(label("Missing tracking data cannot establish that a flight was cancelled.", 13, MUTED, false));
            results.add(empty, BorderLayout.NORTH);
            return;
        }
        var summary = Observations.Stats.of(legs);
        long inferred = legs.stream().filter(r -> !r.seen()).count();
        long dates = legs.stream().map(Observations.Leg::day).distinct().count();
        var metrics = panel(new GridLayout(1, 4, 10, 0), PAPER);
        metrics.add(metric("LEGS  /  " + inferred + " INFERRED", String.format(Locale.US, "%,d", legs.size())));
        metrics.add(metric("MEDIAN AIRBORNE", decimal(summary.median()) + " min"));
        metrics.add(metric("90TH PERCENTILE", decimal(summary.p90()) + " min"));
        metrics.add(metric("DAYS WITH DATA", Long.toString(dates)));
        var chart = card(new BorderLayout(0, 6));
        var title = panel(new BorderLayout(), WHITE);
        title.add(label("Median minutes by takeoff hour  /  IST", 15, NAVY, true));
        title.add(label("Pale bars: under 10 legs   ·   Hover for details", 12, MUTED, false), BorderLayout.EAST);
        chart.add(title, BorderLayout.NORTH);
        chart.add(new HourChart(legs));
        var top = panel(new BorderLayout(0, 10), PAPER);
        top.add(metrics, BorderLayout.NORTH);
        top.add(chart);
        results.add(top, BorderLayout.NORTH);
        List<Object[]> rows = new ArrayList<>();
        for (var leg : legs) {
            rows.add(new Object[]{leg.day(), leg.airline(), leg.time().toString(),
                    Math.round(leg.seconds() / 6.0) / 10.0, leg.seen() ? "Both seen" : "Inferred"});
        }
        results.add(table(new String[]{"Date (IST)", "Airline", "Takeoff (IST)", "Airborne (min)", "Endpoints"}, rows));
    }

    private void national(boolean otp) {
        List<String> keys = new ArrayList<>(otp ? data.reports : data.cancellations);
        Collections.reverse(keys);
        Map<String,String> periods = Map.of("C:2022-12-31", "Full year 2022",
                "C:2023-12-31", "Full year 2023", "C:2024-05-31", "Jan – May 2024",
                "C:2025-12-31", "Dec 2025");
        var chooser = new JComboBox<>(keys.stream().map(k -> otp ? k.substring(2) : periods.get(k))
                                          .toArray(String[]::new));
        String key = otp ? report : period;
        chooser.setSelectedIndex(keys.indexOf(key));
        chooser.addActionListener(e -> {
            if (otp) report = keys.get(chooser.getSelectedIndex());
            else period = keys.get(chooser.getSelectedIndex());
            showPage(otp ? 1 : 2, null);
        });
        var head = card(new BorderLayout(28, 4));
        var title = panel(new GridLayout(2, 1, 4, 6), WHITE);
        title.add(label(otp ? "Daily on-time performance" : "Reported airline cancellations", 21, NAVY, true));
        title.add(label(otp ? "Carrier-level percentages as published. Missing days are not zero."
                            : "India-wide airline totals. Rates appear only where scheduled departures are reported.",
                        13, MUTED, false));
        head.add(title);
        head.add(field("REPORT PERIOD", chooser), BorderLayout.EAST);
        body.add(head, BorderLayout.NORTH);
        boolean recent = key.startsWith("C:2025");
        note.setText((otp ? "MoCA via Vonter" : recent ? "Lok Sabha AU52" : "Rajya Sabha AU42")
                + "  ·  Airline report only, not the selected route");
        lookup(key, null, lines -> {
            var rows = new ArrayList<Object[]>();
            String[] headings;
            if (otp) {
                var companies = new TreeSet<String>();
                var byDay = new TreeMap<String,Map<String,String>>(Comparator.reverseOrder());
                for (String line : lines) {
                    String[] f = line.split("\\t");
                    companies.add(f[2]);
                    byDay.computeIfAbsent(f[1], ignored -> new HashMap<>()).put(f[2], f[4]);
                }
                var titles = new ArrayList<String>();
                titles.add("Report date");
                titles.addAll(companies);
                headings = titles.toArray(String[]::new);
                byDay.forEach((day, values) -> {
                    var row = new ArrayList<String>();
                    row.add(day);
                    companies.forEach(c -> row.add(values.getOrDefault(c, "—")));
                    rows.add(row.toArray());
                });
            } else {
                headings = recent ? new String[]{"Airline", "Flights cancelled", "Passengers affected"}
                                  : new String[]{"Airline", "Scheduled departures", "Cancelled", "Rate (%)"};
                for (String line : lines) {
                    String[] f = line.split("\\t");
                    int cancelled = Integer.parseInt(f[4]);
                    if (recent) rows.add(new Object[]{f[2], cancelled, Integer.parseInt(f[5])});
                    else {
                        int count = Integer.parseInt(f[3]);
                        rows.add(new Object[]{f[2], count, cancelled, Math.round(10000.0 * cancelled / count) / 100.0});
                    }
                }
                rows.sort(Comparator.comparing(v -> v[0].toString()));
            }
            body.add(table(headings, rows));
        });
    }

    private void diagnostics() {
        JPanel stack = panel(new GridLayout(4, 1, 0, 10), PAPER);
        stack.add(description("01   Domestic routes   /   63,678 legs",
                "RouteGap · adsb.lol contributors · OurAirports.  1 Oct – 13 Dec 2026 IST.",
                "Seen: both ends tracked near airports. Inferred: at least one end estimated. Coverage varies by route."));
        stack.add(description("02   Punctuality   /   2,707 carrier-day figures",
                "Ministry of Civil Aviation via Vonter / india-aviation-traffic.  Jan 2025 – Sep 2026, with gaps.",
                "Daily percentages, not weighted averages. Published sources and data credits: data/SOURCES.md."));
        stack.add(description("03   Cancellations   /   43 airline reports",
                "Rajya Sabha AU42: 2022, 2023 and Jan – May 2024. Lok Sabha AU52: Dec 2025.",
                "The December report lists affected passengers, not scheduled flights. No route-level figures."));
        JPanel controls = card(new BorderLayout(0, 12));
        controls.add(label("Local query services   /   month partitions and verified replicas", 15, NAVY, true),
                     BorderLayout.NORTH);
        var actions = panel(new GridLayout(1, 2, 16, 0), WHITE);
        for (int i = 0; i < 2; ++i) {
            int node = i;
            boolean active = cluster.alive(node);
            String name = i == 0 ? "A" : "B";
            var line = panel(new FlowLayout(FlowLayout.LEFT, 6, 0), WHITE);
            line.add(label("Node " + name + (active ? " online  /  " + cluster.pid(i) : " offline"),
                           13, active ? TEAL : AMBER, true));
            JButton toggle = button(active ? "Stop" : "Restart", () -> {
                int token = ++generation;
                status.setText("Updating service...");
                queries.execute(() -> {
                    try {
                        if (active) cluster.stop(node);
                        else cluster.start(node);
                        SwingUtilities.invokeLater(() -> { if (token == generation) showPage(3, null); });
                    } catch (IOException e) {
                        SwingUtilities.invokeLater(() -> status.setText("Could not start service"));
                    }
                });
            });
            line.add(toggle);
            actions.add(line);
        }
        controls.add(actions);
        controls.add(label("Stop a node and return to Route times to test fallback. Both copies share this computer.",
                           12, MUTED, false), BorderLayout.SOUTH);
        stack.add(controls);
        body.add(stack);
        note.setText("Data: ODbL 1.0 for derived route and punctuality datasets. Full references in data/SOURCES.md.");
    }

    private JPanel description(String title, String firstLine, String secondLine) {
        JPanel panel = card(new GridLayout(3, 1, 0, 3));
        panel.add(label(title, 16, NAVY, true));
        panel.add(label(firstLine, 13, MUTED, false));
        panel.add(label(secondLine, 13, MUTED, false));
        return panel;
    }

    private static void layoutTree(Container parent) {
        parent.doLayout();
        for (Component item : parent.getComponents()) if (item instanceof Container child) layoutTree(child);
    }

    private static void launch(Cluster cluster, boolean smoke, Path image) throws Exception {
        var initial = cluster.query("R:BLR-BOM");
        if (smoke && (!initial.complete() || initial.rows().size() != 1861))
            throw new IOException("Default route did not return the pinned data");
        if (GraphicsEnvironment.isHeadless() && !smoke) throw new IOException("A desktop display is required");
        var done = new CountDownLatch(1);
        var errors = new ArrayList<Throwable>();
        SwingUtilities.invokeAndWait(() -> {
            UIManager.getDefaults().put(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            var app = new FlightScope(cluster, initial);
            final JFrame frame;
            if (!GraphicsEnvironment.isHeadless()) {
                frame = new JFrame("FlightScope India");
                frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
                frame.setContentPane(app);
                frame.setMinimumSize(new Dimension(960, 680));
                Rectangle area = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
                frame.setSize(Math.min(1080, area.width), Math.min(764, area.height));
                frame.setLocationRelativeTo(null);
                frame.addWindowListener(new java.awt.event.WindowAdapter() {
                    @Override public void windowClosed(java.awt.event.WindowEvent e) {
                        app.queries.shutdownNow();
                        done.countDown();
                    }
                });
                frame.setVisible(true);
            } else {
                frame = null;
                app.setSize(1080, 735);
                layoutTree(app);
            }
            if (smoke) {
                var timer = new javax.swing.Timer(600, event -> {
                    try {
                        BufferedImage render = new BufferedImage(app.getWidth(), app.getHeight(),
                                                                 BufferedImage.TYPE_INT_RGB);
                        var g = render.createGraphics();
                        app.printAll(g);
                        g.dispose();
                        if (image != null) ImageIO.write(render, "png", image.toFile());
                        System.out.println("Swing smoke: " + (frame == null ? "offscreen" : "window") +
                                           ", BLR-BOM " + initial.rows().size() + " rows; " + initial.status());
                    } catch (Throwable error) { errors.add(error); }
                    finally {
                        if (frame != null) frame.dispose();
                        else { app.queries.shutdownNow(); done.countDown(); }
                    }
                });
                timer.setRepeats(false);
                timer.start();
            }
        });
        if (smoke && !done.await(12, TimeUnit.SECONDS)) throw new IOException("Window smoke timed out");
        if (!smoke) done.await();
        if (!errors.isEmpty()) throw new IOException("Smoke rendering failed", errors.get(0));
    }

    public static void main(String[] args) throws Exception {
        boolean smoke = args.length > 0 && args[0].equals("--smoke");
        Path image = args.length > 1 ? Path.of(args[1]) : null;
        var snapshot = new Snapshot(Path.of("data"), Path.of("build", "storage"));
        try (var cluster = new Cluster(snapshot)) { launch(cluster, smoke, image); }
    }
}
