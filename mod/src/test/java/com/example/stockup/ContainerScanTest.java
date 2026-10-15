package com.example.stockup;

import com.example.stockup.core.ContainerScan;
import com.example.stockup.core.Contract;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 容器扫描口径：大箱子 54 格、潜影盒内容物、空容器、排序确定性。 */
class ContainerScanTest {

    @Test
    @DisplayName("① 大箱子两半共 54 格汇总正确")
    void largeChestAggregates54Slots() {
        List<ContainerScan.SlotView> slots = new ArrayList<>();
        // 上半 27 格：全是潜影盒……不，这里放钻石，前 27 格 = 27×64 = 1728
        for (int i = 0; i < 27; i++) {
            slots.add(new ContainerScan.SimpleSlot("minecraft:diamond", 64));
        }
        // 下半 27 格：10 格铁锭 + 2 格绿宝石 + 15 空格
        for (int i = 0; i < 10; i++) {
            slots.add(new ContainerScan.SimpleSlot("minecraft:iron_ingot", 64));
        }
        for (int i = 0; i < 2; i++) {
            slots.add(new ContainerScan.SimpleSlot("minecraft:emerald", 32));
        }
        for (int i = 0; i < 15; i++) {
            slots.add(new ContainerScan.SimpleSlot(null, 0));
        }

        ContainerScan.Result r = ContainerScan.scan(slots);

        assertEquals(54, r.slotsScanned(), "大箱子必须扫到两半共 54 格");
        assertEquals(54 * 64L, r.capacity(), "容量 = 54 格 × 64");
        assertEquals(39, r.usedSlots(), "27 + 10 + 2 = 39 个非空格");
        assertEquals(1728L, r.items().get("minecraft:diamond"));
        assertEquals(640L, r.items().get("minecraft:iron_ingot"));
        assertEquals(64L, r.items().get("minecraft:emerald"));
        assertEquals(3, r.items().size(), "空格不产生 item 条目");
        assertEquals(2432L, r.total());
    }

    @Test
    @DisplayName("② 潜影盒内容物算入汇总（个数 × 盒内数量）")
    void shulkerBoxContentsAreCounted() {
        List<ContainerScan.NestedStack> boxContents = new ArrayList<>();
        boxContents.add(new ContainerScan.NestedStack("minecraft:diamond", 27 * 64));
        boxContents.add(new ContainerScan.NestedStack("minecraft:blue_ice", 64));

        List<ContainerScan.SlotView> slots = new ArrayList<>();
        // 2 个潜影盒，每盒 27 组钻石 + 1 组蓝冰
        slots.add(new ContainerScan.SimpleSlot("minecraft:shulker_box", 2, boxContents));
        slots.add(new ContainerScan.SimpleSlot("minecraft:white_shulker_box", 1, boxContents));

        ContainerScan.Result r = ContainerScan.scan(slots);

        assertEquals(2L, r.items().get("minecraft:shulker_box"), "盒子本身也算物品");
        assertEquals(1L, r.items().get("minecraft:white_shulker_box"));
        assertEquals(3L * 27 * 64, r.items().get("minecraft:diamond"), "3 盒 × 27 组 × 64 = 5184");
        assertEquals(3L * 64, r.items().get("minecraft:blue_ice"));
        assertEquals(2, r.usedSlots(), "占 2 个格子（第 1 格放了 2 个盒子，第 2 格 1 个）");

        List<Contract.ItemCount> counts = r.toItemCounts();
        assertEquals("minecraft:diamond", counts.get(0).materialId(), "按个数降序，钻石最多排第一");
        assertEquals(5184L, counts.get(0).count());

        // 对照组：同样的两个槽位，但盒子里是空的 → 钻石必须消失，证明钻石确实来自内容物
        List<ContainerScan.SlotView> emptyBoxes = List.of(
                new ContainerScan.SimpleSlot("minecraft:shulker_box", 2, List.of()),
                new ContainerScan.SimpleSlot("minecraft:white_shulker_box", 1, List.of()));
        ContainerScan.Result control = ContainerScan.scan(emptyBoxes);
        assertFalse(control.items().containsKey("minecraft:diamond"), "没有内容物就不该有钻石");
        assertEquals(2L, control.items().get("minecraft:shulker_box"));
        assertEquals(2, control.items().size(), "只剩两种盒子（内容物为空）");
        assertEquals(3L, control.total());
    }

    @Test
    @DisplayName("③ 空容器 → items 为空且不抛异常")
    void emptyContainerYieldsEmptyItems() {
        List<ContainerScan.SlotView> slots = new ArrayList<>();
        for (int i = 0; i < 27; i++) {
            slots.add(new ContainerScan.SimpleSlot(null, 0));
        }

        ContainerScan.Result r = ContainerScan.scan(slots);

        assertNotNull(r);
        assertTrue(r.isEmpty(), "空容器的 items 必须为空");
        assertEquals(0, r.items().size());
        assertEquals(0, r.usedSlots());
        assertEquals(27, r.slotsScanned(), "格子数照数，只是没有物品");
        assertEquals(1728L, r.capacity());
        assertEquals(0, r.toItemCounts().size());
        assertEquals(0L, r.total());
    }

    @Test
    @DisplayName("空格/非法槽位被忽略：null 槽、空 id、count<=0")
    void blankAndIllegalSlotsAreIgnored() {
        List<ContainerScan.SlotView> slots = new ArrayList<>();
        slots.add(null);
        slots.add(new ContainerScan.SimpleSlot("", 64));
        slots.add(new ContainerScan.SimpleSlot("minecraft:stone", 0));
        slots.add(new ContainerScan.SimpleSlot("minecraft:stone", -5));
        slots.add(new ContainerScan.SimpleSlot(null, 0, null));
        slots.add(new ContainerScan.SimpleSlot("minecraft:stone", 12));

        ContainerScan.Result r = ContainerScan.scan(slots);

        assertEquals(1, r.items().size());
        assertEquals(12L, r.items().get("minecraft:stone"));
        assertEquals(1, r.usedSlots());
        assertEquals(6, r.slotsScanned());
    }

    @Test
    @DisplayName("大箱子 containerPos 取坐标较小的一半")
    void largeChestPosUsesSmallerHalf() {
        int[] a = ContainerPos(10, 64, -3);
        int[] b = ContainerPos(9, 64, -3);
        assertEquals(9, ContainerScan.minHalf(a, b)[0]);
        assertEquals(9, ContainerScan.minHalf(b, a)[0], "顺序反过来结果一样");
        assertEquals(64, ContainerScan.minHalf(a, b)[1]);
        assertEquals(-3, ContainerScan.minHalf(a, b)[2]);

        // y 相同、x 相同 → 比 z
        assertEquals(-8, ContainerScan.minHalf(ContainerPos(5, 70, -8), ContainerPos(5, 70, 4))[2]);
        // 完全相同时返回副本，不改原数组
        int[] same = ContainerPos(1, 2, 3);
        int[] out = ContainerScan.minHalf(same, ContainerPos(1, 2, 3));
        out[0] = 99;
        assertEquals(1, same[0], "minHalf 不得改到入参数组");
    }

    @Test
    @DisplayName("items 顺序确定：个数降序，同数按 materialId 升序")
    void itemCountsAreSortedDeterministically() {
        List<ContainerScan.SlotView> slots = new ArrayList<>();
        slots.add(new ContainerScan.SimpleSlot("minecraft:zinc", 64));
        slots.add(new ContainerScan.SimpleSlot("minecraft:apple", 64));
        slots.add(new ContainerScan.SimpleSlot("minecraft:stone", 128));

        List<Contract.ItemCount> counts = ContainerScan.scan(slots).toItemCounts();

        assertEquals("minecraft:stone", counts.get(0).materialId());
        assertEquals("minecraft:apple", counts.get(1).materialId());
        assertEquals("minecraft:zinc", counts.get(2).materialId());
        assertEquals(64L, counts.get(1).count(), "苹果 64 排在小麦 64 之前（materialId 升序）");
        assertEquals(64L, counts.get(2).count());
        assertEquals(128L, counts.get(0).count());
    }

    private static int[] ContainerPos(int x, int y, int z) {
        return new int[] {x, y, z};
    }
}
