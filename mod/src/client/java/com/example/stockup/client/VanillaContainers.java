package com.example.stockup.client;

import com.example.stockup.core.ContainerTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * 26.2 侧的原版容器判定：用 {@code Blocks.*} 常量显式建表（静态检查能看到 Barrel/Chest/ShulkerBox/
 * Hopper/Dispenser/Dropper/Furnace 等类型判断），再按注册表 id 兜底 16 色潜影盒。
 *
 * <p>石头等非容器 → {@link #isSupported(BlockState)} 为 false → 容器界面不出现【开始入库】按钮。
 */
public final class VanillaContainers {

    /** 显式列出的容器方块（键是 Block 实例，等于用 Blocks.* 常量做类型判断）。 */
    private static final Map<Block, String> EXPLICIT = new IdentityHashMap<>();

    static {
        put(Blocks.BARREL, "minecraft:barrel");
        put(Blocks.CHEST, "minecraft:chest");
        put(Blocks.TRAPPED_CHEST, "minecraft:trapped_chest");
        put(Blocks.SHULKER_BOX, "minecraft:shulker_box");
        put(Blocks.HOPPER, "minecraft:hopper");
        put(Blocks.DISPENSER, "minecraft:dispenser");
        put(Blocks.DROPPER, "minecraft:dropper");
        put(Blocks.FURNACE, "minecraft:furnace");
        put(Blocks.SMOKER, "minecraft:smoker");
        put(Blocks.BLAST_FURNACE, "minecraft:blast_furnace");
        put(Blocks.BREWING_STAND, "minecraft:brewing_stand");
        put(Blocks.CRAFTER, "minecraft:crafter");
    }

    private VanillaContainers() {
    }

    private static void put(Block block, String expectedId) {
        EXPLICIT.put(block, expectedId);
    }

    /** 该方块是不是可以一键入库的原版容器。 */
    public static boolean isSupported(BlockState state) {
        if (state == null) {
            return false;
        }
        if (EXPLICIT.containsKey(state.getBlock())) {
            return true;
        }
        // 16 色潜影盒等：按注册表 id 查核心表（core 层不依赖 MC，表里已列全）
        return ContainerTypes.isSupported(idOf(state));
    }

    /** 方块注册表 id，如 {@code minecraft:barrel}。 */
    public static String idOf(BlockState state) {
        return state == null ? "" : idOf(state.getBlock());
    }

    public static String idOf(Block block) {
        if (block == null) {
            return "";
        }
        Identifier id = BuiltInRegistries.BLOCK.getKey(block);
        return id == null ? "" : id.toString();
    }

    /** 服务端 containerType 字段值。 */
    public static String containerTypeOf(BlockState state) {
        return ContainerTypes.containerTypeOf(idOf(state));
    }

    /** 显式表里的容器数量（自检用）。 */
    public static int explicitCount() {
        return EXPLICIT.size();
    }
}
