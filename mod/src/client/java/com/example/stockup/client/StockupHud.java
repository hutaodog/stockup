package com.example.stockup.client;

import com.example.stockup.core.HudModel;
import com.example.stockup.core.HudSettings;
import com.example.stockup.core.ModSession;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * 左上「我的备货任务」HUD，照 {@code analysis\crops\hud_L.jpg / hud_R.jpg / hud_head3.jpg} 画：
 * 表头「我的备货任务」+ 右上计数器「N 完成 · 总数」；3 列 × {@code maxRows} 行；
 * 每行 = 图标 + 中文名 /「已有 x / y」/ 右侧橙色「缺 z」；
 * 完成行整行绿底 + 左侧绿条，行尾「✓ 已完成」，超额跟暗绿「（超额 N）」，网站没确认跟暗黄「（网页待确认）」。
 *
 * <p>1.1.0：显示/透明度/缩放/行数/背景板都读 {@link HudSettings}（设置界面改）。
 * 缩放锚点固定在左上角，并按屏幕大小自动收紧，保证面板不会跑出屏幕。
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

    private static final int BG = 0x101010;          // 背景（alpha 由设置给）
    private static final int ROW_BG = 0x000000;      // 行底（alpha 减半）
    private static final int ROW_DONE_BG = 0x22A022;
    private static final int BAR_DONE = 0x44E044;
    private static final int TEXT = 0xFFFFFF;
    private static final int TEXT_DIM = 0xB0B0B0;
    private static final int ORANGE = 0xFFA033;
    private static final int GREEN = 0x66FF66;
    /** 「（网页待确认）」：暗黄。 */
    private static final int HINT = 0xE8C24D;
    /** 「（超额 N）」：暗绿。 */
    private static final int OVERAGE = 0x8FD98F;

    private StockupHud() {
    }

    public static void render(GuiGraphicsExtractor g, ModSession session) {
        if (g == null) {
            return;
        }
        HudSettings settings = session == null ? HudSettings.defaults() : session.hudSettings();
        if (!settings.visible()) {
            return; // Ctrl+H 隐藏
        }
        Font font = Minecraft.getInstance().font;
        HudModel hud = session == null ? HudModel.empty() : session.hud();
        List<HudModel.Row> rows = hud.visibleRows(settings.maxVisibleItems());

        int rowsPerColumn = Math.max(1, Math.min(settings.maxRows(),
                rows.isEmpty() ? 1 : (rows.size() + HudModel.COLUMN_COUNT - 1) / HudModel.COLUMN_COUNT));
        int columns = Math.max(1, Math.min(HudModel.COLUMN_COUNT,
                rows.isEmpty() ? 1 : (rows.size() + rowsPerColumn - 1) / rowsPerColumn));
        int panelWidth = columns * COL_WIDTH;
        int panelHeight = HEADER_HEIGHT + rowsPerColumn * ROW_HEIGHT;

        float scale = fitScale(g, settings.scale(), panelWidth, panelHeight);
        int bgAlpha = settings.backgroundAlpha();
        int textAlpha = settings.textAlpha();

        var pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) PANEL_X, (float) PANEL_Y);
        pose.scale(scale, scale);

        // 底板（设置里可以关掉背景板）
        if (settings.showBackground()) {
            g.fill(0, 0, panelWidth, panelHeight, alpha(BG, bgAlpha * 3 / 5));
        }
        g.text(font, HudModel.TITLE, PAD + 2, PAD, alpha(TEXT, textAlpha), true);
        // 已配对标记（/stockup bind 成功后显示）
        if (session != null && session.bound()) {
            g.text(font, "已配对", PAD + 2 + font.width(HudModel.TITLE) + 6, PAD, alpha(GREEN, textAlpha), true);
        }
        String counter = hud.counterText();
        g.text(font, counter, panelWidth - PAD - font.width(counter), PAD,
                alpha(hud.allDone() ? GREEN : TEXT_DIM, textAlpha), true);
        if (settings.showBackground()) {
            g.fill(0, HEADER_HEIGHT - 1, panelWidth, HEADER_HEIGHT, alpha(0xFFFFFF, bgAlpha / 3));
        }

        if (rows.isEmpty()) {
            String hint = session == null ? "等待网页端连接…" : "暂无备货任务（" + session.status() + "）";
            g.text(font, hint, PAD + 2, HEADER_HEIGHT + 6, alpha(TEXT_DIM, textAlpha), true);
            pose.popMatrix();
            return;
        }

        for (int i = 0; i < rows.size(); i++) {
            HudModel.Row row = rows.get(i);
            int col = i / rowsPerColumn;
            int line = i % rowsPerColumn;
            int rx = col * COL_WIDTH;
            int ry = HEADER_HEIGHT + line * ROW_HEIGHT;

            if (settings.showBackground()) {
                g.fill(rx, ry, rx + COL_WIDTH, ry + ROW_HEIGHT,
                        alpha(row.done() ? ROW_DONE_BG : ROW_BG, row.done() ? bgAlpha * 2 / 3 : bgAlpha / 3));
            }
            if (row.done()) {
                g.fill(rx, ry, rx + BAR_WIDTH, ry + ROW_HEIGHT, alpha(BAR_DONE, textAlpha)); // 左侧绿条
            }

            ItemStack icon = McSlots.iconFor(row.materialId());
            if (!icon.isEmpty()) {
                g.item(icon, rx + PAD + BAR_WIDTH + 1, ry + 4);
            }

            int textX = rx + PAD + BAR_WIDTH + ICON + 3;
            g.text(font, row.line1(), textX, ry + 2, alpha(TEXT, textAlpha), true);
            String line2 = row.line2();
            g.text(font, line2, textX, ry + 13, alpha(TEXT_DIM, textAlpha), true);

            int hintX = textX + font.width(line2) + 2;
            if (row.hasOverage()) {
                g.text(font, row.overageHint(), hintX, ry + 13, alpha(OVERAGE, textAlpha), true);
                hintX += font.width(row.overageHint()) + 2;
            }
            if (row.hasConfirmHint()) {
                g.text(font, row.confirmHint(), hintX, ry + 13, alpha(HINT, textAlpha), true);
            }

            String right = row.right();
            g.text(font, right, rx + COL_WIDTH - PAD - font.width(right), ry + 8,
                    alpha(row.done() ? GREEN : ORANGE, textAlpha), true);
        }
        pose.popMatrix();
    }

    /** 把设置的缩放乘到面板上，但保证不超出屏幕（左上角锚点不动）。 */
    static float fitScale(GuiGraphicsExtractor g, double wanted, int panelWidth, int panelHeight) {
        int guiWidth = Math.max(1, g.guiWidth());
        int guiHeight = Math.max(1, g.guiHeight());
        double maxByWidth = (guiWidth - PANEL_X - 2.0) / Math.max(1, panelWidth);
        double maxByHeight = (guiHeight - PANEL_Y - 2.0) / Math.max(1, panelHeight);
        double maxFit = Math.min(maxByWidth, maxByHeight);
        double effective = Math.min(wanted, maxFit);
        return (float) HudSettings.clamp(effective, HudSettings.MIN_SCALE, HudSettings.MAX_SCALE);
    }

    /** 把 0xRRGGBB 的纯色乘上 alpha。 */
    static int alpha(int rgb, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (a << 24) | (rgb & 0x00FFFFFF);
    }

    /** 面板占位尺寸（给检索面板/其它 HUD 让位用）。 */
    public static int panelWidth() {
        return HudModel.COLUMN_COUNT * COL_WIDTH;
    }

    public static int panelHeight() {
        return HEADER_HEIGHT + HudModel.ROWS_PER_COLUMN * ROW_HEIGHT;
    }
}
