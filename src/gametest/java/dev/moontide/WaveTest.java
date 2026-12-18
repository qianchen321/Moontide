package dev.moontide;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;

/** Use the real END_WORLD_TICK queue. Both the fast lane and the far corners are observable. */
public final class WaveTest implements FabricGameTest {
    private static final int WIDTH = 128, LENGTH = 64;
    private boolean checkedArrival, checkedEdit;

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "lunar_clock")
    public void lunarCycle(TestContext t) {
        var w = t.getWorld();
        long savedTime = w.getTimeOfDay();
        var mode = new TideMode(); // New worlds start in AUTO without a command.
        int[] peaks = {16, 12, 8, 12, 16, 12, 8, 12};
        try {
            for (int day = 0; day <= 8; day++) {
                int peak = peaks[day % 8];
                for (int tick = 0; tick < 24000; tick += 3000) {
                    w.setTimeOfDay(day * 24000L + tick);
                    int expected = switch (tick % 12000) {
                        case 0 -> 0;
                        case 6000 -> peak;
                        default -> peak / 2;
                    };
                    t.assertEquals(expected, mode.target(w), "Natural tide on day " + day + " tick " + tick);
                }
            }
            w.setTimeOfDay(2 * 24000L + 6000); // Jump back to a quarter moon.
            mode.set(TideMode.Mode.HIGH);
            t.assertEquals(16, mode.target(w), "Manual high ignores neap cap");
            mode.set(TideMode.Mode.LOW);
            t.assertEquals(0, mode.target(w), "Manual low ignores high water");
            mode.setDepth(14);
            t.assertEquals(14, mode.target(w), "Fixed levels ignore neap cap");
            mode.set(TideMode.Mode.AUTO);
            t.assertEquals(8, mode.target(w), "Auto immediately uses current phase");
        } finally {
            w.setTimeOfDay(savedTime);
        }
        t.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "visible_wave", tickLimit = 2400)
    public void crossingDuringFullCycle(TestContext t) {
        var w = t.getWorld();
        var origin = t.getAbsolutePos(new BlockPos(1,1,1));
        var corner = new BlockPos((origin.getX() & ~15)-64,w.getSeaLevel(),(origin.getZ() & ~15)-32);
        var mode = TideMode.of(w);
        boolean strict = mode.largeOnly();
        mode.setLargeOnly(false); mode.setDepth(0);
        int flags = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
        for (int z=0;z<LENGTH;z++) for (int x=0;x<WIDTH;x++) {
            var pos = corner.add(x,0,z);
            LoadTest.clearSky(w,pos);
            LoadTest.freshSea(w,pos.down(),flags);
            w.setBlockState(pos,Blocks.AIR.getDefaultState(),flags);
        }
        var a = t.createMockCreativeServerPlayerInWorld();
        var b = t.createMockCreativeServerPlayerInWorld();
        a.setPosition(corner.getX()+4,corner.getY()+2,corner.getZ()+17);
        b.setPosition(corner.getX()+124,corner.getY()+42,corner.getZ()+47);
        var scheduler = TideScheduler.INSTANCE;
        scheduler.reset();
        for (int z=0;z<LENGTH;z+=16) for (int x=0;x<WIDTH;x+=16)
            scheduler.beforeSend(w,w.getWorldChunk(corner.add(x,0,z)),a);
        t.waitAndRun(4, () -> {
            mode.set(TideMode.Mode.HIGH);
            observe(t,corner,a,b,strict,0,0,new byte[WIDTH*LENGTH]);
        });
    }

    private void observe(TestContext t, BlockPos corner, ServerPlayerEntity a, ServerPlayerEntity b,
                         boolean strict, int leg, int ticks, byte[] previous) {
        var w = t.getWorld();
        int min = 16, max = 0;
        boolean rising = leg == 0 || leg == 2;
        var pos = new BlockPos.Mutable();
        for (int z=0;z<LENGTH;z++) for (int x=0;x<WIDTH;x++) {
            pos.set(corner.getX()+x,corner.getY(),corner.getZ()+z);
            var state = w.getBlockState(pos);
            int depth = state.isOf(TideWater.BLOCK) ? state.get(TideWater.DEPTH) : 0;
            int i = z*WIDTH+x, delta = depth - previous[i];
            if (Math.abs(delta)>1 || (rising ? delta<0 : delta>0))
                t.assertTrue(false,"Wrong physical step at "+pos+": "+previous[i]+" -> "+depth);
            previous[i] = (byte)depth;
            min = Math.min(min,depth); max = Math.max(max,depth);
        }
        if (max-min > 1) {
            int i=0, count=0;
            for (int n=0; n<previous.length; n++) if (previous[n] == min) { i=n; count++; }
            var last = corner.add(i%WIDTH,0,i/WIDTH);
            var mask = CoastMask.build(w,w.getWorldChunk(last),null);
            t.assertTrue(false,"Visible spread "+min+".."+max+" at leg "+leg+", tick "+ticks+", low cells="+count+
                    " last="+last+" distance="+mask.distance[(last.getZ()&15)*16+(last.getX()&15)]+" below="+w.getBlockState(last.down())+
                    " owned="+TideScheduler.INSTANCE.managedWater(last.down()));
        }
        if (leg == 0 && !checkedEdit && min >= 2 && min != max) {
            // Rebuild coastal masks halfway through a visible sweep without changing
            // the 128x64 water surface itself. Unfinished chunks still owe this step.
            checkedEdit = true;
            for (int x=0; x<WIDTH; x+=16) for (int z=0; z<LENGTH; z+=16) {
                var roof = corner.add(x+8,1,z+8);
                w.setBlockState(roof,Blocks.GLASS.getDefaultState(),Block.FORCE_STATE | Block.NOTIFY_LISTENERS);
                w.setBlockState(roof,Blocks.AIR.getDefaultState(),Block.FORCE_STATE | Block.NOTIFY_LISTENERS);
            }
        }
        if (leg == 0 && !checkedArrival && min >= 4) {
            var ahead = corner.add(WIDTH+40,0,8);
            LoadTest.clearSky(w,ahead);
            var c = w.getWorldChunk(ahead);
            var scheduler = TideScheduler.INSTANCE;
            // Simulate an independently loaded, previously untracked chunk flying into view.
            scheduler.unloaded(w,c);
            int flags = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;
            w.setBlockState(ahead.down(),Blocks.WATER.getDefaultState(),flags);
            w.setBlockState(ahead,Blocks.AIR.getDefaultState(),flags);
            scheduler.loaded(w,c); scheduler.beforeSend(w,c,a);
            var surface = w.getBlockState(ahead);
            t.assertTrue(surface.isOf(TideWater.BLOCK),"Incoming chunk starts at the wave, not at zero");
            int h = surface.get(TideWater.DEPTH);
            t.assertTrue(h>=min && h<=max && h<16,"Incoming water at "+h+", visible range "+min+".."+max);
            scheduler.beforeSend(w,c,b);
            t.assertTrue(w.getBlockState(ahead)==surface,"Second viewer cannot jump to the final level");
            checkedArrival = true;
        }
        if (leg == 0 ? min == 16 : leg == 1 ? max <= 9 : leg == 2 ? min == 16 : max == 0) {
            if (leg == 3) {
                w.getServer().getPlayerManager().remove(a); w.getServer().getPlayerManager().remove(b);
                TideMode.of(w).setLargeOnly(strict); TideMode.of(w).set(TideMode.Mode.AUTO);
                t.complete(); return;
            }
            TideMode.of(w).set(rising ? TideMode.Mode.LOW : TideMode.Mode.HIGH);
            int next = leg+1;
            t.waitAndRun(1, () -> observe(t,corner,a,b,strict,next,1,previous));
            return;
        }
        // Boat-like travel and fast diagonal flight in opposite directions, without loading via the scheduler.
        a.setPosition(corner.getX()+4+Math.abs((ticks%480)-240)*0.5,corner.getY()+2,corner.getZ()+17);
        b.setPosition(corner.getX()+4+Math.abs((ticks%60)-30)*4,corner.getY()+42,corner.getZ()+18+Math.abs((ticks%60)-30));
        t.waitAndRun(1, () -> observe(t,corner,a,b,strict,leg,ticks+1,previous));
    }
}
