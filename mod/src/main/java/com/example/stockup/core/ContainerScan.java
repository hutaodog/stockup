package com.example.stockup.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 容器扫描核心（纯 Java，**不 import 任何 Minecraft 类**，所以 JUnit 能直接跑，不用启动游戏）。
 *
 * <p>MC 侧只负责把 {@code Slot} 适配成 {@link SlotView}（见 client 包的 McContainers），
 * 汇总口径全部在这里，方便单测。
 *
 * <p>口径：
 * <ul>
 *   <li>每次上报容器**当前完整内容**，不自己算增量（服务端按历史最大值记增量）。</li>
 *   <li>空槽（itemId 为空 / count&lt;=0）跳过，不计入 usedSlots、不产生 item 条目。</li>
 *   <li>潜影盒等带内容物的物品：内容物按 盒子个数 × 每盒内容 累加进汇总。</li>
 *   <li>大箱子 = 两半共 54 格，扫描方把两半的槽位合成一个 list 传进来即可（见 {@link #scan}）。</li>
 *   <li>1 格 = 64 个；容量 = 格数 × 64（27 格 = 1728）。</li>
 * </ul>
 */
public final class ContainerScan {

    private ContainerScan() {
    }

    /** 一个容器槽位的只读视图。 */
    public interface SlotView {
        /** 物品 id，如 {@code minecraft:diamond}；空槽返回 null 或空串。 */
        String itemId();

        /** 该槽物品个数（潜影盒是"几个盒子"）。 */
        long count();

        /** 该物品自带的内容物（潜影盒内的东西）；没有就返回空表。 */
        List<NestedStack> contents();
    }

    /** 内容物条目。 */
    public record NestedStack(String itemId, long count) {
    }

    /** 一个常量槽位，测试和简单场景用。 */
    public record SimpleSlot(String itemId, long count, List<NestedStack> contents) implements SlotView {
        public SimpleSlot(String itemId, long count) {
            this(itemId, count, List.of());
        }

        public SimpleSlot {
            contents = contents == null ? List.of() : List.copyOf(contents);
        }
    }

    /**
     * 扫描结果。
     *
     * @param items         materialId → 总个数（按 materialId 升序，保证上报体确定性）
     * @param slotsScanned  扫到的格子总数（大箱子 54）
     * @param usedSlots     非空格子数
     * @param capacity      总容量 = slotsScanned × 64
     */
    public record Result(Map<String, Long> items, int slotsScanned, int usedSlots, long capacity) {

        public Result {
            items = Collections.unmodifiableMap(new LinkedHashMap<>(items));
        }

        public boolean isEmpty() {
            return items.isEmpty();
        }

        public long total() {
            long sum = 0L;
            for (long v : items.values()) {
                sum += v;
            }
            return sum;
        }

        /** 上报用：按个数降序、同数按 materialId 升序（确定性，测试可断言）。 */
        public List<Contract.ItemCount> toItemCounts() {
            List<Map.Entry<String, Long>> entries = new ArrayList<>(items.entrySet());
            entries.sort((a, b) -> {
                int c = Long.compare(b.getValue(), a.getValue());
                return c != 0 ? c : a.getKey().compareTo(b.getKey());
            });
            List<Contract.ItemCount> out = new ArrayList<>(entries.size());
            for (Map.Entry<String, Long> e : entries) {
                out.add(new Contract.ItemCount(e.getKey(), e.getValue()));
            }
            return List.copyOf(out);
        }
    }

    /** 汇总一个容器的全部格子。 */
    public static Result scan(List<? extends SlotView> slots) {
        Map<String, Long> totals = new LinkedHashMap<>();
        int used = 0;
        if (slots != null) {
            for (SlotView slot : slots) {
                if (slot == null) {
                    continue;
                }
                String id = slot.itemId();
                long count = slot.count();
                if (id == null || id.isEmpty() || count <= 0L) {
                    continue;
                }
                used++;
                totals.merge(id, count, Long::sum);
                List<NestedStack> nested = slot.contents();
                if (nested != null) {
                    for (NestedStack n : nested) {
                        if (n == null || n.itemId() == null || n.itemId().isEmpty() || n.count() <= 0L) {
                            continue;
                        }
                        totals.merge(n.itemId(), n.count() * count, Long::sum);
                    }
                }
            }
        }
        return new Result(totals, slots == null ? 0 : slots.size(), used, StackMath.capacityOfSlots(slots == null ? 0 : slots.size()));
    }

    /**
     * 大箱子取「坐标较小的一半」作为 containerPos（字典序 x → y → z）。
     *
     * @return 较小的那个坐标（新数组）
     */
    public static int[] minHalf(int[] a, int[] b) {
        if (a == null) {
            return b == null ? new int[] {0, 0, 0} : b.clone();
        }
        if (b == null) {
            return a.clone();
        }
        for (int i = 0; i < 3; i++) {
            if (a[i] != b[i]) {
                return a[i] < b[i] ? a.clone() : b.clone();
            }
        }
        return a.clone();
    }

    /** dimensions 用 {@code minecraft:overworld} 这种完整 id。 */
    public static String dimensionId(String namespace, String path) {
        if (namespace == null || namespace.isEmpty()) {
            namespace = "minecraft";
        }
        return namespace + ":" + path;
    }
}
