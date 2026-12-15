package flight;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;
import static java.nio.charset.StandardCharsets.UTF_8;

public final class Checks {
    private static void check(boolean test, String reason) {
        if (!test) throw new AssertionError(reason);
    }

    private static List<String> scan(Path file) throws IOException {
        try (var gzip = new GZIPInputStream(Files.newInputStream(file));
             var input = new BufferedReader(new InputStreamReader(gzip, UTF_8))) {
            return input.lines().toList();
        }
    }

    public static void main(String[] args) throws Exception {
        Path source = Path.of("data");
        Path temp = Files.createTempDirectory(Path.of("build"), "checks-");
        String key = "R:BLR-BOM";
        var all = scan(source.resolve("india.tsv.gz"));
        var reference = all.stream().filter(line -> line.startsWith(key + "\t")).toList();
        var snapshot = new Snapshot(source, temp);
        check(all.size() == 66428 && reference.size() == 1861, "pinned release size");
        check(snapshot.routes.values().stream().mapToInt(Set::size).sum() == 604, "route count");
        long a, b;
        try (var cluster = new Cluster(snapshot)) {
            a = cluster.pid(0);
            b = cluster.pid(1);
            check(a > 0 && b > 0 && a != b, "two independent storage processes required");
            var result = cluster.query(key);
            check(result.complete() && result.retries() == 0 && result.blocks() == 3, "normal read");
            check(result.rows().equals(reference), "indexed results must equal raw scan including order");
            check(cluster.query("R:BOM-BLR").rows().equals(all.stream()
                    .filter(r -> r.startsWith("R:BOM-BLR\t")).toList()), "reverse direction");
            var unknown = cluster.query("R:XXX-YYY");
            check(unknown.complete() && unknown.rows().isEmpty() && unknown.blocks() == 0,
                    "unlisted key is empty, not a service outage");
            System.out.println("PASS   indexed reads match scan; directions distinct; known empty result");

            var seen = Observations.select(reference, "2026-10-01", "2026-12-13", "All airlines", false);
            var stats = Observations.Stats.of(seen);
            check(seen.size() == 1810 && Math.abs(stats.median() - 5096.5 / 60) < 1e-6, "median");
            check(stats.p90() == 6631 / 60.0, "nearest-rank p90");
            check(Observations.byHour(seen).get(4).count() == 3, "04 IST bin");
            for (String day : List.of("2026-11-12", "2026-12-12"))
                check(Observations.select(reference, day, day, "All airlines", true).size() == 36, "IST bounds");
            check(Observations.select(reference, "2026-11-12", "2026-11-12", "All airlines", false).size() == 35,
                    "inferred off");
            check(Observations.select(reference, "2026-10-01", "2026-12-13", "IndiGo", false).size() == 900,
                    "carrier filter");
            System.out.println("PASS   BLR-BOM: 1810 both seen, 51 inferred; IST, filters, hourly median and p90");

            var otp = cluster.query("T:2026-06").rows();
            check(otp.contains("T:2026-06\t2026-06-01\tIndiGo\t-\t87.80%\t-"), "OTP spot check");
            int[] totals = {6413, 7427, 7030, 6890};
            int n = 0;
            for (var period : snapshot.cancellations) {
                int count = cluster.query(period).rows().stream()
                        .mapToInt(line -> Integer.parseInt(line.split("\\t")[4])).sum();
                check(count == totals[n++], "official report subtotal " + period);
            }
            check(n == 4, "all cancellation periods");
            System.out.println("PASS   separate OTP and cancellation reports; official subtotals match");

            // Corrupt only the isolated test copy. A bad block must never be returned or double-counted.
            var block = snapshot.index.get(key + "/2026-10");
            Path file = snapshot.nodeDir(block.owner()).resolve(block.owner() + ".tsv");
            try (var bad = new RandomAccessFile(file.toFile(), "rw")) {
                bad.seek(block.offset());
                int original = bad.read();
                bad.seek(block.offset());
                bad.write(original ^ 1);
                var verified = cluster.query(key);
                check(verified.rows().equals(reference) && verified.retries() == 1, "checksum fallback");
                bad.seek(block.offset());
                bad.write(original);
            }
            System.out.println("PASS   corrupted primary block rejected and replaced by verified replica");

            var process = ProcessHandle.of(a).orElseThrow();
            check(process.destroyForcibly(), "terminate child A");
            process.onExit().get(5, TimeUnit.SECONDS);
            var fallback = cluster.query(key);
            check(fallback.rows().equals(reference) && fallback.retries() == 2, "A down, B reads all");
            cluster.stop(1);
            var none = cluster.query(key);
            check(!none.complete() && none.missing().size() == 3 && none.rows().isEmpty(), "both down");
            cluster.start(0);
            check(cluster.query(key).rows().equals(reference), "B down, A reads all");
            cluster.start(1);
            check(cluster.query(key).retries() == 0, "restarted service is primary again");
            a = cluster.pid(0);
            b = cluster.pid(1);
            System.out.println("PASS   killed A, verified B; both unavailable, results withheld; restart");
        }
        check(ProcessHandle.of(a).isEmpty() && ProcessHandle.of(b).isEmpty(), "child cleanup");
        try (var paths = Files.walk(temp)) {
            for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
        System.out.println("PASS   processes reaped and temporary snapshot removed");
    }
}
