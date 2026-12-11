package com.album.last.order.service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

final class TestRedisServer implements AutoCloseable {
    private final Process process;
    final int port;
    final String password;

    private TestRedisServer(Process process, int port, String password) {
        this.process = process;
        this.port = port;
        this.password = password;
    }

    static TestRedisServer start() throws IOException, InterruptedException {
        Path dir = Files.createTempDirectory(Files.createDirectories(Path.of("target")), "test-redis-")
                .toAbsolutePath();
        String executable = System.getProperty("last.test.redisExecutable");
        if (executable == null || executable.isBlank()) {
            Path local = Path.of("D:/Redis/redis/redis-server.exe");
            executable = Files.isRegularFile(local) ? local.toString() : "redis-server";
        } else if (Path.of(executable).getParent() != null) {
            executable = Path.of(executable).toAbsolutePath().toString();
        }
        int port;
        try (var socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = socket.getLocalPort();
        }
        String password = UUID.randomUUID().toString();
        Path log = dir.resolve("server.log");
        Path config = dir.resolve("redis.conf");
        Files.writeString(config, "bind 127.0.0.1\nport " + port + "\nrequirepass " + password
                + "\nsave \"\"\nappendonly no\n");
        Process process;
        try {
            process = new ProcessBuilder(executable, config.toString()).directory(dir.toFile())
                    .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        } catch (IOException e) {
            throw new IOException("Cannot start test Redis: " + executable
                    + ". Set -Dlast.test.redisExecutable to a redis-server executable.", e);
        }
        var server = new TestRedisServer(process, port, password);
        try {
            long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            while (process.isAlive() && System.nanoTime() < deadline) {
                if (server.ready()) return server;
                Thread.sleep(50);
            }
            throw new IOException("Test Redis did not become ready. See " + log);
        } catch (IOException | InterruptedException | RuntimeException failure) {
            server.close();
            throw failure;
        }
    }

    private boolean ready() {
        try (var socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 250);
            socket.setSoTimeout(500);
            socket.getOutputStream().write(("AUTH " + password + "\r\n").getBytes(StandardCharsets.US_ASCII));
            return "+OK".equals(new BufferedReader(new InputStreamReader(
                    socket.getInputStream(), StandardCharsets.US_ASCII)).readLine());
        } catch (IOException starting) {
            return false;
        }
    }

    @Override
    public void close() {
        process.destroy();
        try {
            if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroyForcibly().waitFor();
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }
}
