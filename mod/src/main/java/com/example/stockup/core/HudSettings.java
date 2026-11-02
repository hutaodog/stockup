package com.example.stockup.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * HUD 显示设置（1.1.0 设置界面）—— 纯 Java、可单测。
 *
 * <p>持久化在 {@code config/stockup.json} 的 {@code "hud"} 子对象里：
 * <pre>
 * { "visible": true, "opacity": 0.85, "scale": 1.0, "maxRows": 8,
 *   "showBackground": true, "sort": "missingDesc" }
 * </pre>
 *
 * <p><b>容错</b>：旧配置没有 {@code hud} 字段、或者多了不认识的字段、或者类型不对，
 * 都只按默认值补，不算"损坏文件"（不能因此丢掉 baseUrl/token）。
 * <b>clamp</b>：{@code opacity ∈ [0,1]}、{@code scale ∈ [0.5,2.0]}、{@code maxRows ∈ {8,12,16}}。
 */
public record HudSettings(boolean visible, double opacity, double scale, int maxRows,
                          boolean showBackground, SortMode sort, boolean compact,
                          int offsetX, int offsetY) {

    public static final double MIN_OPACITY = 0.0;
    public static final double MAX_OPACITY = 1.0;
    public static final double DEFAULT_OPACITY = 0.85;
    public static final double OPACITY_STEP = 0.05;

    public static final double MIN_SCALE = 0.5;
    public static final double MAX_SCALE = 2.0;
    public static final double DEFAULT_SCALE = 1.0;
    public static final double SCALE_STEP = 0.1;

    /** 允许的"每列行数"（HUD 是 3 列，所以 8/12/16 行 = 24/36/48 项）。 */
    public static final List<Integer> ALLOWED_MAX_ROWS = List.of(8, 12, 16);
    public static final int DEFAULT_MAX_ROWS = 8;
    /** 1.3.0：紧凑模式（行高 18 → 14，字号小一号）。 */
    public static final boolean DEFAULT_COMPACT = false;
    /** 1.3.1：HUD 左上角锚点的默认坐标（GUI 缩放像素）。 */
    public static final int DEFAULT_OFFSET_X = 4;
    public static final int DEFAULT_OFFSET_Y = 4;

    public HudSettings {
        opacity = clamp(opacity, MIN_OPACITY, MAX_OPACITY);
        scale = clamp(scale, MIN_SCALE, MAX_SCALE);
        maxRows = snapMaxRows(maxRows);
        sort = sort == null ? SortMode.MISSING_DESC : sort;
        offsetX = Math.max(0, offsetX);
        offsetY = Math.max(0, offsetY);
    }

    public static HudSettings defaults() {
        return new HudSettings(true, DEFAULT_OPACITY, DEFAULT_SCALE, DEFAULT_MAX_ROWS, true,
                SortMode.MISSING_DESC, DEFAULT_COMPACT, DEFAULT_OFFSET_X, DEFAULT_OFFSET_Y);
    }

    // ------------------------------------------------------------ clamp 工具

    public static double clamp(double value, double min, double max) {
        if (Double.isNaN(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }

    /** 吸附到允许的行数档位（8/12/16），不是合法值就取最近的一档。 */
    public static int snapMaxRows(int rows) {
        int best = ALLOWED_MAX_ROWS.get(0);
        int bestDistance = Integer.MAX_VALUE;
        for (int allowed : ALLOWED_MAX_ROWS) {
            int distance = Math.abs(allowed - rows);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = allowed;
            }
        }
        return best;
    }

    // ------------------------------------------------------------ 改动（不可变）

    public HudSettings withVisible(boolean value) {
        return new HudSettings(value, opacity, scale, maxRows, showBackground, sort, compact, offsetX, offsetY);
    }

    public HudSettings withOpacity(double value) {
        return new HudSettings(visible, value, scale, maxRows, showBackground, sort, compact, offsetX, offsetY);
    }

    /** 透明度 +/- 一档（5%），到头就停住。 */
    public HudSettings stepOpacity(int direction) {
        return withOpacity(round2(opacity + direction * OPACITY_STEP));
    }

    public HudSettings withScale(double value) {
        return new HudSettings(visible, opacity, value, maxRows, showBackground, sort, compact, offsetX, offsetY);
    }

    /** 缩放 +/- 一档（0.1×）。 */
    public HudSettings stepScale(int direction) {
        return withScale(round2(scale + direction * SCALE_STEP));
    }

    public HudSettings withMaxRows(int value) {
        return new HudSettings(visible, opacity, scale, value, showBackground, sort, compact, offsetX, offsetY);
    }

    /** 下一档行数（8 → 12 → 16 → 8）。 */
    public HudSettings nextMaxRows() {
        int index = ALLOWED_MAX_ROWS.indexOf(maxRows);
        int next = ALLOWED_MAX_ROWS.get((index + 1) % ALLOWED_MAX_ROWS.size());
        return withMaxRows(next);
    }

    public HudSettings withShowBackground(boolean value) {
        return new HudSettings(visible, opacity, scale, maxRows, value, sort, compact, offsetX, offsetY);
    }

    public HudSettings withSort(SortMode value) {
        return new HudSettings(visible, opacity, scale, maxRows, showBackground, value, compact, offsetX, offsetY);
    }

    public HudSettings toggleSort() {
        return withSort(sort.next());
    }

    /** 1.3.0：紧凑模式（行高 18 → 14）。 */
    public HudSettings withCompact(boolean value) {
        return new HudSettings(visible, opacity, scale, maxRows, showBackground, sort, value, offsetX, offsetY);
    }

    public HudSettings toggleCompact() {
        return withCompact(!compact);
    }

    /** 紧凑模式下的行高（供渲染/布局直接读）。 */
    public int rowHeight() {
        return HudLayout.rowHeight(compact);
    }

    public int iconSize() {
        return HudLayout.iconSize(compact);
    }

    /** 1.3.1：改位置（不可变）。 */
    public HudSettings withOffset(int x, int y) {
        return new HudSettings(visible, opacity, scale, maxRows, showBackground, sort, compact, x, y);
    }

    /** 重置回默认位置 (4, 4)。 */
    public HudSettings resetOffset() {
        return withOffset(DEFAULT_OFFSET_X, DEFAULT_OFFSET_Y);
    }

    /**
     * 把位置夹到屏幕内（**按缩放后的实际尺寸**算，保证面板完整可见）。
     *
     * @param guiWidth  当前 GUI 宽（{@code GuiGraphicsExtractor.guiWidth()}）
     * @param guiHeight 当前 GUI 高
     * @param panelWidth  已乘缩放的宽
     * @param panelHeight 已乘缩放的高
     */
    public HudSettings clampToScreen(int guiWidth, int guiHeight, int panelWidth, int panelHeight) {
        int maxX = Math.max(0, guiWidth - Math.max(0, panelWidth));
        int maxY = Math.max(0, guiHeight - Math.max(0, panelHeight));
        int x = Math.max(0, Math.min(maxX, offsetX));
        int y = Math.max(0, Math.min(maxY, offsetY));
        return x == offsetX && y == offsetY ? this : withOffset(x, y);
    }

    /** 屏幕/缩放下允许的最大 x（0 表示面板比屏幕还宽）。 */
    public static int maxOffsetX(int guiWidth, int panelWidth) {
        return Math.max(0, guiWidth - Math.max(0, panelWidth));
    }

    public static int maxOffsetY(int guiHeight, int panelHeight) {
        return Math.max(0, guiHeight - Math.max(0, panelHeight));
    }
    // ------------------------------------------------------------ 渲染用

    /** 背景板 alpha（0-255）：opacity 直接乘上去。 */
    public int backgroundAlpha() {
        return toAlpha(opacity);
    }

    /** 文本/前景 alpha：不透明度低的时候文字也一起变淡，但不至于看不见。 */
    public int textAlpha() {
        return toAlpha(Math.max(0.25, opacity));
    }

    public static int toAlpha(double opacity) {
        return (int) Math.round(clamp(opacity, 0.0, 1.0) * 255.0);
    }

    /** 每列行数 × 3 列 = 最多显示多少项。 */
    public int maxVisibleItems() {
        return maxRows * HudModel.COLUMN_COUNT;
    }

    // ------------------------------------------------------------ JSON

    public Map<String, Object> toJson() {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("visible", visible);
        json.put("opacity", round2(opacity));
        json.put("scale", round2(scale));
        json.put("maxRows", maxRows);
        json.put("showBackground", showBackground);
        json.put("sort", sort.jsonValue());
        json.put("compact", compact);
        json.put("offsetX", offsetX);
        json.put("offsetY", offsetY);
        return json;
    }

    /** 宽容读取：缺失/类型不对的字段各自回默认值，认不出的字段忽略。 */
    public static HudSettings fromJson(Map<String, Object> json) {
        if (json == null || json.isEmpty()) {
            return defaults();
        }
        HudSettings base = defaults();
        boolean visible = Json.boolOr(json, "visible", base.visible());
        boolean showBackground = Json.boolOr(json, "showBackground", base.showBackground());
        boolean compact = Json.boolOr(json, "compact", base.compact());
        int offsetX = (int) Json.numLenient(json, "offsetX", base.offsetX());
        int offsetY = (int) Json.numLenient(json, "offsetY", base.offsetY());
        double opacity = numOr(json.get("opacity"), base.opacity());
        double scale = numOr(json.get("scale"), base.scale());
        int maxRows = (int) Json.numLenient(json, "maxRows", base.maxRows());
        SortMode sort = SortMode.fromString(Json.strOrNull(json, "sort"));
        // 构造器里统一 clamp，所以越界值会被夹回来
        return new HudSettings(visible, opacity, scale, maxRows, showBackground, sort, compact, offsetX, offsetY);
    }

    private static double numOr(Object value, double fallback) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value instanceof String s) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    /** 保留两位小数，避免 0.05 累加出 0.8500000000000001 这种脏值。 */
    public static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
