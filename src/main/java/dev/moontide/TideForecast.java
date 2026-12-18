package dev.moontide;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.world.GameRules;

import java.util.List;
import java.util.Locale;

import static dev.moontide.TideMode.PERIOD;

/** A snapshot of the Overworld clock, not a measurement of a particular water column. */
public record TideForecast(int moon, int dayTick, int level, boolean automatic, float rate) implements CustomPayload {
    public static final Id<TideForecast> ID = new Id<>(Identifier.of(MoonTide.MOD_ID, "forecast"));
    public static final PacketCodec<RegistryByteBuf, TideForecast> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_INT, TideForecast::moon, PacketCodecs.VAR_INT, TideForecast::dayTick,
            PacketCodecs.VAR_INT, TideForecast::level, PacketCodecs.BOOL, TideForecast::automatic,
            PacketCodecs.FLOAT, TideForecast::rate, TideForecast::new);
    @Override public Id<TideForecast> getId() { return ID; }

    static TideForecast of(ServerWorld world) {
        var mode = TideMode.of(world);
        var clock = world.getServer().getTickManager();
        boolean running = world.getGameRules().getBoolean(GameRules.DO_DAYLIGHT_CYCLE) && !clock.isFrozen();
        return new TideForecast(world.getMoonPhase(), Math.floorMod(world.getTimeOfDay(), 2 * PERIOD),
                mode.target(world), mode.mode() == TideMode.Mode.AUTO, running ? clock.getTickRate() : 0);
    }

    // At the exact turning point, show the next occurrence, never a zero-length countdown.
    int untilLow() { return PERIOD - dayTick % PERIOD; }
    int untilHigh() { return PERIOD - (dayTick + PERIOD / 2) % PERIOD; }
    public int peakInDays(int days) { return TideMode.peak((moon + days) % 8); }
    int nextHighLevel() { return peakInDays((dayTick + untilHigh()) / (2 * PERIOD)); }

    private static MutableText line(String key, Object... args) {
        return Text.translatable("moontide.forecast." + key, args);
    }
    private String duration(int ticks) {
        int seconds = (int)Math.ceil(ticks / (double)rate);
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    // The forecast follows the moon even when the actual target is locked by an operator.
    int naturalLevel() { return TideMode.naturalTarget(moon, dayTick); }

    private Text moonName() {
        int color = switch (moon) {
            case 0 -> 0xD48C08;    // gold
            case 1, 7 -> 0x278442; // green
            case 2, 6 -> 0x305EC1; // blue
            case 3, 5 -> 0x8741A9; // purple
            default -> 0x777777;   // new moon
        };
        return line("moon." + moon).withColor(color);
    }

    private Text phase() {
        int peak = peakInDays(0);
        Text kind = peak == TideWater.STEPS ? line("spring").formatted(Formatting.BOLD).withColor(0x59ACDA)
                : peak == TideWater.STEPS / 2 ? line("neap") : line("mid").formatted(Formatting.BOLD);
        // Only the arguments carry styles; the brackets keep the page's ink color.
        return line("phase", moonName(), kind);
    }

    public List<Text> todayLines() {
        var title = line("title").formatted(Formatting.DARK_BLUE, Formatting.BOLD);
        var fixed = automatic ? Text.empty() : line("fixed", level).formatted(Formatting.BOLD);
        var levelText = automatic ? line("level", level) : line("natural_level", naturalLevel());
        var reference = automatic ? Text.empty() : line("reference").formatted(Formatting.DARK_GRAY);
        if (rate <= 0) {
            // The clock has no ETA, but today's natural extremes are still known.
            return List.of(title, phase(), fixed, levelText, line("paused"), reference,
                    line("high_level", peakInDays(0)), line("low_level"));
        }
        boolean highNext = untilHigh() < untilLow();
        String trend = dayTick % PERIOD == 0 ? "low" : dayTick % PERIOD == PERIOD / 2 ? "high"
                : highNext ? "rising" : "falling";
        String high = duration(untilHigh()), low = duration(untilLow());
        return List.of(title, phase(), fixed, levelText, line(automatic ? "current" : "natural_trend", line(trend)), reference,
                line("next_high", high, nextHighLevel()), line("next_low", low),
                Text.empty(), highNext ? line("until_high", high) : line("until_low", low));
    }

    public Text today() {
        return net.minecraft.text.Texts.join(todayLines(), Text.literal("\n"));
    }
}
