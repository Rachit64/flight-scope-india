package flight;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.time.LocalDate;
import java.util.*;
import java.util.zip.GZIPInputStream;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Immutable, read-only snapshot. Each route-month is a separately verified block. */
final class Snapshot {
    static final String RELEASE = "8c3bb9382e529caa1da93cf1a8c086e07c457a9c812feb0ffc8a2a70c5b6816b";
    record Block(int owner, long offset, int length, String sha) {}
    final Path directory;
    final NavigableMap<String, Block> index = new TreeMap<>();
    final SortedMap<String, SortedSet<String>> routes = new TreeMap<>();
    final Map<String, String> cities = new TreeMap<>();
    final SortedSet<String> reports = new TreeSet<>();
    final SortedSet<String> cancellations = new TreeSet<>();
    final List<String> days = new ArrayList<>();

    Snapshot(Path data, Path directory) throws IOException {
        this.directory = directory;
        for (String line : Files.readAllLines(data.resolve("airports.tsv"))) {
            String[] parts = line.split("\\t");
            cities.put(parts[0], parts[1]);
        }
        byte[] compressed = Files.readAllBytes(data.resolve("india.tsv.gz"));
        if (!digest(compressed).equals(RELEASE)) throw new IOException("Unexpected data file checksum");
        var groups = new TreeMap<String, ByteArrayOutputStream>();
        var observed = new TreeSet<String>();
        try (var input = new GZIPInputStream(new ByteArrayInputStream(compressed));
             var lines = new BufferedReader(new InputStreamReader(input, UTF_8))) {
            for (String line; (line = lines.readLine()) != null; ) {
                String[] fields = line.split("\\t", 3);
                String key = fields[0];
                if (key.startsWith("R:")) {
                    String[] pair = key.substring(2).split("-");
                    routes.computeIfAbsent(pair[0], ignored -> new TreeSet<>()).add(pair[1]);
                    observed.add(fields[1]);
                } else if (key.startsWith("T:")) {
                    reports.add(key);
                } else {
                    cancellations.add(key);
                }
                key += "/" + fields[1].substring(0, 7);
                groups.computeIfAbsent(key, ignored -> new ByteArrayOutputStream())
                      .write((line + "\n").getBytes(UTF_8));
            }
        }
        for (LocalDate date = LocalDate.parse(observed.first()); !date.isAfter(LocalDate.parse(observed.last()));
             date = date.plusDays(1)) days.add(date.toString());

        // Materialize the even and odd calendar months. The input is small enough
        // to group once at startup. The query servers never scan this gzip file.
        var payloads = new ByteArrayOutputStream[]{new ByteArrayOutputStream(), new ByteArrayOutputStream()};
        var offsets = new StringBuilder();
        for (var entry : groups.entrySet()) {
            String key = entry.getKey();
            int owner = Integer.parseInt(key.substring(key.length() - 2)) % 2;
            byte[] bytes = entry.getValue().toByteArray();
            var block = new Block(owner, payloads[owner].size(), bytes.length, digest(bytes));
            index.put(key, block);
            offsets.append(key).append('\t').append(owner).append('\t').append(block.offset())
                   .append('\t').append(bytes.length).append('\t').append(block.sha()).append('\n');
            payloads[owner].write(bytes);
        }
        for (int node = 0; node < 2; node++) {
            Path dir = nodeDir(node);
            Files.createDirectories(dir);
            for (int shard = 0; shard < 2; shard++)
                install(dir.resolve(shard + ".tsv"), payloads[shard].toByteArray());
            install(dir.resolve("index.tsv"), offsets.toString().getBytes(UTF_8));
        }
    }

    Path nodeDir(int node) { return directory.resolve(node == 0 ? "A" : "B"); }

    static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private static void install(Path target, byte[] bytes) throws IOException {
        if (Files.exists(target) && Arrays.equals(bytes, Files.readAllBytes(target))) return;
        Path temp = Files.createTempFile(target.getParent(), "part-", ".tmp");
        try {
            Files.write(temp, bytes);
            try { Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally { Files.deleteIfExists(temp); }
    }
}
