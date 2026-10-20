package com.example.stockup.core;

import java.util.ArrayList;
import java.util.List;

/**
 * HUD「我的备货任务」数据模型（纯 Java，界面照 `analysis\crops\hud_*.jpg` 做）。
 *
 * <p>布局：左上，3 列 × 8 行 = 24 项；表头「我的备货任务」，右上计数器。
 * <ul>
 *   <li>每行：图标 + 中文名（缺 nameZh 回退英文 id）/ 第二行 {@code 已有 x / y} / 右侧橙色 {@code 缺 z}</li>
 *   <li>完成态：整行绿底 + 左侧绿条，第二行仍是 {@code 已有 x / y}，右侧 {@code ✓ 已完成}；
 *       若 {@code confirmed < need} 再在行尾跟一小段「（网页待确认）」暗黄提示</li>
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

    /** 完成行但网站还没确认时，行尾的小字提示（1.0.2）。 */
    public static final String HINT_PENDING_CONFIRM = "（网页待确认）";

    /** 一行。 */
    public record Row(String materialId, String name, long need, long delivered, long confirmed,
                      long missing, boolean done) {

        /** 第一行：中文名（缺则英文 id）。 */
        public String line1() {
            return name;
        }

        /**
         * 第二行：**完成与否都统一显示「已有 x / y」**，x 就是服务端给的真实 {@code delivered}
         * （1.0.3 撤掉了 1.0.2 的 clamp：玩家要多备，多备的货必须看得见）。
         */
        public String line2() {
            return "已有 " + delivered + " / " + need;
        }

        /** 备多了多少（{@code delivered - need}，下限 0）；1.0.3 起行尾提示「（超额 N）」。 */
        public long overage() {
            long over = delivered - need;
            return over > 0L ? over : 0L;
        }

        public boolean hasOverage() {
            return overage() > 0L;
        }

        /** 「（超额 N）」小字；没超额时为空串。 */
        public String overageHint() {
            return hasOverage() ? "（超额 " + overage() + "）" : "";
        }

        /** 完成行且 {@code confirmed < need} → 行尾加「（网页待确认）」小字。 */
        public boolean hasConfirmHint() {
            return done && confirmed < need;
        }

        /** 小字提示文本；不需要提示时为空串。 */
        public String confirmHint() {
            return hasConfirmHint() ? HINT_PENDING_CONFIRM : "";
        }

        /** 所有行尾小字拼起来（超额在前、待确认在后），用空格分隔。 */
        public String hints() {
            StringBuilder sb = new StringBuilder();
            String over = overageHint();
            if (!over.isEmpty()) {
                sb.append(over);
            }
            String pending = confirmHint();
            if (!pending.isEmpty()) {
                if (sb.length() > 0) {
                    sb.append(' ');
                }
                sb.append(pending);
            }
            return sb.toString();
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
        return build(tasks, SortMode.MISSING_DESC);
    }

    /** 由服务端任务列表建表，可指定排序（设置界面「按名称」）。 */
    public static HudModel build(List<Contract.TaskDto> tasks, SortMode mode) {
        if (tasks == null || tasks.isEmpty()) {
            return empty();
        }
        SortMode sortMode = mode == null ? SortMode.MISSING_DESC : mode;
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
        if (sortMode == SortMode.NAME) {
            rows.sort((a, b) -> {
                int byName = a.name().compareTo(b.name());
                return byName != 0 ? byName : a.materialId().compareTo(b.materialId());
            });
        } else {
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
        }
        return new HudModel(rows, completed, rows.size());
    }

    public List<Row> rows() {
        return rows;
    }

    /** 面板只放得下 24 行，多的截掉（截图里 3×8=24）。 */
    public List<Row> visibleRows() {
        return visibleRows(MAX_ROWS);
    }

    /** 按设置里的"最多显示多少项"截断（8/12/16 行 × 3 列 = 24/36/48）。 */
    public List<Row> visibleRows(int maxItems) {
        if (maxItems <= 0 || rows.size() <= maxItems) {
            return rows;
        }
        return rows.subList(0, maxItems);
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

    /** 全部任务「已有」合计（真实 delivered 之和，不截断）。 */
    public long deliveredTotal() {
        long sum = 0L;
        for (Row row : rows) {
            sum += row.delivered();
        }
        return sum;
    }

    /** 全部任务「网站已确认」合计（只给 /stockup status 用，HUD 行里不再当主显示）。 */
    public long confirmedTotal() {
        long sum = 0L;
        for (Row row : rows) {
            sum += row.confirmed();
        }
        return sum;
    }

    /** 还有几条完成行在等网页确认。 */
    public int pendingConfirmCount() {
        int count = 0;
        for (Row row : rows) {
            if (row.hasConfirmHint()) {
                count++;
            }
        }
        return count;
    }

    /** /stockup status 的进度摘要：{@code 3 完成 / 24 总，已入库 812，网页已确认 512}。 */
    public String progressSummary() {
        if (total == 0) {
            return "还没有任务";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(completed).append(" 完成 / ").append(total).append(" 总");
        sb.append("，已入库 ").append(StackMath.grouped(deliveredTotal()));
        if (pendingConfirmCount() > 0) {
            sb.append("，其中 ").append(pendingConfirmCount()).append(" 条待网页确认（已确认 ")
                    .append(StackMath.grouped(confirmedTotal())).append("）");
        }
        return sb.toString();
    }
}
