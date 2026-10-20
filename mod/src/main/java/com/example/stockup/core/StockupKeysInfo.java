package com.example.stockup.core;

/**
 * 键位口径（纯 Java，可单测）：快捷键的翻译键、默认按键、组合键语义、以及旧配置的迁移规则。
 *
 * <p><b>为什么默认是"Ctrl+字母"</b>：用户整合包 183 条绑定的实测结论是
 * 「所有 {@code Ctrl+字母} 组合都空闲」。vanilla 的 {@code KeyMapping} 只能绑单个键，
 * 所以"Ctrl+"这半截由模组在运行时判定（{@link #requiresControl()}），
 * 按键名字的翻译文案里写明「（Ctrl+G）」，玩家在「控制 → 备货清单」里看到的就是组合键。
 *
 * <p><b>迁移</b>：1.0.x 的 {@code key.stockup.toggle_hud} 默认值是 {@code key.keyboard.5}，
 * 会和快捷栏第 5 格撞车（编辑器实测：按 5 会同时切物品栏 + 开关 HUD）。
 * 启动时若发现玩家选项里还存着 {@code key.keyboard.5}，自动改成 {@code key.keyboard.h} 并写回。
 */
public final class StockupKeysInfo {

    private StockupKeysInfo() {
    }

    public static final String MOD_ID = "stockup";

    /** 「控制 → 按键绑定」里的分类翻译键，lang 里映射成「备货清单」。 */
    public static final String CATEGORY_KEY = "key.categories.stockup";
    /** 打开/关闭「备货任务大图」。 */
    public static final String BOARD_KEY = "key.stockup.open_board";
    /** 隐藏/显示 HUD。 */
    public static final String TOGGLE_HUD_KEY = "key.stockup.toggle_hud";

    /** 默认组合键：Ctrl+G / Ctrl+H（这里存的是"那半截字母键"）。 */
    public static final String DEFAULT_BOARD_KEY = "key.keyboard.g";
    public static final String DEFAULT_HUD_KEY = "key.keyboard.h";

    /** 1.0.x 的错误默认值：撞快捷栏第 5 格。 */
    public static final String LEGACY_HUD_KEY = "key.keyboard.5";

    /** 两个快捷键都要求按住 Ctrl（组合键语义）。 */
    public static final boolean REQUIRE_CONTROL = true;

    /** 打开大图的显示名（给 lang 用，也方便日志/测试）。 */
    public static String boardDisplayName() {
        return "Ctrl+G";
    }

    /** HUD 开关的显示名。 */
    public static String toggleHudDisplayName() {
        return "Ctrl+H";
    }

    /**
     * 把 {@code key.keyboard.g} 这种内部名转成 {@code Ctrl+G} 这种显示名。
     * 认不出就给原样返回（至少不会崩）。
     */
    public static String prettyKeyName(String keyName) {
        if (keyName == null || keyName.isBlank()) {
            return "未绑定";
        }
        String prefix = "key.keyboard.";
        if (keyName.startsWith(prefix)) {
            String letter = keyName.substring(prefix.length());
            // 单字符（g / h / 5）转大写好看；left.control 这种多段名保持原样
            return "Ctrl+" + (letter.length() == 1 ? letter.toUpperCase(java.util.Locale.ROOT) : letter);
        }
        if (keyName.startsWith("key.mouse.")) {
            return "Ctrl+" + keyName.substring("key.mouse.".length());
        }
        return keyName;
    }

    /**
     * 旧配置迁移：HUD 开关若是历史默认值 {@code key.keyboard.5}（会撞快捷栏第 5 格），
     * 改成 {@code key.keyboard.h}。其它值原样保留（玩家自己改过就别动）。
     *
     * @param currentKeyName 玩家选项里当前的按键名，可为 null
     * @return 迁移后的按键名
     */
    public static String migrateToggleHudKey(String currentKeyName) {
        if (currentKeyName == null || currentKeyName.isBlank()) {
            return DEFAULT_HUD_KEY;
        }
        return LEGACY_HUD_KEY.equals(currentKeyName) ? DEFAULT_HUD_KEY : currentKeyName;
    }

    /** 是否需要迁移（用于"只记一次日志"）。 */
    public static boolean needsToggleHudMigration(String currentKeyName) {
        return LEGACY_HUD_KEY.equals(currentKeyName);
    }

    /** 大图快捷键的迁移（1.0.x 没有这个键，所以只处理空值）。 */
    public static String migrateBoardKey(String currentKeyName) {
        if (currentKeyName == null || currentKeyName.isBlank()) {
            return DEFAULT_BOARD_KEY;
        }
        return currentKeyName;
    }
}
