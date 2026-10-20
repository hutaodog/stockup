package com.example.stockup;

import com.example.stockup.core.KeyBindings;
import com.example.stockup.core.KeyCombo;
import com.example.stockup.core.StockupKeysInfo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 1.2.0 ②③：快捷键默认值（Ctrl+F7 / Ctrl+F9 / Ctrl+F10）、组合键字符串解析、
 * 旧默认迁移（含"玩家手动改过就不动"）、配置 {@code keys} 段容错、冲突提示文案。
 */
class KeyBindingsTest {

    private static final StockupKeysInfo.KeyAction BOARD = StockupKeysInfo.KeyAction.BOARD;
    private static final StockupKeysInfo.KeyAction SETTINGS = StockupKeysInfo.KeyAction.SETTINGS;
    private static final StockupKeysInfo.KeyAction HUD = StockupKeysInfo.KeyAction.HUD;

    @Test
    @DisplayName("⑥ 默认值：Ctrl+F7 大图 / Ctrl+F9 设置 / Ctrl+F10 HUD（都不再撞 G、H）")
    void defaultsAreTheNewFreeKeys() {
        assertEquals("ctrl+f7", KeyBindings.defaults().openBoard().format());
        assertEquals("ctrl+f9", KeyBindings.defaults().openSettings().format());
        assertEquals("ctrl+f10", KeyBindings.defaults().toggleHud().format());

        assertEquals("Ctrl+F7", KeyBindings.defaults().of(BOARD).displayName());
        assertEquals("Ctrl+F9", KeyBindings.defaults().of(SETTINGS).displayName());
        assertEquals("Ctrl+F10", KeyBindings.defaults().of(HUD).displayName());

        assertEquals("key.keyboard.f7", StockupKeysInfo.defaultBoardKeyName());
        assertEquals("key.keyboard.f9", StockupKeysInfo.defaultSettingsKeyName());
        assertEquals("key.keyboard.f10", StockupKeysInfo.defaultHudKeyName());

        // 三个翻译键都在，且各不重复
        assertEquals("key.stockup.open_board", BOARD.translationKey());
        assertEquals("key.stockup.open_settings", SETTINGS.translationKey());
        assertEquals("key.stockup.toggle_hud", HUD.translationKey());
        assertEquals("key.categories.stockup", StockupKeysInfo.CATEGORY_KEY);
        assertEquals(3, KeyBindings.defaults().displayNames().size());
    }

    @Test
    @DisplayName("⑦ 组合键字符串解析：ctrl+f7 / alt+x / f8 / 修饰键顺序无关，非法值回 null")
    void comboParsing() {
        KeyCombo ctrlF7 = KeyCombo.parse("ctrl+f7");
        assertNotNull(ctrlF7);
        assertTrue(ctrlF7.ctrl());
        assertFalse(ctrlF7.alt());
        assertFalse(ctrlF7.shift());
        assertEquals("f7", ctrlF7.key());
        assertEquals("ctrl+f7", ctrlF7.format());
        assertEquals("Ctrl+F7", ctrlF7.displayName());

        KeyCombo altX = KeyCombo.parse("ALT + X");
        assertNotNull(altX);
        assertTrue(altX.alt());
        assertFalse(altX.ctrl());
        assertEquals("alt+x", altX.format());
        assertEquals("Alt+X", altX.displayName());

        KeyCombo f8 = KeyCombo.parse("f8");
        assertNotNull(f8);
        assertFalse(f8.ctrl() || f8.alt() || f8.shift());
        assertEquals("f8", f8.format());

        KeyCombo all = KeyCombo.parse("shift+alt+ctrl+k");
        assertNotNull(all);
        assertTrue(all.ctrl() && all.alt() && all.shift());
        assertEquals("ctrl+alt+shift+k", all.format(), "格式化顺序固定：ctrl→alt→shift");
        assertTrue(KeyCombo.parse("control+f7").ctrl(), "control 也认");

        // 非法值一律 null（调用方回默认）
        assertNull(KeyCombo.parse(null));
        assertNull(KeyCombo.parse(""));
        assertNull(KeyCombo.parse("   "));
        assertNull(KeyCombo.parse("ctrl"));
        assertNull(KeyCombo.parse("ctrl+"));
        assertNull(KeyCombo.parse("ctrl++f7"));
        assertNull(KeyCombo.parse("ctrl+f7+x"), "两个键算非法");
        assertNull(KeyCombo.parse("ctrl+ctrl+f7"), "重复修饰键算非法");
        assertNull(KeyCombo.parse("ctrl+中文"), "非字母数字点号算非法");

        // 往返（格式化是规范顺序 ctrl→alt→shift）
        for (String text : new String[] {"ctrl+f7", "alt+x", "f8", "ctrl+shift+semicolon"}) {
            assertEquals(text, KeyCombo.parse(text).format());
        }
        assertEquals("ctrl+shift+semicolon", KeyCombo.parse("shift+ctrl+semicolon").format(),
                "输入顺序无所谓，输出统一按 ctrl→alt→shift");
    }

    @Test
    @DisplayName("⑧ 旧默认自动迁移：g→f7、h→f10、5→f10；玩家手动改过的键保留不动")
    void migrationOfLegacyDefaults() {
        // 1.1.0 的旧默认
        assertEquals("key.keyboard.f7", StockupKeysInfo.migrateKeyName(BOARD, "key.keyboard.g"));
        assertEquals("key.keyboard.f10", StockupKeysInfo.migrateKeyName(HUD, "key.keyboard.h"));
        // 1.0.x 更早的坏默认（撞快捷栏第 5 格）
        assertEquals("key.keyboard.f10", StockupKeysInfo.migrateKeyName(HUD, "key.keyboard.5"));
        // 设置键是 1.2.0 新增的，没有旧值
        assertEquals("key.keyboard.f9", StockupKeysInfo.migrateKeyName(SETTINGS, null));

        assertTrue(StockupKeysInfo.needsMigration(BOARD, "key.keyboard.g"));
        assertTrue(StockupKeysInfo.needsMigration(HUD, "key.keyboard.h"));
        assertFalse(StockupKeysInfo.needsMigration(BOARD, "key.keyboard.f7"));

        // 玩家手动改过的键：原样保留（不许覆盖玩家的选择）
        assertEquals("key.keyboard.j", StockupKeysInfo.migrateKeyName(BOARD, "key.keyboard.j"));
        assertEquals("key.mouse.4", StockupKeysInfo.migrateKeyName(HUD, "key.mouse.4"));
        assertFalse(StockupKeysInfo.needsMigration(BOARD, "key.keyboard.j"));

        String log = StockupKeysInfo.migrationLog(BOARD, "key.keyboard.g");
        assertTrue(log.contains("Ctrl+F7"), log);
        assertTrue(log.contains("迁移"), log);
    }

    @Test
    @DisplayName("配置 keys 段：缺段/缺行/非法值各自回默认，不算损坏")
    void keyBindingsJsonTolerance() {
        assertEquals(KeyBindings.defaults(), KeyBindings.fromJson(null));
        assertEquals(KeyBindings.defaults(), KeyBindings.fromJson(Map.of()));

        KeyBindings custom = KeyBindings.fromJson(Map.of(
                "openBoard", "alt+b",
                "openSettings", "shift+o",
                "toggleHud", "f8"));
        assertEquals("alt+b", custom.openBoard().format());
        assertEquals("shift+o", custom.openSettings().format());
        assertEquals("f8", custom.toggleHud().format());

        // 只有一行 + 两个坏值
        KeyBindings partial = KeyBindings.fromJson(Map.of(
                "openBoard", "ctrl+j",
                "openSettings", "ctrl+",
                "toggleHud", "不合法"));
        assertEquals("ctrl+j", partial.openBoard().format(), "合法值保留");
        assertEquals("ctrl+f9", partial.openSettings().format(), "非法值回默认");
        assertEquals("ctrl+f10", partial.toggleHud().format());

        // toJson 往返
        Map<String, Object> json = custom.toJson();
        assertEquals(3, json.size());
        assertEquals("alt+b", json.get("openBoard"));
        assertEquals("shift+o", json.get("openSettings"));
        assertEquals("f8", json.get("toggleHud"));
        assertEquals(custom, KeyBindings.fromJson(json));

        // with() 只换一个
        KeyBindings changed = custom.with(BOARD, KeyCombo.parse("ctrl+f7"));
        assertEquals("ctrl+f7", changed.openBoard().format());
        assertEquals("shift+o", changed.openSettings().format(), "其它两个不受影响");
    }

    @Test
    @DisplayName("⑤ 冲突提示文案：带上占用者 + 说明组合键前缀无法检测")
    void conflictWarningText() {
        assertEquals("该键已被 key.stockup.toggle_hud 占用（仅字母键可见，组合键前缀无法检测）",
                StockupKeysInfo.conflictWarning("key.stockup.toggle_hud"));
        assertTrue(StockupKeysInfo.conflictWarning(null).contains("其它按键"));
        assertTrue(StockupKeysInfo.conflictWarning("x").startsWith("该键已被 x 占用"));

        // 只有"目标键"相同才算冲突，修饰键前缀无关
        assertTrue(KeyCombo.parse("ctrl+f7").sameKey(KeyCombo.parse("alt+f7")));
        assertFalse(KeyCombo.parse("ctrl+f7").sameKey(KeyCombo.parse("ctrl+f8")));
        assertFalse(KeyCombo.parse("ctrl+f7").sameKey(null));
    }

    @Test
    @DisplayName("ModMenu 可选入口静态存在（不硬依赖 ModMenu）")
    void modMenuEntrypointIsDeclared() throws Exception {
        // 资源在主 source set，测试 classpath 上能直接读到
        try (var in = getClass().getClassLoader().getResourceAsStream("fabric.mod.json")) {
            assertNotNull(in, "fabric.mod.json 必须在测试 classpath 上");
            String json = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(json.contains("\"modmenu\""), "要声明 modmenu 入口点：" + json);
            assertTrue(json.contains("com.example.stockup.client.ModMenuIntegration"),
                    "入口点要指向 ModMenuIntegration");
            // 不允许把 modmenu 写进 depends（可选集成，不能硬依赖）
            int dependsStart = json.indexOf("\"depends\"");
            assertTrue(dependsStart > 0, json);
            int dependsBrace = json.indexOf('{', dependsStart);
            int dependsEnd = json.indexOf('}', dependsBrace);
            String dependsBlock = json.substring(dependsBrace, dependsEnd + 1);
            assertFalse(dependsBlock.contains("\"modmenu\""), "modmenu 不能进 depends：" + dependsBlock);
            assertTrue(dependsBlock.contains("\"fabric-api\""), "fabric-api 仍是硬依赖：" + dependsBlock);
            assertTrue(json.contains("\"suggests\""), "要用 suggests 声明可选依赖：" + json);
        }
        // 源文件也在（编译期若缺 ModMenu 依赖会在这里暴露）
        assertTrue(java.nio.file.Files.isRegularFile(java.nio.file.Path.of(
                        "src/client/java/com/example/stockup/client/ModMenuIntegration.java")),
                "ModMenuIntegration.java 必须存在");
    }
}
