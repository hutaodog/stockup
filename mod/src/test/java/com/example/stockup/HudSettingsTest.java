package com.example.stockup;

import com.example.stockup.core.HudSettings;
import com.example.stockup.core.Json;
import com.example.stockup.core.SortMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** HUD 设置：clamp、步进、JSON 容错（旧配置缺字段不能当损坏）。 */
class HudSettingsTest {

    @Test
    @DisplayName("① opacity ∈ [0,1]、scale ∈ [0.5,2.0] 越界被 clamp")
    void opacityAndScaleAreClamped() {
        HudSettings high = new HudSettings(true, 5.0, 9.0, 8, true, SortMode.MISSING_DESC, false, 4, 4);
        assertEquals(1.0, high.opacity(), "透明度上限 100%");
        assertEquals(2.0, high.scale(), "缩放上限 2.0×");

        HudSettings low = new HudSettings(true, -3.0, 0.01, 8, true, SortMode.MISSING_DESC, false, 4, 4);
        assertEquals(0.0, low.opacity(), "透明度下限 0%");
        assertEquals(0.5, low.scale(), "缩放下限 0.5×");

        HudSettings nan = new HudSettings(true, Double.NaN, Double.NaN, 8, true, SortMode.MISSING_DESC, false, 4, 4);
        assertEquals(0.0, nan.opacity(), "NaN 按最小值处理，不许传播");
        assertEquals(0.5, nan.scale());

        assertEquals(HudSettings.MIN_OPACITY, 0.0);
        assertEquals(HudSettings.MAX_OPACITY, 1.0);
        assertEquals(HudSettings.MIN_SCALE, 0.5);
        assertEquals(HudSettings.MAX_SCALE, 2.0);
    }

    @Test
    @DisplayName("① maxRows 只允许 8/12/16，非法值吸附到最近一档")
    void maxRowsIsSnapped() {
        assertEquals(8, new HudSettings(true, 0.8, 1.0, 3, true, SortMode.MISSING_DESC, false, 4, 4).maxRows());
        assertEquals(8, new HudSettings(true, 0.8, 1.0, 9, true, SortMode.MISSING_DESC, false, 4, 4).maxRows());
        assertEquals(12, new HudSettings(true, 0.8, 1.0, 12, true, SortMode.MISSING_DESC, false, 4, 4).maxRows());
        assertEquals(12, new HudSettings(true, 0.8, 1.0, 11, true, SortMode.MISSING_DESC, false, 4, 4).maxRows());
        assertEquals(16, new HudSettings(true, 0.8, 1.0, 99, true, SortMode.MISSING_DESC, false, 4, 4).maxRows());

        HudSettings settings = HudSettings.defaults();
        assertEquals(8, settings.maxRows());
        assertEquals(8 + 4, settings.nextMaxRows().maxRows());
        assertEquals(16, settings.nextMaxRows().nextMaxRows().maxRows());
        assertEquals(8, settings.nextMaxRows().nextMaxRows().nextMaxRows().maxRows(), "16 之后回到 8");
        assertEquals(24, settings.maxVisibleItems(), "3 列 × 8 行");
        assertEquals(48, settings.nextMaxRows().nextMaxRows().maxVisibleItems());
    }

    @Test
    @DisplayName("⑤ 透明度/缩放按 5% / 0.1× 步进，到头停住，不出脏小数")
    void steppingStopsAtBounds() {
        HudSettings settings = HudSettings.defaults();
        assertEquals(0.85, settings.opacity());
        assertEquals(0.9, settings.stepOpacity(1).opacity());
        assertEquals(0.8, settings.stepOpacity(-1).opacity());

        HudSettings full = settings.withOpacity(1.0);
        assertEquals(1.0, full.stepOpacity(1).opacity(), "到 100% 就停住");
        HudSettings empty = settings.withOpacity(0.0);
        assertEquals(0.0, empty.stepOpacity(-1).opacity(), "到 0% 就停住");

        assertEquals(1.1, settings.stepScale(1).scale());
        assertEquals(0.9, settings.stepScale(-1).scale());
        assertEquals(2.0, settings.withScale(2.0).stepScale(1).scale());
        assertEquals(0.5, settings.withScale(0.5).stepScale(-1).scale());

        // 0.05 累加不能出 0.8500000000000001
        HudSettings acc = settings;
        for (int i = 0; i < 3; i++) {
            acc = acc.stepOpacity(1);
        }
        assertEquals(1.0, acc.opacity());
        assertEquals("1.0", String.valueOf(acc.opacity()).replace("1", "1"));
    }

    @Test
    @DisplayName("② JSON 往返：值原样保留；缺字段/多字段/类型不对都容错")
    void jsonRoundTripAndTolerance() {
        HudSettings settings = new HudSettings(false, 0.45, 1.7, 16, false, SortMode.NAME, true, 4, 4);
        Map<String, Object> json = settings.toJson();

        assertEquals(Boolean.FALSE, json.get("visible"));
        assertEquals(0.45, (double) json.get("opacity"), 1e-9);
        assertEquals(16, json.get("maxRows"));
        assertEquals("name", json.get("sort"));

        HudSettings back = HudSettings.fromJson(json);
        assertEquals(settings, back, "往返必须一致");

        // 旧配置：完全没有 hud 子对象 / 空对象 → 默认值
        assertEquals(HudSettings.defaults(), HudSettings.fromJson(null));
        assertEquals(HudSettings.defaults(), HudSettings.fromJson(Map.of()));
        assertTrue(HudSettings.defaults().visible());
        assertTrue(HudSettings.defaults().showBackground());

        // 只有部分字段 + 一堆不认识的字段 → 缺的补默认，多的忽略
        Map<String, Object> partial = new LinkedHashMap<>();
        partial.put("opacity", "0.6");
        partial.put("whatever", "忽略我");
        partial.put("futureField", 123);
        HudSettings tolerant = HudSettings.fromJson(partial);
        assertEquals(0.6, tolerant.opacity(), 1e-9);
        assertEquals(HudSettings.DEFAULT_SCALE, tolerant.scale());
        assertEquals(HudSettings.DEFAULT_MAX_ROWS, tolerant.maxRows());
        assertTrue(tolerant.visible());

        // 越界的存量值也要被 clamp 回来
        Map<String, Object> wild = new LinkedHashMap<>();
        wild.put("opacity", 9);
        wild.put("scale", 0.1);
        wild.put("maxRows", 100);
        HudSettings clamped = HudSettings.fromJson(wild);
        assertEquals(1.0, clamped.opacity());
        assertEquals(0.5, clamped.scale());
        assertEquals(16, clamped.maxRows());

        // sort 写法容错
        assertEquals(SortMode.NAME, HudSettings.fromJson(Map.of("sort", "NAME")).sort());
        assertEquals(SortMode.MISSING_DESC, HudSettings.fromJson(Map.of("sort", "瞎写")).sort());
        assertEquals(SortMode.MISSING_DESC, HudSettings.fromJson(Map.of("sort", 5)).sort());
    }

    @Test
    @DisplayName("渲染用 alpha：opacity 乘到背景与文字上，文字保底 25%")
    void alphaConversion() {
        assertEquals(255, HudSettings.toAlpha(1.0));
        assertEquals(0, HudSettings.toAlpha(0.0));
        assertEquals(217, HudSettings.toAlpha(0.85));
        assertEquals(128, HudSettings.toAlpha(0.5));
        assertEquals(255, HudSettings.toAlpha(3.0), "越界先 clamp");

        assertEquals(217, HudSettings.defaults().backgroundAlpha());
        assertEquals(217, HudSettings.defaults().textAlpha());
        // 透明到 0 时文字仍保底可见
        assertEquals(HudSettings.toAlpha(0.25), HudSettings.defaults().withOpacity(0.0).textAlpha());
    }

    @Test
    @DisplayName("开关与排序切换都是不可变改动")
    void immutableToggles() {
        HudSettings base = HudSettings.defaults();
        assertFalse(base.withVisible(false).visible());
        assertTrue(base.visible(), "原对象不许被改");
        assertFalse(base.withShowBackground(false).showBackground());
        assertEquals(SortMode.NAME, base.toggleSort().sort());
        assertEquals(SortMode.MISSING_DESC, base.toggleSort().toggleSort().sort());
        assertEquals(SortMode.NAME, SortMode.MISSING_DESC.next());
        assertEquals(SortMode.NAME, base.withSort(SortMode.NAME).sort(), "withSort 就是设成那个值");
        assertEquals(SortMode.MISSING_DESC, SortMode.NAME.next());
        assertEquals("missingDesc", SortMode.MISSING_DESC.jsonValue());
        assertEquals("name", SortMode.NAME.jsonValue());
        assertEquals("按缺少量", SortMode.MISSING_DESC.displayName());
    }

    @Test
    @DisplayName("配置文件模板里带 hud 子对象（首次创建就写好默认值）")
    void templateContainsHud() {
        Map<String, Object> template = Json.parseObject(com.example.stockup.core.StockupConfig.templateJson());
        assertTrue(template.containsKey("hud"), template.toString());
        Map<String, Object> hud = Json.asObject(template.get("hud"));
        assertEquals(Boolean.TRUE, hud.get("visible"));
        assertEquals(0.85, ((Number) hud.get("opacity")).doubleValue(), 1e-9);
        assertEquals(1.0, ((Number) hud.get("scale")).doubleValue(), 1e-9);
        assertEquals(8L, hud.get("maxRows"));
        assertEquals("missingDesc", hud.get("sort"));
    }
}
