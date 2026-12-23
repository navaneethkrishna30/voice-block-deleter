package dev.sayitgone.client;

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
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.function.IntConsumer;

/** Gets the Whisper speech model (57 MB) once and checks that it is the right file. */
public final class ModelFile {
    private static final String NAME = "ggml-base.en-q5_1.bin";
    private static final URI URL = URI.create("https://huggingface.co/ggerganov/whisper.cpp/resolve/main/" + NAME);
    private static final long SIZE = 59_721_011;
    private static final String SHA256 = "4baf70dd0d7c4247ba2b81fafd9c01005ac77c2f9ef064e00dcf195d0e2fdd2f";

    private ModelFile() {}

    public static Path get(Path dir, IntConsumer percent) throws IOException, InterruptedException {
        Path file = dir.resolve(NAME);
        if (Files.exists(file) && Files.size(file) == SIZE) return file;

        Files.createDirectories(dir);
        Path part = dir.resolve(NAME + ".part");
        try (HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(20)).build()) {
            HttpResponse<InputStream> response =
                    http.send(HttpRequest.newBuilder(URL).build(), HttpResponse.BodyHandlers.ofInputStream());
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new DigestInputStream(response.body(), sha); OutputStream out = Files.newOutputStream(part)) {
                if (response.statusCode() != 200) throw new IOException("server answered " + response.statusCode());
                byte[] buffer = new byte[1 << 16];
                long done = 0;
                for (int n; (n = in.read(buffer)) > 0; ) {
                    out.write(buffer, 0, n);
                    done += n;
                    percent.accept((int) (done * 100 / SIZE));
                }
            }
            if (!HexFormat.of().formatHex(sha.digest()).equals(SHA256)) throw new IOException("the download was damaged");
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        } finally {
            Files.deleteIfExists(part);
        }
        return file;
    }
}
