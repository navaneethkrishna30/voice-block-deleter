package dev.sayitgone;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Finds block names in spoken text. Longer names win, so "glowstone" is not also "stone". */
public final class WordMatcher {
    /** What was said ("enderman") and the trigger inside it ("end"). */
    public record Hit(String said, String trigger) {}

    private record Trigger(String text, boolean insideWords) {}

    private final List<Trigger> triggers = new ArrayList<>();

    /**
     * @param names     block names, also found inside longer words
     * @param soundsLike words that only count when said on their own, such as mishearings
     */
    public WordMatcher(List<String> names, List<String> soundsLike) {
        names.forEach(n -> triggers.add(new Trigger(normalize(n), !n.contains(" "))));
        soundsLike.forEach(s -> triggers.add(new Trigger(normalize(s), false)));
        triggers.removeIf(t -> t.text().isEmpty());
        triggers.sort(Comparator.comparingInt((Trigger t) -> t.text().length()).reversed());
    }

    public static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("['’]", "").replaceAll("[^a-z]+", " ").trim();
    }

    public List<Hit> find(String spoken) {
        String original = " " + normalize(spoken) + " ";
        StringBuilder left = new StringBuilder(original);
        List<Hit> hits = new ArrayList<>();
        for (Trigger t : triggers) {
            String needle = t.insideWords() ? t.text() : " " + t.text() + " ";
            int pad = t.insideWords() ? 0 : 1;
            boolean found = false;
            for (int at = left.indexOf(needle); at >= 0; at = left.indexOf(needle, at + 1)) {
                int from = at + pad;
                int to = from + t.text().length();
                if (!found) {
                    int start = original.lastIndexOf(' ', from) + 1;
                    int end = original.indexOf(' ', to);
                    hits.add(new Hit(original.substring(start, end), t.text()));
                    found = true;
                }
                for (int i = from; i < to; i++) left.setCharAt(i, '|');
            }
        }
        return hits;
    }
}
