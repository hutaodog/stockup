package com.example.stockup;

import com.example.stockup.core.StockupKeysInfo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 键位元数据的小口径（1.2.0 重写：默认改成 F 区、动作从 2 个变 3 个）。
 * 组合键字符串解析/迁移/配置容错的用例在 {@link KeyBindingsTest}。
 */
class StockupKeysInfoTest {

    @Test
    @DisplayName("三个动作的元数据：翻译键 / 标签 / 配置字段名 / 默认组合键")
    void actionMetadata() {
        StockupKeysInfo.KeyAction board = StockupKeysInfo.KeyAction.BOARD;
        StockupKeysInfo.KeyAction settings = StockupKeysInfo.KeyAction.SETTINGS;
        StockupKeysInfo.KeyAction hud = StockupKeysInfo.KeyAction.HUD;

        assertEquals("备货大图", board.label());
        assertEquals("模组设置", settings.label());
        assertEquals("隐藏/显示 HUD", hud.label());

        assertEquals("openBoard", board.jsonKey());
        assertEquals("openSettings", settings.jsonKey());
        assertEquals("toggleHud", hud.jsonKey());

        assertEquals("ctrl+f7", StockupKeysInfo.defaultCombo(board));
        assertEquals("ctrl+f9", StockupKeysInfo.defaultCombo(settings));
        assertEquals("ctrl+f10", StockupKeysInfo.defaultCombo(hud));

        assertEquals(3, StockupKeysInfo.KeyAction.values().length);
    }

    @Test
    @DisplayName("旧默认清单：大图曾用 g；HUD 曾用 h 和 5；设置键是新增的（无旧值）")
    void legacyKeyLists() {
        assertEquals(1, StockupKeysInfo.KeyAction.BOARD.legacyKeyNames().length);
        assertEquals("key.keyboard.g", StockupKeysInfo.KeyAction.BOARD.legacyKeyNames()[0]);
        assertEquals(0, StockupKeysInfo.KeyAction.SETTINGS.legacyKeyNames().length);
        assertEquals(2, StockupKeysInfo.KeyAction.HUD.legacyKeyNames().length);

        // 兼容旧常量（文档/迁移引用）
        assertEquals("key.keyboard.g", StockupKeysInfo.DEFAULT_BOARD_KEY);
        assertEquals("key.keyboard.h", StockupKeysInfo.DEFAULT_HUD_KEY);
        assertEquals("key.keyboard.5", StockupKeysInfo.LEGACY_HUD_KEY);
    }

    @Test
    @DisplayName("键名显示：单字母转大写，left.control 这种多段保持原样，鼠标键加前缀")
    void prettyKeyNames() {
        assertEquals("G", StockupKeysInfo.prettyKeyName("key.keyboard.g"));
        assertEquals("F10", StockupKeysInfo.prettyKeyName("key.keyboard.f10"));
        assertEquals("left.control", StockupKeysInfo.prettyKeyName("key.keyboard.left.control"));
        assertEquals("鼠标0", StockupKeysInfo.prettyKeyName("key.mouse.0"));
        assertEquals("未绑定", StockupKeysInfo.prettyKeyName(null));
        assertEquals("未绑定", StockupKeysInfo.prettyKeyName("  "));
        assertEquals("weird", StockupKeysInfo.prettyKeyName("weird"));
    }

    @Test
    @DisplayName("短 token 与 vanilla 键名的互转")
    void keyNameMapping() {
        assertEquals("key.keyboard.f7", StockupKeysInfo.keyNameOf(
                com.example.stockup.core.KeyCombo.parse("ctrl+f7")));
        assertEquals("key.keyboard.x", StockupKeysInfo.keyNameOf(
                com.example.stockup.core.KeyCombo.parse("alt+x")));
        assertEquals("key.keyboard.", StockupKeysInfo.keyNameOf(null));

        assertEquals("key.keyboard.f7", StockupKeysInfo.defaultBoardKeyName());
        assertEquals("key.keyboard.f9", StockupKeysInfo.defaultSettingsKeyName());
        assertEquals("key.keyboard.f10", StockupKeysInfo.defaultHudKeyName());
    }

    @Test
    @DisplayName("迁移边界：null/空值补默认；非旧默认一律不动")
    void migrationEdges() {
        assertEquals("key.keyboard.f7", StockupKeysInfo.migrateKeyName(StockupKeysInfo.KeyAction.BOARD, null));
        assertEquals("key.keyboard.f7", StockupKeysInfo.migrateKeyName(StockupKeysInfo.KeyAction.BOARD, " "));
        assertEquals("key.keyboard.k", StockupKeysInfo.migrateKeyName(StockupKeysInfo.KeyAction.BOARD,
                "key.keyboard.k"));
        assertFalse(StockupKeysInfo.needsMigration(StockupKeysInfo.KeyAction.BOARD, null));
        assertTrue(StockupKeysInfo.needsMigration(StockupKeysInfo.KeyAction.HUD, "key.keyboard.5"));
        assertTrue(StockupKeysInfo.needsMigration(StockupKeysInfo.KeyAction.HUD, "key.keyboard.h"));
    }
}
