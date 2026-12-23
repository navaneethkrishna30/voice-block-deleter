package dev.voiceblockdeleter;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The deletion area and the running game's stats. Kept in a file, so a server restart does not lose them. */
public final class Session {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("voice-block-deleter-session.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public enum State { RUNNING, PAUSED, STOPPED }

    /** What one player has deleted, by word. */
    public static final class Player {
        public Map<String, Integer> timesSaid = new LinkedHashMap<>();
        public Map<String, Long> blocks = new LinkedHashMap<>();

        public long totalBlocks() {
            return blocks.values().stream().mapToLong(Long::longValue).sum();
        }

        public int totalWords() {
            return timesSaid.values().stream().mapToInt(Integer::intValue).sum();
        }

        /** Words by blocks deleted, most first. */
        public List<Map.Entry<String, Long>> topWords(int limit) {
            return blocks.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                    .limit(limit).toList();
        }
    }

    public State state = State.RUNNING;
    public Area area = new Area(false, 16);
    public Map<String, Player> players = new LinkedHashMap<>();

    public void count(String player, String word, int blocks) {
        Player p = players.computeIfAbsent(player, n -> new Player());
        p.timesSaid.merge(word, 1, Integer::sum);
        p.blocks.merge(word, (long) blocks, Long::sum);
    }

    /** Players by blocks deleted, most first. */
    public List<Map.Entry<String, Player>> ranking() {
        return players.entrySet().stream()
                .sorted(Comparator.comparingLong((Map.Entry<String, Player> e) -> e.getValue().totalBlocks()).reversed())
                .toList();
    }

    public static Session load() {
        try {
            if (Files.exists(FILE)) {
                Session s = GSON.fromJson(Files.readString(FILE), Session.class);
                if (s != null && s.state != null && s.area != null && s.players != null) return s;
            }
        } catch (IOException | JsonParseException e) {
            VoiceBlockDeleter.LOG.warn("Could not read {}, starting fresh", FILE, e);
        }
        return new Session();
    }

    public void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(this));
        } catch (IOException e) {
            VoiceBlockDeleter.LOG.warn("Could not save {}", FILE, e);
        }
    }
}
