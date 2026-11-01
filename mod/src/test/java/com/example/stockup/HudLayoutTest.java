package com.example.stockup;

import com.example.stockup.core.HudLayout;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 1.3.0 HUD 卡片面板的纯几何/文案（这些数字就是 MC 侧照着画的依据）。 */
class HudLayoutTest {

    /** 假宽度：1 字符 = 6px（游戏里传 font::width）。 */
    private static final ToIntFunction<String> MEASURE = s -> s.length() * 6;

    @Test
    @DisplayName("① 列数/每列行数：0/8/16/24/30 条的各种情况")
    void columnsAndRows() {
        assertEquals(1, HudLayout.columns(0, 8), "没有任务也给 1 列（画空态）");
        assertEquals(1, HudLayout.columns(8, 8));
        assertEquals(2, HudLayout.columns(9, 8));
        assertEquals(2, HudLayout.columns(16, 8));
        assertEquals(3, HudLayout.columns(17, 8));
        assertEquals(3, HudLayout.columns(24, 8));
        assertEquals(3, HudLayout.columns(999, 8), "最多 3 列，再多靠滚动/溢出提示");

        assertEquals(8, HudLayout.rowsPerColumn(24, 8, 3));
        assertEquals(8, HudLayout.rowsPerColumn(30, 8, 3), "每列封顶 maxRows");
        assertEquals(5, HudLayout.rowsPerColumn(9, 8, 2), "9 条分 2 列 → 每列 5 行");
        assertEquals(1, HudLayout.rowsPerColumn(0, 8, 1));
        assertEquals(24, HudLayout.visibleItems(3, 8));
        assertEquals(48, HudLayout.visibleItems(3, 16));
    }

    @Test
    @DisplayName("② 列宽自适应并夹在 120–156")
    void columnWidthClamped() {
        assertEquals(HudLayout.MIN_COLUMN_WIDTH, HudLayout.columnWidth(0));
        assertEquals(138, HudLayout.columnWidth(60), "78 固定开销 + 60 名字宽");
        assertEquals(HudLayout.MAX_COLUMN_WIDTH, HudLayout.columnWidth(200), "再长也不超过 156");
        assertEquals(HudLayout.MIN_COLUMN_WIDTH, HudLayout.columnWidth(-5));
    }

    @Test
    @DisplayName("③ 面板尺寸：24 条 / 8 行 / 非紧凑")
    void metricsForFullPage() {
        HudLayout.Metrics m = HudLayout.metrics(24, 8, false, 0);

        assertEquals(3, m.columns());
        assertEquals(8, m.rowsPerColumn());
        assertEquals(120, m.columnWidth());
        assertEquals(362, m.width(), "3 列 × 120 + 1px 描边 × 2");
        assertEquals(190, m.height(), "22 标题栏 + 3 进度条 + 6 上边距 + (8×18+7 分隔) + 6 + 2 描边");
        assertEquals(18, m.rowHeight());
        assertEquals(18, m.iconSize());
        assertEquals(24, m.visibleItems());
        assertEquals(0, m.overflow());
        assertEquals("", HudLayout.overflowText(0));
    }

    @Test
    @DisplayName("④ 超出一页：溢出行数 + 底部多一行高度")
    void metricsWithOverflow() {
        HudLayout.Metrics m = HudLayout.metrics(30, 8, false, 0);

        assertEquals(3, m.columns());
        assertEquals(8, m.rowsPerColumn());
        assertEquals(24, m.visibleItems());
        assertEquals(6, m.overflow());
        assertEquals(202, m.height(), "比一页多一行「还有 N 项…」的 12px");
        assertEquals("还有 6 项…", HudLayout.overflowText(m.overflow()));
    }

    @Test
    @DisplayName("⑤ 紧凑模式：行高 18→14、图标 18→16、面板变矮")
    void compactMode() {
        assertEquals(18, HudLayout.rowHeight(false));
        assertEquals(14, HudLayout.rowHeight(true));
        assertEquals(18, HudLayout.iconSize(false));
        assertEquals(16, HudLayout.iconSize(true));

        int normal = HudLayout.metrics(24, 8, false, 0).height();
        int compact = HudLayout.metrics(24, 8, true, 0).height();
        assertTrue(compact < normal, "紧凑必须更矮：" + compact + " vs " + normal);
        // 22+3+6 + (8×14+7) + 6+2 = 158
        assertEquals(158, compact);
        assertEquals(14, HudLayout.metrics(24, 8, true, 0).rowHeight());
    }

    @Test
    @DisplayName("⑥ 进度：千分比、填充宽度、文本")
    void progress() {
        assertEquals(0, HudLayout.progressPermille(0, 24));
        assertEquals(125, HudLayout.progressPermille(3, 24));
        assertEquals(1000, HudLayout.progressPermille(24, 24));
        assertEquals(0, HudLayout.progressPermille(5, 0), "没有任务时不除零");
        assertEquals(1000, HudLayout.progressPermille(99, 24), "超了按 100%");

        assertEquals(0, HudLayout.progressFillWidth(350, 0, 24));
        assertEquals(44, HudLayout.progressFillWidth(350, 3, 24), "350 × 12.5% ≈ 44");
        assertEquals(350, HudLayout.progressFillWidth(350, 24, 24));
        assertEquals(0, HudLayout.progressFillWidth(0, 3, 24));

        assertEquals("3/24 完成", HudLayout.progressText(3, 24));
        assertEquals("0/0 完成", HudLayout.progressText(0, 0));
    }

    @Test
    @DisplayName("⑦ 超长名截断：放不下就砍 + 省略号，宽度不超预算")
    void truncate() {
        assertEquals("泥土", HudLayout.truncate("泥土", 100, MEASURE), "放得下原样返回");
        assertEquals("abcd…", HudLayout.truncate("abcdefghij", 30, MEASURE), "30px 预算 → 4 字 + 省略号");
        assertTrue(MEASURE.applyAsInt(HudLayout.truncate("abcdefghij", 30, MEASURE)) <= 30);
        assertEquals("…", HudLayout.truncate("abcdefghij", 6, MEASURE), "只够放省略号");
        assertEquals("", HudLayout.truncate(null, 30, MEASURE));
        assertEquals("", HudLayout.truncate("", 30, MEASURE));
        assertEquals("abcdef", HudLayout.truncate("abcdef", 0, MEASURE), "没给预算就不砍");
    }

    @Test
    @DisplayName("⑧ 空态与超额文案（快捷键取实际值）")
    void emptyAndOverageText() {
        assertEquals("暂无备货任务", HudLayout.emptyTitle());
        assertEquals("按 Ctrl+F7 查看任务大图", HudLayout.emptyHint("Ctrl+F7"));
        assertEquals("按 Alt+B 查看任务大图", HudLayout.emptyHint("Alt+B"), "快捷键要跟着配置变");
        assertEquals("按 快捷键 查看任务大图", HudLayout.emptyHint(null));
        assertEquals(List.of("暂无备货任务", "按 Ctrl+F7 查看任务大图"),
                HudLayout.emptyLines("Ctrl+F7"));

        assertEquals("+40", HudLayout.overageSuffix(40));
        assertEquals("+1,728", HudLayout.overageSuffix(1728));
        assertEquals("", HudLayout.overageSuffix(0));
    }
}
