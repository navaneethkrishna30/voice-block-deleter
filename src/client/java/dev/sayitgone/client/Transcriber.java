package dev.sayitgone.client;

import io.github.givimad.whisperjni.WhisperContext;
import io.github.givimad.whisperjni.WhisperFullParams;
import io.github.givimad.whisperjni.WhisperJNI;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;

/** Turns one phrase of 16 kHz audio into text with Whisper, on the CPU. */
public final class Transcriber implements AutoCloseable {
    /** Nudges Whisper towards Minecraft words it would otherwise mishear. */
    public static final String PROMPT = "Playing Minecraft: netherrack, deepslate, obsidian, glowstone, iron ore, oak log, "
            + "cobblestone, lava, creeper, enderman.";

    private static boolean loaded;

    private final WhisperJNI whisper;
    private final WhisperContext context;
    private final int threads;
    private final String prompt;

    public Transcriber(Path model) throws IOException {
        this(model, Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 2, 4), PROMPT);
    }

    public Transcriber(Path model, int threads, String prompt) throws IOException {
        synchronized (Transcriber.class) {
            if (!loaded) {
                WhisperJNI.loadLibrary();
                WhisperJNI.setLibraryLogger(null);
                loaded = true;
            }
        }
        this.threads = threads;
        this.prompt = prompt;
        whisper = new WhisperJNI();
        context = whisper.init(model);
        if (context == null) throw new IOException("Whisper could not read " + model);
    }

    public String transcribe(float[] phrase) {
        String text = run(phrase, 128);
        // With a small window Whisper sometimes gets stuck repeating a word. Nobody talks that fast.
        if (text.length() > 20 + 30 * phrase.length / 16000) {
            text = run(phrase, 1500);
            if (text.length() > 20 + 30 * phrase.length / 16000) return "";
        }
        return text;
    }

    private String run(float[] phrase, int extraWindow) {
        // Whisper needs over a second of audio, so short phrases get silence added at the end.
        float[] audio = Arrays.copyOf(phrase, Math.max(phrase.length + 4800, 20000));
        WhisperFullParams p = new WhisperFullParams();
        p.nThreads = threads;
        p.language = "en";
        p.noTimestamps = true;
        p.singleSegment = true;
        p.suppressNonSpeechTokens = true;
        p.temperatureInc = 0; // no slow retries
        p.initialPrompt = prompt;
        // Only look at as much of Whisper's 30 second window as the phrase needs. Much faster.
        p.audioCtx = Math.min(1500, (int) (audio.length / 16000.0 * 50) + extraWindow);
        if (whisper.full(context, p, audio, audio.length) != 0) return "";
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < whisper.fullNSegments(context); i++) text.append(whisper.fullGetSegmentText(context, i));
        return text.toString().replaceAll("\\[.*?]|\\(.*?\\)|\\*.*?\\*", " ").trim();
    }

    @Override
    public void close() {
        whisper.free(context);
    }
}
