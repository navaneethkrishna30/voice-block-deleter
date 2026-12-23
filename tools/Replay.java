import com.google.gson.*;
import dev.voiceblockdeleter.WordMatcher;
import dev.voiceblockdeleter.client.SpeechSegmenter;
import dev.voiceblockdeleter.client.Transcriber;

import java.nio.*;
import java.nio.file.*;
import java.util.*;

/** Plays raw 16 kHz recordings through the mod's own code. Usage: Replay MODEL_DIR WORDS.json FILE.raw... */
public class Replay {
    public static void main(String[] a) throws Exception {
        List<String> say = new ArrayList<>(), like = new ArrayList<>(), alone = new ArrayList<>();
        Map<String, String> group = new HashMap<>();
        for (JsonElement w : JsonParser.parseString(Files.readString(Path.of(a[1]))).getAsJsonObject().getAsJsonArray("words")) {
            JsonObject o = w.getAsJsonObject();
            String name = o.getAsJsonArray(o.has("say") ? "say" : "soundsLike").get(0).getAsString();
            for (var e : Map.of("say", say, "soundsLike", like, "alone", alone).entrySet()) {
                if (!o.has(e.getKey())) continue;
                for (JsonElement s : o.getAsJsonArray(e.getKey())) {
                    e.getValue().add(s.getAsString());
                    group.putIfAbsent(WordMatcher.normalize(s.getAsString()), name);
                }
            }
        }
        WordMatcher matcher = new WordMatcher(say, like, alone);
        Transcriber t = new Transcriber(Path.of(a[0]));
        List<Long> ms = new ArrayList<>();
        for (int f = 2; f < a.length; f++) {
            ShortBuffer in = ByteBuffer.wrap(Files.readAllBytes(Path.of(a[f]))).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            SpeechSegmenter seg = new SpeechSegmenter();
            Set<String> found = new TreeSet<>();
            int phrases = 0, hits = 0;
            while (in.remaining() >= SpeechSegmenter.FRAME) {
                float[] frame = new float[SpeechSegmenter.FRAME];
                for (int i = 0; i < frame.length; i++) frame[i] = in.get() / 32768f;
                float[] phrase = seg.feed(frame);
                if (phrase == null) continue;
                long start = System.nanoTime();
                String text = t.transcribe(SpeechSegmenter.normalize(phrase));
                ms.add((System.nanoTime() - start) / 1_000_000);
                phrases++;
                for (WordMatcher.Hit h : matcher.find(text)) {
                    hits++;
                    found.add(group.get(h.trigger()));
                    if (a.length > 3) System.out.println("  " + Path.of(a[f]).getFileName() + ": " + text + " -> " + group.get(h.trigger()));
                }
            }
            System.out.println(Path.of(a[f]).getFileName() + ": " + phrases + " phrases, " + hits + " hits, " + found.size() + " groups");
        }
        Collections.sort(ms);
        if (!ms.isEmpty()) System.out.println("ms median " + ms.get(ms.size() / 2) + ", worst " + ms.getLast());
        t.close();
    }
}
