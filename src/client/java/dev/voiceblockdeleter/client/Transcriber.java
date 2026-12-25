package dev.voiceblockdeleter.client;

import com.k2fsa.sherpa.onnx.OfflineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OfflineStream;
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.StringJoiner;

/** Turns one phrase of 16 kHz audio into text with NVIDIA's Parakeet model, on the CPU. Words it should expect win when it is unsure. */
public final class Transcriber implements AutoCloseable {
    private static final int TAIL = 20800; // 1.3 s of silence: with less, short words go missing

    private static final int SHORT = 2 * SpeechSegmenter.SAMPLE_RATE;
    private static final int LEAD = SpeechSegmenter.SAMPLE_RATE / 2;
    private static final int GAP = SpeechSegmenter.SAMPLE_RATE / 5;

    private static final float HINT_SCORE = 1.0f; // from 1.5 on it starts to hear blocks in normal talk

    private final OfflineRecognizer recognizer;

    public Transcriber(Path model) throws IOException {
        this(model, Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 2, 4));
    }

    public Transcriber(Path model, int threads) throws IOException {
        recognizer = new OfflineRecognizer(OfflineRecognizerConfig.builder()
                .setDecodingMethod("modified_beam_search").setMaxActivePaths(4).setHotwordsScore(HINT_SCORE).setOfflineModelConfig(
                OfflineModelConfig.builder()
                        .setTransducer(OfflineTransducerModelConfig.builder()
                                .setEncoder(model.resolve("encoder.int8.onnx").toString())
                                .setDecoder(model.resolve("decoder.int8.onnx").toString())
                                .setJoiner(model.resolve("joiner.int8.onnx").toString())
                                .build())
                        .setTokens(model.resolve("tokens.txt").toString())
                        .setModelType("nemo_transducer")
                        .setModelingUnit("bpe")
                        .setBpeVocab(vocabulary(model).toString())
                        .setNumThreads(threads)
                        .build()).build());
    }

    /** The engine splits hints into the model's word pieces with this list: a piece and its score per line. */
    private static Path vocabulary(Path model) throws IOException {
        StringBuilder out = new StringBuilder();
        for (String line : Files.readAllLines(model.resolve("tokens.txt"))) {
            int space = line.lastIndexOf(' ');
            if (space <= 0 || line.startsWith("<")) continue;
            out.append(line, 0, space).append("\t-").append(line.substring(space + 1)).append('\n');
        }
        return Files.writeString(model.resolve("hints.vocab"), out);
    }

    /** Prepares words for {@link #transcribe}. The model writes some with a capital, so both forms count. */
    public static String hints(List<String> words) {
        StringJoiner out = new StringJoiner("/");
        for (String w : words) {
            if (!w.matches("[a-z][a-z ]+[a-z]")) continue;
            out.add(w).add(Character.toUpperCase(w.charAt(0)) + w.substring(1));
        }
        return out.toString();
    }

    /** Very short words, such as cow or sheep, sometimes come out as nothing. Then a pause in front or saying it twice helps. */
    public String transcribe(float[] phrase, String hints) {
        String text = decode(phrase, hints);
        if (!text.isEmpty() || phrase.length > SHORT) return text;
        float[] later = new float[LEAD + phrase.length];
        System.arraycopy(phrase, 0, later, LEAD, phrase.length);
        text = decode(later, hints);
        if (!text.isEmpty()) return text;
        for (int gap : new int[]{0, GAP}) {
            float[] twice = Arrays.copyOf(phrase, phrase.length * 2 + gap);
            System.arraycopy(phrase, 0, twice, phrase.length + gap, phrase.length);
            text = decode(twice, hints);
            if (!text.isEmpty()) break;
        }
        return text;
    }

    private String decode(float[] phrase, String hints) {
        OfflineStream stream = hints.isEmpty() ? recognizer.createStream() : recognizer.createStream(hints);
        try {
            stream.acceptWaveform(Arrays.copyOf(phrase, phrase.length + TAIL), SpeechSegmenter.SAMPLE_RATE);
            recognizer.decode(stream);
            return recognizer.getResult(stream).getText().trim();
        } finally {
            stream.release();
        }
    }

    @Override
    public void close() {
        recognizer.release();
    }
}
