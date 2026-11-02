package com.example.stockup;

import com.example.stockup.core.HudLayout;
import com.example.stockup.core.HudPositionDraft;
import com.example.stockup.core.HudSettings;
import com.example.stockup.core.Json;
import com.example.stockup.core.StockupConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 1.3.1 可拖拽 HUD 位置：默认值、夹取、缩放换算、草稿状态、persistence。 */
class HudPositionTest {

    private static final int GUI_W = 320;
    private static final int GUI_H = 240;

    /** 24 条 / 8 行 / 非紧凑：120 列宽 × 3 列 = 362 宽，190 高（见 HudLayoutTest）。 */
    private static HudLayout.Metrics metrics() {
        return HudLayout.metrics(24, 8, false, 0);
    }

    @Test
    @DisplayName("① 默认位置 (4,4)")
    void defaultOffset() {
        HudSettings s = HudSettings.defaults();
        assertEquals(4, s.offsetX());
        assertEquals(4, s.offsetY());
        assertEquals(4, HudSettings.DEFAULT_OFFSET_X);
        assertEquals(4, HudSettings.DEFAULT_OFFSET_Y);

        // 正常大小的窗口：默认位置原样可用
        int[] pos = HudLayout.position(s, metrics(), 1000, 800);
        assertEquals(4, pos[0]);
        assertEquals(4, pos[1]);

        // 小窗口（面板比屏幕宽）：x 会被夹到 0，但仍完全可见
        int[] tiny = HudLayout.position(s, metrics(), GUI_W, GUI_H);
        assertEquals(0, tiny[0]);
        assertEquals(4, tiny[1]);
    }

    @Test
    @DisplayName("② offset 持久化往返（写回配置再读回来一样）")
    void offsetsPersistThroughFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(StockupConfig.FILE_NAME);
        StockupConfig.Resolved cfg = StockupConfig.load(file, Map.of(), null);
        assertEquals(4, cfg.hudOrDefault().offsetX());

        HudSettings moved = cfg.hudOrDefault().withOffset(120, 77);
        assertTrue(cfg.withHud(moved).save());

        StockupConfig.Resolved reloaded = StockupConfig.load(file, Map.of(), null);
        assertEquals(120, reloaded.hudOrDefault().offsetX());
        assertEquals(77, reloaded.hudOrDefault().offsetY());

        Map<String, Object> raw = Json.parseObject(Files.readString(file, StandardCharsets.UTF_8));
        Map<String, Object> hud = Json.asObject(raw.get("hud"));
        assertEquals(120L, hud.get("offsetX"));
        assertEquals(77L, hud.get("offsetY"));
    }

    @Test
    @DisplayName("⑧ 旧配置缺 offsetX/offsetY → 补默认 (4,4)，不算损坏")
    void legacyConfigWithoutOffsets(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("old.json");
        Files.writeString(file, "{\"baseUrl\":\"http://x:1\",\"hud\":{\"opacity\":0.5}}",
                StandardCharsets.UTF_8);

        StockupConfig.Resolved cfg = StockupConfig.load(file, Map.of(), null);

        assertFalse(cfg.fileCorrupted());
        assertEquals(4, cfg.hudOrDefault().offsetX(), "缺字段补默认");
        assertEquals(4, cfg.hudOrDefault().offsetY());
        assertEquals(0.5, cfg.hudOrDefault().opacity(), 1e-9, "其它字段照旧");

        // 显式越界的存量值也会被夹到非负
        Files.writeString(file, "{\"hud\":{\"offsetX\":-50,\"offsetY\":-9}}", StandardCharsets.UTF_8);
        StockupConfig.Resolved negative = StockupConfig.load(file, Map.of(), null);
        assertEquals(0, negative.hudOrDefault().offsetX());
        assertEquals(0, negative.hudOrDefault().offsetY());
    }

    @Test
    @DisplayName("③ 越界 clamp：负数 / 超出屏幕")
    void clampOutOfScreen() {
        HudLayout.Metrics m = metrics();
        // 面板 362×190 > 320×240 屏幕 → 可用范围 0
        assertEquals(0, HudSettings.maxOffsetX(GUI_W, HudLayout.scaledWidth(m, 1.0)));
        assertEquals(50, HudSettings.maxOffsetY(GUI_H, 190));

        HudSettings tooBig = HudSettings.defaults().withOffset(999, 999);
        int[] pos = HudLayout.position(tooBig, m, GUI_W, GUI_H);
        assertEquals(0, pos[0], "面板比屏幕还宽 → x 只能 0");
        assertEquals(50, pos[1], "y 夹到 240-190=50");

        // 屏幕够大时按右/下边界夹
        int bigW = 1000;
        int bigH = 800;
        HudSettings far = HudSettings.defaults().withOffset(9999, 9999);
        int[] clamped = HudLayout.position(far, m, bigW, bigH);
        assertEquals(bigW - HudLayout.scaledWidth(m, 1.0), clamped[0]);
        assertEquals(bigH - 190, clamped[1]);

        // 构造器层面不允许负坐标
        assertEquals(0, HudSettings.defaults().withOffset(-30, -40).offsetX());
        assertEquals(0, HudSettings.defaults().withOffset(-30, -40).offsetY());
    }

    @Test
    @DisplayName("④ 屏幕变小后读取自动夹住（同一份设置换小屏）")
    void shrinksWithScreen() {
        HudLayout.Metrics m = metrics();
        HudSettings saved = HudSettings.defaults().withOffset(600, 500);

        int[] onLarge = HudLayout.position(saved, m, 1000, 800);
        assertEquals(600, onLarge[0]);
        assertEquals(500, onLarge[1]);

        int[] onSmall = HudLayout.position(saved, m, 640, 420);
        assertEquals(640 - HudLayout.scaledWidth(m, 1.0), onSmall[0], "小屏按右边界夹");
        assertEquals(420 - 190, onSmall[1], "小屏按下边界夹");
        assertTrue(onSmall[0] >= 0 && onSmall[1] >= 0);
    }

    @Test
    @DisplayName("⑤ 缩放 2.0× 时按放大后的尺寸算范围与拖动")
    void dragRespectsScale() {
        HudLayout.Metrics m = metrics();
        assertEquals(362, HudLayout.scaledWidth(m, 1.0));
        assertEquals(724, HudLayout.scaledWidth(m, 2.0), "2.0× 面板宽翻倍");
        assertEquals(380, HudLayout.scaledHeight(m, 2.0));

        // 1000 宽的屏幕：1.0× 最大 x = 638，2.0× 只剩 276
        assertEquals(638, HudSettings.maxOffsetX(1000, HudLayout.scaledWidth(m, 1.0)));
        assertEquals(276, HudSettings.maxOffsetX(1000, HudLayout.scaledWidth(m, 2.0)));

        // 从 (10,10) 拖 (+500, +100)：1.0× 能到 510；2.0× 被夹到 276
        int[] at1 = HudLayout.dragTo(10, 10, 500, 100, m, 1.0, 1000, 800);
        assertEquals(510, at1[0]);
        assertEquals(110, at1[1]);
        int[] at2 = HudLayout.dragTo(10, 10, 500, 100, m, 2.0, 1000, 800);
        assertEquals(276, at2[0], "放大后可用范围变小，必须夹住");
        assertEquals(110, at2[1]);

        // 往回拖不被夹到负数
        int[] back = HudLayout.dragTo(50, 50, -500, -500, m, 2.0, 1000, 800);
        assertEquals(0, back[0]);
        assertEquals(0, back[1]);
    }

    @Test
    @DisplayName("⑥ 重置回默认 (4,4)")
    void resetToDefault() {
        HudSettings moved = HudSettings.defaults().withOffset(200, 100);
        assertEquals(4, moved.resetOffset().offsetX());
        assertEquals(4, moved.resetOffset().offsetY());

        HudPositionDraft draft = new HudPositionDraft(moved, 1000, 800, 362, 190);
        assertEquals(200, draft.x());
        draft.moveTo(500, 400);
        draft.resetToDefault();
        assertEquals(4, draft.x());
        assertEquals(4, draft.y());
    }

    @Test
    @DisplayName("⑦ HudLayout 用 offset 定位（drawArea / hitTest / handles）")
    void layoutUsesOffset() {
        HudLayout.Metrics m = metrics();
        HudSettings s = HudSettings.defaults().withOffset(20, 30);

        int[] area = HudLayout.drawArea(s, m, 1000, 800);
        assertEquals(20, area[0]);
        assertEquals(30, area[1]);
        assertEquals(20 + 362, area[2]);
        assertEquals(30 + 190, area[3]);

        assertTrue(HudLayout.hitTest(100, 100, area), "面板内部算命中");
        assertTrue(HudLayout.hitTest(20, 30, area), "左上角也算");
        assertFalse(HudLayout.hitTest(19, 30, area), "左边界外不算");
        assertFalse(HudLayout.hitTest(382, 100, area), "右边界外不算");
        assertFalse(HudLayout.hitTest(100, 220, area), "下边界外不算");

        int[][] handles = HudLayout.handles(area);
        assertEquals(4, handles.length, "四角各一个把手");
        assertEquals(20 - HudLayout.HANDLE / 2, handles[0][0]);
        assertEquals(20 + 362 - HudLayout.HANDLE / 2, handles[1][0]);
        assertEquals(30 + 190 - HudLayout.HANDLE / 2, handles[3][1]);
    }

    @Test
    @DisplayName("⑨ 紧凑模式下可拖区域更矮（行高 14）")
    void compactDragArea() {
        HudLayout.Metrics normal = HudLayout.metrics(24, 8, false, 0);
        HudLayout.Metrics compact = HudLayout.metrics(24, 8, true, 0);
        assertEquals(190, normal.height());
        assertEquals(158, compact.height());

        HudSettings s = HudSettings.defaults().toggleCompact().withOffset(0, 0);
        int[] area = HudLayout.drawArea(s, compact, 1000, 800);
        assertEquals(158, area[3] - area[1], "紧凑面板高度 158");

        // 同样的 y，紧凑模式下能放得更低（范围更大）
        assertEquals(610, HudSettings.maxOffsetY(800, 190));
        assertEquals(642, HudSettings.maxOffsetY(800, 158));
    }

    @Test
    @DisplayName("⑩ 取消还原坐标、确认才写设置（纯状态层）")
    void dragDraftCancelAndCommit() {
        HudSettings base = HudSettings.defaults().withOffset(40, 50);
        HudPositionDraft draft = new HudPositionDraft(base, 1000, 800, 362, 190);

        assertEquals(40, draft.x());
        assertEquals(50, draft.y());
        assertFalse(draft.isDirty());

        draft.moveBy(60, 25);
        assertEquals(100, draft.x());
        assertEquals(75, draft.y());
        assertTrue(draft.isDirty());

        // 取消 → 还原打开前坐标
        int[] restored = draft.cancel();
        assertEquals(40, restored[0]);
        assertEquals(50, restored[1]);
        assertFalse(draft.isDirty());

        // 再拖再确认 → 只有 commit 才改设置
        draft.moveBy(10, 10);
        assertEquals(40, base.offsetX(), "base 设置一直没被改");
        HudSettings committed = draft.commit(base);
        assertEquals(50, committed.offsetX());
        assertEquals(60, committed.offsetY());

        // 拖动时夹住（不能拖出屏幕）
        draft.moveTo(9999, 9999);
        assertEquals(1000 - 362, draft.x());
        assertEquals(800 - 190, draft.y());
    }

    @Test
    @DisplayName("⑩ 补充：草稿在更小的屏幕上创建时，起始坐标就被夹住")
    void draftClampsOnCreate() {
        HudSettings base = HudSettings.defaults().withOffset(900, 700);
        HudPositionDraft draft = new HudPositionDraft(base, 640, 420, 362, 190);
        assertEquals(640 - 362, draft.x(), "打开界面时先把越界坐标夹回来");
        assertEquals(420 - 190, draft.y());
        assertEquals(draft.x(), draft.originalX(), "取消要还原到夹取后的坐标");
    }
}
