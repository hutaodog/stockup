package com.example.stockup.core;

import java.util.List;
import java.util.function.ToIntFunction;

/**
 * HUD 卡片式面板的纯几何/文案计算（1.3.0，逻辑都在 core，MC 侧只照着画）。
 *
 * <p>尺寸口径（像素，缩放前）：
 * <ul>
 *   <li>列宽按"最长材料名"自适应，夹在 {@value #MIN_COLUMN_WIDTH}–{@value #MAX_COLUMN_WIDTH}，最多 3 列；</li>
 *   <li>行高普通 {@value #ROW_HEIGHT}、紧凑 {@value #ROW_HEIGHT_COMPACT}；行间 1px 分隔线；</li>
 *   <li>面板 = 标题栏 {@value #TITLE_BAR_HEIGHT} + 总体进度条 {@value #PROGRESS_BAR_HEIGHT}
 *       + 内边距 + 列表 + （有超出时）底部「还有 N 项…」一行 + 1px 描边。</li>
 * </ul>
 */
public final class HudLayout {

    private HudLayout() {
    }

    public static final int PAD = 6;
    public static final int BORDER = 1;
    public static final int ICON = 18;
    public static final int ICON_COMPACT = 16;
    public static final int ROW_HEIGHT = 18;
    public static final int ROW_HEIGHT_COMPACT = 14;
    public static final int TITLE_BAR_HEIGHT = 22;
    public static final int PROGRESS_BAR_HEIGHT = 3;
    public static final int SEPARATOR = 1;
    public static final int FOOTER_HEIGHT = 12;
    public static final int MIN_COLUMN_WIDTH = 120;
    public static final int MAX_COLUMN_WIDTH = 156;
    public static final int MAX_COLUMNS = 3;

    /** 行高：紧凑 14，否则 18。 */
    public static int rowHeight(boolean compact) {
        return compact ? ROW_HEIGHT_COMPACT : ROW_HEIGHT;
    }

    /** 物品图标边长：紧凑 16，否则 18（像素对齐，都取偶数）。 */
    public static int iconSize(boolean compact) {
        return compact ? ICON_COMPACT : ICON;
    }

    /**
     * 列宽：按最长材料名的像素宽自适应，夹在 [120, 156]。
     *
     * @param longestNameWidthPx 最长材料名的像素宽（0 表示没有任务）
     */
    public static int columnWidth(int longestNameWidthPx) {
        int chrome = PAD * 2 + ICON + 4 + 44; // 图标 + 间距 + 右侧「缺 z」胶囊/✓
        int wanted = chrome + Math.max(0, longestNameWidthPx);
        return Math.max(MIN_COLUMN_WIDTH, Math.min(MAX_COLUMN_WIDTH, wanted));
    }

    /** 列数：ceil(items / maxRows)，夹在 [1, 3]。 */
    public static int columns(int itemCount, int maxRows) {
        if (itemCount <= 0) {
            return 1;
        }
        int rows = Math.max(1, maxRows);
        int needed = (itemCount + rows - 1) / rows;
        return Math.max(1, Math.min(MAX_COLUMNS, needed));
    }

    /** 每列实际行数：min(maxRows, ceil(items / columns))，至少 1。 */
    public static int rowsPerColumn(int itemCount, int maxRows, int columns) {
        int cols = Math.max(1, Math.min(MAX_COLUMNS, columns));
        if (itemCount <= 0) {
            return 1;
        }
        int needed = (itemCount + cols - 1) / cols;
        return Math.max(1, Math.min(Math.max(1, maxRows), needed));
    }

    /** 面板一共能显示多少项。 */
    public static int visibleItems(int columns, int rowsPerColumn) {
        return Math.max(0, columns) * Math.max(0, rowsPerColumn);
    }

    /** 「还有 N 项…」的 N（不超出就是 0）。 */
    public static int overflow(int itemCount, int visibleItems) {
        return Math.max(0, itemCount - visibleItems);
    }

    /** 面板尺寸算出来的结果。 */
    public record Metrics(int columns, int rowsPerColumn, int columnWidth, int width, int height,
                          int rowHeight, int iconSize, int visibleItems, int overflow, boolean compact) {
    }

    /**
     * 一次算全。
     *
     * @param itemCount          任务条数
     * @param maxRows            每列最多行数（设置里的 8/12/16）
     * @param compact            紧凑模式
     * @param longestNameWidthPx 最长材料名像素宽
     */
    public static Metrics metrics(int itemCount, int maxRows, boolean compact, int longestNameWidthPx) {
        int cols = columns(itemCount, maxRows);
        int rows = rowsPerColumn(itemCount, maxRows, cols);
        int colWidth = columnWidth(longestNameWidthPx);
        int visible = visibleItems(cols, rows);
        int overflow = overflow(itemCount, visible);
        int rowH = rowHeight(compact);
        int listHeight = rows * rowH + Math.max(0, rows - 1) * SEPARATOR;
        int height = TITLE_BAR_HEIGHT + PROGRESS_BAR_HEIGHT + PAD + listHeight
                + (overflow > 0 ? FOOTER_HEIGHT : 0) + PAD + BORDER * 2;
        int width = cols * colWidth + BORDER * 2;
        return new Metrics(cols, rows, colWidth, width, height, rowH, iconSize(compact), visible, overflow, compact);
    }

    // ------------------------------------------------------------ 位置（1.3.1）

    /** 四角把手的边长（像素）。 */
    public static final int HANDLE = 3;

    /** 缩放后的面板宽（像素，屏幕坐标）。 */
    public static int scaledWidth(Metrics m, double scale) {
        return (int) Math.round(m.width() * HudSettings.clamp(scale, HudSettings.MIN_SCALE, HudSettings.MAX_SCALE));
    }

    /** 缩放后的面板高。 */
    public static int scaledHeight(Metrics m, double scale) {
        return (int) Math.round(m.height() * HudSettings.clamp(scale, HudSettings.MIN_SCALE, HudSettings.MAX_SCALE));
    }

    /** 面板左上角的实际绘制坐标（按缩放后的尺寸夹在屏幕内），返回 {@code [x, y]}。 */
    public static int[] position(HudSettings settings, Metrics m, int guiWidth, int guiHeight) {
        HudSettings safe = settings == null ? HudSettings.defaults() : settings;
        int w = scaledWidth(m, safe.scale());
        int h = scaledHeight(m, safe.scale());
        HudSettings clamped = safe.clampToScreen(guiWidth, guiHeight, w, h);
        return new int[] {clamped.offsetX(), clamped.offsetY()};
    }

    /**
     * 拖动换算：起点 + 鼠标位移（都是 GUI 坐标像素），再夹回屏幕内。
     *
     * <p>鼠标位移本身就是 GUI 坐标，1:1 相加即可；缩放影响的是**面板尺寸**（可移动范围），
     * 所以用缩放后的宽高来夹，避免"放大后位置算错"。
     */
    public static int[] dragTo(int startX, int startY, double mouseDx, double mouseDy,
                               Metrics m, double scale, int guiWidth, int guiHeight) {
        int w = scaledWidth(m, scale);
        int h = scaledHeight(m, scale);
        int maxX = HudSettings.maxOffsetX(guiWidth, w);
        int maxY = HudSettings.maxOffsetY(guiHeight, h);
        int x = (int) Math.round(startX + mouseDx);
        int y = (int) Math.round(startY + mouseDy);
        return new int[] {Math.max(0, Math.min(maxX, x)), Math.max(0, Math.min(maxY, y))};
    }

    /** 面板矩形 {@code [x1, y1, x2, y2]}（拖动可见区/命中判定用）。 */
    public static int[] drawArea(HudSettings settings, Metrics m, int guiWidth, int guiHeight) {
        int[] pos = position(settings, m, guiWidth, guiHeight);
        int w = scaledWidth(m, settings.scale());
        int h = scaledHeight(m, settings.scale());
        return new int[] {pos[0], pos[1], pos[0] + w, pos[1] + h};
    }

    /** 鼠标点是否落在面板矩形内。 */
    public static boolean hitTest(double mouseX, double mouseY, int[] area) {
        return area != null && area.length == 4
                && mouseX >= area[0] && mouseX < area[2]
                && mouseY >= area[1] && mouseY < area[3];
    }

    /** 四角把手的位置（左上/右上/左下/右下），每个是把手左上角坐标。 */
    public static int[][] handles(int[] area) {
        int x1 = area[0];
        int y1 = area[1];
        int x2 = area[2];
        int y2 = area[3];
        int half = HANDLE / 2;
        return new int[][] {
                {x1 - half, y1 - half}, {x2 - half, y1 - half},
                {x1 - half, y2 - half}, {x2 - half, y2 - half}
        };
    }

    // ------------------------------------------------------------ 进度

    /** 总体进度（千分比 0..1000，整数，方便纯 Java 断言）。 */
    public static int progressPermille(int completed, int total) {
        if (total <= 0) {
            return 0;
        }
        int done = Math.max(0, Math.min(completed, total));
        return (int) Math.round(done * 1000.0 / total);
    }

    /** 进度条填充宽度（像素）。 */
    public static int progressFillWidth(int barWidth, int completed, int total) {
        if (barWidth <= 0) {
            return 0;
        }
        return (int) Math.round(barWidth * progressPermille(completed, total) / 1000.0);
    }

    /** 标题栏右侧的进度文本：{@code 3/24 完成}。 */
    public static String progressText(int completed, int total) {
        return completed + "/" + total + " 完成";
    }

    // ------------------------------------------------------------ 文本

    /**
     * 超长名截断（像素口径）：放不下就砍到能放下再加省略号。
     *
     * @param measure 文本宽度测量函数（游戏里传 font::width，测试里可以传 {@code s -> s.length() * 6}）
     */
    public static String truncate(String text, int maxWidthPx, ToIntFunction<String> measure) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (measure == null || maxWidthPx <= 0) {
            return text;
        }
        if (measure.applyAsInt(text) <= maxWidthPx) {
            return text;
        }
        String ellipsis = "…";
        int budget = Math.max(0, maxWidthPx - measure.applyAsInt(ellipsis));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            String candidate = sb.toString() + text.charAt(i);
            if (measure.applyAsInt(candidate) > budget) {
                break;
            }
            sb.append(text.charAt(i));
        }
        return sb + ellipsis;
    }

    /** 空态标题。 */
    public static String emptyTitle() {
        return "暂无备货任务";
    }

    /** 空态小字（快捷键取配置里的实际值）。 */
    public static String emptyHint(String boardComboDisplay) {
        String combo = boardComboDisplay == null || boardComboDisplay.isBlank()
                ? "快捷键" : boardComboDisplay;
        return "按 " + combo + " 查看任务大图";
    }

    /** 空态两行。 */
    public static List<String> emptyLines(String boardComboDisplay) {
        return List.of(emptyTitle(), emptyHint(boardComboDisplay));
    }

    /** 底部「还有 N 项…」；不超出返回空串。 */
    public static String overflowText(int overflow) {
        return overflow > 0 ? "还有 " + overflow + " 项…" : "";
    }

    /** 超额小字：{@code +40}；没超额空串。 */
    public static String overageSuffix(long overage) {
        return overage > 0L ? "+" + StackMath.grouped(overage) : "";
    }
}
