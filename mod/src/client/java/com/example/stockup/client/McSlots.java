package com.example.stockup.client;

import com.example.stockup.core.ContainerScan;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.ArrayList;
import java.util.List;

/**
 * 把 26.2 的容器菜单适配成 core 层的 {@link ContainerScan.SlotView}。
 *
 * <p>走泛化路径：遍历 {@code menu.slots}，只排除玩家背包（{@code Inventory}），
 * 其余只要是原版 {@link Container} 就算进容器格子 —— 所以木桶/箱子/大箱子（54 格）/
 * 陷阱箱/潜影盒/漏斗/发射器/投掷器/熔炉/烟熏炉/高炉/酿造台一套代码全覆盖，不针对单一方块写死。
 * 潜影盒内容物从 {@code DataComponents.CONTAINER} 里读出来交给 core 汇总。
 */
public final class McSlots {

    private McSlots() {
    }

    /** 容器自己的格子（不含玩家背包 36 格）。 */
    public static List<ContainerScan.SlotView> containerSlots(AbstractContainerMenu menu) {
        List<ContainerScan.SlotView> out = new ArrayList<>();
        if (menu == null) {
            return out;
        }
        for (Slot slot : menu.slots) {
            if (slot == null || !(slot.container instanceof Container)) {
                continue;
            }
            if (slot.container instanceof Inventory) {
                continue; // 玩家背包不算容器内容
            }
            out.add(new SlotAdapter(slot));
        }
        return out;
    }

    /** 物品注册表 id，如 {@code minecraft:diamond}。 */
    public static String idOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id == null ? "" : id.toString();
    }

    /** 潜影盒等物品自带的内容物（没有就空表）。 */
    public static List<ContainerScan.NestedStack> contentsOf(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.has(DataComponents.CONTAINER)) {
            return List.of();
        }
        ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
        if (contents == null) {
            return List.of();
        }
        List<ContainerScan.NestedStack> out = new ArrayList<>();
        for (ItemStack inner : contents.nonEmptyItemCopyStream().toList()) {
            if (inner == null || inner.isEmpty()) {
                continue;
            }
            out.add(new ContainerScan.NestedStack(idOf(inner), inner.getCount()));
        }
        return out;
    }

    /** 按 id 找物品（HUD 图标用），找不到返回 EMPTY。 */
    public static ItemStack iconFor(String materialId) {
        if (materialId == null || materialId.isEmpty()) {
            return ItemStack.EMPTY;
        }
        Identifier id = Identifier.tryParse(materialId);
        if (id == null) {
            return ItemStack.EMPTY;
        }
        return BuiltInRegistries.ITEM.getOptional(id)
                .map(item -> new ItemStack(item))
                .orElse(ItemStack.EMPTY);
    }

    /** 按 id 找图标；注册表里没有就退回一个有方块图标的占位（大图界面用）。 */
    public static ItemStack iconOrPlaceholder(String materialId) {
        ItemStack icon = iconFor(materialId);
        return icon.isEmpty() ? new ItemStack(net.minecraft.world.item.Items.BARRIER) : icon;
    }

    /** 单个槽位的只读适配。 */
    private record SlotAdapter(Slot slot) implements ContainerScan.SlotView {

        @Override
        public String itemId() {
            return idOf(slot.getItem());
        }

        @Override
        public long count() {
            ItemStack stack = slot.getItem();
            return stack == null || stack.isEmpty() ? 0L : stack.getCount();
        }

        @Override
        public List<ContainerScan.NestedStack> contents() {
            return contentsOf(slot.getItem());
        }
    }
}
