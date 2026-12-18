package dev.moontide;

import java.util.Optional;
import net.minecraft.block.*;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundEvent;
import net.minecraft.world.WorldAccess;
import net.minecraft.fluid.Fluid;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.IntProperty;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.WorldView;

/** The block ID is the ownership marker. Both ownership and water depth survive save/load. */
public final class TideWater {
    static final int STEPS = 16;
    // depth = target - path distance. At maximum tide the last wet cell must have depth 1.
    static final int REACH = STEPS - 1;
    static final IntProperty DEPTH = IntProperty.of("depth", 1, STEPS);
    public static final Fluid FLUID = new StillTide();
    static final Block BLOCK = new TideBlock(AbstractBlock.Settings.copy(Blocks.WATER).dropsNothing());

    static void register() {
        Identifier id = Identifier.of(MoonTide.MOD_ID, "tidal_water");
        Registry.register(Registries.FLUID, id, FLUID);
        Registry.register(Registries.BLOCK, id, BLOCK);
    }

    public static boolean joinsVanilla(Fluid a, Fluid b) {
        return (a == FLUID && (b == Fluids.WATER || b == Fluids.FLOWING_WATER))
                || (b == FLUID && (a == Fluids.WATER || a == Fluids.FLOWING_WATER));
    }

    private static final class TideBlock extends Block implements FluidDrainable {
        // Use the vanilla bucket interaction (permissions, sound, inventory and statistics).
        // A layer of surface tide or a sloping stream is not a bucketful of standing water.
        @Override public ItemStack tryDrainFluid(PlayerEntity player, WorldAccess world, BlockPos pos, BlockState state) {
            if (!state.isOf(this) || state.get(DEPTH) != STEPS || world.getBlockState(pos) != state) return ItemStack.EMPTY;
            if (!world.setBlockState(pos, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL | Block.REDRAW_ON_MAIN_THREAD))
                return ItemStack.EMPTY;
            return Items.WATER_BUCKET.getDefaultStack();
        }
        @Override public Optional<SoundEvent> getBucketFillSound() {
            return Fluids.WATER.getBucketFillSound();
        }

        TideBlock(Settings settings) {
            super(settings);
            // Only depth belongs in a chunk palette. Path distances live in the in-memory coast mask.
            setDefaultState(getDefaultState().with(DEPTH, STEPS));
        }
        @Override protected void appendProperties(StateManager.Builder<Block, BlockState> b) { b.add(DEPTH); }
        @Override protected FluidState getFluidState(BlockState s) { return FLUID.getDefaultState().with(DEPTH, s.get(DEPTH)); }
        @Override protected BlockRenderType getRenderType(BlockState state) { return BlockRenderType.INVISIBLE; }
        @Override protected VoxelShape getOutlineShape(BlockState s, BlockView w, BlockPos p, ShapeContext c) { return VoxelShapes.empty(); }
    }

    // Not a vanilla source. No scheduled flow or infinite-source conversion, whatever the depth.
    private static final class StillTide extends Fluid {
        private static final float FULL = 8f / 9f;
        private static final VoxelShape[] SHAPES = new VoxelShape[STEPS + 1];
        static {
            for (int i = 1; i <= STEPS; i++) SHAPES[i] = VoxelShapes.cuboid(0, 0, 0, 1, FULL * i / STEPS, 1);
        }
        StillTide() { setDefaultState(getDefaultState().with(DEPTH, STEPS)); }
        @Override protected void appendProperties(StateManager.Builder<Fluid, FluidState> b) { b.add(DEPTH); }
        @Override public Item getBucketItem() { return Items.AIR; }
        @Override protected boolean canBeReplacedWith(FluidState s, BlockView w, BlockPos p, Fluid f, Direction d) { return false; }
        @Override protected Vec3d getVelocity(BlockView w, BlockPos p, FluidState s) { return Vec3d.ZERO; }
        @Override public int getTickRate(WorldView w) { return 0; }
        @Override protected float getBlastResistance() { return 100f; }
        @Override public float getHeight(FluidState s) { return FULL * s.get(DEPTH) / STEPS; }
        @Override public float getHeight(FluidState s, BlockView w, BlockPos p) {
            return w.getFluidState(p.up()).isIn(FluidTags.WATER) ? 1f : getHeight(s);
        }
        @Override protected BlockState toBlockState(FluidState s) { return BLOCK.getDefaultState().with(DEPTH, s.get(DEPTH)); }
        @Override public boolean isStill(FluidState s) { return true; }
        @Override public int getLevel(FluidState s) { return (s.get(DEPTH) + 1) / 2; } // Vanilla's 1..8 interface
        @Override public VoxelShape getShape(FluidState s, BlockView w, BlockPos p) {
            return w.getFluidState(p.up()).isIn(FluidTags.WATER) ? VoxelShapes.fullCube() : SHAPES[s.get(DEPTH)];
        }
    }
    private TideWater() { }
}
