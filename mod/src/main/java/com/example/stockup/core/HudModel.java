package com.example.stockup.core;

import java.util.ArrayList;
import java.util.List;

/**
 * HUD「我的备货任务」数据模型（纯 Java，界面照 `analysis\crops\hud_*.jpg` 做）。
 *
 * <p>布局：左上，3 列 × 8 行 = 24 项；表头「我的备货任务」，右上计数器。
 * <ul>
 *   <li>每行：图标 + 中文名（缺 nameZh 回退英文 id）/ 第二行 {@code 已有 x / y} / 右侧橙色 {@code 缺 z}</li>
 *   <li>完成态：整行绿底 + 左侧绿条，第二行变 {@code 网站已确认 x / y}，右侧 {@code ✓ 已完成}</li>
 *   <li>排序：按"缺"降序，完成项沉底</li>
 *   <li>缺数 = need − delivered；delivered ≥ need 即已完成</li>
 * </ul>
 */
public final class HudModel {

    public static final String TITLE = "我的备货任务";
    public static final int COLUMN_COUNT = 3;
    public static final int ROWS_PER_COLUMN = 8;
    /** 3 列 × 8 行 = 24 项（截图里正好 24 行）。 */
    public static final int MAX_ROWS = COLUMN_COUNT * ROWS_PER_COLUMN;

    /** 一行。 */
    public record Row(String materialId, String name, long need, long delivered, long confirmed,
                      long missing, boolean done) {

        /** 第一行：中文名（缺则英文 id）。 */
        public String line1() {
            return name;
        }

        /** 第二行：未完成 {@code 已有 x / y}；已完成 {@code 网站已确认 x / y}。 */
        public String line2() {
            return done
                    ? "网站已确认 " + confirmed + " / " + need
                    : "已有 " + delivered + " / " + need;
        }

        /** 右侧：未完成 {@code 缺 z}；已完成 {@code ✓ 已完成}。 */
        public String right() {
            return done ? "✓ 已完成" : "缺 " + missing;
        }
    }

    private final List<Row> rows;
    private final int completed;
    private final int total;

    private HudModel(List<Row> rows, int completed, int total) {
        this.rows = List.copyOf(rows);
        this.completed = completed;
        this.total = total;
    }

    public static HudModel empty() {
        return new HudModel(List.of(), 0, 0);
    }

    /** 由服务端任务列表建表：按缺降序，完成项沉底。 */
    public static HudModel build(List<Contract.TaskDto> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            return empty();
        }
        List<Row> rows = new ArrayList<>(tasks.size());
        int completed = 0;
        for (Contract.TaskDto t : tasks) {
            if (t == null) {
                continue;
            }
            long need = t.need();
            long delivered = t.delivered();
            boolean done = t.done() || StackMath.isComplete(need, delivered);
            if (done) {
                completed++;
            }
            String name = t.nameZh() == null || t.nameZh().isBlank() ? t.materialId() : t.nameZh();
            rows.add(new Row(t.materialId(), name, need, delivered, t.confirmed(),
                    StackMath.missing(need, delivered), done));
        }
        // 未完成在前按缺降序（缺相同按 materialId 升序保证确定性），完成项保持服务端顺序沉底。
        rows.sort((a, b) -> {
            if (a.done() != b.done()) {
                return a.done() ? 1 : -1;
            }
            if (a.done()) {
                return 0;
            }
            int c = Long.compare(b.missing(), a.missing());
            return c != 0 ? c : a.materialId().compareTo(b.materialId());
        });
        return new HudModel(rows, completed, rows.size());
    }

    public List<Row> rows() {
        return rows;
    }

    /** 面板只放得下 24 行，多的截掉（截图里 3×8=24）。 */
    public List<Row> visibleRows() {
        return rows.size() <= MAX_ROWS ? rows : rows.subList(0, MAX_ROWS);
    }

    public int completed() {
        return completed;
    }

    public int total() {
        return total;
    }

    public boolean isEmpty() {
        return rows.isEmpty();
    }

    /** 右上计数器：{@code 1 完成 · 24}（口径见 PROGRESS.md 第 6 条）。 */
    public String counterText() {
        return completed + " 完成 · " + total;
    }

    public boolean allDone() {
        return total > 0 && completed == total;
    }
}
