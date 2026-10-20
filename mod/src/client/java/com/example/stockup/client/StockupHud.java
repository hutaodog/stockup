package com.example.stockup.client;

import com.example.stockup.core.HudModel;
import com.example.stockup.core.ModSession;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * 左上「我的备货任务」HUD，照 {@code analysis\crops\hud_L.jpg / hud_R.jpg / hud_head3.jpg} 画：
 * 表头「我的备货任务」+ 右上计数器「N 完成 · 总数」；3 列 × 8 行；
 * 每行 = 图标 + 中文名 /「已有 x / y」/ 右侧橙色「缺 z」；
 * 完成行整行绿底 + 左侧绿条，第二行仍是「已有 x / y」+「✓ 已完成」（1.0.2 起不再用 confirmed 当主显示），
 * 若 confirmed &lt; need 再跟一小段暗黄的「（网页待确认）」。
 */
public final class StockupHud {

    private static final int PANEL_X = 4;
    private static final int PANEL_Y = 4;
    private static final int COL_WIDTH = 150;
    private static final int ROW_HEIGHT = 26;
    private static final int HEADER_HEIGHT = 15;
    private static final int PAD = 3;
    private static final int ICON = 16;
    private static final int BAR_WIDTH = 3;

    private static final int BG = 0xB4101010;
    private static final int ROW_BG = 0x66000000;
    private static final int ROW_DONE_BG = 0x8822A022;
    private static final int BAR_DONE = 0xFF44E044;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int TEXT_DIM = 0xFFB0B0B0;
    private static final int ORANGE = 0xFFFFA033;
    private static final int GREEN = 0xFF66FF66;
    /** 「（网页待确认）」小字：暗黄，别抢主文案。 */
    private static final int HINT = 0xCCE8C24D;
    /** 「（超额 N）」小字：暗绿，表示多备了货。 */
    private static final int OVERAGE = 0xCC8FD98F;

    private StockupHud() {
    }

    public static void render(GuiGraphicsExtractor g, ModSession session) {
        if (g == null) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        HudModel hud = session == null ? HudModel.empty() : session.hud();
        List<HudModel.Row> rows = hud.visibleRows();

        int rowsPerColumn = Math.max(1, Math.min(HudModel.ROWS_PER_COLUMN,
                rows.isEmpty() ? 1 : (rows.size() + HudModel.COLUMN_COUNT - 1) / HudModel.COLUMN_COUNT));
        int columns = Math.max(1, Math.min(HudModel.COLUMN_COUNT,
                rows.isEmpty() ? 1 : (rows.size() + rowsPerColumn - 1) / rowsPerColumn));
        int panelWidth = columns * COL_WIDTH;
        int panelHeight = HEADER_HEIGHT + rowsPerColumn * ROW_HEIGHT;

        // 底板 + 表头
        g.fill(PANEL_X, PANEL_Y, PANEL_X + panelWidth, PANEL_Y + panelHeight, BG);
        g.text(font, HudModel.TITLE, PANEL_X + PAD + 2, PANEL_Y + PAD, TEXT, true);
        // 已配对标记（/stockup bind 成功后显示）
        if (session != null && session.bound()) {
            g.text(font, "已配对", PANEL_X + PAD + 2 + font.width(HudModel.TITLE) + 6, PANEL_Y + PAD, GREEN, true);
        }
        String counter = hud.counterText();
        g.text(font, counter, PANEL_X + panelWidth - PAD - font.width(counter), PANEL_Y + PAD,
                hud.allDone() ? GREEN : TEXT_DIM, true);
        g.fill(PANEL_X, PANEL_Y + HEADER_HEIGHT - 1, PANEL_X + panelWidth, PANEL_Y + HEADER_HEIGHT, 0x55FFFFFF);

        if (rows.isEmpty()) {
            String hint = session == null ? "等待网页端连接…" : "暂无备货任务（" + session.status() + "）";
            g.text(font, hint, PANEL_X + PAD + 2, PANEL_Y + HEADER_HEIGHT + 6, TEXT_DIM, true);
            return;
        }

        for (int i = 0; i < rows.size(); i++) {
            HudModel.Row row = rows.get(i);
            int col = i / rowsPerColumn;
            int line = i % rowsPerColumn;
            int rx = PANEL_X + col * COL_WIDTH;
            int ry = PANEL_Y + HEADER_HEIGHT + line * ROW_HEIGHT;

            g.fill(rx, ry, rx + COL_WIDTH, ry + ROW_HEIGHT, row.done() ? ROW_DONE_BG : ROW_BG);
            if (row.done()) {
                g.fill(rx, ry, rx + BAR_WIDTH, ry + ROW_HEIGHT, BAR_DONE); // 左侧绿条
            }

            ItemStack icon = McSlots.iconFor(row.materialId());
            if (!icon.isEmpty()) {
                g.item(icon, rx + PAD + BAR_WIDTH + 1, ry + 4);
            }

            int textX = rx + PAD + BAR_WIDTH + ICON + 3;
            g.text(font, row.line1(), textX, ry + 2, TEXT, true);
            String line2 = row.line2();
            g.text(font, line2, textX, ry + 13, TEXT_DIM, true);
            int hintX = textX + font.width(line2) + 2;
            // 1.0.3：备多了 → 暗绿「（超额 N）」
            if (row.hasOverage()) {
                g.text(font, row.overageHint(), hintX, ry + 13, OVERAGE, true);
                hintX += font.width(row.overageHint()) + 2;
            }
            // 1.0.2：完成行但网站还没确认 → 暗黄「（网页待确认）」
            if (row.hasConfirmHint()) {
                g.text(font, row.confirmHint(), hintX, ry + 13, HINT, true);
            }

            String right = row.right();
            g.text(font, right, rx + COL_WIDTH - PAD - font.width(right), ry + 8,
                    row.done() ? GREEN : ORANGE, true);
        }
    }

    /** 面板占位尺寸（给检索面板/其它 HUD 让位用）。 */
    public static int panelWidth() {
        return HudModel.COLUMN_COUNT * COL_WIDTH;
    }

    public static int panelHeight() {
        return HEADER_HEIGHT + HudModel.ROWS_PER_COLUMN * ROW_HEIGHT;
    }
}
