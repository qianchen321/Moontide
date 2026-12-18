package dev.moontide.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.moontide.TideWater;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Reject submerged planting before the item displaces the water, on both client and server. */
@Mixin(BlockItem.class)
abstract class UnderwaterPlantingMixin {
    @ModifyReturnValue(method = "canPlace", at = @At("RETURN"))
    private boolean moontide$keepWater(boolean allowed, ItemPlacementContext context, BlockState plant) {
        if (!allowed || context.getWorld().getRegistryKey() != World.OVERWORLD) return allowed;
        // Don't change placement rules for modded crops or underwater plants.
        if (!plant.isOf(Blocks.SUGAR_CANE) && !plant.isOf(Blocks.CACTUS)
                && !(plant.isIn(BlockTags.CROPS) && Registries.BLOCK.getId(plant.getBlock()).getNamespace().equals("minecraft"))) {
            return true;
        }
        // Test the destination only. Water beside the support is normal for sugar cane.
        var fluid = context.getWorld().getFluidState(context.getBlockPos()).getFluid();
        return fluid != TideWater.FLUID && !Fluids.WATER.matchesType(fluid);
    }
}
