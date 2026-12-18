package dev.moontide;

import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.WorldChunk;

final class TideColumns {
    static final int CHANGED = 1, MORE = 2;
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    /**
     * A faster job must not carve a trench next to a slower one. Before dropping a depth step,
     * wait if any loaded, adjacent water column is already higher. Check interior cells too:
     * otherwise a cliff would merely move one cell away from the chunk seam. A higher column
     * can always recede first, so equal plateaus still make progress without a global barrier.
     */
    private static boolean higherNeighbor(ServerWorld w, WorldChunk c, BlockPos p, int current) {
        if (current == TideWater.STEPS) return false;
        var n = new BlockPos.Mutable();
        for (var dir : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
            n.set(p,dir);
            int x = n.getX() >> 4, z = n.getZ() >> 4;
            var other = x == c.getPos().x && z == c.getPos().z ? c : w.getChunkManager().getWorldChunk(x,z);
            if (other == null) continue;
            var state = other.getBlockState(n);
            if (state.isOf(TideWater.BLOCK) && state.get(TideWater.DEPTH) > current) return true;
        }
        return false;
    }

    static boolean touchesWater(ServerWorld w, WorldChunk c, BlockPos p) {
        return higherNeighbor(w,c,p,0);
    }

    // If a hole opens straight into the original ocean, its source supplies the
    // whole column itself. Never turn that existing stream into one of our pools.
    private static boolean oceanContact(ServerWorld w, WorldChunk c, BlockPos lip) {
        for (var dir : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
            var p = lip.offset(dir);
            int x = p.getX() >> 4, z = p.getZ() >> 4;
            var side = x == c.getPos().x && z == c.getPos().z ? c : w.getChunkManager().getWorldChunk(x,z);
            if (side != null && SurfaceSurvey.isSurface(side.getBlockState(p)) && !TideScheduler.INSTANCE.managedWater(p)) return true;
        }
        return false;
    }

    // A path in a mask predicts reach, but only water physically touching the lip can spill.
    // In particular a new chunk snapshot is never permission to pre-fill the ground below it.
    static int inlet(ServerWorld w, WorldChunk c, BlockPos pos, int distance, int target,
                     boolean prime, boolean drainOnly, TideRunoff runoff, boolean cliff, TideFalls falls) {
        boolean needsFeed = !drainOnly && distance <= target;
        boolean touching = needsFeed && higherNeighbor(w,c,pos,0);
        boolean tidal = touching && !oceanContact(w,c,pos.down());
        if (cliff) {
            falls.feed(w,pos.down(),tidal);
            int flags = apply(w,c,pos,CoastMask.DRY,0,prime,true);
            return needsFeed && !touching ? flags | MORE : flags;
        }
        boolean wet = c.getBlockState(pos).isOf(TideWater.BLOCK);
        int flags = apply(w,c,pos,distance,target,prime && touching,drainOnly);
        boolean spill = distance == target;
        boolean reached = touching && (wet || spill);
        falls.feed(w,pos.down(),reached && tidal);
        runoff.feed(pos.down(),reached && tidal);
        return needsFeed && !reached ? flags | MORE : flags;
    }

    /** Recheck washability at write time; a cached path is not permission to destroy a newly placed block. */
    static int apply(ServerWorld w, WorldChunk c, BlockPos pos, int distance, int target, boolean prime, boolean drainOnly) {
        var old = c.getBlockState(pos);
        boolean ours = old.isOf(TideWater.BLOCK);
        int desired = distance >= CoastMask.DRY ? 0 : Math.max(0, target - distance);
        int current = ours ? old.get(TideWater.DEPTH) : 0;
        // /low in the middle of a rise: do not flood a dry cell, but also do not let the
        // lagging half of a wave drop below this round's common depth.
        if (drainOnly && current < desired) return MORE;
        boolean wash = !ours && !old.isOf(Blocks.AIR);
        if (wash && (desired == 0 || !Washable.test(c,pos,old))) return 0;
        // A snapshot can set the depth, but cannot jump a dry chunk seam to seed a new front.
        if (!ours && desired > 0 && distance > 0 && !higherNeighbor(w,c,pos,0)) return MORE;
        // A disconnected cell (e.g. a new roof or levee) must drain even next to a permanent high tide.
        if (!prime && current > desired && distance < CoastMask.DRY && higherNeighbor(w,c,pos,current)) return MORE;
        int next = prime ? desired : current + Integer.signum(desired - current);
        if (next == current) return 0;
        var replacement = next == 0 ? Blocks.AIR.getDefaultState() : TideWater.BLOCK.getDefaultState()
                .with(TideWater.DEPTH, next);
        // Let redstone and the upper half of plants react on actual washout only. Never drop a
        // second copy on ebb or on depth changes. Normal loot rules (including doTileDrops) apply.
        if (!write(w, c, pos, replacement, wash, prime)) return 0;
        if (wash) Block.dropStacks(old, w, pos);
        return CHANGED | (next != desired ? MORE : 0);
    }

    static boolean write(ServerWorld w, WorldChunk c, BlockPos pos, net.minecraft.block.BlockState replacement,
                                 boolean wash, boolean prime) {
        if (!w.setBlockState(pos, replacement, wash ? Block.NOTIFY_ALL : FLAGS)) return false;
        // Vanilla only notifies listeners for BLOCK_TICKING chunks. View distance can exceed
        // simulation distance: still notify watchers of a live change in a FULL, non-ticking chunk.
        var type = c.getLevelType();
        if (!prime && type != null && !type.isAfter(net.minecraft.server.world.ChunkLevelType.BLOCK_TICKING))
            w.getChunkManager().markForUpdate(pos);
        return true;
    }
    private TideColumns() { }
}
