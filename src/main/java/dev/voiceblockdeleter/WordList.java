package dev.voiceblockdeleter;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** The server's word list, read from config/voice-block-deleter.json. */
public final class WordList {
    /** Deleting these would make the game impossible to finish. */
    private static final Set<Block> PROTECTED = Set.of(Blocks.END_PORTAL_FRAME, Blocks.END_PORTAL, Blocks.END_GATEWAY,
            Blocks.NETHER_PORTAL, Blocks.SPAWNER, Blocks.TRIAL_SPAWNER, Blocks.VAULT, Blocks.DRAGON_EGG, Blocks.BARRIER,
            Blocks.AIR, Blocks.CAVE_AIR, Blocks.VOID_AIR);

    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("voice-block-deleter.json");
    private static final Gson GSON = new GsonBuilder().create();

    /**
     * One group. "say" also counts inside longer words, "soundsLike" only as separate words,
     * and "alone" only when it is the whole phrase.
     */
    private static class Entry {
        List<String> say = List.of();
        List<String> soundsLike = List.of();
        List<String> alone = List.of();
        List<String> blocks = List.of();
    }

    private static class Data {
        List<Entry> words = List.of();
    }

    public record Target(String name, Set<Block> blocks) {}

    public final List<String> names = new ArrayList<>();
    public final List<String> soundsLike = new ArrayList<>();
    public final List<String> alone = new ArrayList<>();
    private final Map<String, Target> byTrigger = new HashMap<>();

    private WordList(Data data) {
        for (Entry e : data.words) {
            Set<Block> blocks = resolve(e.blocks);
            if (blocks.isEmpty() || (e.say.isEmpty() && e.soundsLike.isEmpty())) continue;
            Target target = new Target((e.say.isEmpty() ? e.soundsLike : e.say).getFirst(), blocks);
            add(target, e.say, e.soundsLike);
            for (String a : e.alone) {
                if (byTrigger.putIfAbsent(WordMatcher.normalize(a), target) == null) alone.add(a);
            }
        }
        // Every other breakable block answers to its own full name.
        Set<Block> covered = new HashSet<>(PROTECTED);
        byTrigger.values().forEach(t -> covered.addAll(t.blocks()));
        for (Block b : BuiltInRegistries.BLOCK) {
            String name = BuiltInRegistries.BLOCK.getKey(b).getPath().replace('_', ' ');
            if (covered.contains(b) || b.defaultDestroyTime() < 0 || byTrigger.containsKey(name)) continue;
            add(new Target(name, Set.of(b)), List.of(), List.of(name));
        }
    }

    private void add(Target target, List<String> say, List<String> separate) {
        names.addAll(say);
        say.forEach(w -> byTrigger.put(WordMatcher.normalize(w), target));
        for (String w : separate) {
            for (String form : w.endsWith("s") ? List.of(w) : List.of(w, w + "s")) {
                if (byTrigger.putIfAbsent(WordMatcher.normalize(form), target) == null) soundsLike.add(form);
            }
        }
    }

    public static WordList load() throws IOException {
        if (Files.notExists(FILE)) {
            try (InputStream in = WordList.class.getResourceAsStream("/voice-block-deleter-default.json")) {
                if (in == null) throw new IOException("Default word list is missing from the mod");
                Files.createDirectories(FILE.getParent());
                Files.copy(in, FILE);
            }
        }
        try {
            Data data = GSON.fromJson(Files.readString(FILE), Data.class);
            return new WordList(data == null ? new Data() : data);
        } catch (RuntimeException e) {
            throw new IOException(FILE + ": " + e.getMessage(), e);
        }
    }

    public int size() {
        return names.size() + soundsLike.size() + alone.size();
    }

    public Target target(String trigger) {
        return byTrigger.get(trigger);
    }

    /** Block ids without "minecraft:", where * matches anything. */
    private static Set<Block> resolve(List<String> patterns) {
        Set<Block> out = new HashSet<>();
        for (String p : patterns) {
            Pattern regex = Pattern.compile(p.replace("*", ".*"));
            int before = out.size();
            for (Block b : BuiltInRegistries.BLOCK) {
                if (regex.matcher(BuiltInRegistries.BLOCK.getKey(b).getPath()).matches()) out.add(b);
            }
            if (out.size() == before) VoiceBlockDeleter.LOG.warn("Word list: \"{}\" adds no new blocks", p);
        }
        out.removeAll(PROTECTED);
        return out;
    }
}
