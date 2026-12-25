package dev.voiceblockdeleter;

import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** Command suggestions. Minecraft's own helper for this was replaced in 26.4, so using it would tie the mod to one version. */
public final class Suggest {
    private Suggest() {}

    public static CompletableFuture<Suggestions> matching(Iterable<String> options, SuggestionsBuilder builder) {
        String typed = builder.getRemaining().toLowerCase(Locale.ROOT);
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).contains(typed)) builder.suggest(option);
        }
        return builder.buildFuture();
    }
}