package com.example.stockup.core;

import java.util.Locale;

/**
 * 检索面板左侧竖排的分类（照 `analysis\crops\store_A.jpg` / `store_B.jpg` 的图标列）：
 * 红石 / 工具·矿物 / 战斗 / 食物 / 材料 / 杂项，最下方漏斗 = 全部。
 */
public enum ItemCategory {

    REDSTONE("红石", "红石方块"),
    TOOLS("工具", "工具与矿物"),
    COMBAT("战斗", "战斗"),
    FOOD("食物", "食物"),
    MATERIALS("材料", "材料"),
    MISC("杂项", "杂项"),
    /** 最下方漏斗图标：全部/汇总。 */
    ALL("全部", "全部物品");

    private final String displayName;
    private final String panelName;

    ItemCategory(String displayName, String panelName) {
        this.displayName = displayName;
        this.panelName = panelName;
    }

    /** 图标 tooltip / 搜索框提示用的短名。 */
    public String displayName() {
        return displayName;
    }

    /** 面板底行前缀，例如 {@code 红石方块 5,183 / 8,640}。 */
    public String panelName() {
        return panelName;
    }

    /** 面板底行完整文本。 */
    public String panelLine(long used, long capacity) {
        return StackMath.panelLine(panelName, used, capacity);
    }

    /**
     * 按物品 id 猜分类（启发式，够检索面板用；不做数据包驱动的完整归类）。
     */
    public static ItemCategory classify(String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return MISC;
        }
        String id = itemId.toLowerCase(Locale.ROOT);
        int colon = id.indexOf(':');
        String path = colon >= 0 ? id.substring(colon + 1) : id;

        if (containsAny(path, "redstone", "repeater", "comparator", "piston", "observer", "dispenser", "dropper",
                "hopper", "lever", "button", "pressure_plate", "torch", "lamp", "target", "daylight_detector",
                "tripwire", "note_block", "rail", "minecart", "copper_bulb", "crafter", "sculk_sensor", "lightning_rod")) {
            return REDSTONE;
        }
        if (containsAny(path, "pickaxe", "shovel", "axe", "hoe", "shears", "flint_and_steel", "bucket",
                "fishing_rod", "brush", "spyglass", "compass", "clock", "name_tag", "lead", "saddle")) {
            return TOOLS;
        }
        if (containsAny(path, "sword", "bow", "arrow", "shield", "helmet", "chestplate", "leggings", "boots",
                "trident", "crossbow", "tnt", "firework", "spectral")) {
            return COMBAT;
        }
        if (containsAny(path, "apple", "bread", "carrot", "potato", "beef", "porkchop", "chicken", "mutton",
                "cod", "salmon", "cookie", "cake", "pie", "stew", "soup", "melon_slice", "berries", "honey",
                "kelp", "sugar", "cocoa", "mushroom_stew", "rabbit", "egg")) {
            return FOOD;
        }
        if (containsAny(path, "ingot", "nugget", "diamond", "emerald", "netherite", "copper", "iron_", "gold_",
                "stick", "string", "leather", "coal", "charcoal", "lapis", "quartz", "amethyst", "raw_",
                "bone", "blaze_rod", "gunpowder", "slime_ball", "clay_ball", "brick", "flint", "paper",
                "glass_pane", "shard", "scrap", "obsidian", "dye")) {
            return MATERIALS;
        }
        return MISC;
    }

    private static boolean containsAny(String path, String... needles) {
        for (String n : needles) {
            if (path.contains(n)) {
                return true;
            }
        }
        return false;
    }
}
