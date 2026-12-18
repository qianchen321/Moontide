package dev.moontide;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;

final class TideTables extends Item {
    static final Identifier ID = Identifier.of(MoonTide.MOD_ID, "tide_tables");

    TideTables() { super(new Settings().maxCount(1)); }

    @Override public boolean hasGlint(ItemStack stack) { return true; }

    @Override public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        if (user instanceof ServerPlayerEntity player && !player.getItemCooldownManager().isCoolingDown(this)) {
            var overworld = player.getServerWorld().getServer().getOverworld();
            ServerPlayNetworking.send(player, TideForecast.of(overworld));
            player.getItemCooldownManager().set(this, 5);
        }
        return TypedActionResult.success(user.getStackInHand(hand), world.isClient());
    }
}
