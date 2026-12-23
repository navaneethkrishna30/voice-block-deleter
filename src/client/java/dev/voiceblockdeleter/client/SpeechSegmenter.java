package dev.voiceblockdeleter.client;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;

/** Cuts a 16 kHz microphone stream into short phrases, using loudness against the background noise. */
public final class SpeechSegmenter {
    public static final int SAMPLE_RATE = 16000;
    public static final int FRAME = SAMPLE_RATE / 50; // 20 ms

    private static final int PRE_ROLL = 15;       // 300 ms kept from before speech starts
    private static final int START_FRAMES = 4;    // 80 ms of sound starts a phrase
    private static final int END_FRAMES = 20;     // 400 ms of quiet ends it
    private static final int MIN_VOICED = 7;      // drop clicks shorter than 140 ms
    private static final int MAX_FRAMES = 300;    // cut non-stop talking after 6 s
    private static final double MIN_LEVEL = 0.004;

    private final Deque<float[]> frames = new ArrayDeque<>();
    private final Deque<Double> levels = new ArrayDeque<>();
    private boolean speaking;
    private int loudRun;
    private int quietRun;
    private int voiced;
    private final double[] recent = new double[150]; // loudness of the last 3 seconds
    private int recentCount;
    private volatile double level;

    public double level() {
        return level;
    }

    /** Feeds one 20 ms frame. Returns a finished phrase, or null. */
    public float[] feed(float[] frame) {
        double sum = 0;
        for (float s : frame) sum += s * s;
        double rms = Math.sqrt(sum / frame.length);
        level = rms;
        boolean loud = rms > Math.max(MIN_LEVEL, noise(rms) * (speaking ? 2.0 : 3.0));

        frames.addLast(frame);
        levels.addLast(rms);
        loudRun = loud ? loudRun + 1 : 0;
        quietRun = loud ? 0 : quietRun + 1;

        if (!speaking) {
            if (loudRun >= START_FRAMES) {
                speaking = true;
                voiced = loudRun;
            } else {
                while (frames.size() > PRE_ROLL) {
                    frames.removeFirst();
                    levels.removeFirst();
                }
            }
            return null;
        }
        if (loud) voiced++;
        if (quietRun >= END_FRAMES) {
            float[] phrase = voiced >= MIN_VOICED ? take(frames.size()) : null;
            reset();
            return phrase;
        }
        if (frames.size() >= MAX_FRAMES) {
            return take(quietestCut());
        }
        return null;
    }

    /** Background noise: the quietest tenth of the last 3 seconds, so speech barely moves it. */
    private double noise(double rms) {
        recent[recentCount++ % recent.length] = rms;
        double[] sorted = Arrays.copyOf(recent, Math.min(recentCount, recent.length));
        Arrays.sort(sorted);
        return sorted[sorted.length / 10];
    }

    public void reset() {
        frames.clear();
        levels.clear();
        speaking = false;
        loudRun = quietRun = voiced = 0;
    }

    /** Index of the quietest moment in the last two seconds, so words are not cut in half. */
    private int quietestCut() {
        Double[] l = levels.toArray(new Double[0]);
        int best = l.length - 5;
        double min = Double.MAX_VALUE;
        for (int i = l.length - 100; i < l.length - 5; i++) {
            double v = l[i - 1] + l[i] + l[i + 1];
            if (v < min) {
                min = v;
                best = i;
            }
        }
        return best;
    }

    private float[] take(int count) {
        float[] out = new float[count * FRAME];
        for (int i = 0; i < count; i++) {
            levels.removeFirst();
            System.arraycopy(frames.removeFirst(), 0, out, i * FRAME, FRAME);
        }
        return out;
    }

    /** Raises quiet microphones to a normal level. */
    public static float[] normalize(float[] audio) {
        float peak = 0;
        for (float s : audio) peak = Math.max(peak, Math.abs(s));
        if (peak < 0.001f) return audio;
        float gain = Math.min(20f, 0.7f / peak);
        float[] out = audio.clone();
        for (int i = 0; i < out.length; i++) out[i] *= gain;
        return out;
    }
}
