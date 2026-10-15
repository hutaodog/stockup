package com.example.stockup.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 检索面板的仓库索引（纯 Java）：累积每次「开始入库」扫过的容器，回答
 * 「某分类已用多少 / 已扫容器总容量多少」以及网格里显示哪些物品。
 *
 * <p>口径（任务书 §2 + 截图读数）：1 格 = 64 个，27 格 = 1728。
 * 截图里 `红石方块 5,183 / 8,640` → 8,640 = 5×1728（5 个桶）；
 * 再放满一桶变 `6,911 / 10,368`（10,368 = 6×1728），差值 1728 正好一桶。
 */
public final class StoreIndex {

    private final Map<String, Long> counts = new LinkedHashMap<>();
    private long scannedCapacity;
    private int scannedContainers;

    /** 记一次容器扫描：容量 = 格数 × 64，items = materialId → 个数。 */
    public void addScan(long capacity, Map<String, Long> items) {
        scannedCapacity += capacity;
        scannedContainers++;
        if (items != null) {
            for (Map.Entry<String, Long> e : items.entrySet()) {
                if (e.getKey() == null || e.getValue() == null || e.getValue() <= 0L) {
                    continue;
                }
                counts.merge(e.getKey(), e.getValue(), Long::sum);
            }
        }
    }

    /** 记一次容器扫描（直接用扫描结果）。 */
    public void addScan(ContainerScan.Result result) {
        addScan(result.capacity(), result.items());
    }

    public void clear() {
        counts.clear();
        scannedCapacity = 0L;
        scannedContainers = 0;
    }

    public boolean isEmpty() {
        return counts.isEmpty() && scannedContainers == 0;
    }

    /** 已扫容器个数。 */
    public int scannedContainers() {
        return scannedContainers;
    }

    /** 已扫容器总容量（格数 × 64）。 */
    public long scannedCapacity() {
        return scannedCapacity;
    }

    /** 仓库里该物品的总数。 */
    public long count(String materialId) {
        Long v = materialId == null ? null : counts.get(materialId);
        return v == null ? 0L : v.longValue();
    }

    /** 仓库物品总数（所有分类合计）。 */
    public long used() {
        long sum = 0L;
        for (long v : counts.values()) {
            sum += v;
        }
        return sum;
    }

    /** 某分类已用数量。 */
    public long used(ItemCategory category) {
        if (category == null || category == ItemCategory.ALL) {
            return used();
        }
        long sum = 0L;
        for (Map.Entry<String, Long> e : counts.entrySet()) {
            if (ItemCategory.classify(e.getKey()) == category) {
                sum += e.getValue();
            }
        }
        return sum;
    }

    public Set<String> itemIds() {
        return Set.copyOf(counts.keySet());
    }

    /** 面板底行：{@code 红石方块 5,183 / 8,640}。 */
    public String panelLine(ItemCategory category) {
        ItemCategory cat = category == null ? ItemCategory.ALL : category;
        return cat.panelLine(used(cat), scannedCapacity);
    }

    /**
     * 网格内容：按分类 + 搜索词过滤，个数降序（同数按 id 升序），最多 limit 个。
     *
     * @param category 分类，ALL 表示不过滤
     * @param query    搜索词，匹配物品 id 子串；空白表示不过滤
     * @param limit    最多返回多少格
     */
    public List<GridEntry> grid(ItemCategory category, String query, int limit) {
        ItemCategory cat = category == null ? ItemCategory.ALL : category;
        String q = query == null ? "" : query.trim().toLowerCase(java.util.Locale.ROOT);
        Map<String, Long> hits = new TreeMap<>();
        for (Map.Entry<String, Long> e : counts.entrySet()) {
            if (cat != ItemCategory.ALL && ItemCategory.classify(e.getKey()) != cat) {
                continue;
            }
            if (!q.isEmpty() && !e.getKey().toLowerCase(java.util.Locale.ROOT).contains(q)) {
                continue;
            }
            hits.put(e.getKey(), e.getValue());
        }
        List<GridEntry> list = new ArrayList<>(hits.size());
        for (Map.Entry<String, Long> e : hits.entrySet()) {
            list.add(new GridEntry(e.getKey(), e.getValue()));
        }
        list.sort((a, b) -> {
            int c = Long.compare(b.count(), a.count());
            return c != 0 ? c : a.materialId().compareTo(b.materialId());
        });
        return limit > 0 && list.size() > limit ? List.copyOf(list.subList(0, limit)) : List.copyOf(list);
    }

    /** 网格一格：materialId + 堆叠数量。 */
    public record GridEntry(String materialId, long count) {
    }
}
