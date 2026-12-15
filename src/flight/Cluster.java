package flight;

import java.io.*;
import java.net.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Cluster implements AutoCloseable {
    record Result(List<String> rows, int blocks, int retries, List<String> missing) {
        boolean complete() { return missing.isEmpty(); }
        String status() {
            if (!complete()) return "INCOMPLETE  /  " + missing.size() + " unavailable block(s). Results withheld.";
            if (blocks == 0) return "No matching data in this snapshot";
            if (retries > 0) return "Complete via replica  /  " + retries + " block(s) recovered";
            return "Complete  /  " + blocks + " verified block(s)";
        }
    }
    private record Page(String key, String body, boolean recovered) {}
    private record Endpoint(Process process, int port) {}
    private final Endpoint[] endpoints = new Endpoint[2];
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    final Snapshot snapshot;

    Cluster(Snapshot snapshot) {
        this.snapshot = snapshot;
        for (int i = 0; i < 2; ++i) {
            try { start(i); }
            catch (IOException e) { System.err.println("Node " + i + ": " + e.getMessage()); }
        }
    }

    synchronized boolean alive(int i) {
        return endpoints[i] != null && endpoints[i].process().isAlive();
    }

    synchronized void start(int i) throws IOException {
        if (alive(i)) return;
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process process = new ProcessBuilder(java, "-Xmx64m", "-Djava.awt.headless=true",
                "-cp", System.getProperty("java.class.path"), Node.class.getName(),
                snapshot.nodeDir(i).toString()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        var hello = new FutureTask<>(() -> process.inputReader(UTF_8).readLine());
        Thread handshake = new Thread(hello, "node-handshake");
        handshake.setDaemon(true);
        handshake.start();
        try {
            int port = Integer.parseInt(hello.get(8, TimeUnit.SECONDS));
            endpoints[i] = new Endpoint(process, port);
        } catch (Exception e) {
            process.destroyForcibly();
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IOException("No startup handshake from storage process", e);
        }
    }

    synchronized void stop(int i) {
        Endpoint node = endpoints[i];
        endpoints[i] = null;
        if (node == null) return;
        Process process = node.process();
        try {
            process.getOutputStream().close();
            if (!process.waitFor(1500, TimeUnit.MILLISECONDS)) process.destroyForcibly();
        } catch (IOException e) {
            process.destroyForcibly();
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }

    synchronized long pid(int i) { return alive(i) ? endpoints[i].process().pid() : -1; }

    private String read(int i, String key, Snapshot.Block expected) throws IOException {
        int port;
        synchronized (this) {
            if (!alive(i)) throw new IOException("Process offline");
            port = endpoints[i].port();
        }
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 1000);
            socket.setSoTimeout(2000);
            new DataOutputStream(socket.getOutputStream()).writeUTF(key);
            var input = new DataInputStream(socket.getInputStream());
            if (input.readInt() != expected.length()) throw new IOException("Length mismatch");
            byte[] bytes = new byte[expected.length()];
            input.readFully(bytes);
            if (!Snapshot.digest(bytes).equals(expected.sha())) throw new IOException("Checksum mismatch");
            return new String(bytes, UTF_8);
        }
    }

    private Page fetch(String key, Snapshot.Block block) {
        try { return new Page(key, read(block.owner(), key, block), false); }
        catch (IOException failed) {
            try { return new Page(key, read(1 - block.owner(), key, block), true); }
            catch (IOException unavailable) { return new Page(key, null, false); }
        }
    }

    Result query(String key) {
        var jobs = new ArrayList<CompletableFuture<Page>>();
        String prefix = key + "/";
        snapshot.index.subMap(prefix, true, prefix + Character.MAX_VALUE, false).forEach((id, block) ->
                jobs.add(CompletableFuture.supplyAsync(() -> fetch(id, block), pool)));
        var missing = new ArrayList<String>();
        var rows = new ArrayList<String>();
        int retries = 0;
        for (var job : jobs) {
            Page page = job.join();
            if (page.body() == null) missing.add(page.key());
            else {
                if (page.recovered()) ++retries;
                page.body().lines().forEach(rows::add);
            }
        }
        return new Result(missing.isEmpty() ? List.copyOf(rows) : List.of(),
                          jobs.size(), retries, List.copyOf(missing));
    }

    public void close() {
        stop(0);
        stop(1);
        pool.shutdownNow();
    }
}
