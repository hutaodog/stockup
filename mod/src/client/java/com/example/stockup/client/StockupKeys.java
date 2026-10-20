package com.example.stockup.client;

import com.example.stockup.core.StockupKeysInfo;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * 两个快捷键（注册进 vanilla「控制 → 备货清单」，玩家可改）：
 * <ul>
 *   <li>{@code Ctrl+G} —— 打开/关闭「备货任务大图」</li>
 *   <li>{@code Ctrl+H} —— 隐藏/显示 HUD</li>
 * </ul>
 *
 * <p>vanilla 的 {@link KeyMapping} 只能绑单个键，所以「Ctrl+」这半截由模组在
 * {@link #controlDown()} 里判定；lang 里把按键名写成「（Ctrl+G）」，玩家在控制界面看到的就是组合键。
 * 默认值、显示名、旧值迁移规则都在纯 Java 的 {@link StockupKeysInfo} 里（可单测）。
 */
public final class StockupKeys {

    private static final Logger LOGGER = LoggerFactory.getLogger(StockupKeysInfo.MOD_ID);

    /** 「控制」里的分类：备货清单。 */
    public static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath(StockupKeysInfo.MOD_ID, StockupKeysInfo.CATEGORY_KEY));

    /** Ctrl+G：开/关大图。 */
    public static final KeyMapping OPEN_BOARD = new KeyMapping(
            StockupKeysInfo.BOARD_KEY, GLFW.GLFW_KEY_G, CATEGORY);

    /** Ctrl+H：隐藏/显示 HUD（默认键从旧的 5 迁到 h，见 {@link #migrate()}）。 */
    public static final KeyMapping TOGGLE_HUD = new KeyMapping(
            StockupKeysInfo.TOGGLE_HUD_KEY, GLFW.GLFW_KEY_H, CATEGORY);

    private static boolean registered;

    private StockupKeys() {
    }

    /** 只在客户端初始化时调用一次。 */
    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        migrate();
        KeyMappingHelper.registerKeyMapping(OPEN_BOARD);
        KeyMappingHelper.registerKeyMapping(TOGGLE_HUD);
        LOGGER.info("[stockup] 快捷键已注册：{} = {}，{} = {}（类别：{}）",
                StockupKeysInfo.BOARD_KEY, StockupKeysInfo.boardDisplayName(),
                StockupKeysInfo.TOGGLE_HUD_KEY, StockupKeysInfo.toggleHudDisplayName(),
                StockupKeysInfo.CATEGORY_KEY);
    }

    /**
     * 旧配置迁移：1.0.x 的 HUD 开关默认是 {@code key.keyboard.5}，会和快捷栏第 5 格撞车。
     * 读到的还是 5 → 改成 H，并在日志里说清楚（只记一次）。
     *
     * <p>26.2 的 {@link KeyMapping} 没有"读当前绑定的按键名"的公开方法，
     * 用 {@link KeyMapping#matches(InputConstants.Key)} 判断当前绑定是不是 {@code key.keyboard.5}。
     */
    static void migrate() {
        if (TOGGLE_HUD.matches(InputConstants.getKey(StockupKeysInfo.LEGACY_HUD_KEY))) {
            String migrated = StockupKeysInfo.migrateToggleHudKey(StockupKeysInfo.LEGACY_HUD_KEY);
            TOGGLE_HUD.setKey(InputConstants.getKey(migrated));
            LOGGER.warn("[stockup] 检测到旧的 HUD 快捷键 {}（会和快捷栏第 5 格冲突），已自动迁移成 {}（{}）；"
                            + "可在 控制 → 备货清单 里改",
                    StockupKeysInfo.LEGACY_HUD_KEY, StockupKeysInfo.prettyKeyName(migrated), migrated);
        }
    }

    /** {@code InputConstants.Key} 的内部名，如 {@code key.keyboard.h}。 */
    static String keyName(InputConstants.Key key) {
        return key == null ? "" : key.getName();
    }

    /** 现在 Ctrl 是否按着（组合键语义）。 */
    public static boolean controlDown() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) {
            return false;
        }
        return InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_LEFT_CONTROL)
                || InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_RIGHT_CONTROL);
    }

    /** 组合键是否成立（Ctrl + 该按键被点过一次）。 */
    public static boolean consumeWithControl(KeyMapping mapping) {
        boolean pressed = false;
        while (mapping.consumeClick()) {
            pressed = true;
        }
        if (!pressed) {
            return false;
        }
        if (!StockupKeysInfo.REQUIRE_CONTROL) {
            return true;
        }
        boolean ctrl = controlDown();
        if (!ctrl) {
            LOGGER.debug("[stockup] 按了 {} 但没按 Ctrl，忽略", mapping.getTranslatedKeyMessage().getString());
        }
        return ctrl;
    }

    /** 两个键位当前的显示名（给设置界面/日志）。 */
    public static List<String> displayNames() {
        return List.of(
                StockupKeysInfo.boardDisplayName() + "（" + OPEN_BOARD.getTranslatedKeyMessage().getString() + "）",
                StockupKeysInfo.toggleHudDisplayName() + "（" + TOGGLE_HUD.getTranslatedKeyMessage().getString() + "）");
    }
}
