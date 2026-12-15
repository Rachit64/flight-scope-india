package flight;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** One local storage process. The only request is a UTF block key, never a path. */
public final class Node {
    private final Path dir;
    private final Map<String, Snapshot.Block> index = new HashMap<>();

    private Node(Path dir) throws IOException {
        this.dir = dir;
        for (String row : Files.readAllLines(dir.resolve("index.tsv"))) {
            String[] f = row.split("\\t");
            index.put(f[0], new Snapshot.Block(Integer.parseInt(f[1]), Long.parseLong(f[2]),
                                               Integer.parseInt(f[3]), f[4]));
        }
    }

    private void serve(Socket connection) {
        try (connection) {
            connection.setSoTimeout(2000);
            var request = new DataInputStream(connection.getInputStream());
            var response = new DataOutputStream(connection.getOutputStream());
            Snapshot.Block block = index.get(request.readUTF());
            if (block == null || block.length() > 4_000_000) {
                response.writeInt(-1);
                return;
            }
            byte[] bytes = new byte[block.length()];
            try (var file = new RandomAccessFile(dir.resolve(block.owner() + ".tsv").toFile(), "r")) {
                file.seek(block.offset());
                file.readFully(bytes);
            }
            response.writeInt(bytes.length);
            response.write(bytes);
        } catch (IOException e) {
            System.err.println("Block request: " + e.getMessage());
        }
    }

    public static void main(String[] args) throws IOException {
        var node = new Node(Path.of(args[0]));
        var pool = new ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(16), new ThreadPoolExecutor.CallerRunsPolicy());
        try (var server = new ServerSocket(0, 16, InetAddress.getLoopbackAddress())) {
            // The desktop owns stdin; if it vanishes, close the socket and exit.
            var monitor = new Thread(() -> {
                try { System.in.read(); } catch (IOException ignored) { }
                try { server.close(); } catch (IOException ignored) { }
            }, "parent-monitor");
            monitor.setDaemon(true);
            monitor.start();
            System.out.println(server.getLocalPort());
            System.out.flush();
            while (!server.isClosed()) {
                try {
                    Socket client = server.accept();
                    pool.execute(() -> node.serve(client));
                } catch (SocketException e) {
                    if (!server.isClosed()) throw e;
                }
            }
        } finally { pool.shutdownNow(); }
    }
}
