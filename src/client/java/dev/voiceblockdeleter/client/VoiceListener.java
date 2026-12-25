package dev.voiceblockdeleter.client;

import dev.voiceblockdeleter.VoiceBlockDeleter;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALC11;
import org.lwjgl.openal.ALUtil;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.function.Consumer;

/**
 * Loads the speech model once at launch, then listens to the microphone while {@link #setListening} is on.
 * One thread reads the microphone, another turns phrases into text.
 */
public final class VoiceListener {
    private final BlockingQueue<float[]> phrases = new ArrayBlockingQueue<>(4);
    private final SpeechSegmenter segmenter = new SpeechSegmenter();
    private final Path dir;
    private final Consumer<String> onText;
    private final Consumer<String> onProblem;

    private volatile boolean listening;
    private volatile boolean muted;
    private volatile boolean ready;
    private volatile boolean micOpen;
    private volatile boolean heardSound;
    private volatile String status = "starting";
    private volatile String hints = "";
    private volatile String micName; // null means the system default

    public VoiceListener(Path dir, String micName, Consumer<String> onText, Consumer<String> onProblem) {
        this.dir = dir;
        this.micName = micName;
        this.onText = onText;
        this.onProblem = onProblem;
    }

    public void start() {
        daemon("Voice Block Deleter speech", this::runSpeech);
        daemon("Voice Block Deleter microphone", this::runMicrophone);
    }

    private static void daemon(String name, Runnable body) {
        Thread t = new Thread(body, name);
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        t.start();
    }

    public void setListening(boolean on) {
        listening = on;
        heardSound = false;
    }

    /** Block names the speech model should expect. */
    public void setHints(List<String> words) {
        hints = Transcriber.hints(words);
    }

    public void setMuted(boolean value) {
        muted = value;
    }

    public void setMic(String name) {
        micName = name;
    }

    public String micName() {
        return micName;
    }

    public boolean ready() {
        return ready;
    }

    public boolean micOpen() {
        return micOpen;
    }

    public boolean heardSound() {
        return heardSound;
    }

    public String status() {
        return muted ? "muted" : status;
    }

    public int levelPercent() {
        return (int) Math.min(100, segmenter.level() * 500);
    }

    public static List<String> microphones() {
        List<String> all = ALUtil.getStringList(0, ALC11.ALC_CAPTURE_DEVICE_SPECIFIER);
        return all == null ? List.of() : all;
    }

    private void runSpeech() {
        Transcriber transcriber;
        try {
            Path model = ModelFile.get(dir, p -> status = "downloading the speech model, " + p + "%");
            status = "loading the speech model";
            transcriber = new Transcriber(model);
            transcriber.transcribe(new float[SpeechSegmenter.SAMPLE_RATE], ""); // warm up
        } catch (UnsatisfiedLinkError e) {
            boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
            fail(windows ? "Windows is missing the Visual C++ runtime. Install https://aka.ms/vs/17/release/vc_redist.x64.exe "
                    + "and restart the game." : "The speech library could not load: " + e.getMessage(), e);
            return;
        } catch (InterruptedException e) {
            return;
        } catch (Exception e) {
            fail("The speech model could not load (" + e.getMessage() + "). Restart the game to try again.", e);
            return;
        }
        status = "listening";
        ready = true;
        VoiceBlockDeleter.LOG.info("Speech model ready");
        while (true) {
            try {
                float[] phrase = phrases.take();
                long start = System.nanoTime();
                String text = transcriber.transcribe(SpeechSegmenter.normalize(phrase), hints);
                VoiceBlockDeleter.LOG.debug("{} ms: {}", (System.nanoTime() - start) / 1_000_000, text);
                if (!text.isBlank()) onText.accept(text);
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException e) {
                VoiceBlockDeleter.LOG.error("Speech recognition failed for one phrase", e);
            }
        }
    }

    private void runMicrophone() {
        boolean reported = false;
        while (true) {
            try {
                if (!ready || !listening || muted) {
                    Thread.sleep(100);
                    continue;
                }
                String name = micName;
                long device = ALC11.alcCaptureOpenDevice(name, SpeechSegmenter.SAMPLE_RATE, AL10.AL_FORMAT_MONO16,
                        SpeechSegmenter.SAMPLE_RATE);
                if (device == 0) {
                    if (!reported) fail("No microphone found. Plug one in, or pick one with /blockvoice mic.", null);
                    reported = true;
                    Thread.sleep(3000);
                    continue;
                }
                reported = false;
                status = "listening";
                VoiceBlockDeleter.LOG.info("Microphone open: {}", name == null ? "system default" : name);
                try {
                    micOpen = true;
                    capture(device, name);
                } finally {
                    micOpen = false;
                    ALC11.alcCaptureStop(device);
                    ALC11.alcCaptureCloseDevice(device);
                    segmenter.reset();
                    phrases.clear();
                }
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException e) {
                VoiceBlockDeleter.LOG.error("Microphone problem, trying again", e);
                try {
                    Thread.sleep(3000);
                } catch (InterruptedException stop) {
                    return;
                }
            }
        }
    }

    private void capture(long device, String name) throws InterruptedException {
        short[] samples = new short[SpeechSegmenter.FRAME];
        long lastData = System.nanoTime();
        ALC11.alcCaptureStart(device);
        while (listening && !muted && java.util.Objects.equals(name, micName)) {
            if (ALC10.alcGetInteger(device, ALC11.ALC_CAPTURE_SAMPLES) < samples.length) {
                // An unplugged headset stops sending audio. Reopen to follow the new default.
                if (System.nanoTime() - lastData > 3_000_000_000L) return;
                Thread.sleep(5);
                continue;
            }
            lastData = System.nanoTime();
            ALC11.alcCaptureSamples(device, samples, samples.length);
            float[] frame = new float[samples.length];
            for (int i = 0; i < frame.length; i++) {
                frame[i] = samples[i] / 32768f;
                if (samples[i] != 0) heardSound = true;
            }
            float[] phrase = segmenter.feed(frame);
            if (phrase != null && !phrases.offer(phrase)) {
                phrases.poll(); // too far behind: drop the oldest
                phrases.offer(phrase);
            }
        }
    }

    private void fail(String message, Throwable cause) {
        status = message;
        VoiceBlockDeleter.LOG.error(message, cause);
        onProblem.accept(message);
    }
}
