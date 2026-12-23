package dev.sayitgone;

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

/** The server's word list, read from config/say-it-gone.json. */
public final class WordList {
    /** Deleting these would make the game impossible to finish. */
    private static final Set<Block> PROTECTED = Set.of(Blocks.END_PORTAL_FRAME, Blocks.END_PORTAL, Blocks.END_GATEWAY,
            Blocks.NETHER_PORTAL, Blocks.SPAWNER, Blocks.TRIAL_SPAWNER, Blocks.VAULT, Blocks.DRAGON_EGG, Blocks.BARRIER,
            Blocks.AIR, Blocks.CAVE_AIR, Blocks.VOID_AIR);

    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("say-it-gone.json");
    private static final Gson GSON = new GsonBuilder().create();

    /** One group. "say" also counts inside longer words; "soundsLike" only as separate words. */
    private static class Entry {
        List<String> say = List.of();
        List<String> soundsLike = List.of();
        List<String> blocks = List.of();
    }

    private static class Data {
        int radius = 16;
        List<Entry> words = List.of();
    }

    public record Target(String name, Set<Block> blocks) {}

    public final int radius;
    public final List<String> names = new ArrayList<>();
    public final List<String> soundsLike = new ArrayList<>();
    private final Map<String, Target> byTrigger = new HashMap<>();

    private WordList(Data data) {
        radius = Math.clamp(data.radius, 1, 64);
        for (Entry e : data.words) {
            Set<Block> blocks = resolve(e.blocks);
            if (blocks.isEmpty() || (e.say.isEmpty() && e.soundsLike.isEmpty())) continue;
            Target target = new Target((e.say.isEmpty() ? e.soundsLike : e.say).getFirst(), blocks);
            names.addAll(e.say);
            soundsLike.addAll(e.soundsLike);
            e.say.forEach(w -> byTrigger.put(WordMatcher.normalize(w), target));
            e.soundsLike.forEach(w -> byTrigger.put(WordMatcher.normalize(w), target));
        }
    }

    public static WordList load() throws IOException {
        if (Files.notExists(FILE)) {
            try (InputStream in = WordList.class.getResourceAsStream("/say-it-gone-default.json")) {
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
            if (out.size() == before) SayItGone.LOG.warn("Word list: \"{}\" adds no new blocks", p);
        }
        out.removeAll(PROTECTED);
        return out;
    }
}
