import dev.sayitgone.WordMatcher;
import dev.sayitgone.client.SpeechSegmenter;
import dev.sayitgone.client.Transcriber;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Usage: Bench MODEL PROMPT(yes|no) DIR. DIR holds 16 kHz mono s16 files named "expected__sentence__voice.raw". */
public class Bench {
    public static void main(String[] a) throws Exception {
        List<String> names = List.of("stone", "dirt", "cobblestone", "crafting table", "diamond", "iron", "lava",
                "water", "netherrack", "deepslate", "obsidian", "chest", "furnace", "log", "planks", "sand", "gravel",
                "glowstone", "bed", "torch", "wool", "grass");
        Map<String, String> alias = Map.of("nether rack", "netherrack", "deep slate", "deepslate",
                "glow stone", "glowstone", "cobble stone", "cobblestone");
        WordMatcher matcher = new WordMatcher(names, List.copyOf(alias.keySet()));
        Transcriber t = new Transcriber(Path.of(a[0]), 4, a[1].equals("yes") ? Transcriber.PROMPT : null);
        int hit = 0, total = 0, wrong = 0;
        List<Long> ms = new ArrayList<>();
        List<String> bad = new ArrayList<>();
        File[] files = new File(a[2]).listFiles();
        Arrays.sort(files);
        for (File f : files) {
            String[] n = f.getName().split("__");
            ShortBuffer in = ByteBuffer.wrap(Files.readAllBytes(f.toPath())).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            SpeechSegmenter seg = new SpeechSegmenter();
            StringBuilder text = new StringBuilder();
            while (in.remaining() >= SpeechSegmenter.FRAME) {
                float[] frame = new float[SpeechSegmenter.FRAME];
                for (int i = 0; i < frame.length; i++) frame[i] = in.get() / 32768f;
                float[] phrase = seg.feed(frame);
                if (phrase == null) continue;
                long start = System.nanoTime();
                text.append(" / ").append(t.transcribe(SpeechSegmenter.normalize(phrase)));
                ms.add((System.nanoTime() - start) / 1_000_000);
            }
            Set<String> got = new TreeSet<>();
            matcher.find(text.toString()).forEach(h -> got.add(alias.getOrDefault(h.trigger(), h.trigger())));
            if (!n[0].equals("none")) {
                total++;
                if (got.remove(n[0])) hit++;
                else bad.add("missed: " + n[1] + " (" + n[2] + ") ->" + text);
            }
            wrong += got.size();
            if (!got.isEmpty()) bad.add("WRONG " + got + ": " + n[1] + " ->" + text);
        }
        Collections.sort(ms);
        System.out.printf("== %s prompt=%s %s: heard %d/%d, wrong %d, phrases %d, median %d ms, worst %d ms%n",
                Path.of(a[0]).getFileName(), a[1], new File(a[2]).getName(), hit, total, wrong, ms.size(),
                ms.isEmpty() ? 0 : ms.get(ms.size() / 2), ms.isEmpty() ? 0 : ms.getLast());
        bad.forEach(b -> System.out.println("    " + b));
        t.close();
    }
}
