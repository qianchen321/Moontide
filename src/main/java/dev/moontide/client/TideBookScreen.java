package dev.moontide.client;

import dev.moontide.TideForecast;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.BookScreen;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.List;

/** Vanilla book controls, with fitted text and a ruled outlook on the second page. */
final class TideBookScreen extends BookScreen {
    private static final int[] COLUMNS = {0, 35, 70, MAX_TEXT_WIDTH};
    private static final int TOP = 45, ROW_HEIGHT = 12;
    private static final int RULE = 0xFFAB9676, INK = 0xFF382F24, NAVY = 0xFF244963;
    private final Text hint = label("refresh").formatted(Formatting.ITALIC);
    private final List<Text> lines;
    private final Text[][] rows = new Text[9][];
    private boolean showingTable;

    TideBookScreen(TideForecast forecast) {
        // The almanac remains available even when the server overrides the tide or stops time.
        super(new Contents(List.of(Text.empty(), label(forecast.automatic() ? "outlook" : "natural_outlook")
                .formatted(Formatting.DARK_BLUE, Formatting.BOLD))));
        lines = forecast.todayLines();
        rows[0] = new Text[]{label("date"), label("peak"), label("reach")};
        for (int day = 0; day < 8; day++) {
            int peak = forecast.peakInDays(day);
            rows[day + 1] = new Text[]{day == 0 ? label("today") : label("days", day),
                    label("height", peak), label("blocks", peak - 1)};
        }
    }

    private static MutableText label(String name, Object... args) {
        return Text.translatable("moontide.forecast." + name, args);
    }

    // BookScreen keeps its index private. Route both arrows and keyboard turns through setPage.
    @Override protected void goToNextPage() { setPage(1); }
    @Override protected void goToPreviousPage() { setPage(0); }
    @Override public boolean setPage(int page) {
        boolean changed = super.setPage(page);
        if (changed) showingTable = page > 0;
        return changed;
    }

    @Override public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int left = (width - WIDTH) / 2 + 36;
        if (showingTable) {
            drawTable(context, left);
        } else {
            for (int i = 0; i < lines.size(); i++) {
                drawFitted(context, lines.get(i), left, 32 + i * 11, MAX_TEXT_WIDTH, INK, 1f, false);
            }
            drawFitted(context, hint, left, 143, MAX_TEXT_WIDTH, 0xFF888888, 0.8f, false);
        }
    }

    private void drawTable(DrawContext context, int left) {
        int right = left + MAX_TEXT_WIDTH, bottom = TOP + rows.length * ROW_HEIGHT;
        context.fill(left, TOP, right, TOP + ROW_HEIGHT, 0x30244963);
        context.fill(left, TOP + ROW_HEIGHT, right, TOP + ROW_HEIGHT * 2, 0x18B68123);
        for (int offset : COLUMNS) context.fill(left + offset, TOP, left + offset + 1, bottom, RULE);
        for (int row = 0; row <= rows.length; row++) {
            int y = TOP + row * ROW_HEIGHT;
            context.fill(left, y, right + 1, y + 1, RULE);
        }
        for (int row = 0; row < rows.length; row++) {
            for (int col = 0; col < rows[row].length; col++) {
                int span = COLUMNS[col + 1] - COLUMNS[col];
                drawFitted(context, rows[row][col], left + COLUMNS[col] + 2, TOP + row * ROW_HEIGHT + 2,
                        span - 4, row == 0 ? NAVY : INK, 1f, true);
            }
        }
    }

    private void drawFitted(DrawContext context, Text text, int x, int y, int space, int color, float maxScale, boolean center) {
        int length = textRenderer.getWidth(text);
        if (length == 0) return;
        float scale = Math.min(maxScale, space / (float) length);
        if (center) x += Math.round((space - length * scale) / 2);
        var matrices = context.getMatrices();
        matrices.push();
        matrices.translate(x, y, 0);
        matrices.scale(scale, scale, 1);
        context.drawText(textRenderer, text, 0, 0, color, false);
        matrices.pop();
    }
}
