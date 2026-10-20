package com.example.stockup.core;

import java.util.ArrayList;
import java.util.List;

/**
 * 「备货任务大图」界面的数据模型（纯 Java，可单测）：筛选三态、排序、计数、行显示值。
 *
 * <p>与 HUD 共用同一套口径：缺 = max(0, need − delivered)、已完成 = delivered ≥ need、
 * 超额 = max(0, delivered − need)（超额要看得见，不截断）。
 */
public final class TaskBoardModel {

    /** 筛选页签。 */
    public enum Filter {
        ALL("全部"),
        UNDONE("未完成"),
        DONE("已完成");

        private final String displayName;

        Filter(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }

        public Filter next() {
            Filter[] values = values();
            return values[(ordinal() + 1) % values.length];
        }
    }

    /** 一行。 */
    public record Entry(String materialId, String name, long need, long delivered, long confirmed,
                        long missing, long overage, boolean done) {

        /** 进度 0..1（need ≤ 0 时：完成→1、否则 0）。 */
        public double progress() {
            if (need <= 0L) {
                return done ? 1.0 : 0.0;
            }
            double ratio = (double) delivered / (double) need;
            return Math.max(0.0, Math.min(1.0, ratio));
        }

        /** 进度文本：{@code 292 / 2510}。 */
        public String progressText() {
            return StackMath.grouped(delivered) + " / " + StackMath.grouped(need);
        }

        /** 缺：未完成 {@code 缺 2218}；完成 {@code ✓ 已完成}。 */
        public String missingText() {
            return done ? "✓ 已完成" : "缺 " + StackMath.grouped(missing);
        }

        /** 超额文本：{@code 超额 40}；没超额空串。 */
        public String overageText() {
            return overage > 0L ? "超额 " + StackMath.grouped(overage) : "";
        }

        public boolean hasOverage() {
            return overage > 0L;
        }

        /** 行尾小字（超额 / 待网页确认）。 */
        public String hintText() {
            StringBuilder sb = new StringBuilder();
            if (overage > 0L) {
                sb.append("超额 ").append(StackMath.grouped(overage));
            }
            if (done && confirmed < need) {
                if (sb.length() > 0) {
                    sb.append(" · ");
                }
                sb.append("网页待确认");
            }
            return sb.toString();
        }
    }

    private final List<Entry> entries;
    private final Filter filter;
    private final SortMode sort;
    private final int allCount;
    private final int undoneCount;
    private final int doneCount;

    private TaskBoardModel(List<Entry> entries, Filter filter, SortMode sort,
                           int allCount, int undoneCount, int doneCount) {
        this.entries = List.copyOf(entries);
        this.filter = filter;
        this.sort = sort;
        this.allCount = allCount;
        this.undoneCount = undoneCount;
        this.doneCount = doneCount;
    }

    public static TaskBoardModel empty() {
        return new TaskBoardModel(List.of(), Filter.ALL, SortMode.MISSING_DESC, 0, 0, 0);
    }

    /**
     * 建表。
     *
     * @param tasks  服务端任务（可为 null）
     * @param filter 页签
     * @param sort   排序方式
     */
    public static TaskBoardModel build(List<Contract.TaskDto> tasks, Filter filter, SortMode sort) {
        Filter f = filter == null ? Filter.ALL : filter;
        SortMode s = sort == null ? SortMode.MISSING_DESC : sort;
        List<Entry> all = new ArrayList<>();
        if (tasks != null) {
            for (Contract.TaskDto t : tasks) {
                if (t == null) {
                    continue;
                }
                long need = t.need();
                long delivered = t.delivered();
                boolean done = t.done() || StackMath.isComplete(need, delivered);
                String name = t.nameZh() == null || t.nameZh().isBlank() ? t.materialId() : t.nameZh();
                all.add(new Entry(t.materialId(), name, need, delivered, t.confirmed(),
                        StackMath.missing(need, delivered), Math.max(0L, delivered - need), done));
            }
        }
        int doneCount = 0;
        for (Entry e : all) {
            if (e.done()) {
                doneCount++;
            }
        }
        int allCount = all.size();
        int undoneCount = allCount - doneCount;

        List<Entry> visible = new ArrayList<>();
        for (Entry e : all) {
            if (matches(e, f)) {
                visible.add(e);
            }
        }
        visible.sort(comparator(s));
        return new TaskBoardModel(visible, f, s, allCount, undoneCount, doneCount);
    }

    private static boolean matches(Entry entry, Filter filter) {
        return switch (filter) {
            case ALL -> true;
            case UNDONE -> !entry.done();
            case DONE -> entry.done();
        };
    }

    private static java.util.Comparator<Entry> comparator(SortMode sort) {
        if (sort == SortMode.NAME) {
            return java.util.Comparator.comparing(Entry::name).thenComparing(Entry::materialId);
        }
        // 缺降序，同缺按名字；完成项沉底
        return (a, b) -> {
            if (a.done() != b.done()) {
                return a.done() ? 1 : -1;
            }
            if (a.done()) {
                return a.name().compareTo(b.name());
            }
            int byMissing = Long.compare(b.missing(), a.missing());
            return byMissing != 0 ? byMissing : a.name().compareTo(b.name());
        };
    }

    public List<Entry> entries() {
        return entries;
    }

    public Filter filter() {
        return filter;
    }

    public SortMode sort() {
        return sort;
    }

    public int allCount() {
        return allCount;
    }

    public int undoneCount() {
        return undoneCount;
    }

    public int doneCount() {
        return doneCount;
    }

    /** 某个页签上的条数（页签按钮上显示的就是它）。 */
    public int count(Filter forFilter) {
        return switch (forFilter) {
            case ALL -> allCount;
            case UNDONE -> undoneCount;
            case DONE -> doneCount;
        };
    }

    /** 页签按钮文本：{@code 未完成 (12)}。 */
    public String filterLabel(Filter forFilter) {
        return forFilter.displayName() + " (" + count(forFilter) + ")";
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /** 空态文案（大图界面用它，别做死界面）。 */
    public String emptyText(boolean connected, boolean hasTasks) {
        if (!connected) {
            return "连不上网页端，检查 config/stockup.json 里的 baseUrl / token";
        }
        if (!hasTasks) {
            return "网页端还没有派给你的备货任务（先去网页认领）";
        }
        return "当前筛选下没有材料";
    }

    /** 找到某一行（准备 +N 用）。 */
    public Entry find(String materialId) {
        for (Entry e : entries) {
            if (e.materialId().equals(materialId)) {
                return e;
            }
        }
        return null;
    }
}
