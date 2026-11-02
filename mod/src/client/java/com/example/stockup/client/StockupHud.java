package com.example.stockup.client;

import com.example.stockup.core.HudLayout;
import com.example.stockup.core.HudModel;
import com.example.stockup.core.HudSettings;
import com.example.stockup.core.ModSession;
import com.example.stockup.core.StockupKeysInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * 左上「我的备货任务」HUD —— 1.3.0 卡片式重做。
 *
 * <p>面板：圆角半透明深色底（{@code #0E1116}，alpha = 设置透明度 × 0.72）+ 1px 白色 12% 描边；
 * 标题栏 = 迷你清单图标 + 标题 + 状态徽标（已配对绿点 / 未配对灰点）+ 右侧 {@code N/M 完成}；
 * 标题栏下方 3px 总体进度条（蓝 {@code #3B82F6} → 绿 {@code #22C55E} 分段渐变）。
 *
 * <p>行：图标 + 名称（带 1px 暗阴影）+ 第二行 {@code 已有 x / y}（灰）+ 右侧琥珀胶囊 {@code 缺 z}
 * （完成行换成绿色 ✓）+ 完成行淡绿底 + 左侧 3px 绿条 + 超额 {@code +N} + 行间 1px 分隔线；
 * 超出显示时底部一行「还有 N 项…」。空态居中两行（第二行的快捷键取配置里的实际值）。
 *
 * <p>所有几何/文案来自纯 Java 的 {@link HudLayout}，这里只负责按数值绘制。
 */
public final class StockupHud {

    private static final int RADIUS = 5;

    private static final int BASE = 0x0E1116;
    private static final int BORDER = 0xFFFFFF;
    private static final int WHITE = 0xFFFFFF;
    private static final int GRAY = 0x9AA6B4;
    private static final int AMBER = 0xF59E0B;
    private static final int AMBER_TEXT = 0xFBBF24;
    private static final int GREEN = 0x22C55E;
    private static final int GREEN_TEXT = 0x4ADE80;
    private static final int BLUE = 0x3B82F6;

    private StockupHud() {
    }

    public static void render(GuiGraphicsExtractor g, ModSession session) {
        if (g == null) {
            return;
        }
        HudSettings settings = session == null ? HudSettings.defaults() : session.hudSettings();
        renderWith(g, session, settings, false);
    }

    /**
     * 按指定设置绘制（1.3.1：拖动位置界面要用"草稿坐标 + 强制可见"来画同一个面板）。
     *
     * @param allowPlaceholder 没有任务数据时画几行占位（位置调整界面用）
     */
    public static void renderWith(GuiGraphicsExtractor g, ModSession session, HudSettings settings,
                                  boolean allowPlaceholder) {
        if (g == null) {
            return;
        }
        HudSettings safe = settings == null ? HudSettings.defaults() : settings;
        if (!safe.visible() && !allowPlaceholder) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        HudModel hud = session == null ? HudModel.empty() : session.hud();
        if (hud.isEmpty() && allowPlaceholder) {
            hud = placeholderModel();
        }

        // 最长材料名宽度 → 列宽自适应
        int longest = 0;
        for (HudModel.Row row : hud.rows()) {
            longest = Math.max(longest, font.width(row.line1()));
        }
        int nameBudget = HudLayout.MAX_COLUMN_WIDTH - (HudLayout.PAD * 2 + HudLayout.ICON + 4 + 44);
        HudLayout.Metrics m = HudLayout.metrics(hud.total(), safe.maxRows(), safe.compact(), longest);
        List<HudModel.Row> rows = hud.visibleRows(m.visibleItems());

        int bgAlpha = (int) Math.round(safe.opacity() * 0.72 * 255.0);
        int textAlpha = (int) Math.round(Math.max(0.35, safe.opacity()) * 255.0);
        int[] origin = HudLayout.position(safe, m, g.guiWidth(), g.guiHeight());
        float scale = fitScale(g, safe.scale(), m.width(), m.height(), origin[0], origin[1]);

        var pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) origin[0], (float) origin[1]);
        pose.scale(scale, scale);

        if (safe.showBackground()) {
            roundedRect(g, 0, 0, m.width(), m.height(), RADIUS, alpha(BASE, bgAlpha));
            border(g, m.width(), m.height(), alpha(BORDER, 30));
        }

        // 标题栏：迷你清单图标 + 标题 + 状态徽标 + 右侧进度
        drawMiniIcon(g, HudLayout.PAD, (HudLayout.TITLE_BAR_HEIGHT - 16) / 2, textAlpha);
        int titleX = HudLayout.PAD + 16 + 4;
        g.text(font, HudModel.TITLE, titleX, (HudLayout.TITLE_BAR_HEIGHT - 8) / 2, alpha(WHITE, textAlpha), true);

        boolean bound = session != null && session.bound();
        int badgeX = titleX + font.width(HudModel.TITLE) + 6;
        g.fill(badgeX, HudLayout.TITLE_BAR_HEIGHT / 2 - 2, badgeX + 4, HudLayout.TITLE_BAR_HEIGHT / 2 + 2,
                bound ? alpha(GREEN, textAlpha) : alpha(GRAY, textAlpha * 2 / 3));
        g.text(font, bound ? "已配对" : "未配对", badgeX + 6, (HudLayout.TITLE_BAR_HEIGHT - 8) / 2,
                alpha(bound ? GREEN_TEXT : GRAY, textAlpha), true);

        String progress = HudLayout.progressText(hud.completed(), hud.total());
        g.text(font, progress, m.width() - HudLayout.PAD - font.width(progress),
                (HudLayout.TITLE_BAR_HEIGHT - 8) / 2, alpha(GRAY, textAlpha), true);

        // 总体进度条（3px，蓝→绿分段渐变）
        int barY = HudLayout.TITLE_BAR_HEIGHT;
        int barW = m.width() - HudLayout.PAD * 2;
        g.fill(HudLayout.PAD, barY, HudLayout.PAD + barW, barY + HudLayout.PROGRESS_BAR_HEIGHT,
                alpha(WHITE, 26));
        int fill = HudLayout.progressFillWidth(barW, hud.completed(), hud.total());
        drawGradient(g, HudLayout.PAD, barY, fill, HudLayout.PROGRESS_BAR_HEIGHT, textAlpha);

        int listTop = HudLayout.TITLE_BAR_HEIGHT + HudLayout.PROGRESS_BAR_HEIGHT + HudLayout.PAD;
        if (rows.isEmpty()) {
            String combo = StockupKeys.displayCombo(StockupKeysInfo.KeyAction.BOARD,
                    session == null ? com.example.stockup.core.KeyBindings.defaults() : session.keyBindings());
            List<String> empty = HudLayout.emptyLines(combo);
            int cy = listTop + HudLayout.rowHeight(settings.compact());
            g.text(font, empty.get(0), (m.width() - font.width(empty.get(0))) / 2, cy,
                    alpha(WHITE, textAlpha), true);
            g.text(font, empty.get(1), (m.width() - font.width(empty.get(1))) / 2,
                    cy + font.lineHeight + 2, alpha(GRAY, textAlpha), true);
            pose.popMatrix();
            return;
        }

        int rowH = m.rowHeight();
        int iconSize = m.iconSize();
        int colWidth = m.columnWidth();
        for (int i = 0; i < rows.size(); i++) {
            HudModel.Row row = rows.get(i);
            int col = i / m.rowsPerColumn();
            int line = i % m.rowsPerColumn();
            int rx = col * colWidth;
            int ry = listTop + line * (rowH + HudLayout.SEPARATOR);

            if (row.done()) {
                g.fill(rx, ry, rx + colWidth, ry + rowH, alpha(GREEN, 36));
                g.fill(rx, ry, rx + 3, ry + rowH, alpha(GREEN, textAlpha));  // 左侧绿条
            }
            if (line > 0) {
                g.fill(rx, ry - 1, rx + colWidth, ry, alpha(WHITE, 20));     // 行间 1px 分隔线
            }

            ItemStack icon = McSlots.iconFor(row.materialId());
            if (!icon.isEmpty()) {
                g.item(icon, rx + HudLayout.PAD, ry + (rowH - iconSize) / 2);
            }
            int textX = rx + HudLayout.PAD + iconSize + 4;
            int nameY = ry + (rowH - (settings.compact() ? 15 : 19)) / 2;
            g.text(font, HudLayout.truncate(row.line1(), nameBudget, font::width), textX, nameY,
                    alpha(WHITE, textAlpha), true);

            String line2 = row.line2();
            String overage = HudLayout.overageSuffix(row.overage());
            String second = overage.isEmpty() ? line2 : line2 + "  " + overage;
            g.text(font, second, textX, nameY + (settings.compact() ? 8 : 10),
                    alpha(GRAY, textAlpha), true);

            // 右侧：未完成 → 琥珀胶囊「缺 z」；完成 → 绿色 ✓
            if (row.done()) {
                String check = "✓";
                g.text(font, check, rx + colWidth - HudLayout.PAD - font.width(check),
                        ry + (rowH - 8) / 2, alpha(GREEN_TEXT, textAlpha), true);
            } else {
                drawCapsule(g, font, rx + colWidth - HudLayout.PAD, ry + (rowH - 11) / 2, row.right(),
                        textAlpha);
            }
        }

        // 底部「还有 N 项…」
        if (m.overflow() > 0) {
            String more = HudLayout.overflowText(m.overflow());
            int footerY = listTop + m.rowsPerColumn() * (rowH + HudLayout.SEPARATOR) + 1;
            g.text(font, more, (m.width() - font.width(more)) / 2, footerY, alpha(GRAY, textAlpha), true);
        }

        pose.popMatrix();
    }

    /** 没有任务数据时给位置调整界面用的 3 行占位。 */
    private static HudModel placeholderModel() {
        java.util.List<com.example.stockup.core.Contract.TaskDto> tasks = java.util.List.of(
                new com.example.stockup.core.Contract.TaskDto("minecraft:dirt", "泥土占位", 12094, 0, 2292, 0,
                        7, 0, 0, false),
                new com.example.stockup.core.Contract.TaskDto("minecraft:stone", "石头占位", 3520, 0, 1280, 0,
                        2, 1, 0, false),
                new com.example.stockup.core.Contract.TaskDto("minecraft:ice", "冰占位", 1102, 0, 1102, 1102,
                        0, 17, 14, true));
        return HudModel.build(tasks);
    }
    /** 右侧琥珀色胶囊：返回文本右对齐，底/字都按 alpha 淡化。 */
    private static void drawCapsule(GuiGraphicsExtractor g, Font font, int rightX, int y, String text,
                                    int textAlpha) {
        int w = font.width(text) + 8;
        int h = 11;
        int x = rightX - w;
        // 用两个叠加的矩形近似圆角胶囊
        g.fill(x + 2, y, x + w - 2, y + h, alpha(AMBER, 56));
        g.fill(x, y + 2, x + w, y + h - 2, alpha(AMBER, 56));
        g.text(font, text, x + 4, y + 2, alpha(AMBER_TEXT, Math.max(textAlpha, 200)), true);
    }

    /** 迷你清单图标（16×16）：深底 + 三条横线 + 一个勾。 */
    private static void drawMiniIcon(GuiGraphicsExtractor g, int x, int y, int textAlpha) {
        g.fill(x, y, x + 16, y + 16, alpha(0x1F2937, textAlpha));
        g.fill(x + 1, y + 1, x + 15, y + 2, alpha(WHITE, textAlpha / 2));
        for (int i = 0; i < 3; i++) {
            int ly = y + 4 + i * 4;
            g.fill(x + 3, ly, x + 13, ly + 1, alpha(WHITE, textAlpha * 3 / 4));
        }
        g.fill(x + 10, y + 9, x + 12, y + 11, alpha(GREEN, textAlpha));
        g.fill(x + 11, y + 11, x + 13, y + 13, alpha(GREEN, textAlpha));
    }

    /** 进度条渐变：蓝 → 绿，按 8 段线性插值（guiGraphics 只有纯色 fill）。 */
    private static void drawGradient(GuiGraphicsExtractor g, int x, int y, int width, int height,
                                     int alpha) {
        if (width <= 0) {
            return;
        }
        int segments = Math.max(1, Math.min(16, width));
        for (int i = 0; i < segments; i++) {
            int sx = x + width * i / segments;
            int ex = x + width * (i + 1) / segments;
            float t = segments == 1 ? 0f : (float) i / (segments - 1);
            g.fill(sx, y, ex, y + height, alpha(lerp(BLUE, GREEN, t), alpha));
        }
    }

    private static int lerp(int from, int to, float t) {
        int r = (int) (((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * t);
        int gg = (int) (((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * t);
        int b = (int) ((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
        return (r << 16) | (gg << 8) | b;
    }

    /** 圆角矩形：两个交叉矩形近似（左右圆角 + 上下圆角）。 */
    private static void roundedRect(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius,
                                    int argb) {
        g.fill(x + radius, y, x + w - radius, y + h, argb);
        g.fill(x, y + radius, x + w, y + h - radius, argb);
    }

    private static void border(GuiGraphicsExtractor g, int w, int h, int argb) {
        g.fill(0, 0, w, 1, argb);
        g.fill(0, h - 1, w, h, argb);
        g.fill(0, 0, 1, h, argb);
        g.fill(w - 1, 0, w, h, argb);
    }

    /** 把设置的缩放乘到面板上，但保证不超出屏幕（左上角锚点不动）。 */
    static float fitScale(GuiGraphicsExtractor g, double wanted, int panelWidth, int panelHeight,
                          int anchorX, int anchorY) {
        int guiWidth = Math.max(1, g.guiWidth());
        int guiHeight = Math.max(1, g.guiHeight());
        double maxByWidth = (guiWidth - anchorX - 2.0) / Math.max(1, panelWidth);
        double maxByHeight = (guiHeight - anchorY - 2.0) / Math.max(1, panelHeight);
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
        return HudLayout.MAX_COLUMN_WIDTH * HudLayout.MAX_COLUMNS;
    }

    public static int panelHeight() {
        return HudLayout.metrics(HudModel.MAX_ROWS, HudSettings.DEFAULT_MAX_ROWS, false, 0).height();
    }
}
