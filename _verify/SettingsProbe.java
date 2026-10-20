// 独立验收：HudSettings 的 clamp / 持久化模型 + 快捷键默认值与旧值迁移
// 用法: java -cp "<mod.jar>;<本目录>" SettingsProbe
import com.example.stockup.core.HudSettings;
import com.example.stockup.core.SortMode;
import com.example.stockup.core.StockupKeysInfo;

public class SettingsProbe {
    static int pass = 0, fail = 0;

    static void check(String name, boolean ok, String detail) {
        if (ok) { pass++; System.out.println("PASS  " + name + (detail.isEmpty() ? "" : "  :: " + detail)); }
        else { fail++; System.out.println("FAIL  " + name + "  :: " + detail); }
    }

    public static void main(String[] args) {
        // ---------- 1. 透明度越界必须被夹住 ----------
        HudSettings a = new HudSettings(true, 1.5, 1.0, 8, true, SortMode.MISSING_DESC);
        check("透明度 1.5 被夹到 1.0", a.opacity() == 1.0, "opacity=" + a.opacity());
        HudSettings b = new HudSettings(true, -0.3, 1.0, 8, true, SortMode.MISSING_DESC);
        check("透明度 -0.3 被夹到 0.0", b.opacity() == 0.0, "opacity=" + b.opacity());

        // ---------- 2. 缩放越界 ----------
        HudSettings c = new HudSettings(true, 0.85, 5.0, 8, true, SortMode.MISSING_DESC);
        check("缩放 5.0 被夹到 2.0", c.scale() == 2.0, "scale=" + c.scale());
        HudSettings d = new HudSettings(true, 0.85, 0.1, 8, true, SortMode.MISSING_DESC);
        check("缩放 0.1 被夹到 0.5", d.scale() == 0.5, "scale=" + d.scale());

        // ---------- 3. 行数只允许 8/12/16 ----------
        HudSettings e = new HudSettings(true, 0.85, 1.0, 100, true, SortMode.MISSING_DESC);
        check("行数 100 → 近似合法值(8/12/16)", HudSettings.ALLOWED_MAX_ROWS.contains(e.maxRows()), "maxRows=" + e.maxRows());

        // ---------- 4. 默认值 ----------
        HudSettings def = HudSettings.defaults();
        check("默认 opacity=0.85 / scale=1.0 / visible=true",
                def.opacity() == 0.85 && def.scale() == 1.0 && def.visible(), def.toString());

        // ---------- 5. 步进 ----------
        HudSettings f = HudSettings.defaults().stepOpacity(-1);
        check("透明度减一档 = 0.80（5% 步进）", Math.abs(f.opacity() - 0.80) < 1e-9, "opacity=" + f.opacity());
        HudSettings g = HudSettings.defaults().stepOpacity(+1);
        check("透明度加一档 = 0.90", Math.abs(g.opacity() - 0.90) < 1e-9, "opacity=" + g.opacity());

        // ---------- 6. 快捷键默认值 = Ctrl+G / Ctrl+H ----------
        check("大图默认键 = G", "key.keyboard.g".equals(StockupKeysInfo.DEFAULT_BOARD_KEY), StockupKeysInfo.DEFAULT_BOARD_KEY);
        check("HUD 默认键 = H", "key.keyboard.h".equals(StockupKeysInfo.DEFAULT_HUD_KEY), StockupKeysInfo.DEFAULT_HUD_KEY);
        check("要求按住 Ctrl（组合键语义）", StockupKeysInfo.REQUIRE_CONTROL, "REQUIRE_CONTROL=" + StockupKeysInfo.REQUIRE_CONTROL);
        check("大图显示名含 Ctrl", StockupKeysInfo.boardDisplayName().contains("Ctrl"), StockupKeysInfo.boardDisplayName());
        check("HUD 显示名含 Ctrl", StockupKeysInfo.toggleHudDisplayName().contains("Ctrl"), StockupKeysInfo.toggleHudDisplayName());

        // ---------- 7. 旧值迁移（1.0.x 的 5 会撞快捷栏第 5 格） ----------
        check("旧值 key.keyboard.5 迁移成 H",
                "key.keyboard.h".equals(StockupKeysInfo.migrateToggleHudKey("key.keyboard.5")),
                StockupKeysInfo.migrateToggleHudKey("key.keyboard.5"));
        check("玩家自定义键不被迁移",
                "key.keyboard.k".equals(StockupKeysInfo.migrateToggleHudKey("key.keyboard.k")),
                StockupKeysInfo.migrateToggleHudKey("key.keyboard.k"));
        check("空值/null 迁移成默认 H",
                StockupKeysInfo.migrateToggleHudKey(null).equals("key.keyboard.h"),
                String.valueOf(StockupKeysInfo.migrateToggleHudKey(null)));

        System.out.println("\n===== 设置/键位验收：" + pass + " 通过 / " + fail + " 失败 =====");
        System.exit(fail == 0 ? 0 : 1);
    }
}
