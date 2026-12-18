package dev.moontide;

import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.fluid.FlowableFluid;
import net.minecraft.fluid.Fluids;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.PersistentState;

/** Only the lip and retained sources belong to us. Minecraft ticks the waterfall,
 * chooses lateral paths, pushes entities and handles recession when the lip dries up. */
final class TideFalls {
    // Vanilla blocks have no ownership bit. Remember only our own placements, never
    // adopt existing sources, and relinquish a location immediately on replacement.
    private static final class Places extends PersistentState {
        static final Type<Places> TYPE = new Type<>(Places::new, (tag, lookup) -> {
            var places = new Places();
            for (long key : tag.getLongArray("water")) places.add(BlockPos.fromLong(key));
            return places;
        }, null);
        final Long2ObjectOpenHashMap<LongOpenHashSet> chunks = new Long2ObjectOpenHashMap<>();
        void add(BlockPos p) {
            if (chunks.computeIfAbsent(ChunkPos.toLong(p), k -> new LongOpenHashSet()).add(p.asLong())) markDirty();
        }
        void remove(BlockPos p) {
            long key = ChunkPos.toLong(p);
            var group = chunks.get(key);
            if (group == null || !group.remove(p.asLong())) return;
            if (group.isEmpty()) chunks.remove(key);
            markDirty();
        }
        @Override public NbtCompound writeNbt(NbtCompound tag, RegistryWrapper.WrapperLookup lookup) {
            var keys = new LongArrayList();
            for (var group : chunks.values()) keys.addAll(group);
            tag.putLongArray("water",keys.toLongArray());
            return tag;
        }
    }

    private Places places;
    private long placing = Long.MIN_VALUE;
    boolean managed(BlockPos p) {
        if (places == null) return false;
        if (p.asLong() == placing) return true;
        var group = places.chunks.get(ChunkPos.toLong(p));
        return group != null && group.contains(p.asLong());
    }
    // Only count vanilla conversions caused by two of our sources. A player's
    // bucket or a pre-existing spring must never be adopted by the cleanup list.
    boolean derived(BlockPos p) {
        if (sources.isEmpty()) return false;
        int n = 0;
        for (var d : Direction.Type.HORIZONTAL) if (sources.contains(p.offset(d).asLong()) && ++n == 2) return true;
        return false;
    }
    void record(BlockPos p) {
        if (places == null) return;
        places.add(p); sources.add(p.asLong()); active.remove(p.asLong()); starts.remove(p.asLong());
    }
    boolean settle(ServerWorld w, BlockPos p) {
        return place(w,p,() -> w.setBlockState(p,Blocks.WATER.getDefaultState(),Block.NOTIFY_ALL));
    }
    boolean place(ServerWorld w, BlockPos p, java.util.function.BooleanSupplier write) {
        long previous = placing;
        placing = p.asLong();
        try {
            boolean changed = write.getAsBoolean();
            if (changed && w.getBlockState(p).isOf(Blocks.WATER) && w.getFluidState(p).isStill()) record(p);
            return changed;
        } finally { placing = previous; }
    }
    private final LongLinkedOpenHashSet active = new LongLinkedOpenHashSet(), sources = new LongLinkedOpenHashSet();
    private final Long2LongLinkedOpenHashMap starts = new Long2LongLinkedOpenHashMap();
    private final LongLinkedOpenHashSet impacts = new LongLinkedOpenHashSet(), restore = new LongLinkedOpenHashSet();

    void reset() {
        places = null; placing = Long.MIN_VALUE;
        active.clear(); starts.clear(); sources.clear(); impacts.clear(); restore.clear();
    }
    void track(ChunkPos cp) { restore.add(cp.toLong()); }
    void unload(ChunkPos cp) {
        restore.remove(cp.toLong());
        if (places == null) return;
        var group = places.chunks.get(cp.toLong());
        if (group != null) for (long k : group) { sources.remove(k); active.remove(k); }
    }
    boolean supplies(BlockPos pos) { return active.contains(pos.asLong()); }

    void feed(ServerWorld w, BlockPos lip, boolean wet) {
        long k = lip.asLong();
        if (wet) {
            if (!active.contains(k) && !sources.contains(k)) starts.putIfAbsent(k,w.getTime()+Fluids.WATER.getTickRate(w));
        } else {
            starts.remove(k);
            if (active.remove(k)) w.scheduleFluidTick(lip,Fluids.FLOWING_WATER,Fluids.WATER.getTickRate(w));
        }
    }

    void changed(ServerWorld w, BlockPos p, BlockState old, BlockState state) {
        if (p.getY() >= w.getSeaLevel()) return;
        // Water can be replaced between loading a world and the first player tick.
        if (places == null && old.isOf(Blocks.WATER)) prepare(w);
        if (places == null) return;
        if (old.isOf(Blocks.WATER) && !places.chunks.isEmpty()) {
            places.remove(p);
            sources.remove(p.asLong());
            active.remove(p.asLong());
        }
        if (active.isEmpty() || !old.isAir() || !falling(state) || p.getY() > w.getSeaLevel()-4) return;
        if (!supplies(p.withY(w.getSeaLevel()-1))) return;
        var c = w.getChunkManager().getWorldChunk(p.getX()>>4,p.getZ()>>4);
        if (c != null && c.getBlockState(p.down()).isSideSolidFullSquare(c,p.down(),Direction.UP))
            impacts.add(p.asLong());
    }
    private static boolean falling(BlockState state) {
        return state.isOf(Blocks.WATER) && state.getFluidState().get(FlowableFluid.FALLING);
    }
    private boolean land(ServerWorld w, BlockPos p) {
        var lip = p.withY(w.getSeaLevel()-1);
        if (!supplies(lip)) return false;
        var c = w.getChunkManager().getWorldChunk(p.getX()>>4,p.getZ()>>4);
        if (c == null || !c.getBlockState(p.down()).isSideSolidFullSquare(c,p.down(),Direction.UP)) return false;
        // Inspect only the already running vertical column, never search for a floor ahead.
        for (var q=p; q.getY()<=lip.getY(); q=q.up()) if (!falling(c.getBlockState(q))) return false;
        // Space impacts along a curtain so adjacent falls don't seed an infinite source sheet.
        for (int dx=-2; dx<=2; dx++) for (int dz=-2; dz<=2; dz++) {
            if (sources.contains(p.add(dx,0,dz).asLong())) return false;
        }
        return settle(w,p);
    }

    void prepare(ServerWorld w) {
        if (places == null) places = w.getPersistentStateManager().getOrCreate(Places.TYPE,"moontide_falls");
    }
    int tick(ServerWorld w, boolean ebb, boolean purge, int budget) {
        int writes = 0;
        for (int i=0; i<8 && !restore.isEmpty(); i++) {
            var cp = new ChunkPos(restore.removeFirstLong());
            var group = places.chunks.get(cp.toLong());
            if (group == null) continue;
            var chunk = w.getChunkManager().getWorldChunk(cp.x,cp.z);
            if (chunk == null) continue;
            var saved = group.iterator();
            while (saved.hasNext()) {
                long key = saved.nextLong();
                var p = BlockPos.fromLong(key);
                var state = chunk.getBlockState(p);
                if (state.isOf(Blocks.WATER) && state.getFluidState().isStill()) sources.add(key);
                else if (p.getY() == w.getSeaLevel()-1 && falling(state)) {
                    // A restart during a fall may leave a dormant lip.
                    if (!supplies(p)) w.scheduleFluidTick(p,Fluids.FLOWING_WATER,Fluids.WATER.getTickRate(w));
                } else {
                    saved.remove();
                    places.markDirty();
                }
            }
            if (group.isEmpty()) places.chunks.remove(cp.toLong());
        }
        if (ebb) {
            starts.clear(); impacts.clear();
            for (int i=0; i<32 && !active.isEmpty(); i++) {
                var p = BlockPos.fromLong(active.removeFirstLong());
                w.scheduleFluidTick(p,Fluids.FLOWING_WATER,Fluids.WATER.getTickRate(w));
            }
        }
        if (purge) {
            for (int i=0; i<64 && writes<budget && !sources.isEmpty(); i++) {
                var p = BlockPos.fromLong(sources.removeFirstLong());
                var c = w.getChunkManager().getWorldChunk(p.getX()>>4,p.getZ()>>4);
                if (c == null) continue;
                // Keep ownership visible to terrainChanged during the write: draining
                // a pool does not change the original ocean's connected area.
                if (c.getBlockState(p).isOf(Blocks.WATER) && c.getFluidState(p).isStill()) {
                    if (w.setBlockState(p,Blocks.AIR.getDefaultState(),Block.NOTIFY_ALL)) writes++;
                } else places.remove(p);
            }
        }
        for (int i=0; i<8 && writes<budget && !starts.isEmpty(); i++) {
            long k = starts.firstLongKey();
            if (starts.get(k) > w.getTime()) break;
            starts.removeFirstLong();
            var p = BlockPos.fromLong(k);
            var c = w.getChunkManager().getWorldChunk(p.getX()>>4,p.getZ()>>4);
            if (c == null || !TideColumns.touchesWater(w,c,p.up())) continue;
            var old = c.getBlockState(p);
            if (falling(old)) {
                if (managed(p)) active.add(k);
                continue;
            }
            if (!old.isAir() && !old.getFluidState().isOf(Fluids.FLOWING_WATER)) continue;
            if (w.setBlockState(p,Fluids.FLOWING_WATER.getFlowing(8,true).getBlockState(),Block.NOTIFY_ALL)) {
                active.add(k); places.add(p); writes++;
            }
        }
        for (int i=0; i<4 && writes<budget && !impacts.isEmpty(); i++)
            if (land(w,BlockPos.fromLong(impacts.removeFirstLong()))) writes++;
        return writes;
    }
}
