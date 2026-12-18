package dev.moontide;

import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.block.Block;
import net.minecraft.fluid.Fluids;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayDeque;
import java.util.BitSet;

/** Only determine which already-wet cells can settle in a fed basin. No simulation
 * of falling, spreading or recession: those are all vanilla water ticks. */
final class TideRunoff {
    private static final int WORK = 768;
    private final TideFalls water;
    private final LongOpenHashSet feeds = new LongOpenHashSet();
    private final LongLinkedOpenHashSet settle = new LongLinkedOpenHashSet();
    private final LongOpenHashSet watched = new LongOpenHashSet(), missing = new LongOpenHashSet();
    private final LongOpenHashSet footprint = new LongOpenHashSet();
    private int seaLevel;
    private final LongLinkedOpenHashSet inspect = new LongLinkedOpenHashSet();
    private boolean dirty;
    private Pass pass;
    TideRunoff(TideFalls water) { this.water = water; }
    void reset() {
        feeds.clear(); settle.clear(); watched.clear(); missing.clear(); inspect.clear(); footprint.clear();
        scanSection = -1;
        pass = null; dirty = false;
    }
    void track(ChunkPos cp) { inspect.add(cp.toLong()); }
    void loaded(ChunkPos cp) { if (missing.remove(cp.toLong())) dirty = true; }
    void unloaded(ChunkPos cp) {
        inspect.remove(cp.toLong());
        if (watched.contains(cp.toLong())) dirty = true;
    }
    void changed(BlockPos p) {
        if (footprint.contains(p.asLong()) || (p.getY()>=seaLevel && footprint.contains(p.withY(seaLevel-1).asLong()))) dirty = true;
    }
    void wet(BlockPos p) {
        if (pass != null && pass.columns.containsKey(p.withY(seaLevel-1).asLong())) settle.add(p.asLong());
    }
    void feed(BlockPos p, boolean wet) {
        if (wet ? feeds.add(p.asLong()) : feeds.remove(p.asLong())) dirty = true;
    }
    void forgetFeeds(ChunkPos cp, BitSet mouths) {
        for (int i=mouths.nextSetBit(0); i>=0; i=mouths.nextSetBit(i+1))
            feed(new BlockPos(cp.getStartX()+(i&15),seaLevel-1,cp.getStartZ()+(i>>4)),false);
    }

    // Older development builds saved inert tide below the surface. Migrate only
    // those marked blocks, in small batches, with normal neighbor notifications.
    private int scanSection = -1, scanCell;
    private long scanning;
    private void recover(ServerWorld w, boolean purge, int limit) {
        int checks = 8192, chunks = 16;
        while (!inspect.isEmpty() && chunks-- > 0 && checks > 0) {
            long key = inspect.firstLong();
            var cp = new ChunkPos(key);
            var c = w.getChunkManager().getWorldChunk(cp.x,cp.z);
            if (c == null) { inspect.removeFirstLong(); scanSection = -1; continue; }
            if (scanSection < 0 || scanning != key) {
                scanning = key; scanSection = c.getSectionIndex(w.getSeaLevel()-1); scanCell = 0;
            }
            while (scanSection >= 0) {
                var section = c.getSection(scanSection);
                if (scanCell != 0 || section.hasAny(s -> s.isOf(TideWater.BLOCK))) {
                    int base = c.getBottomY() + scanSection*16;
                    int end = Math.min(16,w.getSeaLevel()-base)*256;
                    while (scanCell < end) {
                        if (checks-- <= 0 || writes >= limit) return;
                        int i = scanCell++, x = i&15, z = (i>>4)&15, y = i>>8;
                        var old = section.getBlockState(x,y,z);
                        if (!old.isOf(TideWater.BLOCK)) continue;
                        var p = new BlockPos(cp.getStartX()+x,base+y,cp.getStartZ()+z);
                        var above = c.getBlockState(p.up());
                        if (!purge && old.get(TideWater.DEPTH) == TideWater.STEPS && (above.isAir() || above.isOf(TideWater.BLOCK)
                                || above.isOf(Blocks.WATER))) {
                            if (water.settle(w,p)) writes++;
                        } else if (w.setBlockState(p,Blocks.AIR.getDefaultState(),Block.NOTIFY_ALL)) writes++;
                    }
                }
                scanSection--; scanCell = 0;
            }
            inspect.removeFirstLong();
        }
    }

    private int writes;
    int tick(ServerWorld w, boolean atLow, boolean purge, int limit) {
        seaLevel = w.getSeaLevel();
        writes = 0;
        recover(w,purge,Math.min(12,limit));
        if (atLow && !feeds.isEmpty()) { feeds.clear(); dirty = true; }
        if (dirty) {
            dirty = false; watched.clear(); missing.clear(); footprint.clear(); settle.clear();
            pass = feeds.isEmpty() ? null : new Pass(seaLevel);
        }
        if (pass == null) return writes;
        for (int i=0; i<WORK && writes<limit && !dirty; i++) {
            if (pass.stage != Stage.READY) pass.step(w);
            else if (!settle.isEmpty()) retain(w,BlockPos.fromLong(settle.removeFirstLong()));
            else break;
        }
        return writes;
    }
    private void retain(ServerWorld w, BlockPos p) {
        var col = pass.columns.get(p.withY(seaLevel-1).asLong());
        if (col == null || col.pending || p.getY()<col.bottom || p.getY()>=col.fill) return;
        var c = w.getChunkManager().getWorldChunk(p.getX()>>4,p.getZ()>>4);
        if (c == null) return;
        var state = c.getBlockState(p);
        if (!state.isOf(Blocks.WATER)) return; // never put water in dry air
        if (!state.getFluidState().isStill()) {
            var base = c.getBlockState(p.down());
            if (!base.isSideSolidFullSquare(c,p.down(),Direction.UP) && !base.getFluidState().isOf(Fluids.WATER)) return;
            if (!water.settle(w,p)) return;
            writes++;
        }
        if (p.getY()+1 < col.fill) settle.add(p.up().asLong());
    }

    private WorldChunk chunk(ServerWorld w, BlockPos p) {
        int x = p.getX()>>4, z = p.getZ()>>4;
        long key = ChunkPos.toLong(x,z);
        footprint.add(p.asLong());
        watched.add(key);
        var c = w.getChunkManager().getWorldChunk(x,z);
        if (c == null) missing.add(key);
        return c;
    }
    private boolean space(WorldChunk c, BlockPos p) {
        var s = c.getBlockState(p);
        return CoastMask.openDrop(s) || (s.isOf(Blocks.WATER) && water.managed(p));
    }
    private static final class Column {
        final BlockPos top;
        int bottom, escape, fill;
        boolean pending;
        Column(BlockPos top) {
            this.top = top; bottom = top.getY(); escape = bottom+1; fill = Integer.MIN_VALUE;
        }
    }
    private enum Stage { INLETS, COLUMNS, SIDES, OUTLETS, SUPPLY, CHECK, READY }

    private final class Pass {
        final int sea;
        final Long2ObjectOpenHashMap<Column> columns = new Long2ObjectOpenHashMap<>();
        final LongOpenHashSet tested = new LongOpenHashSet();
        final ArrayDeque<Column> work = new ArrayDeque<>();
        LongIterator keys;
        Stage stage;
        Column current;
        int y;

        Pass(int sea) {
            this.sea = sea; stage = Stage.INLETS; keys = feeds.iterator();
        }
        // Only survey sky-exposed depressions. Air reached under a roof is an
        // outlet, not a request to explore or fill an underground room.
        void discover(ServerWorld w, BlockPos p) {
            if (!tested.add(p.asLong())) return;
            var c = chunk(w,p);
            if (c == null || !space(c,p) || !space(c,p.up())
                    || c.sampleHeightmap(Heightmap.Type.WORLD_SURFACE,p.getX(),p.getZ()) > sea) return;
            // Reject open air beyond a precipice before expanding the survey. An isolated
            // deep pocket in a shallow basin still has real walls on all four sides.
            if (CoastMask.cliff(c,p)) {
                for (var dir : Direction.Type.HORIZONTAL) {
                    var wall = p.down(3).offset(dir);
                    var side = chunk(w,wall);
                    if (side == null || !side.getBlockState(wall).isSideSolidFullSquare(side,wall,dir.getOpposite())) return;
                }
            }
            var col = new Column(p);
            columns.put(p.asLong(),col); work.addLast(col);
        }
        void survey(ServerWorld w, Column col) {
            var c = chunk(w,col.top);
            if (c == null) { col.pending = true; return; }
            for (var dir : Direction.Type.HORIZONTAL) discover(w,col.top.offset(dir));
            // Heightmap skips bare air. Existing water may extend farther down;
            // revisit this column in slices instead of walking a whole shaft at once.
            col.bottom = Math.min(col.bottom,c.sampleHeightmap(Heightmap.Type.WORLD_SURFACE,col.top.getX(),col.top.getZ())+1);
            for (int n=0; n<8; n++) {
                if (col.bottom <= w.getBottomY()) { col.escape = col.bottom; return; }
                var floor = col.top.withY(col.bottom-1);
                footprint.add(floor.asLong());
                var state = c.getBlockState(floor);
                if (!space(c,floor)) {
                    if (!state.isSideSolidFullSquare(c,floor,Direction.UP)) col.escape = col.bottom;
                    return;
                }
                col.bottom--;
            }
            work.addLast(col);
        }
        void sides(ServerWorld w, Column col, int h) {
            for (var dir : Direction.Type.HORIZONTAL) {
                var n = col.top.offset(dir);
                var other = columns.get(n.asLong());
                if (other != null && other.bottom <= h) continue;
                var c = chunk(w,n);
                if (c == null) { col.pending = true; continue; }
                var wall = n.withY(h);
                footprint.add(wall.asLong());
                var s = c.getBlockState(wall);
                if (!s.isOf(Blocks.FARMLAND) && !s.isOf(Blocks.DIRT_PATH)
                        && !s.isSideSolidFullSquare(c,wall,dir.getOpposite())) col.escape = Math.min(col.escape,h);
            }
        }
        // Lowest spillway: the path to an outlet must clear every intervening sill.
        // A missing loaded neighbor is unknown, never proof of a seal or a leak.
        void relax(Column col, boolean supply) {
            for (var dir : Direction.Type.HORIZONTAL) {
                var n = columns.get(col.top.offset(dir).asLong());
                if (n == null) continue;
                if (supply) {
                    int level = Math.min(n.escape,col.fill);
                    if (level > n.bottom && level > n.fill && !n.pending) {
                        n.fill = level; work.addLast(n);
                    }
                } else {
                    int outlet = Math.max(n.bottom,col.escape);
                    if (outlet < n.escape || (col.pending && !n.pending)) {
                        n.escape = Math.min(n.escape,outlet); n.pending |= col.pending; work.addLast(n);
                    }
                }
            }
        }
        void step(ServerWorld w) {
            switch (stage) {
                case INLETS -> {
                    if (keys.hasNext()) discover(w,BlockPos.fromLong(keys.nextLong()));
                    else stage = Stage.COLUMNS;
                }
                case COLUMNS -> {
                    if (!work.isEmpty()) survey(w,work.removeFirst());
                    else { keys = columns.keySet().iterator(); stage = Stage.SIDES; }
                }
                case SIDES -> {
                    if (current == null) {
                        if (!keys.hasNext()) { stage = Stage.OUTLETS; break; }
                        current = columns.get(keys.nextLong()); y = current.bottom;
                    }
                    sides(w,current,y++);
                    if (y >= current.escape) {
                        if (current.pending || current.escape < sea) work.addLast(current);
                        current = null;
                    }
                }
                case OUTLETS -> {
                    if (!work.isEmpty()) relax(work.removeFirst(),false);
                    else { keys = columns.keySet().iterator(); stage = Stage.SUPPLY; }
                }
                case SUPPLY -> {
                    if (keys.hasNext()) {
                        var col = columns.get(keys.nextLong());
                        if (!col.pending && col.escape > col.bottom && feeds.contains(col.top.asLong())) {
                            col.fill = col.escape; work.addLast(col);
                        }
                    } else if (!work.isEmpty()) relax(work.removeFirst(),true);
                    else { keys = columns.keySet().iterator(); stage = Stage.CHECK; }
                }
                case CHECK -> {
                    if (!keys.hasNext()) { stage = Stage.READY; break; }
                    var col = columns.get(keys.nextLong());
                    if (col.fill > col.bottom) settle.add(col.top.withY(col.bottom).asLong());
                }
                case READY -> throw new IllegalStateException("Finished survey");
            }
        }
    }
}
