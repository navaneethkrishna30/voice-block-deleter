package dev.voiceblockdeleter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Which columns around a player are cleared, always from top to bottom of the world.
 *
 * @param chunks true: a square of whole chunks, size 0 being only the player's chunk and 1 being 3x3.
 *               false: a circle, size being its radius in blocks.
 */
public record Area(boolean chunks, int size) {
    public static final int MAX_RADIUS = 64;
    public static final int MAX_CHUNKS = 4;

    /** Column offsets from the player's position, nearest first. */
    public List<int[]> offsets(int playerX, int playerZ) {
        int limit = chunks ? (Math.min(size, MAX_CHUNKS) + 1) * 16 : Math.min(size, MAX_RADIUS);
        int span = Math.min(size, MAX_CHUNKS);
        List<int[]> out = new ArrayList<>();
        for (int x = -limit; x <= limit; x++) {
            for (int z = -limit; z <= limit; z++) {
                boolean inside = chunks
                        ? Math.abs(((playerX + x) >> 4) - (playerX >> 4)) <= span
                                && Math.abs(((playerZ + z) >> 4) - (playerZ >> 4)) <= span
                        : x * x + z * z <= limit * limit;
                if (inside) out.add(new int[]{x, z});
            }
        }
        out.sort(Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1]));
        return out;
    }

    public String describe() {
        if (!chunks) return size + " blocks around each player";
        int side = size * 2 + 1;
        return size == 0 ? "only the chunk each player is in" : side + "x" + side + " chunks around each player";
    }
}
