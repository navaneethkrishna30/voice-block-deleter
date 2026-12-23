package dev.sayitgone;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Removes blocks around every player, spread over ticks so the server keeps running. */
public final class BlockRemover {
    private static final long BUDGET_NANOS = 20_000_000; // of each 50 ms tick

    private record Job(ServerLevel level, Set<Block> targets, LongArrayList positions, int[] next) {}

    private final Deque<Job> jobs = new ArrayDeque<>();

    /** Queues the removal and returns how many blocks it found. */
    public int remove(MinecraftServer server, Set<Block> targets, int radius) {
        Map<ServerLevel, List<ServerPlayer>> byLevel = new HashMap<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            byLevel.computeIfAbsent(p.level(), l -> new ArrayList<>()).add(p);
        }
        int total = 0;
        for (var e : byLevel.entrySet()) {
            LongArrayList found = scan(e.getKey(), e.getValue(), targets, radius);
            if (found.isEmpty()) continue;
            jobs.add(new Job(e.getKey(), targets, found, new int[1]));
            total += found.size();
        }
        return total;
    }

    /** Matching blocks in full-height columns, nearest columns first. */
    private static LongArrayList scan(ServerLevel level, List<ServerPlayer> players, Set<Block> targets, int radius) {
        List<int[]> offsets = new ArrayList<>();
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) offsets.add(new int[]{x, z});
        }
        offsets.sort(Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1]));

        LongArrayList found = new LongArrayList();
        LongOpenHashSet seenColumns = new LongOpenHashSet();
        Map<LevelChunk, boolean[]> chunks = new HashMap<>();
        for (int[] o : offsets) {
            for (ServerPlayer p : players) {
                int x = p.getBlockX() + o[0];
                int z = p.getBlockZ() + o[1];
                if (!seenColumns.add(BlockPos.asLong(x, 0, z))) continue;
                LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk == null) continue;
                LevelChunkSection[] sections = chunk.getSections();
                boolean[] has = chunks.computeIfAbsent(chunk, c -> {
                    boolean[] h = new boolean[sections.length];
                    for (int i = 0; i < h.length; i++) h[i] = sections[i].maybeHas(s -> targets.contains(s.getBlock()));
                    return h;
                });
                for (int i = sections.length - 1; i >= 0; i--) {
                    if (!has[i]) continue;
                    int baseY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
                    for (int y = 15; y >= 0; y--) {
                        if (targets.contains(sections[i].getBlockState(x & 15, y, z & 15).getBlock())) {
                            found.add(BlockPos.asLong(x, baseY + y, z));
                        }
                    }
                }
            }
        }
        return found;
    }

    public void tick() {
        long end = System.nanoTime() + BUDGET_NANOS;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (!jobs.isEmpty()) {
            Job job = jobs.peek();
            while (job.next[0] < job.positions.size()) {
                if (System.nanoTime() > end) return;
                pos.set(job.positions.getLong(job.next[0]++));
                if (!job.level.isLoaded(pos)) continue;
                BlockState state = job.level.getBlockState(pos);
                if (!job.targets.contains(state.getBlock())) continue;
                // Liquids go quietly, otherwise the neighbours would flow straight back in.
                int flags = state.getBlock() instanceof LiquidBlock
                        ? Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE : Block.UPDATE_ALL;
                job.level.setBlock(pos, Blocks.AIR.defaultBlockState(), flags);
            }
            jobs.remove();
        }
    }

    public void clear() {
        jobs.clear();
    }
}
