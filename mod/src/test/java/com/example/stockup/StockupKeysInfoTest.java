package com.example.stockup;

import com.example.stockup.core.StockupKeysInfo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 键位口径：默认 Ctrl+G / Ctrl+H、组合键语义、旧值 key.keyboard.5 的迁移。 */
class StockupKeysInfoTest {

    @Test
    @DisplayName("⑦ 默认键位：Ctrl+G 开大图、Ctrl+H 开关 HUD，都在「备货清单」分类下")
    void defaultsAreControlCombos() {
        assertEquals("key.keyboard.g", StockupKeysInfo.DEFAULT_BOARD_KEY);
        assertEquals("key.keyboard.h", StockupKeysInfo.DEFAULT_HUD_KEY);
        assertEquals("Ctrl+G", StockupKeysInfo.boardDisplayName());
        assertEquals("Ctrl+H", StockupKeysInfo.toggleHudDisplayName());
        assertTrue(StockupKeysInfo.REQUIRE_CONTROL, "两个快捷键都是组合键，要按住 Ctrl");

        assertEquals("key.categories.stockup", StockupKeysInfo.CATEGORY_KEY);
        assertEquals("key.stockup.open_board", StockupKeysInfo.BOARD_KEY);
        assertEquals("key.stockup.toggle_hud", StockupKeysInfo.TOGGLE_HUD_KEY);

        // 内部名 → 显示名
        assertEquals("Ctrl+G", StockupKeysInfo.prettyKeyName("key.keyboard.g"));
        assertEquals("Ctrl+H", StockupKeysInfo.prettyKeyName("key.keyboard.h"));
        assertEquals("Ctrl+5", StockupKeysInfo.prettyKeyName("key.keyboard.5"));
        assertEquals("Ctrl+left.control", StockupKeysInfo.prettyKeyName("key.keyboard.left.control"));
        assertEquals("Ctrl+0", StockupKeysInfo.prettyKeyName("key.mouse.0"));
        assertEquals("未绑定", StockupKeysInfo.prettyKeyName(null));
        assertEquals("未绑定", StockupKeysInfo.prettyKeyName("  "));
    }

    @Test
    @DisplayName("⑧ 旧默认值 key.keyboard.5（撞快捷栏第 5 格）→ 迁移成 key.keyboard.h")
    void legacyFiveIsMigrated() {
        assertEquals("key.keyboard.5", StockupKeysInfo.LEGACY_HUD_KEY);

        assertTrue(StockupKeysInfo.needsToggleHudMigration("key.keyboard.5"));
        assertEquals("key.keyboard.h", StockupKeysInfo.migrateToggleHudKey("key.keyboard.5"),
                "按 5 会同时切物品栏 + 开关 HUD，必须迁走");
        assertEquals("Ctrl+H", StockupKeysInfo.prettyKeyName(
                StockupKeysInfo.migrateToggleHudKey("key.keyboard.5")));

        // 玩家自己改过的值不许动
        assertFalse(StockupKeysInfo.needsToggleHudMigration("key.keyboard.k"));
        assertEquals("key.keyboard.k", StockupKeysInfo.migrateToggleHudKey("key.keyboard.k"));
        assertEquals("key.mouse.2", StockupKeysInfo.migrateToggleHudKey("key.mouse.2"));

        // 空值 / null → 默认值
        assertEquals("key.keyboard.h", StockupKeysInfo.migrateToggleHudKey(null));
        assertEquals("key.keyboard.h", StockupKeysInfo.migrateToggleHudKey("   "));
    }

    @Test
    @DisplayName("大图快捷键的迁移：只有空值才补默认，其它原样保留")
    void boardKeyMigration() {
        assertEquals("key.keyboard.g", StockupKeysInfo.migrateBoardKey(null));
        assertEquals("key.keyboard.g", StockupKeysInfo.migrateBoardKey(""));
        assertEquals("key.keyboard.j", StockupKeysInfo.migrateBoardKey("key.keyboard.j"));
        assertFalse(StockupKeysInfo.needsToggleHudMigration("key.keyboard.g"),
                "g 不是旧的坏值，不该触发迁移");
    }
}
