package dev.moontide;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.WorldChunk;

import java.util.Arrays;
import java.util.BitSet;

/** Terrain-only flood paths. Does not depend on a player, on scan order, or on where tide was last placed. */
final class CoastMask {
    static final int DRY = TideWater.REACH + 1;
    // One extra step beyond the last wet surface cell can feed a drop.
    static final int R = DRY;
    private static final int W = 16 + 2 * R;
    private static final byte WALL = 99, OPEN = 100, PIT = 101, DROP = 102;
    final byte[] distance = new byte[256];
    final BitSet mouths = new BitSet(), cliffs = new BitSet();
    final short[] order;
    final boolean missingNeighbor;

    private CoastMask(ServerWorld world, int x0, int z0, byte[] grid, byte[] land, boolean[] active, boolean missing) {
        missingNeighbor = missing;
        int[] counts = new int[DRY + 1];
        for (int i = 0; i < 256; i++) {
            int cell = (R + (i >> 4)) * W + R + (i & 15);
            int d = Math.min(DRY, grid[cell]);
            // A sheer edge made entirely of vanilla ocean already drains by vanilla
            // rules. Only start a tidal fall from the bank, not from midair over void.
            if (land[cell] == DROP && grid[cell] <= DRY && !hasBank(world,x0+(i&15),z0+(i>>4))) d = DRY;
            else if (land[cell] >= PIT && grid[cell] <= DRY) {
                mouths.set(i);
                if (land[cell] == DROP) cliffs.set(i);
                active[i] = true;
            }
            distance[i] = (byte)d;
            if (d < DRY || active[i]) counts[d]++;
        }
        int[] offsets = new int[counts.length];
        int size = 0;
        for (int i = 0; i < counts.length; i++) { offsets[i] = size; size += counts[i]; }
        order = new short[size];
        for (short i = 0; i < 256; i++) if (distance[i] < DRY || active[i]) order[offsets[distance[i]]++] = i;
    }

    private static boolean hasBank(ServerWorld world, int x, int z) {
        var pos = new BlockPos.Mutable();
        for (var dir : Direction.Type.HORIZONTAL) {
            pos.set(x+dir.getOffsetX(),world.getSeaLevel()-1,z+dir.getOffsetZ());
            var c = world.getChunkManager().getWorldChunk(pos.getX()>>4,pos.getZ()>>4);
            if (c != null && c.getBlockState(pos).isSideSolidFullSquare(c,pos,dir.getOpposite())) return true;
        }
        return false;
    }

    static CoastMask build(ServerWorld world, WorldChunk center, SurfaceSurvey survey) {
        int y = world.getSeaLevel(), x0 = center.getPos().getStartX(), z0 = center.getPos().getStartZ();
        byte[] grid = new byte[W * W];
        Arrays.fill(grid, WALL);
        boolean[] owned = new boolean[256];
        byte[] land = grid;
        boolean needHalo = false, missing = false;
        var pos = new BlockPos.Mutable();
        for (int i = 0; i < 256; i++) {
            int x = i & 15, z = i >> 4;
            pos.set(x0 + x, y, z0 + z);
            var state = center.getBlockState(pos);
            owned[i] = state.isOf(TideWater.BLOCK);
            byte kind = classify(center, pos, state, survey);
            grid[(z + R) * W + x + R] = kind;
            needHalo |= kind >= OPEN;
        }
        if (needHalo) {
            // Only the sea-level path needs a halo. No runoff or pool size limit is derived from it.
            int radius = R, chunks = 1;
            for (int cz = -chunks; cz <= chunks; cz++) for (int cx = -chunks; cx <= chunks; cx++) {
                if (cx == 0 && cz == 0) continue;
                var c = world.getChunkManager().getWorldChunk(center.getPos().x + cx, center.getPos().z + cz);
                if (c == null) { missing = true; continue; }
                for (int z = Math.max(-radius, cz * 16); z < Math.min(16 + radius, cz * 16 + 16); z++) {
                    for (int x = Math.max(-radius, cx * 16); x < Math.min(16 + radius, cx * 16 + 16); x++) {
                        pos.set(x0 + x, y, z0 + z);
                        grid[(z + R) * W + x + R] = classify(c, pos, c.getBlockState(pos), survey);
                    }
                }
            }
            land = grid.clone();
            int[] queue = new int[grid.length];
            int head = 0, tail = 0;
            for (int i = 0; i < grid.length; i++) if (grid[i] == 0) queue[tail++] = i;
            while (head < tail) {
                int i = queue[head++], d = grid[i] + 1;
                // Distance 16 can start a spill at maximum tide but never gets surface water.
                if (d > DRY) continue;
                if (i % W != 0) tail = visit(grid, queue, tail, i - 1, d);
                if (i % W != W - 1) tail = visit(grid, queue, tail, i + 1, d);
                if (i >= W) tail = visit(grid, queue, tail, i - W, d);
                if (i < grid.length - W) tail = visit(grid, queue, tail, i + W, d);
            }
        }
        return new CoastMask(world, x0, z0, grid, land, owned, missing);
    }

    private static int visit(byte[] grid, int[] queue, int tail, int i, int d) {
        if (grid[i] >= OPEN) {
            // A waterfall can receive water but not bridge a ravine at sea level.
            if (grid[i] != DROP) queue[tail++] = i;
            grid[i] = (byte)d;
        }
        return tail;
    }

    static boolean openDrop(BlockState s) {
        return s.isAir() || s.isOf(TideWater.BLOCK) || (s.isOf(Blocks.WATER) && !s.getFluidState().isStill());
    }

    // Four clear cells below the waterline distinguish a fall from a shallow shelf.
    static boolean cliff(WorldChunk c, BlockPos top) {
        for (int d=0; d<3; d++) if (!openDrop(c.getBlockState(top.down(d)))) return false;
        var landing = c.getBlockState(top.down(3));
        // A four-cell fall stays a fall after the last cell settles into a source.
        return openDrop(landing) || landing.isOf(Blocks.WATER);
    }

    private static byte classify(WorldChunk c, BlockPos.Mutable pos, BlockState state, SurfaceSurvey survey) {
        boolean material = !state.isOf(Blocks.AIR) && !state.isOf(TideWater.BLOCK);
        if (material && !Washable.test(c,pos,state)) return WALL;
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        int top = c.sampleHeightmap(Heightmap.Type.WORLD_SURFACE, x, z);
        if (top > y) {
            // Only a continuous stalk counts as part of this plant, never a roof or a gap.
            if (state.isOf(Blocks.SUGAR_CANE)) {
                for (int h = y + 1; h <= top; h++) {
                    if (!c.getBlockState(pos.setY(h)).isOf(Blocks.SUGAR_CANE)) return WALL;
                }
            } else if (top != y + 1 || !(state.getBlock() instanceof net.minecraft.block.TallPlantBlock)
                    || !c.getBlockState(pos.up()).isOf(state.getBlock())) return WALL;
        }
        pos.setY(y - 1);
        BlockState floor = c.getBlockState(pos);
        // Every eligible water cell is a source. Only crossing land costs a depth step.
        if (SurfaceSurvey.isSurface(floor)) {
            if (TideScheduler.INSTANCE.managedWater(pos)) return PIT;
            return survey == null || survey.allows(c.getPos(),x,z) ? 0 : WALL;
        }
        if (openDrop(floor)) {
            // A running waterfall is still a cliff, never a bridge to the far bank.
            if (cliff(c,pos)) return DROP;
            return PIT;
        }
        return floor.isOf(Blocks.WATER) || floor.isOf(Blocks.FARMLAND) || floor.isOf(Blocks.DIRT_PATH)
                || floor.isSideSolidFullSquare(c, pos, Direction.UP) ? OPEN : WALL;
    }
}
