package dev.moontide;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.FluidDrainable;
import net.minecraft.fluid.Fluids;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

import java.util.Comparator;

public final class RunoffTest implements FabricGameTest {
    private static final ChunkTicketType<ChunkPos> FIXTURE = ChunkTicketType.create("moontide_pool_test",
            Comparator.comparingLong((ChunkPos p) -> p.toLong()), 2400);
    private static void put(ServerWorld w, BlockPos p, Block b) {
        w.setBlockState(p,b.getDefaultState(),Block.FORCE_STATE | Block.NOTIFY_LISTENERS);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "cave_waterfall", tickLimit = 1600)
    public void waterfall(TestContext t) {
        var w = t.getWorld();
        var p = t.getAbsolutePos(new BlockPos(1,1,1)).withY(w.getSeaLevel()).north(12);
        var floor = p.down(43);
        for (int dx=-9; dx<=9; dx++) for (int dz=-9; dz<=9; dz++) {
            var bank = p.add(dx,0,dz);
            LoadTest.clearSky(w,bank);
            put(w,bank,Math.abs(dx)==9 || Math.abs(dz)==9 ? Blocks.STONE : Blocks.AIR);
            put(w,bank.down(),Blocks.SANDSTONE);
            put(w,bank.down(38),Blocks.STONE);
            for (int d=39;d<=43;d++) put(w,bank.down(d),Blocks.CAVE_AIR);
            put(w,bank.down(44),Blocks.STONE);
        }
        for (int d=1;d<=38;d++) {
            for (var dir : net.minecraft.util.math.Direction.Type.HORIZONTAL) put(w,p.down(d).offset(dir),Blocks.STONE);
            put(w,p.down(d),Blocks.AIR);
        }
        for (int dx=-3; dx<=4; dx++) {
            put(w,p.add(dx,0,1),Blocks.STONE);
            put(w,p.add(dx,0,-1),Blocks.STONE);
        }
        put(w,p.west(2).down(),Blocks.WATER);
        put(w,floor.north(2),Blocks.GLASS);
        // Keep the unrelated source from flooding the impact cell before the fall arrives.
        for (var dir : net.minecraft.util.math.Direction.Type.HORIZONTAL) put(w,floor.south(2).offset(dir),Blocks.GLASS);
        put(w,floor.south(2),Blocks.WATER);
        var mode = TideMode.of(w);
        boolean strict = mode.largeOnly();
        mode.setLargeOnly(false); mode.setDepth(5);
        var player = t.createMockCreativeServerPlayerInWorld();
        player.setPosition(p.getX()+1,p.getY()+2,p.getZ());
        var scheduler = TideScheduler.INSTANCE;
        scheduler.reset();
        scheduler.beforeSend(w,w.getWorldChunk(p),player);
        t.assertTrue(w.getBlockState(floor).isAir(),"Snapshot cannot flood the whole shaft");
        t.assertTrue(w.getBlockState(p.down()).isAir(),"Snapshot cannot start a fall ahead of the wave");
        t.waitAndRun(50, () -> {
            t.assertTrue(w.getFluidState(p.down(3)).isOf(Fluids.FLOWING_WATER),"Use vanilla falling water");
            t.assertTrue(w.getBlockState(p.down(20)).isAir(),"Vanilla water takes time to descend");
            t.assertTrue(w.getBlockState(p).isAir() && w.getBlockState(p.east()).isAir(),"No surface bridge over the cliff");
        });
        t.waitAndRun(300, () -> {
            for (int d=1; d<43; d++) t.assertTrue(w.getFluidState(p.down(d)).isOf(Fluids.FLOWING_WATER),"Vanilla fall reaches layer "+d);
            t.assertTrue(w.getBlockState(floor).isOf(Blocks.WATER) && w.getFluidState(floor).isStill(),"One bucketable impact source");
            t.assertTrue(w.getFluidState(floor.east(7)).isOf(Fluids.FLOWING_WATER),"Vanilla flow spreads seven cells after impact");
            t.assertTrue(w.getBlockState(floor.east(8)).isAir() && w.getBlockState(floor.east().up()).isAir(),"No cavern-wide fill");
            t.assertTrue(w.getBlockState(floor.north(2)).isOf(Blocks.GLASS) && w.getBlockState(floor.south(2)).isOf(Blocks.WATER),"Preserve builds and sources");
            var falling = w.getBlockState(p.down(30));
            t.assertTrue(((FluidDrainable)falling.getBlock()).tryDrainFluid(player,w,p.down(30),falling).isEmpty(),"A waterfall is not a source");
            w.setBlockState(p.down(20),Blocks.STONE.getDefaultState(),Block.NOTIFY_ALL);
        });
        t.waitAndRun(510, () -> {
            t.assertTrue(w.getFluidState(p.down(19)).isOf(Fluids.FLOWING_WATER),"Water remains above plug");
            t.assertTrue(w.getBlockState(p.down(21)).isAir() && w.getBlockState(p.down(42)).isAir(),"Plug cuts supply to lower cave");
            t.assertTrue(w.getFluidState(floor).isOf(Fluids.WATER),"Static impact water remains");
            w.setBlockState(p.down(20),Blocks.AIR.getDefaultState(),Block.NOTIFY_ALL);
        });
        t.waitAndRun(730, () -> {
            t.assertTrue(w.getFluidState(p.down(42)).isOf(Fluids.FLOWING_WATER),"Removing plug resumes the fall");
            mode.setDepth(0);
        });
        t.waitAndRun(1050, () -> {
            for (int d=1; d<43; d++) t.assertTrue(w.getBlockState(p.down(d)).isAir(),"Waterfall recedes at layer "+d);
            t.assertTrue(w.getFluidState(floor).isOf(Fluids.WATER),"Vanilla impact pool survives normal ebb");
            scheduler.reset();
            mode.set(TideMode.Mode.LOW);
            scheduler.beforeSend(w,w.getWorldChunk(p),player);
        });
        t.waitAndRun(1200, () -> {
            t.assertTrue(w.getBlockState(floor).isAir() && w.getBlockState(floor.east(7)).isAir(),"Cleanup drains only placed impact water and its runoff");
            t.assertTrue(w.getFluidState(floor.south(2)).isOf(Fluids.WATER),"Original water survives cleanup");
            w.getServer().getPlayerManager().remove(player);
            mode.setLargeOnly(strict); mode.set(TideMode.Mode.AUTO);
            scheduler.reset(); t.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "native_sand_pit", tickLimit = 400)
    public void openSandPit(TestContext t) {
        var w = t.getWorld();
        var p = t.getAbsolutePos(new BlockPos(1,1,1)).withY(w.getSeaLevel()-1).south(6);
        for (int x=-1; x<=4; x++) for (int z=-1; z<=3; z++) {
            var q = p.add(x,0,z);
            LoadTest.clearSky(w,q.up());
            put(w,q.up(),Blocks.AIR);
            put(w,q,x<0 || x>=3 || z<0 || z>=3 ? Blocks.SANDSTONE : Blocks.AIR);
            put(w,q.down(),Blocks.SANDSTONE);
            put(w,q.down(2),Blocks.SANDSTONE);
        }
        // Old saves can contain an L-shaped patch of suspended tidal water.
        for (var q : java.util.List.of(p,p.east(),p.east(2),p.east(2).south())) put(w,q,TideWater.BLOCK);
        put(w,p.down(),Blocks.AIR);
        var mode = TideMode.of(w);
        boolean strict = mode.largeOnly();
        mode.setLargeOnly(false); mode.setDepth(0);
        var player = t.createMockCreativeServerPlayerInWorld();
        player.setPosition(p.getX(),p.getY()+3,p.getZ());
        var scheduler = TideScheduler.INSTANCE;
        scheduler.reset(); scheduler.beforeSend(w,w.getWorldChunk(p),player);
        t.waitAndRun(75, () -> {
            t.assertTrue(w.getFluidState(p).isOf(Fluids.WATER),"An old full block becomes a vanilla source");
            t.assertTrue(w.getFluidState(p.down()).isOf(Fluids.FLOWING_WATER),"Water drops into the gap under the old L");
            t.assertTrue(w.getBlockState(p.east().south()).isOf(Blocks.WATER),"Water reaches the empty middle of the pit");
            w.setBlockState(p.east(2).down(),Blocks.AIR.getDefaultState(),Block.NOTIFY_ALL);
            w.setBlockState(p.east(3),Blocks.AIR.getDefaultState(),Block.NOTIFY_ALL);
        });
        t.waitAndRun(135, () -> {
            t.assertTrue(w.getFluidState(p.east(2).down()).isOf(Fluids.FLOWING_WATER),"Digging the floor after ebb wakes vanilla water");
            t.assertTrue(w.getFluidState(p.east(3)).isOf(Fluids.FLOWING_WATER),"A broken wall lets water through");
            mode.set(TideMode.Mode.LOW);
        });
        t.waitAndRun(260, () -> {
            for (int x=0; x<=3; x++) for (int z=0; z<=2; z++) {
                t.assertTrue(w.getFluidState(p.add(x,0,z)).isEmpty(),"No regenerated sources after cleanup");
            }
            w.getServer().getPlayerManager().remove(player);
            mode.setLargeOnly(strict); mode.set(TideMode.Mode.AUTO);
            scheduler.reset(); t.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "cliff_edge", tickLimit = 400)
    public void cliffEdge(TestContext t) {
        var w = t.getWorld();
        var start = t.getAbsolutePos(new BlockPos(1,1,1));
        var p = new BlockPos((start.getX() & ~15)+16,w.getSeaLevel(),start.getZ()+4);
        for (int x=-5; x<=3; x++) for (int z=-1; z<=1; z++) {
            var q = p.add(x,0,z);
            LoadTest.clearSky(w,q);
            put(w,q,z==0 && x>-5 && x<3 ? Blocks.AIR : Blocks.STONE);
            for (int d=1; d<=5; d++) put(w,q.down(d),x==0 && z==0 && d<5 ? Blocks.AIR : Blocks.STONE);
        }
        put(w,p.west(4).down(),Blocks.WATER);
        var mode = TideMode.of(w);
        boolean strict = mode.largeOnly();
        mode.setLargeOnly(false); mode.setDepth(3);
        var player = t.createMockCreativeServerPlayerInWorld();
        player.setPosition(p.getX(),p.getY()+2,p.getZ());
        var scheduler = TideScheduler.INSTANCE;
        scheduler.reset();
        scheduler.beforeSend(w,w.getWorldChunk(p),player);
        scheduler.beforeSend(w,w.getWorldChunk(p.west()),player);
        t.waitAndRun(50, () -> {
            t.assertTrue(w.getBlockState(p.west()).isAir() && w.getBlockState(p.down()).isAir()
                    && w.getBlockState(p.down(4)).isAir(),"No water below a dry cliff edge");
            mode.setDepth(10);
        });
        t.waitAndRun(130, () -> {
            t.assertTrue(w.getFluidState(p.down(4)).isOf(Fluids.WATER),"Four-block cliff has a vanilla source");
            var mask = CoastMask.build(w,w.getWorldChunk(p),null);
            t.assertTrue(mask.cliffs.get((p.getZ()&15)*16),"Settling a source must not erase the cliff");
            t.assertTrue(w.getBlockState(p).isAir() && w.getBlockState(p.east()).isAir(),"Still no path across the gap");
            mode.setDepth(0);
        });
        t.waitAndRun(210, () -> {
            var bottom = p.down(4);
            var water = w.getBlockState(bottom);
            var bucket = ((FluidDrainable)water.getBlock()).tryDrainFluid(player,w,bottom,water);
            t.assertTrue(bucket.isOf(net.minecraft.item.Items.WATER_BUCKET) && w.getBlockState(bottom).isAir(),"Take the actual vanilla source");
            put(w,bottom,Blocks.WATER);
            mode.set(TideMode.Mode.LOW);
        });
        t.waitAndRun(280, () -> {
            t.assertTrue(w.getFluidState(p.down(4)).isOf(Fluids.WATER),"Cleanup cannot claim a player's replacement source");
            w.getServer().getPlayerManager().remove(player);
            mode.setLargeOnly(strict); mode.set(TideMode.Mode.AUTO);
            scheduler.reset(); t.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "reservoir", tickLimit = 2200)
    public void largeReservoir(TestContext t) {
        var w = t.getWorld();
        var start = t.getAbsolutePos(new BlockPos(1,1,1)).south(120);
        var corner = new BlockPos(start.getX() & ~15,w.getSeaLevel(),start.getZ());
        var sea = corner.add(-3,0,50);
        var far = corner.add(99,0,99);
        var chunks = new java.util.HashSet<ChunkPos>();
        for (int x=-4; x<=100; x++) for (int z=-1; z<=100; z++) {
            var p = corner.add(x,0,z);
            var cp = new ChunkPos(p);
            // Vanilla fluid ticks require ticking chunks, not merely loaded chunks.
            if (chunks.add(cp)) w.getChunkManager().addTicket(FIXTURE,cp,2,cp);
            put(w,p,x==-4 || x==100 || z==-1 || z==100 ? Blocks.STONE : Blocks.AIR);
            put(w,p.down(),x<0 || x==100 || z==-1 || z==100 ? Blocks.STONE : Blocks.AIR);
            put(w,p.down(2),Blocks.STONE);
        }
        put(w,sea.down(),Blocks.WATER);
        for (int d=2; d<=25; d++) {
            for (var dir : net.minecraft.util.math.Direction.Type.HORIZONTAL) put(w,far.down(d).offset(dir),Blocks.STONE);
            put(w,far.down(d),Blocks.AIR);
        }
        put(w,far.down(26),Blocks.STONE);
        var mode = TideMode.of(w);
        boolean strict = mode.largeOnly();
        mode.setLargeOnly(false); mode.setDepth(4);
        var player = t.createMockCreativeServerPlayerInWorld();
        player.setPosition(sea.getX(),sea.getY()+2,sea.getZ());
        var scheduler = TideScheduler.INSTANCE;
        scheduler.reset();
        var inlet = sea.east(3);
        scheduler.beforeSend(w,w.getWorldChunk(inlet),player);
        t.assertTrue(w.getBlockState(inlet).isAir() && w.getBlockState(inlet.down()).isAir(),"A dry seam cannot feed a pit on first send");
        scheduler.beforeSend(w,w.getWorldChunk(sea),player);
        t.waitAndRun(5, () -> t.assertTrue(w.getBlockState(inlet.east(5).down()).isAir() && w.getBlockState(far.down()).isAir(),
                "Large pools must not be filled in a single burst"));
        t.waitAndRun(400, () -> {
            t.assertTrue(w.getBlockState(corner.add(10,-1,50)).isOf(Blocks.WATER),"Near bank wets first");
            t.assertTrue(w.getBlockState(far.down()).isAir() && w.getBlockState(far.down(25)).isAir(),"No prefill ahead of the wave");
        });
        t.waitAndRun(1150, () -> {
            t.assertTrue(w.getBlockState(far.down(25)).isOf(Blocks.WATER),"A fed basin reaches a deep pocket beyond the old halo");
            t.assertTrue(w.getBlockState(far).isAir(),"The upper tide does not spread an extra 100 blocks");
            mode.setDepth(0);
        });
        t.waitAndRun(1450, () -> {
            for (int x=0; x<100; x++) for (int z=0; z<100; z++) {
                var cell = w.getBlockState(corner.add(x,-1,z));
                t.assertTrue(cell.isOf(Blocks.WATER) && cell.getFluidState().isStill(),"Retain the entire 100x100 pool on ebb");
            }
            mode.set(TideMode.Mode.LOW);
        });
        t.waitAndRun(1850, () -> {
            for (int x=0; x<100; x++) for (int z=0; z<100; z++) {
                var p = corner.add(x,-1,z);
                if (!w.getFluidState(p).isEmpty()) t.assertTrue(false,"Pool cleanup left water at "+p+" "+w.getBlockState(p));
            }
            for (int d=2; d<=25; d++) t.assertTrue(w.getBlockState(far.down(d)).isAir(),"Cleanup includes the entire deep pocket");
            t.assertTrue(w.getBlockState(sea.down()).isOf(Blocks.WATER),"Preserve original sea");
            for (var cp : chunks) w.getChunkManager().removeTicket(FIXTURE,cp,2,cp);
            w.getServer().getPlayerManager().remove(player);
            mode.setLargeOnly(strict); mode.set(TideMode.Mode.AUTO);
            scheduler.reset(); t.complete();
        });
    }
}
