package dev.moontide.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.moontide.TideWater;
import dev.moontide.TideScheduler;
import net.minecraft.block.BlockState;
import net.minecraft.fluid.FluidState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.block.Blocks;
import net.minecraft.world.WorldAccess;
import org.spongepowered.asm.mixin.Unique;
import net.minecraft.fluid.FlowableFluid;
import net.minecraft.fluid.Fluid;
import net.minecraft.fluid.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Bridge only the tide inlet and keep ownership of vanilla sources formed by our water. */
@Mixin(FlowableFluid.class)
abstract class UnderTideMixin {
    @ModifyReturnValue(method = "getUpdatedState", at = @At("RETURN"))
    private FluidState moontide$spill(FluidState next, World world, BlockPos pos, BlockState state) {
        if (!(world instanceof ServerWorld w) || pos.getY() >= w.getSeaLevel()) return next;
        var scheduler = TideScheduler.INSTANCE;
        // The only ongoing supply is where an actual surface wave touches the lip.
        if ((Object)this == Fluids.FLOWING_WATER && pos.getY() == w.getSeaLevel()-1
                && state.getFluidState().isOf(Fluids.FLOWING_WATER) && scheduler.feedsFall(w,pos))
            return Fluids.FLOWING_WATER.getFlowing(8,true);
        // During /low only, don't regenerate a source from two cells being drained.
        if (next.isOf(Fluids.WATER) && scheduler.derivedSource(w,pos) && scheduler.cleaning(w))
            return Fluids.FLOWING_WATER.getFlowing(7,false);
        return next;
    }

    // Observe vanilla source conversion only at the actual fluid write, never when a
    // player places water or when the spread algorithm merely probes an adjacent cell.
    @WrapOperation(method = "onScheduledTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/World;setBlockState(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;I)Z"))
    private boolean moontide$convert(World world, BlockPos p, BlockState next, int flags, Operation<Boolean> write) {
        return moontide$waterWrite(world,p,next,flags,write);
    }

    @WrapOperation(method = "flow", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/WorldAccess;setBlockState(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;I)Z"))
    private boolean moontide$spread(WorldAccess world, BlockPos p, BlockState next, int flags, Operation<Boolean> write) {
        return moontide$waterWrite(world,p,next,flags,write);
    }

    @Unique
    private static boolean moontide$waterWrite(WorldAccess world, BlockPos p, BlockState next, int flags, Operation<Boolean> write) {
        var scheduler = TideScheduler.INSTANCE;
        if (world instanceof ServerWorld w && p.getY() < w.getSeaLevel() && next.isOf(Blocks.WATER)
                && next.getFluidState().isStill() && scheduler.derivedSource(w,p)) {
            return scheduler.generatedSource(w,p,() -> write.call(world,p,next,flags));
        }
        return write.call(world,p,next,flags);
    }

    @WrapOperation(method = "isFluidAboveEqual", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/fluid/Fluid;matchesType(Lnet/minecraft/fluid/Fluid;)Z"))
    private static boolean moontide$fullLowerCell(Fluid below, Fluid above, Operation<Boolean> original) {
        return (above == TideWater.FLUID && (below == Fluids.WATER || below == Fluids.FLOWING_WATER))
                || original.call(below, above);
    }
}
