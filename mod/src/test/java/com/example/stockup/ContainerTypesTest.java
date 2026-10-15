package com.example.stockup;

import com.example.stockup.core.ContainerTypes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ④ 只有原版容器才出【开始入库】按钮：石头等非容器必须为 false。 */
class ContainerTypesTest {

    @Test
    @DisplayName("④ 石头/空气/泥土等非容器不出按钮")
    void stoneAndOtherNonContainersAreRejected() {
        assertFalse(ContainerTypes.isSupported("minecraft:stone"), "石头不是容器");
        assertFalse(ContainerTypes.isSupported("minecraft:air"));
        assertFalse(ContainerTypes.isSupported("minecraft:dirt"));
        assertFalse(ContainerTypes.isSupported("minecraft:grass_block"));
        assertFalse(ContainerTypes.isSupported("minecraft:crafting_table"), "工作台不是容器扫描对象");
        assertFalse(ContainerTypes.isSupported("minecraft:ender_chest"), "末影箱不在任务书清单里");
        assertFalse(ContainerTypes.isSupported(""));
        assertFalse(ContainerTypes.isSupported(null));
        assertEquals(0, ContainerTypes.capacitySlots("minecraft:stone"));
    }

    @Test
    @DisplayName("任务书 §2 列的 12 类容器全部支持，容量正确")
    void allListedContainersAreSupported() {
        assertEquals(27, ContainerTypes.capacitySlots("minecraft:barrel"));
        assertEquals(27, ContainerTypes.capacitySlots("minecraft:chest"));
        assertEquals(27, ContainerTypes.capacitySlots("minecraft:trapped_chest"));
        assertEquals(27, ContainerTypes.capacitySlots("minecraft:shulker_box"));
        assertEquals(5, ContainerTypes.capacitySlots("minecraft:hopper"));
        assertEquals(9, ContainerTypes.capacitySlots("minecraft:dispenser"));
        assertEquals(9, ContainerTypes.capacitySlots("minecraft:dropper"));
        assertEquals(3, ContainerTypes.capacitySlots("minecraft:furnace"));
        assertEquals(3, ContainerTypes.capacitySlots("minecraft:smoker"));
        assertEquals(3, ContainerTypes.capacitySlots("minecraft:blast_furnace"));
        assertEquals(5, ContainerTypes.capacitySlots("minecraft:brewing_stand"));
        assertEquals(54, ContainerTypes.largeChestSlots(), "大箱子两半共 54 格");

        for (String id : new String[] {"minecraft:barrel", "minecraft:chest", "minecraft:trapped_chest",
                "minecraft:shulker_box", "minecraft:hopper", "minecraft:dispenser", "minecraft:dropper",
                "minecraft:furnace", "minecraft:smoker", "minecraft:blast_furnace", "minecraft:brewing_stand"}) {
            assertTrue(ContainerTypes.isSupported(id), id + " 必须支持");
        }
    }

    @Test
    @DisplayName("16 色潜影盒全部支持")
    void allShulkerBoxColorsAreSupported() {
        for (String color : new String[] {"white", "orange", "magenta", "light_blue", "yellow", "lime", "pink",
                "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"}) {
            String id = "minecraft:" + color + "_shulker_box";
            assertTrue(ContainerTypes.isSupported(id), id + " 必须支持");
            assertEquals(27, ContainerTypes.capacitySlots(id));
        }
    }

    @Test
    @DisplayName("id 归一化：缺命名空间补 minecraft:，大小写不敏感")
    void normalizeAddsNamespace() {
        assertEquals("minecraft:barrel", ContainerTypes.normalize("barrel"));
        assertEquals("minecraft:barrel", ContainerTypes.normalize("  BARREL "));
        assertEquals("minecraft:container_type", ContainerTypes.normalize("minecraft:container_type"));
        assertTrue(ContainerTypes.isSupported("chest"));
        assertEquals("minecraft:barrel", ContainerTypes.containerTypeOf("BARREL"));
    }
}
