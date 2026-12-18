package dev.moontide;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

import java.util.BitSet;

public final class LoadTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void legacyPalette(TestContext t) {
        for (int depth = 1; depth <= 16; depth++) {
            var props = new NbtCompound();
            props.putString("depth", Integer.toString(depth));
            props.putString("distance", Integer.toString(16-depth));
            var entry = new NbtCompound();
            entry.putString("Name", "moontide:tidal_water"); entry.put("Properties", props);
            var state = BlockState.CODEC.parse(NbtOps.INSTANCE, entry).getOrThrow();
            t.assertTrue(state.isOf(TideWater.BLOCK) && state.get(TideWater.DEPTH) == depth, "Preserve old depth");
            var encoded = (NbtCompound)BlockState.CODEC.encodeStart(NbtOps.INSTANCE, state).getOrThrow();
            t.assertFalse(encoded.getCompound("Properties").contains("distance"), "Do not store path lengths");
        }
        t.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "survey")
    public void openSeaSurvey(TestContext t) {
        var pass = new SurfaceSurvey.Components();
        for (int z=-16; z<16; z++) for (int x=-16; x<16; x++) {
            var wet = new BitSet(256); wet.set(0,256); pass.add(new ChunkPos(x,z),wet);
        }
        while (!pass.advance(4096)) { /* incremental survey */ }
        t.assertEquals(262144,pass.qualified().values().stream().mapToInt(BitSet::cardinality).sum(),"32x32 open sea");
        t.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "survey")
    public void splitRowsAndNarrowChannels(TestContext t) {
        for (boolean bridge : new boolean[]{false,true}) {
            var pass = new SurfaceSurvey.Components();
            // 102400 cells in negative coordinates. Reach the islands through a single
            // row spanning the X=0 seam, with two separate overlaps in the row below.
            for (int z=-20; z<0; z++) for (int x=-20; x<0; x++) {
                var wet = new BitSet(256); wet.set(0,256); pass.add(new ChunkPos(x,z),wet);
            }
            var channel = new BitSet(256); channel.set(240,256);
            pass.add(new ChunkPos(0,-1),channel);
            var fingers = new BitSet(256);
            fingers.set(2,5); fingers.set(10,13); fingers.set(16+3); fingers.set(16+11);
            fingers.set(32+3,32+12); // Rejoins the two fingers, must not count twice.
            if (bridge) fingers.set(15);
            pass.add(new ChunkPos(0,0),fingers);
            var pool = new BitSet(256); pool.set(0,256);
            pass.add(new ChunkPos(1,0),pool); // Diagonal contact alone is not a connection.
            while (!pass.advance(7)) { /* force many pauses within this single component */ }
            var result = pass.qualified();
            t.assertEquals(bridge,result.containsKey(new ChunkPos(1,0)),"Only the bridge may connect the pool");
            t.assertEquals(102400+16+17+(bridge ? 257 : 0),result.values().stream().mapToInt(BitSet::cardinality).sum(),
                    "Count every eligible surface bit exactly once");
        }
        t.complete();
    }

    private static final int SIDE = Boolean.parseBoolean(System.getenv("MOONTIDE_LARGE_TEST")) ? 320 : 64;

    // Mock players in GameTest do not hold a normal client view. Keep only the optional
    // 20x20 benchmark fixture FULL while measuring, with automatic expiry on test failure.
    private static final net.minecraft.server.world.ChunkTicketType<ChunkPos> FIXTURE =
            net.minecraft.server.world.ChunkTicketType.create("moontide_test_view", java.util.Comparator.comparingLong((ChunkPos cp) -> cp.toLong()), 840);

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "throughput", tickLimit = 800)
    public void visibleSeaStep(TestContext t) {
        var world = t.getWorld();
        var origin = t.getAbsolutePos(new BlockPos(1,1,1));
        var corner = new BlockPos((origin.getX() & ~15)-SIDE/2,world.getSeaLevel(),(origin.getZ() & ~15)-SIDE/2);
        var mode = TideMode.of(world);
        boolean strict = mode.largeOnly();
        mode.setLargeOnly(false); mode.setDepth(8);
        if (SIDE > 64) for (int z=0;z<SIDE;z+=16) for (int x=0;x<SIDE;x+=16) {
            var cp = new ChunkPos(corner.add(x,0,z));
            world.getChunkManager().addTicket(FIXTURE,cp,0,cp);
        }
        var water = TideWater.BLOCK.getDefaultState().with(TideWater.DEPTH,8);
        int flags = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
        for (int z=0; z<SIDE; z++) for (int x=0; x<SIDE; x++) {
            var p = corner.add(x,0,z);
            // Batches share a world. Clear roofs left by earlier farm/roof fixtures.
            clearSky(world,p);
            freshSea(world,p.down(),flags);
            world.setBlockState(p,water,flags);
        }
        var player = t.createMockCreativeServerPlayerInWorld();
        player.setPosition(corner.getX()+SIDE/2,corner.getY()+2,corner.getZ()+SIDE/2);
        var scheduler = TideScheduler.INSTANCE;
        scheduler.reset();
        for (int z=0; z<SIDE; z+=16) for (int x=0; x<SIDE; x+=16)
            scheduler.beforeSend(world,world.getWorldChunk(corner.add(x,0,z)),player);
        mode.setDepth(9);
        awaitStep(t,corner,player,strict,0);
    }

    // Writing WATER over an existing WATER source is a no-op. Explicitly replace
    // any pool from an earlier batch so this fixture really is all original ocean.
    static void freshSea(net.minecraft.server.world.ServerWorld world, BlockPos floor, int flags) {
        if (world.getBlockState(floor).isOf(Blocks.WATER)) world.setBlockState(floor,Blocks.AIR.getDefaultState(),flags);
        world.setBlockState(floor,Blocks.WATER.getDefaultState(),flags);
    }

    static void clearSky(net.minecraft.server.world.ServerWorld world, BlockPos p) {
        int top = world.getTopY(net.minecraft.world.Heightmap.Type.WORLD_SURFACE,p.getX(),p.getZ());
        for (int y = top-1; y > p.getY(); y--) {
            if (!world.getBlockState(p.withY(y)).isAir()) {
                world.setBlockState(p.withY(y),Blocks.AIR.getDefaultState(),Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
            }
        }
    }

    private void awaitStep(TestContext t, BlockPos corner, ServerPlayerEntity player, boolean strict, int elapsed) {
        var world = t.getWorld();
        for (int z=0; z<SIDE; z++) for (int x=0; x<SIDE; x++) {
            var p = corner.add(x,0,z);
            var state = world.getBlockState(p);
            if (!state.isOf(TideWater.BLOCK)) t.assertTrue(false,"No holes during visible one-step rise: " +
                    p + " state=" + state + " elapsed=" + elapsed + " " + TideScheduler.INSTANCE.stats());
            if (state.get(TideWater.DEPTH) != 9) {
                if (elapsed > 760) t.assertTrue(false,"No progress at "+p+" state="+state+" below="+world.getBlockState(p.down())
                        +" owned="+TideScheduler.INSTANCE.managedWater(p.down())+" "+TideScheduler.INSTANCE.stats());
                t.waitAndRun(1, () -> awaitStep(t,corner,player,strict,elapsed+1));
                return;
            }
        }
        if (SIDE > 64) for (int z=0;z<SIDE;z+=16) for (int x=0;x<SIDE;x+=16) {
            var cp = new ChunkPos(corner.add(x,0,z));
            world.getChunkManager().removeTicket(FIXTURE,cp,0,cp);
        }
        world.getServer().getPlayerManager().remove(player);
        TideMode.of(world).setLargeOnly(strict); TideMode.of(world).set(TideMode.Mode.AUTO);
        t.complete();
    }
}
