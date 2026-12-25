package dev.voiceblockdeleter.client;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.function.IntConsumer;

/** Gets the speech model (660 MB) once and checks that the files are the right ones. */
public final class ModelFile {
    private static final String FOLDER = "parakeet-unified-en-0.6b-int8";
    private static final String BASE =
            "https://huggingface.co/csukuangfj2/sherpa-onnx-nemo-parakeet-unified-en-0.6b-int8-non-streaming/resolve/main/";
    private static final int TRIES = 5;

    private record Part(String name, long size, String sha256) {}

    private static final List<Part> PARTS = List.of(
            new Part("tokens.txt", 8952, "dc0b4584ab2e4ddbf888425c076c61b736e7356a015250db7d307e6f1a8188ff"),
            new Part("joiner.int8.onnx", 1735860, "869f43f7d24595c55581ad3bf249a935fb8a71389fbdaa7504b9f46f93140f8a"),
            new Part("decoder.int8.onnx", 7257753, "a5e223392c90e75f8144cdb5eb95af7625db389e39edef2bd1a9c872b3298fe6"),
            new Part("encoder.int8.onnx", 654040552, "6716910b7a0833997fec7a410494c995d70124001a0e9b66d6370d6aced577e0"));

    private ModelFile() {}

    /** Returns the folder holding the model. */
    public static Path get(Path dir, IntConsumer percent) throws IOException, InterruptedException {
        Path folder = dir.resolve(FOLDER);
        Files.createDirectories(folder);
        long total = PARTS.stream().mapToLong(Part::size).sum();
        long before = 0;
        try (HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(20)).build()) {
            for (Part p : PARTS) {
                Path file = folder.resolve(p.name);
                if (Files.notExists(file) || Files.size(file) != p.size) {
                    long base = before;
                    download(http, p, file, n -> percent.accept((int) ((base + n) * 100 / total)));
                }
                before += p.size;
            }
        }
        return folder;
    }

    private interface Progress {
        void at(long bytes);
    }

    /** Continues where a broken download stopped, also after a restart of the game. */
    private static void download(HttpClient http, Part p, Path file, Progress progress)
            throws IOException, InterruptedException {
        Path part = file.resolveSibling(p.name + ".part");
        IOException problem = null;
        for (int attempt = 0; attempt < TRIES; attempt++) {
            if (attempt > 0) Thread.sleep(2000L * attempt);
            try {
                long have = Files.exists(part) ? Files.size(part) : 0;
                if (have < p.size) fetch(http, p, part, have, progress);
                if (Files.size(part) == p.size && sha256(part).equals(p.sha256)) {
                    Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
                    return;
                }
                if (Files.size(part) >= p.size) Files.delete(part);
                problem = new IOException("the download was damaged");
            } catch (IOException e) {
                problem = e;
            }
        }
        throw problem;
    }

    private static void fetch(HttpClient http, Part p, Path part, long have, Progress progress)
            throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(BASE + p.name));
        if (have > 0) request.header("Range", "bytes=" + have + "-");
        HttpResponse<InputStream> response = http.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
        boolean resumed = response.statusCode() == 206;
        long done = resumed ? have : 0;
        try (InputStream in = response.body()) {
            if (!resumed && response.statusCode() != 200) throw new IOException("server answered " + response.statusCode());
            try (OutputStream out = resumed ? Files.newOutputStream(part, StandardOpenOption.APPEND)
                    : Files.newOutputStream(part)) {
                byte[] buffer = new byte[1 << 16];
                for (int n; (n = in.read(buffer)) > 0; ) {
                    out.write(buffer, 0, n);
                    done += n;
                    progress.at(done);
                }
            }
        }
    }

    private static String sha256(Path file) throws IOException {
        try (DigestInputStream in = new DigestInputStream(Files.newInputStream(file), MessageDigest.getInstance("SHA-256"))) {
            byte[] buffer = new byte[1 << 16];
            while (in.read(buffer) > 0) { /* reading feeds the digest */ }
            return HexFormat.of().formatHex(in.getMessageDigest().digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}
