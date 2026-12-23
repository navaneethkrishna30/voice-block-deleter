package dev.voiceblockdeleter.client;

import com.k2fsa.sherpa.onnx.OfflineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OfflineStream;
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig;

import java.nio.file.Path;
import java.util.Arrays;

/** Turns one phrase of 16 kHz audio into text with NVIDIA's Parakeet model, on the CPU. */
public final class Transcriber implements AutoCloseable {
    private static final int TAIL = 4800; // 300 ms of silence, or the last word can go missing

    private final OfflineRecognizer recognizer;

    public Transcriber(Path model) {
        this(model, Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 2, 4));
    }

    public Transcriber(Path model, int threads) {
        recognizer = new OfflineRecognizer(OfflineRecognizerConfig.builder().setOfflineModelConfig(
                OfflineModelConfig.builder()
                        .setTransducer(OfflineTransducerModelConfig.builder()
                                .setEncoder(model.resolve("encoder.int8.onnx").toString())
                                .setDecoder(model.resolve("decoder.int8.onnx").toString())
                                .setJoiner(model.resolve("joiner.int8.onnx").toString())
                                .build())
                        .setTokens(model.resolve("tokens.txt").toString())
                        .setModelType("nemo_transducer")
                        .setNumThreads(threads)
                        .build()).build());
    }

    public String transcribe(float[] phrase) {
        OfflineStream stream = recognizer.createStream();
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
