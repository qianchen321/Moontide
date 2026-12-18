package dev.moontide;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.world.GameMode;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;

public final class BeachPitTest implements FabricGameTest {
    private static void put(ServerWorld w, BlockPos p, Block b) {
        w.setBlockState(p, b.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "tide_pools", tickLimit = 500)
    public void bucketAfterEbb(TestContext t) {
        var w = t.getWorld();
        var start = t.getAbsolutePos(new BlockPos(1,1,1));
        var sea = new BlockPos((start.getX() & ~15) + 12, w.getSeaLevel(), start.getZ() + 5);
        var pool = sea.east(3).down(); // Two-cell basin straddling a chunk seam.
        for (int x=-1; x<=7; x++) for (int z=-2; z<=2; z++) {
            var p = sea.add(x,0,z);
            LoadTest.clearSky(w,p);
            put(w,p,x == -1 || x == 7 || Math.abs(z)==2 ? Blocks.STONE : Blocks.AIR);
            put(w,p.down(),Blocks.SANDSTONE);
            put(w,p.down(2),Blocks.STONE);
        }
        put(w,sea.down(),Blocks.WATER);
        put(w,pool,Blocks.AIR);
        put(w,pool.east(),Blocks.AIR);
        put(w,pool.east(3),Blocks.AIR);
        var mode = TideMode.of(w);
        boolean strict = mode.largeOnly();
        mode.setLargeOnly(false);
        mode.setDepth(3);
        var player = t.createMockCreativeServerPlayerInWorld();
        player.changeGameMode(GameMode.SURVIVAL);
        player.setNoGravity(true);
        player.refreshPositionAndAngles(pool.getX()+0.5,pool.getY()+1.1,pool.getZ()+0.5,0,90);
        var scheduler = TideScheduler.INSTANCE;
        scheduler.reset();
        scheduler.beforeSend(w,w.getWorldChunk(pool),player);
        scheduler.beforeSend(w,w.getWorldChunk(pool.east()),player);
        t.waitAndRun(50, () -> {
            t.assertTrue(w.getBlockState(pool.up()).isAir(),"Only runoff, not surface tide, feeds this pool");
            t.assertTrue(w.getBlockState(pool.east()).isOf(Blocks.WATER),"Both cells receive runoff");
            mode.setDepth(0);
        });
        t.waitAndRun(100, () -> {
            for (var p : java.util.List.of(pool,pool.east())) {
                t.assertTrue(w.getBlockState(p).isOf(Blocks.WATER),"The enclosed pool retains water after ebb");
                t.assertTrue(w.getFluidState(p).isOf(Fluids.WATER),"A pool settles into real source blocks");
                t.assertTrue(w.getFluidState(p).isStill() && w.getFluidState(p).getHeight(w,p) == 8f/9f,"Vanilla source height");
            }
            t.assertTrue(w.getBlockState(pool.east(3)).isAir(),"Never fill a dry isolated basin");
            player.setStackInHand(Hand.MAIN_HAND,new ItemStack(Items.BUCKET));
            var result = Items.BUCKET.use(w,player,Hand.MAIN_HAND);
            t.assertTrue(result.getResult().isAccepted() && result.getValue().isOf(Items.WATER_BUCKET),"Survival bucket takes pool water");
            player.setStackInHand(Hand.MAIN_HAND,result.getValue());
            t.assertTrue(w.getBlockState(pool).isAir(),"Pickup removes one cell");
            scheduler.reset();
            scheduler.beforeSend(w,w.getWorldChunk(pool),player);
            scheduler.beforeSend(w,w.getWorldChunk(pool.east()),player);
        });
        t.waitAndRun(150, () -> {
            t.assertTrue(w.getFluidState(pool).isOf(Fluids.FLOWING_WATER),"Adjacent source flows back but cannot create a second source alone");
            player.setStackInHand(Hand.MAIN_HAND,new ItemStack(Items.BUCKET));
            t.assertFalse(Items.BUCKET.use(w,player,Hand.MAIN_HAND).getResult().isAccepted(),"No second bucket from the same cell");
            t.assertTrue(w.getBlockState(pool.east()).isOf(Blocks.WATER),"Do not take adjacent water");
            mode.setDepth(3);
        });
        t.waitAndRun(200, () -> {
            t.assertTrue(w.getFluidState(pool).isOf(Fluids.WATER),"A new tide can refill a bucketed pool");
            t.assertTrue(w.getBlockState(pool.up()).isAir(),"A pool must not become a new tide origin");
            mode.setDepth(0);
        });
        t.waitAndRun(250, () -> {
            t.assertTrue(w.getBlockState(pool).isOf(Blocks.WATER),"Second ebb retains water");
            mode.set(TideMode.Mode.LOW);
        });
        t.waitAndRun(300, () -> {
            t.assertTrue(w.getBlockState(pool).isAir() && w.getBlockState(pool.east()).isAir(),"Explicit low drains pools before uninstall");
            t.assertTrue(w.getBlockState(sea.down()).isOf(Blocks.WATER),"Original water stays intact");
            w.getServer().getPlayerManager().remove(player);
            mode.setLargeOnly(strict); mode.set(TideMode.Mode.AUTO);
            scheduler.reset();
            t.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "wide_tide_pool", tickLimit = 500)
    public void steppedPoolAfterEbb(TestContext t) {
        var w = t.getWorld();
        var start = t.getAbsolutePos(new BlockPos(1,1,1));
        var sea = new BlockPos((start.getX() & ~15) + 10,w.getSeaLevel(),start.getZ()-12);
        // A wide pool with a narrow arm, a shelf and a three-block-deep middle.
        var levels = new java.util.HashMap<BlockPos,Integer>();
        for (int x=-1; x<=15; x++) for (int z=-5; z<=5; z++) {
            var p = sea.add(x,0,z);
            LoadTest.clearSky(w,p);
            put(w,p,x == -1 || x == 15 || Math.abs(z)==5 ? Blocks.STONE : Blocks.AIR);
            int depth = 0;
            if (x >= 3 && x <= 7 && Math.abs(z) <= 4) depth = Math.abs(z) <= 1 ? 3 : 1;
            if (x >= 8 && x <= 14 && z == 0) depth = 1;
            for (int d=1; d<=4; d++) put(w,p.down(d),d <= depth ? Blocks.AIR : Blocks.SANDSTONE);
            if (depth > 0) levels.put(p,depth);
        }
        put(w,sea.down(),Blocks.WATER);
        var mode = TideMode.of(w);
        boolean strict = mode.largeOnly();
        mode.setLargeOnly(false); mode.setDepth(16);
        var player = t.createMockCreativeServerPlayerInWorld();
        player.setPosition(sea.getX()+6,sea.getY()+2,sea.getZ());
        var scheduler = TideScheduler.INSTANCE;
        scheduler.reset();
        for (var p : levels.keySet()) scheduler.beforeSend(w,w.getWorldChunk(p),player);
        t.waitAndRun(70, () -> {
            for (var p : levels.keySet()) t.assertTrue(w.getBlockState(p).isOf(TideWater.BLOCK),"Tide reaches the whole fixture");
            mode.setDepth(0);
        });
        t.waitAndRun(160, () -> {
            levels.forEach((p,depth) -> {
                t.assertTrue(w.getBlockState(p).isAir(),"Surface recedes above large pool");
                for (int d=1; d<=depth; d++) {
                    var state = w.getBlockState(p.down(d));
                    t.assertTrue(state.isOf(Blocks.WATER) && state.getFluidState().isStill(),"Keep water at "+p+" layer "+d);
                }
            });
            // After ebb these are vanilla sources, so a broken wall releases water
            // instead of erasing a whole layer across the pool.
            put(w,sea.east(14).south(),Blocks.STONE);
            w.setBlockState(sea.east(14).south().down(),Blocks.AIR.getDefaultState(),Block.NOTIFY_ALL);
        });
        t.waitAndRun(230, () -> {
            t.assertTrue(w.getFluidState(sea.east(4).down()).isOf(Fluids.WATER),"A distant source must not be deleted");
            t.assertTrue(w.getFluidState(sea.east(14).south().down()).isOf(Fluids.FLOWING_WATER),"Vanilla water flows out under the bank");
            w.setBlockState(sea.east(2).down(2),Blocks.AIR.getDefaultState(),Block.NOTIFY_ALL);
        });
        t.waitAndRun(280, () -> {
            t.assertTrue(w.getFluidState(sea.east(6).down(2)).isOf(Fluids.WATER),"Keep the second layer");
            t.assertTrue(w.getFluidState(sea.east(6).down(3)).isOf(Fluids.WATER),"The deepest layer stays wet");
            t.assertTrue(w.getFluidState(sea.east(2).down(2)).isOf(Fluids.FLOWING_WATER),"Lower openings release vanilla water too");
            mode.set(TideMode.Mode.LOW);
        });
        t.waitAndRun(340, () -> {
            levels.forEach((p,depth) -> {
                for (int d=1; d<=depth; d++) t.assertTrue(w.getBlockState(p.down(d)).isAir(),"Drain all layers for uninstall");
            });
            t.assertTrue(w.getBlockState(sea.down()).isOf(Blocks.WATER),"Keep original sea");
            w.getServer().getPlayerManager().remove(player);
            mode.setLargeOnly(strict); mode.set(TideMode.Mode.AUTO);
            scheduler.reset(); t.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "beach_spill", tickLimit = 600)
    public void spreadPastWaterline(TestContext t) {
        var w = t.getWorld();
        var start = t.getAbsolutePos(new BlockPos(1,1,1));
        // Last wet beach cell at x=15. Runoff must cross a seam and still find the
        // original source two chunks away, without raising the tide on the beach.
        var sea = new BlockPos((start.getX() & ~15) - 5, w.getSeaLevel(), start.getZ() - 6);
        for (int x=-1; x<=24; x++) for (int z=-1; z<=1; z++) {
            var p = sea.add(x,0,z);
            LoadTest.clearSky(w,p);
            put(w,p,z == 0 && x >= 0 && x <= 23 ? Blocks.AIR : Blocks.STONE);
            for (int d=1; d<=4; d++) put(w,p.down(d),Blocks.SANDSTONE);
        }
        put(w,sea.down(),Blocks.WATER);
        var mode = TideMode.of(w);
        boolean strict = mode.largeOnly();
        mode.setLargeOnly(false);
        mode.setDepth(16);
        var player = t.createMockCreativeServerPlayerInWorld();
        player.setPosition(sea.getX()+16,sea.getY()+2,sea.getZ());
        var scheduler = TideScheduler.INSTANCE;
        scheduler.reset();
        for (int x : new int[]{0, 15, 22}) scheduler.beforeSend(w,w.getWorldChunk(sea.east(x)),player);
        t.waitAndRun(40, () -> {
            t.assertEquals(1,w.getBlockState(sea.east(15)).get(TideWater.DEPTH),"Start with the thinnest wet edge");
            for (int x=15; x<=23; x++) put(w,sea.east(x).down(),Blocks.AIR);
            // Flat channel with an outlet. The separate waterfall test covers drops.
            put(w,sea.east(23).south().down(),Blocks.AIR);
            put(w,sea.east(24).down(),Blocks.AIR);
        });
        t.waitAndRun(100, () -> {
            checkStream(t,sea,16);
            mode.setDepth(15);
        });
        t.waitAndRun(150, () -> {
            checkStream(t,sea,15);
            mode.setDepth(14);
        });
        t.waitAndRun(200, () -> {
            for (int x=15; x<=22; x++) t.assertTrue(w.getBlockState(sea.east(x).down()).isAir(),"Dry sand cuts off the stream");
            t.assertTrue(w.getFluidState(sea.east(16).down(2)).isEmpty(),"No stranded water below the stream");
            mode.setDepth(16);
        });
        t.waitAndRun(260, () -> {
            checkStream(t,sea,16);
            w.setBlockState(sea.east(18).down(),Blocks.STONE.getDefaultState(),Block.NOTIFY_ALL);
        });
        t.waitAndRun(310, () -> {
            t.assertTrue(w.getBlockState(sea.east(17).down()).isOf(Blocks.WATER),"Keep the connected stream");
            for (int x=19; x<=22; x++) t.assertTrue(w.getBlockState(sea.east(x).down()).isAir(),"No jumping dry sand");
            mode.set(TideMode.Mode.LOW);
        });
        t.waitAndRun(410, () -> {
            for (int x=15; x<=17; x++) t.assertTrue(w.getBlockState(sea.east(x).down()).isAir(),"Drain the stream");
            t.assertTrue(w.getFluidState(sea.east(16).down(2)).isEmpty(),"Drain the deep step");
            t.assertTrue(w.getBlockState(sea.east(18).down()).isOf(Blocks.STONE),"Keep the dam");
            t.assertTrue(w.getBlockState(sea.down()).isOf(Blocks.WATER),"Keep vanilla water");
            w.getServer().getPlayerManager().remove(player);
            mode.setLargeOnly(strict); mode.set(TideMode.Mode.AUTO);
            scheduler.reset();
            t.complete();
        });
    }

    private static void checkStream(TestContext t, BlockPos sea, int target) {
        var w = t.getWorld();
        t.assertEquals(1,w.getBlockState(sea.east(target-1)).get(TideWater.DEPTH),"Keep the last wet surface cell");
        for (int step=0; step<=7; step++) {
            var p = sea.east(target+step);
            t.assertTrue(w.getBlockState(p).isAir(),"No extension of the flat beach tide");
            var water = w.getBlockState(p.down());
            t.assertTrue(water.isOf(Blocks.WATER),"Spread into trench at step "+step+", target "+target);
            t.assertEquals(8-step,water.getFluidState().getLevel(),"Stream slopes down like vanilla water, step "+step+", target "+target);
        }
        t.assertTrue(w.getBlockState(sea.east(16).down(2)).isOf(Blocks.SANDSTONE),"Leave the channel floor intact");
        t.assertTrue(w.getFluidState(sea.east(target+8).down()).isEmpty(),"Stop after seven steps");
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "beach_pits", tickLimit = 600)
    public void digDuringHighTide(TestContext t) {
        var w = t.getWorld();
        var start = t.getAbsolutePos(new BlockPos(1,1,1));
        var sea = new BlockPos((start.getX() & ~15) + 14, w.getSeaLevel(), start.getZ());
        var pit = sea.east(2); // Across the seam from the source.
        var trench = pit.east();
        var shaft = pit.east(3);
        var existing = pit.east(2);
        var pool = trench.south();
        var capped = pit.north();
        // Other batches leave open sea around this fixture. Keep exactly one source.
        for (int x = -2; x <= 7; x++) for (int z = -2; z <= 2; z++) {
            var p = sea.add(x,0,z);
            LoadTest.clearSky(w,p);
            put(w,p,x == -2 || x == 7 || Math.abs(z) == 2 ? Blocks.STONE : Blocks.AIR);
            for (int depth=1; depth<=9; depth++) put(w,p.down(depth),Blocks.SANDSTONE);
        }
        put(w,sea.down(),Blocks.WATER);
        var snapshotPit = sea.west();
        put(w,snapshotPit.down(),Blocks.AIR);
        put(w,snapshotPit.down(2),Blocks.AIR);
        // The fixture may already have a source here from another batch. FORCE_STATE
        // alone doesn't schedule its normal neighbor tick when we open the hollow.
        w.scheduleFluidTick(sea.down(),Fluids.WATER,Fluids.WATER.getTickRate(w));
        for (int i=1; i<=8; i++) put(w,existing.down(i),Blocks.AIR);
        put(w,pool.down(),Blocks.AIR);
        put(w,pool.down(2),Blocks.WATER);
        put(w,capped.down(2),TideWater.BLOCK);
        for (int i=1; i<=12; i++) put(w,shaft.down(i),Blocks.AIR);
        put(w,shaft.down(13),Blocks.STONE);
        var mode = TideMode.of(w);
        boolean strict = mode.largeOnly();
        mode.setLargeOnly(false);
        mode.setDepth(10);
        var player = t.createMockCreativeServerPlayerInWorld();
        player.setPosition(pit.getX(),pit.getY()+2,pit.getZ());
        var scheduler = TideScheduler.INSTANCE;
        scheduler.reset();
        scheduler.beforeSend(w,w.getWorldChunk(sea),player);
        scheduler.beforeSend(w,w.getWorldChunk(pit),player);
        t.assertTrue(w.getBlockState(snapshotPit.down()).isAir()
                && w.getBlockState(snapshotPit.down(2)).isAir(),"A snapshot must never prefill a pit");
        // A loaded chunk with old tide beside a visible one uses gradual updates.
        t.waitAndRun(50, () -> {
            // This hollow touches the original ocean. Its own scheduled water tick wins the race.
            t.assertTrue(w.getFluidState(snapshotPit.down()).isOf(Fluids.FLOWING_WATER)
                    && w.getFluidState(snapshotPit.down(2)).isOf(Fluids.FLOWING_WATER),"Do not overwrite incoming vanilla water: "
                    +w.getBlockState(snapshotPit.down())+", "+w.getBlockState(snapshotPit.down(2))+" "+w.getWorldChunk(snapshotPit).getLevelType());
            t.assertEquals(8,w.getBlockState(pit).get(TideWater.DEPTH),"Start at half tide");
            t.assertEquals(7,w.getBlockState(trench).get(TideWater.DEPTH),"Start one step shallower inland");
            put(w,pit.down(),Blocks.AIR);
            put(w,trench.down(),Blocks.AIR);
            put(w,trench.down(2),Blocks.AIR);
            t.waitAndRun(25, () -> {
                t.assertTrue(w.getBlockState(pit.down()).isOf(Blocks.WATER),"Digging under high tide must fill the hole");
                t.assertEquals(8,w.getBlockState(pit).get(TideWater.DEPTH),"Keep the original beach waterline");
                t.assertEquals(7,w.getBlockState(trench).get(TideWater.DEPTH),"Trench still costs one step inland");
                t.assertTrue(w.getFluidState(trench.down(2)).getHeight(w,trench.down(2)) == 1f,"No air gap in deep cell");
                t.assertTrue(w.getBlockState(existing).isAir(),"No floating sea layer above an eight-block cliff");
                for (int i=1; i<=8; i++) {
                    t.assertTrue(w.getBlockState(existing.down(i)).isOf(Blocks.WATER),"Fill all eight cells");
                }
                t.assertTrue(w.getBlockState(capped.down(2)).isAir(),"Clean up old tide trapped under a cap");
                t.assertEquals(6,w.getBlockState(pool).get(TideWater.DEPTH),"Lower water is not a tidal source");
                t.assertTrue(w.getBlockState(pool.down()).isOf(Blocks.WATER),"Fill down to vanilla water");
                t.assertTrue(w.getBlockState(shaft.down(12)).isOf(Blocks.WATER),"A deep shaft receives a waterfall");
                t.assertTrue(w.getBlockState(shaft.down(13)).isOf(Blocks.STONE),"Do not replace the bottom of the shaft");
                w.setBlockState(trench.down(3),Blocks.AIR.getDefaultState(),Block.NOTIFY_ALL);
                t.waitAndRun(25, () -> {
                    t.assertTrue(w.getBlockState(trench.down(3)).isOf(Blocks.WATER),"Deepening an already full trench wakes the scheduler");
                    w.setBlockState(trench.down(2),Blocks.STONE.getDefaultState(),Block.NOTIFY_ALL);
                    t.waitAndRun(30, () -> {
                        t.assertTrue(w.getFluidState(trench.down(3)).isOf(Fluids.FLOWING_WATER),"Water still enters from the adjacent shaft");
                        w.setBlockState(existing.down(3),Blocks.GLASS.getDefaultState(),Block.NOTIFY_ALL);
                    });
                    t.waitAndRun(60, () -> {
                        t.assertTrue(w.getBlockState(trench.down(3)).isAir(),"Only a fully isolated stream dries up");
                        w.setBlockState(existing.down(3),Blocks.AIR.getDefaultState(),Block.NOTIFY_ALL);
                        t.assertTrue(w.getBlockState(trench.down()).isOf(Blocks.WATER),"Keep water above the new floor");
                        mode.set(TideMode.Mode.LOW);
                        // Two adjoining vanilla waterfalls recede via fluid ticks, not a forced air rewrite.
                        t.waitAndRun(180, () -> {
                            for (var p : java.util.List.of(pit,trench)) {
                                t.assertTrue(w.getBlockState(p).isAir() && w.getBlockState(p.down()).isAir(),"Ebb clears surface and pit");
                            }
                            for (int i=0; i<=8; i++) t.assertTrue(w.getBlockState(existing.down(i)).isAir(),"Drain all eight cells: "+i);
                            t.assertTrue(w.getBlockState(pool.down()).isAir() && w.getBlockState(pool.down(2)).isOf(Blocks.WATER),
                                    "Stop draining at vanilla water");
                            t.assertTrue(w.getBlockState(trench.down(2)).isOf(Blocks.STONE),"Player floor survives");
                            t.assertTrue(w.getBlockState(sea.down()).isOf(Blocks.WATER),"Do not drain the ocean");
                            w.getServer().getPlayerManager().remove(player);
                            mode.setLargeOnly(strict); mode.set(TideMode.Mode.AUTO);
                            t.complete();
                        });
                    });
                });
            });
        });
    }
}
