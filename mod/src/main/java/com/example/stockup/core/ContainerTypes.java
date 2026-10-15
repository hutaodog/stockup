package com.example.stockup.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 支持「一键入库」的原版容器类型表（纯 Java，键是方块 id 字符串）。
 *
 * <p>覆盖任务书 §2 列的全部 12 类：木桶 / 箱子 / 大箱子 / 陷阱箱 / 潜影盒 / 漏斗 / 发射器 /
 * 投掷器 / 熔炉 / 烟熏炉 / 高炉 / 酿造台。石头等非容器 → {@link #isSupported(String)} 为 false，
 * 容器界面就不会出现【开始入库】按钮。
 *
 * <p>MC 侧另有一份按 {@code Blocks.*} 常量建的表（client 包的 VanillaContainers），
 * 编译期就会校验两边 id 一致，避免这里手写字符串写错。
 */
public final class ContainerTypes {

    private ContainerTypes() {
    }

    /** 「大箱子」不是独立方块 id，命中 chest 时按 54 格算（由扫描方传两半的槽位决定）。 */
    public static final String CHEST = "minecraft:chest";
    public static final String TRAPPED_CHEST = "minecraft:trapped_chest";

    private static final Map<String, Integer> CAPACITY_SLOTS = new LinkedHashMap<>();

    static {
        put("minecraft:barrel", 27);
        put(CHEST, 27);
        put(TRAPPED_CHEST, 27);
        put("minecraft:shulker_box", 27);
        for (String color : new String[] {"white", "orange", "magenta", "light_blue", "yellow", "lime", "pink",
                "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"}) {
            put("minecraft:" + color + "_shulker_box", 27);
        }
        put("minecraft:hopper", 5);
        put("minecraft:dispenser", 9);
        put("minecraft:dropper", 9);
        put("minecraft:furnace", 3);
        put("minecraft:smoker", 3);
        put("minecraft:blast_furnace", 3);
        put("minecraft:brewing_stand", 5);
        put("minecraft:crafter", 9);
    }

    private static void put(String blockId, int slots) {
        CAPACITY_SLOTS.put(blockId, slots);
    }

    /** 是不是可以一键入库的原版容器。 */
    public static boolean isSupported(String blockId) {
        return blockId != null && CAPACITY_SLOTS.containsKey(normalize(blockId));
    }

    /** 该容器的格数；不支持则返回 0。 */
    public static int capacitySlots(String blockId) {
        Integer slots = blockId == null ? null : CAPACITY_SLOTS.get(normalize(blockId));
        return slots == null ? 0 : slots.intValue();
    }

    /** 全部支持的方块 id（只读）。 */
    public static Set<String> supportedIds() {
        return Set.copyOf(CAPACITY_SLOTS.keySet());
    }

    /** 补齐命名空间，`barrel` → `minecraft:barrel`。 */
    public static String normalize(String blockId) {
        if (blockId == null) {
            return "";
        }
        String id = blockId.trim().toLowerCase(java.util.Locale.ROOT);
        return id.indexOf(':') >= 0 ? id : "minecraft:" + id;
    }

    /** 服务端 containerType 字段值：完整方块 id，如 {@code minecraft:barrel}。 */
    public static String containerTypeOf(String blockId) {
        return normalize(blockId);
    }

    /** 大箱子（两半）容量：54 格。 */
    public static int largeChestSlots() {
        return 54;
    }
}
