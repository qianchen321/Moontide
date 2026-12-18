package dev.moontide;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

public final class PlantingTest implements FabricGameTest {
    private static void put(ServerWorld world, BlockPos p, BlockState state) {
        world.setBlockState(p, state, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
    }

    // Right-click the top of the support, not the water itself.
    private static boolean plant(TestContext t, BlockPos p, ItemStack stack) {
        var hit = new BlockHitResult(Vec3d.ofBottomCenter(p), Direction.UP, p.down(), false);
        var ctx = new ItemPlacementContext(t.getWorld(), t.createMockPlayer(GameMode.SURVIVAL), Hand.MAIN_HAND, stack, hit);
        t.assertEquals(p, ctx.getBlockPos(), "Placement target");
        return ((BlockItem)stack.getItem()).place(ctx).isAccepted();
    }

    private static void reject(TestContext t, BlockPos p, Item item, Block floor, BlockState water) {
        var w = t.getWorld();
        put(w, p.down(2), Blocks.STONE.getDefaultState());
        put(w, p.down(), floor.getDefaultState());
        put(w, p.down().east(), Blocks.WATER.getDefaultState());
        put(w, p, water);
        var stack = new ItemStack(item);
        t.assertFalse(plant(t, p, stack), "Do not plant " + item + " into " + water + " at Y=" + p.getY());
        t.assertEquals(water, w.getBlockState(p), "Do not remove or convert the water");
        t.assertEquals(1, stack.getCount(), "Rejected placement costs nothing");
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "planting")
    public void caneBelowSeaLevel(TestContext t) {
        var w = t.getWorld();
        var p = t.getAbsolutePos(new BlockPos(1,1,1)).withY(w.getSeaLevel() - 8);
        var water = Blocks.WATER.getDefaultState();
        put(w, p.up(), water);
        reject(t, p, Items.SUGAR_CANE, Blocks.SAND, water);
        put(w, p.up(), Blocks.AIR.getDefaultState());
        reject(t, p, Items.SUGAR_CANE, Blocks.SAND, water.with(net.minecraft.block.FluidBlock.LEVEL, 3));
        var surface = p.withY(w.getSeaLevel() - 1);
        put(w, surface.up(), TideWater.BLOCK.getDefaultState());
        reject(t, surface, Items.SUGAR_CANE, Blocks.SAND, water);
        reject(t, surface.up(), Items.SUGAR_CANE, Blocks.SAND, TideWater.BLOCK.getDefaultState());
        t.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "planting")
    public void submergedFarmland(TestContext t) {
        var p = t.getAbsolutePos(new BlockPos(1,1,1)).withY(t.getWorld().getSeaLevel() - 4);
        var water = Blocks.WATER.getDefaultState();
        reject(t, p, Items.WHEAT_SEEDS, Blocks.FARMLAND, water);
        reject(t, p, Items.CARROT, Blocks.FARMLAND, water);
        reject(t, p, Items.POTATO, Blocks.FARMLAND, water);
        reject(t, p, Items.CACTUS, Blocks.SAND, water);
        put(t.getWorld(), p.down(), Blocks.FARMLAND.getDefaultState());
        put(t.getWorld(), p, Blocks.AIR.getDefaultState());
        t.assertTrue(plant(t, p, new ItemStack(Items.WHEAT_SEEDS)), "Dry farmland still accepts seeds");
        t.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "planting")
    public void shoreAndAquaticPlants(TestContext t) {
        var w = t.getWorld();
        var p = t.getAbsolutePos(new BlockPos(1,1,1)).withY(w.getSeaLevel() - 5);
        put(w, p.down(2), Blocks.STONE.getDefaultState());
        put(w, p.down(), Blocks.SAND.getDefaultState());
        put(w, p.down().east(), Blocks.WATER.getDefaultState());
        put(w, p, Blocks.AIR.getDefaultState());
        t.assertTrue(plant(t, p, new ItemStack(Items.SUGAR_CANE)), "Dry shoreline below sea level");
        put(w, p, Blocks.WATER.getDefaultState());
        t.assertTrue(plant(t, p, new ItemStack(Items.KELP)), "Kelp still grows in water");
        t.complete();
    }
}
