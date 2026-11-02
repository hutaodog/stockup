package com.example.stockup.core;

/**
 * 拖动 HUD 位置时的纯状态（1.3.1）：记着"打开前在哪"，拖动只改草稿，
 * {@link #cancel()} 能原样还原，{@link #commit()} 才生成新设置。界面只管调用与绘制。
 */
public final class HudPositionDraft {

    private final int originalX;
    private final int originalY;
    private final int panelWidth;
    private final int panelHeight;
    private final int guiWidth;
    private final int guiHeight;

    private int x;
    private int y;

    /**
     * @param settings    打开前的设置（含缩放，用来算夹取范围）
     * @param guiWidth    当前 GUI 宽
     * @param guiHeight   当前 GUI 高
     * @param panelWidth  缩放后的面板宽
     * @param panelHeight 缩放后的面板高
     */
    public HudPositionDraft(HudSettings settings, int guiWidth, int guiHeight, int panelWidth, int panelHeight) {
        HudSettings safe = settings == null ? HudSettings.defaults() : settings;
        this.guiWidth = guiWidth;
        this.guiHeight = guiHeight;
        this.panelWidth = panelWidth;
        this.panelHeight = panelHeight;
        HudSettings clamped = safe.clampToScreen(guiWidth, guiHeight, panelWidth, panelHeight);
        this.originalX = clamped.offsetX();
        this.originalY = clamped.offsetY();
        this.x = originalX;
        this.y = originalY;
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int originalX() {
        return originalX;
    }

    public int originalY() {
        return originalY;
    }

    public int maxX() {
        return HudSettings.maxOffsetX(guiWidth, panelWidth);
    }

    public int maxY() {
        return HudSettings.maxOffsetY(guiHeight, panelHeight);
    }

    /** 按鼠标位移移动（GUI 坐标像素），自动夹在屏幕内。 */
    public void moveBy(double mouseDx, double mouseDy) {
        moveTo((int) Math.round(x + mouseDx), (int) Math.round(y + mouseDy));
    }

    /** 直接移到某点，自动夹在屏幕内。 */
    public void moveTo(int newX, int newY) {
        this.x = Math.max(0, Math.min(maxX(), newX));
        this.y = Math.max(0, Math.min(maxY(), newY));
    }

    /** 「重置默认」：回到 (4,4)（仍受夹取）。 */
    public void resetToDefault() {
        moveTo(HudSettings.DEFAULT_OFFSET_X, HudSettings.DEFAULT_OFFSET_Y);
    }

    /** 是否被改过（界面用来判断要不要启用「确认」）。 */
    public boolean isDirty() {
        return x != originalX || y != originalY;
    }

    /** 「取消」：坐标还原到打开前。 */
    public int[] cancel() {
        this.x = originalX;
        this.y = originalY;
        return new int[] {x, y};
    }

    /** 「确认」：把草稿坐标写进设置。 */
    public HudSettings commit(HudSettings base) {
        HudSettings safe = base == null ? HudSettings.defaults() : base;
        return safe.withOffset(x, y);
    }
}
