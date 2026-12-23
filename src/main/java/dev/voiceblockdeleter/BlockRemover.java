package dev.voiceblockdeleter;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FluidState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Removes blocks around every player, spread over ticks so the server keeps running. */
public final class BlockRemover {
    private static final long BUDGET_NANOS = 20_000_000; // of each 50 ms tick

    private static final class Job {
        final ServerLevel level;
        final Set<Block> targets;
        final LongArrayList positions;
        int removed;
        int woken;

        Job(ServerLevel level, Set<Block> targets, LongArrayList positions) {
            this.level = level;
            this.targets = targets;
            this.positions = positions;
        }
    }

    private final Deque<Job> jobs = new ArrayDeque<>();

    /** Queues the removal and returns how many blocks it found. */
    public int remove(MinecraftServer server, Set<Block> targets, Area area) {
        Map<ServerLevel, List<ServerPlayer>> byLevel = new HashMap<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            byLevel.computeIfAbsent(p.level(), l -> new ArrayList<>()).add(p);
        }
        int total = 0;
        for (var e : byLevel.entrySet()) {
            LongArrayList found = scan(e.getKey(), e.getValue(), targets, area);
            if (found.isEmpty()) continue;
            jobs.add(new Job(e.getKey(), targets, found));
            total += found.size();
        }
        return total;
    }

    /** Matching blocks in full-height columns, nearest columns first. */
    private static LongArrayList scan(ServerLevel level, List<ServerPlayer> players, Set<Block> targets, Area area) {
        // In chunk mode every player has their own offsets, as they stand in different spots of their chunk.
        List<List<int[]>> offsets = players.stream().map(p -> area.offsets(p.getBlockX(), p.getBlockZ())).toList();
        int longest = offsets.stream().mapToInt(List::size).max().orElse(0);

        LongArrayList found = new LongArrayList();
        LongOpenHashSet seenColumns = new LongOpenHashSet();
        Map<LevelChunk, boolean[]> chunks = new HashMap<>();
        for (int n = 0; n < longest; n++) {
            for (int who = 0; who < players.size(); who++) {
                if (n >= offsets.get(who).size()) continue;
                ServerPlayer p = players.get(who);
                int[] o = offsets.get(who).get(n);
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
        BlockPos.MutableBlockPos near = new BlockPos.MutableBlockPos();
        while (!jobs.isEmpty()) {
            Job job = jobs.peek();
            while (job.removed < job.positions.size()) {
                if (System.nanoTime() > end) return;
                pos.set(job.positions.getLong(job.removed++));
                if (!job.level.isLoaded(pos)) continue;
                BlockState state = job.level.getBlockState(pos);
                if (!job.targets.contains(state.getBlock())) continue;
                // Liquids go quietly here, so they don't pour into a hole that is still being made.
                int flags = !state.getFluidState().isEmpty()
                        ? Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE : Block.UPDATE_ALL;
                job.level.setBlock(pos, Blocks.AIR.defaultBlockState(), flags);
            }
            // Now wake the liquid around the hole, so it flows in like after any other block change.
            while (job.woken < job.positions.size()) {
                if (System.nanoTime() > end) return;
                pos.set(job.positions.getLong(job.woken++));
                for (Direction side : Direction.values()) {
                    near.setWithOffset(pos, side);
                    if (!job.level.isLoaded(near)) continue;
                    FluidState fluid = job.level.getFluidState(near);
                    if (!fluid.isEmpty()) {
                        job.level.scheduleTick(near.immutable(), fluid.getType(), fluid.getType().getTickDelay(job.level));
                    }
                }
            }
            jobs.remove();
        }
    }

    public void clear() {
        jobs.clear();
    }
}
