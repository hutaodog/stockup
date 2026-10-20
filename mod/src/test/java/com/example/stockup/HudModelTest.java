package com.example.stockup;

import com.example.stockup.core.Contract;
import com.example.stockup.core.HudModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** HUD「我的备货任务」：缺数口径、排序、完成态文案、计数器。 */
class HudModelTest {

    private static Contract.TaskDto task(String id, String nameZh, long need, long delivered, long confirmed,
                                         boolean done) {
        return new Contract.TaskDto(id, nameZh, need, need / 4, delivered, confirmed,
                need / 1728, (need % 1728) / 64, need % 64, done);
    }

    @Test
    @DisplayName("⑧ 缺数 = need − delivered，delivered ≥ need 时判已完成")
    void missingIsNeedMinusDelivered() {
        HudModel m = HudModel.build(List.of(
                task("minecraft:dirt", "泥土", 12094, 0, 0, false),
                task("minecraft:ice", "冰", 1102, 1102, 1102, false),
                task("minecraft:blue_ice", "蓝冰", 82, 82, 82, false),
                task("minecraft:sand", "沙子", 300, 299, 0, false)));

        HudModel.Row ice = row(m, "minecraft:ice");
        assertTrue(ice.done(), "delivered >= need → 已完成（即使服务端 done=false）");
        assertEquals(0L, ice.missing());
        assertTrue(row(m, "minecraft:blue_ice").done());

        HudModel.Row dirt = row(m, "minecraft:dirt");
        assertFalse(dirt.done());
        assertEquals(12094L, dirt.missing());

        HudModel.Row sand = row(m, "minecraft:sand");
        assertFalse(sand.done());
        assertEquals(1L, sand.missing(), "299/300 还差 1 个，不算完成");

        assertEquals(2, m.completed());
        assertEquals(4, m.total());
    }

    @Test
    @DisplayName("按缺降序，完成项沉底")
    void sortsByMissingDescAndCompletedSink() {
        HudModel m = HudModel.build(List.of(
                task("minecraft:ice", "冰", 1102, 1102, 1102, true),
                task("minecraft:sand", "沙子", 309, 0, 0, false),
                task("minecraft:dirt", "泥土", 12094, 0, 0, false),
                task("minecraft:azalea_leaves", "杜鹃树叶", 11407, 0, 0, false),
                task("minecraft:blue_ice", "蓝冰", 82, 82, 82, true)));

        List<String> order = new ArrayList<>();
        for (HudModel.Row r : m.rows()) {
            order.add(r.materialId());
        }
        assertEquals(List.of("minecraft:dirt", "minecraft:azalea_leaves", "minecraft:sand",
                "minecraft:ice", "minecraft:blue_ice"), order,
                "缺 12094 > 11407 > 309，冰/蓝冰已完成沉底");
        assertEquals(2, m.completed());
    }

    @Test
    @DisplayName("行文案：已有 x / y、缺 z；完成行仍是 已有 x / y、✓ 已完成")
    void rowTextsMatchScreenshots() {
        HudModel m = HudModel.build(List.of(
                task("minecraft:azalea_leaves", "杜鹃树叶", 11407, 292, 0, false),
                task("minecraft:ice", "冰", 1102, 1102, 1102, true)));

        HudModel.Row leaves = row(m, "minecraft:azalea_leaves");
        assertEquals("杜鹃树叶", leaves.line1());
        assertEquals("已有 292 / 11407", leaves.line2());
        assertEquals("缺 11115", leaves.right());

        HudModel.Row ice = row(m, "minecraft:ice");
        assertEquals("已有 1102 / 1102", ice.line2(), "1.0.2：完成行也显示「已有」，不再用 confirmed 当主显示");
        assertEquals("✓ 已完成", ice.right());
        assertTrue(ice.done());
    }

    // ------------------------------------------------------------ 1.0.2 显示口径

    @Test
    @DisplayName("1.0.2-① 完成行显示「已有 314 / 314」，不是「网站已确认 0 / 314」")
    void completedRowShowsDeliveredInsteadOfConfirmed() {
        // 玩家真实场景：认领量 314、入库 314、但"已备"没报 → confirmed 恒为 0
        HudModel m = HudModel.build(List.of(task("minecraft:sand", "沙子", 314, 314, 0, false)));

        HudModel.Row sand = row(m, "minecraft:sand");
        assertTrue(sand.done(), "delivered >= need → 已完成（服务端 done=false 也算）");
        assertEquals("已有 314 / 314", sand.line2(), "完成行第二行必须显示真实的入库量");
        assertFalse(sand.line2().contains("网站已确认"), "不许再出现「网站已确认」当主显示");
        assertEquals("✓ 已完成", sand.right());
    }

    @Test
    @DisplayName("1.0.2-② confirmed=0 且 delivered>=need：只多一个「（网页待确认）」，没有别的怪东西")
    void confirmedZeroOnlyAddsPendingHint() {
        HudModel m = HudModel.build(List.of(task("minecraft:sand", "沙子", 314, 314, 0, false)));
        HudModel.Row sand = row(m, "minecraft:sand");

        assertEquals(HudModel.HINT_PENDING_CONFIRM, sand.confirmHint());
        assertTrue(sand.hasConfirmHint());
        assertEquals("已有 314 / 314", sand.line2());
        assertFalse(sand.line2().contains(HudModel.HINT_PENDING_CONFIRM), "提示是独立小字，不混进第二行");
        assertEquals("✓ 已完成", sand.right());
        assertEquals(0L, sand.missing(), "已完成不缺料");
        assertEquals(1, m.pendingConfirmCount());
    }

    @Test
    @DisplayName("1.0.3-④ delivered > need → 显示真实值与「（超额 N）」，不再按认领量截断")
    void deliveredAboveNeedShowsRealValueAndOverage() {
        // 用户原话："投影只要 60 个，我入库了 100 个……如果我要入库 100 个，投影里也做显示"
        HudModel hundred = HudModel.build(List.of(task("minecraft:sand", "沙子", 60, 100, 0, false)));
        HudModel.Row row100 = row(hundred, "minecraft:sand");
        assertEquals("已有 100 / 60", row100.line2(), "必须显示真实入库量 100，不是截断后的 60");
        assertEquals(0L, row100.missing(), "缺 = max(0, need - delivered) = 0");
        assertTrue(row100.done(), "100 >= 60 → 已完成");
        assertEquals("✓ 已完成", row100.right());
        assertEquals(40L, row100.overage());
        assertEquals("（超额 40）", row100.overageHint());
        assertTrue(row100.hints().contains("（超额 40）"));

        // 576 / 314 同理：显示 576，超额 262（1.0.2 的 clamp 已撤掉）
        HudModel m = HudModel.build(List.of(task("minecraft:sand", "沙子", 314, 576, 0, true)));
        HudModel.Row sand = row(m, "minecraft:sand");
        assertEquals(576L, sand.delivered());
        assertEquals("已有 576 / 314", sand.line2());
        assertTrue(sand.line2().contains("576"), "不许再把 576 藏起来");
        assertEquals(262L, sand.overage());
        assertEquals("（超额 262）", sand.overageHint());
        assertEquals(0L, sand.missing());
        assertTrue(sand.done());

        // 没超额时不显示
        HudModel.Row exact = row(HudModel.build(List.of(task("minecraft:ice", "冰", 82, 82, 82, true))),
                "minecraft:ice");
        assertFalse(exact.hasOverage());
        assertEquals("", exact.overageHint());
        assertEquals("已有 82 / 82", exact.line2());
    }

    @Test
    @DisplayName("1.0.2-④ confirmed >= need → 不显示「（网页待确认）」")
    void noHintWhenConfirmedCoversNeed() {
        HudModel m = HudModel.build(List.of(
                task("minecraft:sand", "沙子", 314, 314, 314, true),
                task("minecraft:ice", "冰", 1102, 1102, 1102, true)));
        HudModel.Row sand = row(m, "minecraft:sand");

        assertFalse(sand.hasConfirmHint(), "网站确认够了就别提示");
        assertEquals("", sand.confirmHint());
        assertEquals("已有 314 / 314", sand.line2());
        assertEquals(0, m.pendingConfirmCount());

        // confirmed 超过 need 也不算"待确认"
        HudModel over = HudModel.build(List.of(task("minecraft:ice", "冰", 82, 82, 100, true)));
        assertFalse(row(over, "minecraft:ice").hasConfirmHint());
    }

    @Test
    @DisplayName("1.0.2 补充：未完成行不加提示；delivered 正常时原样显示")
    void unfinishedRowsHaveNoPendingHint() {
        HudModel m = HudModel.build(List.of(
                task("minecraft:dirt", "泥土", 12094, 0, 0, false),
                task("minecraft:sand", "沙子", 314, 100, 0, false)));

        HudModel.Row dirt = row(m, "minecraft:dirt");
        assertFalse(dirt.hasConfirmHint(), "没完成的行走的是「缺 z」语义，不需要待确认提示");
        assertEquals("已有 0 / 12094", dirt.line2());
        assertEquals("缺 12094", dirt.right());

        HudModel.Row sand = row(m, "minecraft:sand");
        assertFalse(sand.hasConfirmHint());
        assertEquals("已有 100 / 314", sand.line2());
        assertEquals(0, m.pendingConfirmCount());
    }

    @Test
    @DisplayName("1.0.2 补充：进度摘要给 /stockup status 用（保留 confirmed 信息）")
    void progressSummaryKeepsConfirmedInfo() {
        HudModel m = HudModel.build(List.of(
                task("minecraft:sand", "沙子", 314, 314, 0, true),
                task("minecraft:dirt", "泥土", 12094, 0, 0, false)));

        assertEquals(314L, m.deliveredTotal());
        assertEquals(0L, m.confirmedTotal());
        assertEquals(1, m.pendingConfirmCount());
        String summary = m.progressSummary();
        assertTrue(summary.contains("1 完成 / 2 总"), summary);
        assertTrue(summary.contains("314"), summary);
        assertTrue(summary.contains("待网页确认"), summary);

        assertEquals("还没有任务", HudModel.empty().progressSummary());
    }

    @Test
    @DisplayName("表头计数器：N 完成 · 总数（3 列 × 8 行 = 24）")
    void counterTextAndLayout() {
        assertEquals(3, HudModel.COLUMN_COUNT);
        assertEquals(8, HudModel.ROWS_PER_COLUMN);
        assertEquals(24, HudModel.MAX_ROWS);
        assertEquals("我的备货任务", HudModel.TITLE);

        List<Contract.TaskDto> tasks = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            tasks.add(task("minecraft:item_" + i, "物品" + i, 1000 - i, 0, 0, false));
        }
        tasks.set(0, task("minecraft:ice", "冰", 1102, 1102, 1102, true));
        HudModel m = HudModel.build(tasks);

        assertEquals(24, m.total());
        assertEquals(1, m.completed());
        assertEquals("1 完成 · 24", m.counterText());
        assertEquals(24, m.visibleRows().size());
        assertFalse(m.allDone());
    }

    @Test
    @DisplayName("超过 24 项只显示 24 行")
    void panelShowsAtMost24Rows() {
        List<Contract.TaskDto> tasks = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            tasks.add(task("minecraft:item_" + i, "物品" + i, 1000 - i, 0, 0, false));
        }
        HudModel m = HudModel.build(tasks);

        assertEquals(30, m.total());
        assertEquals(24, m.visibleRows().size());
        assertEquals("minecraft:item_0", m.visibleRows().get(0).materialId(), "缺最多的排最前");
    }

    @Test
    @DisplayName("nameZh 缺失时回退英文 id")
    void missingNameZhFallsBackToMaterialId() {
        HudModel m = HudModel.build(List.of(
                task("minecraft:unknown_block", null, 10, 0, 0, false),
                task("minecraft:blank", "   ", 20, 0, 0, false)));

        assertEquals("minecraft:unknown_block", row(m, "minecraft:unknown_block").line1());
        assertEquals("minecraft:blank", row(m, "minecraft:blank").line1());
    }

    @Test
    @DisplayName("空任务表 → 空面板，计数器 0 完成 · 0")
    void emptyTaskList() {
        HudModel m = HudModel.build(List.of());
        assertTrue(m.isEmpty());
        assertEquals("0 完成 · 0", m.counterText());
        assertFalse(m.allDone());
        assertEquals(0, HudModel.build(null).total());
    }

    private static HudModel.Row row(HudModel m, String materialId) {
        for (HudModel.Row r : m.rows()) {
            if (r.materialId().equals(materialId)) {
                return r;
            }
        }
        throw new AssertionError("HUD 里找不到 " + materialId);
    }
}
