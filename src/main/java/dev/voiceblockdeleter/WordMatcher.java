package dev.voiceblockdeleter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Finds block names in spoken text. Longer names win, so "glowstone" is not also "stone". */
public final class WordMatcher {
    /** What was said ("enderman") and the trigger inside it ("end"). */
    public record Hit(String said, String trigger) {}

    private static final Pattern REPEATED = Pattern.compile("\\b(\\w+)(?: \\1\\b)+");

    private record Trigger(String text, boolean insideWords) {}

    private final List<Trigger> triggers = new ArrayList<>();
    private final Set<String> alone = new HashSet<>();

    /**
     * @param names      block names, also found inside longer words
     * @param soundsLike words that only count when said on their own, such as mishearings
     * @param alone      everyday words that only count as the whole phrase, such as "or" for "ore"
     */
    public WordMatcher(List<String> names, List<String> soundsLike, List<String> alone) {
        names.forEach(n -> triggers.add(new Trigger(normalize(n), !n.contains(" "))));
        soundsLike.forEach(s -> triggers.add(new Trigger(normalize(s), false)));
        alone.forEach(a -> this.alone.add(normalize(a)));
        triggers.removeIf(t -> t.text().isEmpty());
        triggers.sort(Comparator.comparingInt((Trigger t) -> t.text().length()).reversed());
    }

    public static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("['’]", "").replaceAll("[^a-z]+", " ").trim();
    }

    public List<Hit> find(String spoken) {
        // the speech model sometimes repeats a word: "zombie zombie zombie" is one zombie
        String text = REPEATED.matcher(normalize(spoken)).replaceAll("$1");
        if (alone.contains(text)) return List.of(new Hit(text, text));
        String original = " " + text + " ";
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
