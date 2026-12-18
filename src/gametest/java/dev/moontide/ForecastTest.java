package dev.moontide;

import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.recipe.RecipeType;
import net.minecraft.recipe.input.CraftingRecipeInput;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;

import java.util.List;

public final class ForecastTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void creativeTab(TestContext t) {
        var world = t.getWorld();
        var group = net.minecraft.registry.Registries.ITEM_GROUP.get(MoonTide.ITEM_GROUP_ID);
        t.assertTrue(group != null, "MoonTide has its own creative tab");
        group.updateEntries(new net.minecraft.item.ItemGroup.DisplayContext(world.getEnabledFeatures(), false, world.getRegistryManager()));
        t.assertTrue(group.getIcon().getItem() instanceof TideTables, "Tide Tables tab icon");
        t.assertTrue(group.getDisplayStacks().stream().anyMatch(s -> s.getItem() instanceof TideTables), "Book is visible");
        t.assertTrue(group.getSearchTabStacks().stream().anyMatch(s -> s.getItem() instanceof TideTables), "Book is searchable");
        t.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void survivalRecipeAndPermissions(TestContext t) {
        var w = t.getWorld();
        var recipes = w.getRecipeManager();
        for (boolean reverse : new boolean[]{false, true}) {
            var grid = CraftingRecipeInput.create(2, 2, List.of(
                    new ItemStack(reverse ? Items.BOOK : Items.HEART_OF_THE_SEA), ItemStack.EMPTY,
                    ItemStack.EMPTY, new ItemStack(reverse ? Items.HEART_OF_THE_SEA : Items.BOOK)));
            var recipe = recipes.getFirstMatch(RecipeType.CRAFTING, grid, w).orElseThrow();
            var result = recipe.value().craft(grid, w.getRegistryManager());
            t.assertTrue(result.getItem() instanceof TideTables && result.getCount() == 1, "One reusable tide table");
            t.assertTrue(result.hasGlint() && !result.isOf(Items.ENCHANTED_BOOK), "Glint without enchantments");
        }
        var wrong = CraftingRecipeInput.create(2, 1, List.of(new ItemStack(Items.BOOK), new ItemStack(Items.DRIED_KELP)));
        t.assertFalse(recipes.getFirstMatch(RecipeType.CRAFTING, wrong, w)
                .map(r -> r.id().equals(TideTables.ID)).orElse(false), "Kelp is no substitute for a heart");
        var root = w.getServer().getCommandManager().getDispatcher().getRoot().getChild("moontide");
        var source = w.getServer().getCommandSource();
        t.assertFalse(root.canUse(source.withLevel(0)), "No survival command access");
        t.assertFalse(root.canUse(source.withLevel(1)), "Level one cannot use status or forecast");
        t.assertTrue(root.canUse(source.withLevel(2)) && root.getChild("forecast") != null, "Operator forecast");
        t.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void nextTurnCountdown(TestContext t) {
        var ebb = new TideForecast(0, 8120, 12, true, 20);
        var low = ebb.todayLines().get(9);
        t.assertTrue(low.getString().contains("3:14"), "Show time to the next low, not a format hint");
        var flood = new TideForecast(0, 3000, 8, true, 20);
        var high = flood.todayLines().get(9);
        t.assertTrue(high.getString().contains("2:30"), "Show time to the next high");
        t.assertFalse(((net.minecraft.text.TranslatableTextContent)high.getContent()).getKey().equals(
                ((net.minecraft.text.TranslatableTextContent)low.getContent()).getKey()), "Name the upcoming turn");
        t.assertTrue(new TideForecast(0, 6000, 16, false, 10).todayLines().get(9).getString().contains("10:00"),
                "Use natural turns and server tick rate in fixed mode");
        t.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void forecastTurnsAndNetwork(TestContext t) {
        var f = new TideForecast(7, 18000, 12, true, 20);
        t.assertEquals(6000, f.untilLow(), "Low at dawn");
        t.assertEquals(12000, f.untilHigh(), "Next high, not this one");
        t.assertEquals(16, f.nextHighLevel(), "Next noon uses the full moon");
        var fixed = new TideForecast(0, 3000, 16, false, 20);
        var auto = new TideForecast(0, 3000, 8, true, 20);
        t.assertEquals(8, fixed.naturalLevel(), "Fixed target does not override the lunar prediction");
        t.assertEquals(16, fixed.level(), "Reading the forecast leaves the operator's level intact");
        var manualLines = fixed.todayLines();
        t.assertEquals(auto.todayLines().get(1), manualLines.get(1), "Show the same bracketed moon and tide type");
        t.assertEquals(auto.todayLines().get(6), manualLines.get(6), "Keep the natural high time");
        t.assertEquals(auto.todayLines().get(7), manualLines.get(7), "Keep the natural low time");
        for (boolean automatic : new boolean[]{false, true}) {
            var paused = new TideForecast(0, 3000, 16, automatic, 0);
            t.assertEquals(auto.todayLines().get(1), paused.todayLines().get(1), "Show lunar phase while paused");
            t.assertEquals(8, paused.todayLines().size(), "Show high and low levels without a countdown");
            for (int d = 0; d < 8; d++) t.assertEquals(auto.peakInDays(d), paused.peakInDays(d), "Eight natural peaks");
        }
        for (int i = 0; i < 8; i++) {
            var sample = new TideForecast(i, 3000, 8, true, 20);
            var lines = sample.todayLines();
            var phase = lines.get(1);
            var args = ((net.minecraft.text.TranslatableTextContent)phase.getContent()).getArgs();
            var moon = ((net.minecraft.text.Text)args[0]).getStyle();
            var kind = ((net.minecraft.text.Text)args[1]).getStyle();
            t.assertTrue(phase.getStyle().getColor() == null && moon.getColor() != null, "Only the moon name is colored in brackets");
            t.assertEquals(sample.peakInDays(0) != 8, kind.isBold(), "Bold spring and mid tides only");
            t.assertEquals(sample.peakInDays(0) == 16, kind.getColor() != null, "Light blue spring tides only");
            t.assertTrue(lines.get(6).getString().contains("2:30") && lines.get(7).getString().contains("7:30"), "Time format");
        }
        var buf = new RegistryByteBuf(Unpooled.buffer(), t.getWorld().getRegistryManager());
        try {
            TideForecast.CODEC.encode(buf, f);
            t.assertEquals(f, TideForecast.CODEC.decode(buf), "Book packet round trip");
        } finally { buf.release(); }
        for (int tick : new int[]{0, 1, 5999, 6000, 6001, 11999, 12000, 17999, 18000, 23999}) {
            var day = new TideForecast(0, tick, 0, true, 20);
            t.assertTrue(day.untilLow() > 0 && day.untilLow() <= 12000 && (tick + day.untilLow()) % 12000 == 0, "Low tide");
            t.assertTrue(day.untilHigh() > 0 && day.untilHigh() <= 12000 && (tick + day.untilHigh()) % 12000 == 6000, "High tide");
            t.assertEquals(tick < 18000 ? 16 : 12, day.nextHighLevel(), "Peak across dawn");
        }
        t.complete();
    }
}
