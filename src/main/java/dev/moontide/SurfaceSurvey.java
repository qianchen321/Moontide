package dev.moontide;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import net.minecraft.block.BlockState;
import net.minecraft.fluid.Fluids;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.WorldChunk;

import java.util.*;
import java.util.function.Consumer;

/** Loaded sea-level surfaces. The cache holds no world references and is never persisted. */
final class SurfaceSurvey {
    static final int LIMIT = 100_000;
    private static final int SCAN_CHUNKS = 16, SPANS = 1024;
    private final Map<ChunkPos, BitSet> approved = new HashMap<>();
    private final Map<ChunkPos, BitSet> surfaces = new HashMap<>();
    private final ArrayDeque<ChunkPos> pending = new ArrayDeque<>();
    private Components pass;
    private int largest;
    private boolean dirty = true;
    private long after;

    void dirty() { dirty = true; }
    void invalidate(ChunkPos cp) { surfaces.remove(cp); dirty(); }
    void forget(ChunkPos cp) { approved.remove(cp); invalidate(cp); }
    int largest() { return largest; }
    boolean allows(ChunkPos cp, int x, int z) {
        BitSet set = approved.get(cp);
        return set != null && set.get((z & 15)*16 + (x & 15));
    }

    static boolean isSurface(BlockState base) {
        return base.getFluidState().isOf(Fluids.WATER) && !base.getOrEmpty(Properties.WATERLOGGED).orElse(false);
    }

    private static BitSet scan(WorldChunk c, int y) {
        BitSet wet = new BitSet(256);
        var p = new BlockPos.Mutable();
        for (int i = 0; i < 256; i++) {
            int x = c.getPos().getStartX() + (i & 15), z = c.getPos().getStartZ() + (i >> 4);
            if (c.sampleHeightmap(Heightmap.Type.WORLD_SURFACE,x,z) > y) continue;
            var top = c.getBlockState(p.set(x,y,z));
            if (!top.isAir() && !top.isOf(TideWater.BLOCK)) continue;
            if (isSurface(c.getBlockState(p.set(x,y-1,z))) && !TideScheduler.INSTANCE.managedWater(p)) wet.set(i);
        }
        return wet;
    }

    void tick(ServerWorld w, Set<ChunkPos> loaded, Consumer<ChunkPos> changed) {
        if (pass == null) {
            if (!dirty || w.getTime() < after) return;
            pass = new Components(); dirty = false; pending.addAll(loaded);
        }
        int scans = 0;
        for (int n = 0; n < 64 && scans < SCAN_CHUNKS && !pending.isEmpty(); n++) {
            ChunkPos cp = pending.remove();
            if (!loaded.contains(cp)) continue;
            BitSet wet = surfaces.get(cp);
            if (wet == null) {
                var c = w.getChunkManager().getWorldChunk(cp.x,cp.z);
                if (c == null) { dirty(); continue; }
                wet = scan(c,w.getSeaLevel()); surfaces.put(cp,wet); scans++;
            }
            // The component pass consumes its input. Keep the cached bitset immutable.
            if (!wet.isEmpty()) pass.add(cp, (BitSet)wet.clone());
        }
        if (!pending.isEmpty() || !pass.advance(SPANS)) return;
        var next = pass.qualified();
        next.keySet().retainAll(loaded);
        var affected = new HashSet<>(approved.keySet()); affected.addAll(next.keySet());
        for (var cp : affected) if (!Objects.equals(approved.get(cp),next.get(cp))) changed.accept(cp);
        approved.clear(); approved.putAll(next); largest = pass.largest;
        pass = null; after = w.getTime()+20;
    }

    /** Primitive keys avoid allocating a ChunkPos and boxed Long on every flood-fill step. */
    static final class Components {
        private final Long2ObjectOpenHashMap<BitSet> water = new Long2ObjectOpenHashMap<>();
        private final Long2ObjectOpenHashMap<BitSet> component = new Long2ObjectOpenHashMap<>();
        private final Map<ChunkPos, BitSet> qualified = new HashMap<>();
        private final LongArrayFIFOQueue frontier = new LongArrayFIFOQueue();
        private final LongArrayFIFOQueue starts = new LongArrayFIFOQueue();
        private int count, largest;

        void add(ChunkPos cp, BitSet wet) {
            if (wet.isEmpty()) return;
            long key = cp.toLong(); water.put(key, wet); starts.enqueue(key);
        }
        Map<ChunkPos, BitSet> qualified() { return qualified; }

        // Each input interval lies in one chunk row. Claim whole horizontal runs that
        // overlap it, including their extensions, but never bridge a dry bit or diagonal.
        private void visit(int x, int z, int width) {
            long cp = ChunkPos.toLong(x >> 4,z >> 4);
            BitSet set = water.get(cp);
            if (set == null || set.isEmpty()) return;
            int row = (z & 15) << 4, start = row + (x & 15), limit = start + width;
            for (int i = set.nextSetBit(start); i >= 0 && i < limit; ) {
                int left = Math.max(row, set.previousClearBit(i) + 1);
                int right = Math.min(row + 16, set.nextClearBit(i));
                set.clear(left,right);
                count += right-left;
                BitSet cells = component.get(cp);
                if (cells == null) { cells = new BitSet(256); component.put(cp,cells); }
                cells.set(left,right);
                // No vertical coordinate in the survey: store run length in the Y field.
                frontier.enqueue(BlockPos.asLong(x + left - start,right-left,z));
                if (right >= limit) break;
                i = set.nextSetBit(right);
            }
        }

        boolean advance(int budget) {
            while (budget-- > 0) {
                if (frontier.isEmpty()) {
                    if (count > LIMIT) {
                        for (var entry : component.long2ObjectEntrySet()) {
                            qualified.computeIfAbsent(new ChunkPos(entry.getLongKey()),k -> new BitSet(256)).or(entry.getValue());
                        }
                    }
                    largest = Math.max(largest,count); component.clear(); count = 0;
                    while (!starts.isEmpty() && water.get(starts.firstLong()).isEmpty()) starts.dequeueLong();
                    if (starts.isEmpty()) return true;
                    long key = starts.firstLong();
                    int i = water.get(key).nextSetBit(0);
                    visit(((int)key << 4)+(i & 15), ((int)(key >> 32) << 4)+(i >> 4), 1);
                }
                long span = frontier.dequeueLong();
                int x = BlockPos.unpackLongX(span), z = BlockPos.unpackLongZ(span), width = BlockPos.unpackLongY(span);
                if ((x & 15) == 0) visit(x-1,z,1);
                if (((x+width) & 15) == 0) visit(x+width,z,1);
                visit(x,z-1,width); visit(x,z+1,width);
            }
            return false;
        }
    }
}
