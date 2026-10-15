package com.example.stockup;

import com.example.stockup.core.ContainerScan;
import com.example.stockup.core.ItemCategory;
import com.example.stockup.core.StoreIndex;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 检索面板：1 格 = 64、27 格 = 1728，分母 = 已扫容器总容量（复刻视频里 8,640 → 10,368）。 */
class StoreIndexTest {

    /** 一个木桶（27 格）的容量。 */
    private static final long BARREL = 1728L;

    @Test
    @DisplayName("面板底行复刻视频：红石方块 5,183 / 8,640 → 放满一桶后 6,911 / 10,368")
    void panelLineMatchesVideoReadings() {
        StoreIndex idx = new StoreIndex();

        // 5 个桶，合计 5,183 个红石类物品
        idx.addScan(BARREL, Map.of("minecraft:redstone", 3000L, "minecraft:repeater", 1000L,
                "minecraft:piston", 1000L, "minecraft:redstone_block", 183L));
        for (int i = 0; i < 4; i++) {
            idx.addScan(BARREL, Map.of());
        }

        assertEquals(5183L, idx.used(ItemCategory.REDSTONE));
        assertEquals(8640L, idx.scannedCapacity());
        assertEquals(5, idx.scannedContainers());
        assertEquals("红石方块 5,183 / 8,640", idx.panelLine(ItemCategory.REDSTONE));

        // 再放满一整桶红石
        idx.addScan(BARREL, Map.of("minecraft:redstone", 1728L));

        assertEquals(6911L, idx.used(ItemCategory.REDSTONE));
        assertEquals(10368L, idx.scannedCapacity(), "10,368 = 6 × 1728");
        assertEquals(1728L, 10368L - 8640L, "差值正好一桶容量");
        assertEquals("红石方块 6,911 / 10,368", idx.panelLine(ItemCategory.REDSTONE));
        assertEquals(6, idx.scannedContainers());
    }

    @Test
    @DisplayName("累积扫描：同物品跨容器累加，容量按格数×64 增长")
    void accumulatesAcrossContainers() {
        StoreIndex idx = new StoreIndex();

        // 一个木桶：27 格，只有 2 格有钻石
        List<ContainerScan.SlotView> barrel = new ArrayList<>();
        barrel.add(new ContainerScan.SimpleSlot("minecraft:diamond", 64));
        barrel.add(new ContainerScan.SimpleSlot("minecraft:diamond", 64));
        for (int i = 2; i < 27; i++) {
            barrel.add(new ContainerScan.SimpleSlot(null, 0));
        }
        idx.addScan(ContainerScan.scan(barrel));

        assertEquals(BARREL, idx.scannedCapacity(), "容量按格数算：27 格 × 64 = 1728，与装了多少无关");
        assertEquals(128L, idx.count("minecraft:diamond"), "物品数才按实际内容算");
        assertEquals(1, idx.scannedContainers());

        // 再一个大箱子：54 格
        List<ContainerScan.SlotView> chest = new ArrayList<>();
        for (int i = 0; i < 54; i++) {
            chest.add(new ContainerScan.SimpleSlot("minecraft:diamond", 64));
        }
        idx.addScan(ContainerScan.scan(chest));

        assertEquals(128L + 1728L + 1728L, idx.count("minecraft:diamond"), "54 格满箱子 = 3456，累加");
        assertEquals(BARREL + 3456L, idx.scannedCapacity(), "1728 + 3456 = 5184");
        assertEquals(2, idx.scannedContainers());
        assertEquals(1, idx.itemIds().size());

        idx.clear();
        assertEquals(0L, idx.scannedCapacity());
        assertEquals(0, idx.scannedContainers());
        assertTrue(idx.isEmpty());
    }

    @Test
    @DisplayName("网格按分类 + 搜索词过滤，个数降序")
    void gridFiltersByCategoryAndQuery() {
        StoreIndex idx = new StoreIndex();
        idx.addScan(BARREL, Map.of(
                "minecraft:redstone", 1000L,
                "minecraft:redstone_block", 500L,
                "minecraft:iron_ingot", 300L,
                "minecraft:apple", 20L));

        List<StoreIndex.GridEntry> all = idx.grid(ItemCategory.ALL, "", 0);
        assertEquals(4, all.size());
        assertEquals("minecraft:redstone", all.get(0).materialId(), "个数最多的排最前");

        List<StoreIndex.GridEntry> redstone = idx.grid(ItemCategory.REDSTONE, "", 0);
        assertEquals(2, redstone.size());
        assertTrue(redstone.stream().allMatch(e -> e.materialId().contains("redstone")));

        List<StoreIndex.GridEntry> searched = idx.grid(ItemCategory.ALL, "INGOT", 0);
        assertEquals(1, searched.size());
        assertEquals("minecraft:iron_ingot", searched.get(0).materialId(), "搜索大小写不敏感");

        assertEquals(1, idx.grid(ItemCategory.ALL, "", 1).size(), "limit 生效");
        assertTrue(idx.grid(ItemCategory.FOOD, "nonexistent", 0).isEmpty());

        assertEquals(ItemCategory.MATERIALS, ItemCategory.classify("minecraft:iron_ingot"));
        assertEquals(ItemCategory.FOOD, ItemCategory.classify("minecraft:apple"));
        assertEquals(ItemCategory.REDSTONE, ItemCategory.classify("minecraft:observer"));
        assertEquals(ItemCategory.MISC, ItemCategory.classify("minecraft:oak_planks"));
        assertEquals(20L, idx.used(ItemCategory.FOOD));
        assertEquals(1820L, idx.used(), "合计");
        assertFalse(idx.isEmpty());
    }
}
