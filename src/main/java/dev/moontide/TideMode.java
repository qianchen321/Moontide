package dev.moontide;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.PersistentState;

final class TideMode extends PersistentState {
    enum Mode { AUTO, HIGH, LOW, FIXED }
    private Mode mode = Mode.AUTO;
    private int fixedDepth;
    // Protect small farms and pools in new worlds. Preserve explicit choices in existing worlds.
    private boolean largeOnly = true;
    boolean largeOnly() { return largeOnly; }
    void setLargeOnly(boolean value) { largeOnly = value; markDirty(); }
    private static final Type<TideMode> TYPE = new Type<>(TideMode::new, (nbt, lookup) -> {
        var state = new TideMode();
        try { state.mode = Mode.valueOf(nbt.getString("mode")); }
        catch (IllegalArgumentException ignored) { /* missing or unknown mode: auto */ }
        state.fixedDepth = Math.clamp(nbt.getInt("depth"), 0, TideWater.STEPS);
        if (nbt.contains("largeOnly")) state.largeOnly = nbt.getBoolean("largeOnly");
        return state;
    }, null);

    static TideMode of(ServerWorld world) { return world.getPersistentStateManager().getOrCreate(TYPE, "moontide"); }
    Mode mode() { return mode; }
    void set(Mode value) { mode = value; markDirty(); }
    void setDepth(int depth) { fixedDepth = Math.clamp(depth, 0, TideWater.STEPS); set(Mode.FIXED); }
    // Vanilla phase 0 is full, 4 is new; both produce spring tides.
    static final int PERIOD = 12000;
    static int peak(int moon) {
        return switch (moon) {
            case 0, 4 -> TideWater.STEPS;
            case 2, 6 -> TideWater.STEPS / 2;
            default -> TideWater.STEPS * 3 / 4;
        };
    }
    static int naturalTarget(int moon, long time) {
        int tick = Math.floorMod(time, PERIOD);
        return (int)Math.round(peak(moon) * 0.5 * (1 - Math.cos(tick * (2 * Math.PI / PERIOD))));
    }
    int target(ServerWorld world) {
        return switch (mode) {
            case LOW -> 0;
            case HIGH -> TideWater.STEPS;
            case FIXED -> fixedDepth;
            case AUTO -> naturalTarget(world.getMoonPhase(), world.getTimeOfDay());
        };
    }
    @Override public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        nbt.putString("mode", mode.name());
        nbt.putInt("depth", fixedDepth);
        nbt.putBoolean("largeOnly",largeOnly);
        return nbt;
    }
}
