package com.example.stockup.core;

/**
 * 键位口径（纯 Java，可单测）：三个快捷键的翻译键、默认组合键、旧默认迁移、冲突提示文案。
 *
 * <p><b>1.2.0 更正</b>：实测玩家整合的 184 条绑定里 {@code G} 被
 * {@code voice_chat_group / push_to_talk / quickActions / debug.showChunkBorders / punchy} 占用、
 * {@code H} 被 {@code durabilityviewer / hide_icons / debug.showAdvancedTooltips} 占用，
 * 所以 1.1.0 的 {@code Ctrl+G/Ctrl+H} 会同时触发那些模组。新默认改成实测空闲的 F 区：
 * <ul>
 *   <li>{@code Ctrl+F7} —— 备货任务大图</li>
 *   <li>{@code Ctrl+F9} —— 模组设置</li>
 *   <li>{@code Ctrl+F10} —— 隐藏/显示 HUD</li>
 * </ul>
 *
 * <p>vanilla 的 {@code KeyMapping} 只能绑单个键，"Ctrl/Alt/Shift" 前缀由模组运行时判定，
 * 前缀本身存在配置里（{@code keys: {openBoard: "ctrl+f7", ...}}）。
 */
public final class StockupKeysInfo {

    private StockupKeysInfo() {
    }

    public static final String MOD_ID = "stockup";

    /** 「控制 → 按键绑定」里的分类翻译键，lang 里映射成「备货清单」。 */
    public static final String CATEGORY_KEY = "key.categories.stockup";

    /** 三个快捷键动作。 */
    public enum KeyAction {
        BOARD("key.stockup.open_board", "备货大图", "openBoard", KeyCombo.of(true, false, false, "f7"),
                new String[] {"key.keyboard.g"}),
        SETTINGS("key.stockup.open_settings", "模组设置", "openSettings", KeyCombo.of(true, false, false, "f9"),
                new String[] {}),
        HUD("key.stockup.toggle_hud", "隐藏/显示 HUD", "toggleHud", KeyCombo.of(true, false, false, "f10"),
                new String[] {"key.keyboard.h", "key.keyboard.5"});

        private final String translationKey;
        private final String label;
        private final String jsonKey;
        private final KeyCombo defaultCombo;
        private final String[] legacyKeyNames;

        KeyAction(String translationKey, String label, String jsonKey, KeyCombo defaultCombo,
                  String[] legacyKeyNames) {
            this.translationKey = translationKey;
            this.label = label;
            this.jsonKey = jsonKey;
            this.defaultCombo = defaultCombo;
            this.legacyKeyNames = legacyKeyNames;
        }

        public String translationKey() {
            return translationKey;
        }

        public String label() {
            return label;
        }

        /** 配置里 {@code keys} 段用的字段名。 */
        public String jsonKey() {
            return jsonKey;
        }

        public KeyCombo defaultCombo() {
            return defaultCombo;
        }

        /** 1.0.x / 1.1.0 的旧默认按键名（命中就迁移到新默认）。 */
        public String[] legacyKeyNames() {
            return legacyKeyNames.clone();
        }
    }

    /** 大图键的翻译键。 */
    public static final String BOARD_KEY = KeyAction.BOARD.translationKey();
    /** 1.2.0 新增：设置界面键。 */
    public static final String SETTINGS_KEY = KeyAction.SETTINGS.translationKey();
    /** HUD 开关键。 */
    public static final String TOGGLE_HUD_KEY = KeyAction.HUD.translationKey();

    /** 1.1.0 及以前的旧默认（保留给迁移/文档引用）。 */
    public static final String DEFAULT_BOARD_KEY = "key.keyboard.g";
    public static final String DEFAULT_HUD_KEY = "key.keyboard.h";
    public static final String LEGACY_HUD_KEY = "key.keyboard.5";

    /** 新默认（1.2.0）。 */
    public static String defaultBoardKeyName() {
        return keyNameOf(KeyAction.BOARD.defaultCombo());
    }

    public static String defaultSettingsKeyName() {
        return keyNameOf(KeyAction.SETTINGS.defaultCombo());
    }

    public static String defaultHudKeyName() {
        return keyNameOf(KeyAction.HUD.defaultCombo());
    }

    /** 短 token → vanilla 键名（{@code f7} → {@code key.keyboard.f7}）。 */
    public static String keyNameOf(KeyCombo combo) {
        return "key.keyboard." + (combo == null ? "" : combo.key());
    }

    /** 三个快捷键的默认组合键字符串（首次创建 / 缺字段时写进配置）。 */
    public static String defaultCombo(KeyAction action) {
        return action.defaultCombo().format();
    }

    // ------------------------------------------------------------ 迁移

    /**
     * 旧默认自动迁移：当前值是旧默认（如 {@code key.keyboard.g} / {@code key.keyboard.5}）→ 换成新默认；
     * **玩家手动改过的值原样保留**。
     */
    public static String migrateKeyName(KeyAction action, String currentKeyName) {
        if (currentKeyName == null || currentKeyName.isBlank()) {
            return keyNameOf(action.defaultCombo());
        }
        for (String legacy : action.legacyKeyNames()) {
            if (legacy.equals(currentKeyName)) {
                return keyNameOf(action.defaultCombo());
            }
        }
        return currentKeyName;
    }

    /** 是否需要迁移（用于"只记一次日志"）。 */
    public static boolean needsMigration(KeyAction action, String currentKeyName) {
        if (currentKeyName == null) {
            return false;
        }
        for (String legacy : action.legacyKeyNames()) {
            if (legacy.equals(currentKeyName)) {
                return true;
            }
        }
        return false;
    }

    /** 迁移日志文案。 */
    public static String migrationLog(KeyAction action, String currentKeyName) {
        return action.label() + "：检测到旧默认快捷键 " + prettyKeyName(currentKeyName)
                + "（会和整合里其它模组撞车），已自动迁移成 "
                + action.defaultCombo().displayName() + "；可在 模组设置 / 控制 里改";
    }

    // ------------------------------------------------------------ 显示

    /** 把 {@code key.keyboard.g} 转成 {@code G} / {@code key.keyboard.f10} 转成 {@code F10}。 */
    public static String prettyKeyName(String keyName) {
        if (keyName == null || keyName.isBlank()) {
            return "未绑定";
        }
        String prefix = "key.keyboard.";
        if (keyName.startsWith(prefix)) {
            String letter = keyName.substring(prefix.length());
            // left.control / f10 这种：带点的保持原样，其它统一大写（g → G、f10 → F10）
            return letter.indexOf('.') >= 0 ? letter : letter.toUpperCase(java.util.Locale.ROOT);
        }
        if (keyName.startsWith("key.mouse.")) {
            return "鼠标" + keyName.substring("key.mouse.".length());
        }
        return keyName;
    }

    /** 冲突提示（只能比"目标键"本身，修饰键前缀无法枚举）。 */
    public static String conflictWarning(String owner) {
        return "该键已被 " + (owner == null || owner.isBlank() ? "其它按键" : owner)
                + " 占用（仅字母键可见，组合键前缀无法检测）";
    }
}
