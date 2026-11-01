package com.example.stockup.core;

/**
 * 设置界面的标签页（1.3.0）：顶部四个页签，默认打开「外观」。
 */
public enum SettingsTab {

    APPEARANCE("外观"),
    KEYS("快捷键"),
    CONNECTION("连接与配对"),
    ABOUT("关于");

    private final String label;

    SettingsTab(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 默认页。 */
    public static SettingsTab defaultTab() {
        return APPEARANCE;
    }

    /** 下一个（点页签或按 Tab 循环）。 */
    public SettingsTab next() {
        SettingsTab[] values = values();
        return values[(ordinal() + 1) % values.length];
    }

    /** 上一个。 */
    public SettingsTab previous() {
        SettingsTab[] values = values();
        return values[(ordinal() + values.length - 1) % values.length];
    }

    public static SettingsTab byLabel(String label) {
        if (label != null) {
            for (SettingsTab tab : values()) {
                if (tab.label.equals(label.trim())) {
                    return tab;
                }
            }
        }
        return defaultTab();
    }
}
