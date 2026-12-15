package flight;

import java.time.LocalTime;
import java.util.*;
import java.util.stream.*;

final class Observations {
    record Leg(String day, String airline, LocalTime time, int seconds, boolean seen) {
        static Leg parse(String line) {
            String[] f = line.split("\\t");
            return new Leg(f[1], f[2], LocalTime.parse(f[3]), Integer.parseInt(f[4]), f[5].equals("Seen"));
        }
    }

    static List<Leg> select(List<String> rows, String from, String to, String carrier, boolean estimates) {
        return rows.stream().map(Leg::parse)
                .filter(r -> r.day().compareTo(from) >= 0 && r.day().compareTo(to) <= 0)
                .filter(r -> carrier.equals("All airlines") || carrier.equals(r.airline()))
                .filter(r -> r.seen() || estimates)
                .sorted(Comparator.comparing(Leg::day).thenComparing(Leg::time).reversed()).toList();
    }

    record Stats(int count, double median, double p90) {
        static Stats of(List<Leg> rows) {
            int[] a = rows.stream().mapToInt(Leg::seconds).sorted().toArray();
            int n = a.length;
            if (n == 0) return new Stats(0, Double.NaN, Double.NaN);
            double middle = (a[(n-1)/2] + a[n/2]) / 120.0;
            return new Stats(n, middle, a[(int)Math.ceil(.9 * n) - 1] / 60.0);
        }
    }

    static Map<Integer, Stats> byHour(List<Leg> rows) {
        return rows.stream().collect(Collectors.groupingBy(r -> r.time().getHour(),
                Collectors.collectingAndThen(Collectors.toList(), Stats::of)));
    }
}
