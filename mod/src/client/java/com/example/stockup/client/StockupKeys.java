package com.example.stockup.client;

import com.example.stockup.core.KeyBindings;
import com.example.stockup.core.KeyCombo;
import com.example.stockup.core.StockupKeysInfo;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 三个快捷键（1.2.0）：{@code Ctrl+F7} 备货大图、{@code Ctrl+F9} 模组设置、{@code Ctrl+F10} 隐藏/显示 HUD。
 *
 * <p>默认值换成 F 区是因为实测 {@code G}/{@code H} 被整合里的语音聊天、耐久显示等模组占用。
 * vanilla 的 {@link KeyMapping} 只能绑单个键，所以"Ctrl/Alt/Shift"前缀由模组运行时判定
 * （前缀存在 {@code config/stockup.json} 的 {@code keys} 段）。
 *
 * <p><b>旧默认自动迁移</b>：当前绑定还是 1.0/1.1 的旧默认（{@code G} / {@code H} / {@code 5}）→ 换成新默认并写日志；
 * 玩家自己改过的键<b>原样保留</b>。
 */
public final class StockupKeys {

    private static final Logger LOGGER = LoggerFactory.getLogger(StockupKeysInfo.MOD_ID);

    /** 「控制」里的分类：备货清单。 */
    public static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath(StockupKeysInfo.MOD_ID, StockupKeysInfo.CATEGORY_KEY));

    /** Ctrl+F7：备货任务大图。 */
    public static final KeyMapping OPEN_BOARD = new KeyMapping(
            StockupKeysInfo.KeyAction.BOARD.translationKey(), GLFW.GLFW_KEY_F7, CATEGORY);
    /** Ctrl+F9：模组设置。 */
    public static final KeyMapping OPEN_SETTINGS = new KeyMapping(
            StockupKeysInfo.KeyAction.SETTINGS.translationKey(), GLFW.GLFW_KEY_F9, CATEGORY);
    /** Ctrl+F10：隐藏/显示 HUD。 */
    public static final KeyMapping TOGGLE_HUD = new KeyMapping(
            StockupKeysInfo.KeyAction.HUD.translationKey(), GLFW.GLFW_KEY_F10, CATEGORY);

    private static boolean registered;
    private static boolean applied;

    private StockupKeys() {
    }

    /** 只在客户端初始化时调用一次。 */
    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        KeyMappingHelper.registerKeyMapping(OPEN_BOARD);
        KeyMappingHelper.registerKeyMapping(OPEN_SETTINGS);
        KeyMappingHelper.registerKeyMapping(TOGGLE_HUD);
        LOGGER.info("[stockup] 快捷键已注册：{} = {}，{} = {}，{} = {}（类别：{}）",
                StockupKeysInfo.KeyAction.BOARD.label(), StockupKeysInfo.KeyAction.BOARD.defaultCombo().displayName(),
                StockupKeysInfo.KeyAction.SETTINGS.label(),
                StockupKeysInfo.KeyAction.SETTINGS.defaultCombo().displayName(),
                StockupKeysInfo.KeyAction.HUD.label(), StockupKeysInfo.KeyAction.HUD.defaultCombo().displayName(),
                StockupKeysInfo.CATEGORY_KEY);
    }

    public static KeyMapping mappingOf(StockupKeysInfo.KeyAction action) {
        return switch (action) {
            case BOARD -> OPEN_BOARD;
            case SETTINGS -> OPEN_SETTINGS;
            case HUD -> TOGGLE_HUD;
        };
    }

    /**
     * 把配置里的组合键应用到 KeyMapping：只改"还是旧默认"或"已经等于目标"的情况，
     * 玩家手动改过的键保留不动。
     */
    public static void applyBindings(KeyBindings bindings) {
        if (bindings == null) {
            return;
        }
        boolean firstApply = !applied;
        applied = true;
        for (StockupKeysInfo.KeyAction action : StockupKeysInfo.KeyAction.values()) {
            KeyMapping mapping = mappingOf(action);
            KeyCombo combo = bindings.of(action);
            InputConstants.Key desired = InputConstants.getKey(StockupKeysInfo.keyNameOf(combo));
            if (desired == null) {
                continue;
            }
            if (mapping.matches(desired)) {
                continue; // 已经是目标键
            }
            // 1) 还是旧默认（1.0/1.1 的 G / H / 5）→ 迁移
            boolean applied = false;
            for (String legacyName : action.legacyKeyNames()) {
                InputConstants.Key old = InputConstants.getKey(legacyName);
                if (old != null && mapping.matches(old)) {
                    mapping.setKey(desired);
                    applied = true;
                    if (firstApply) {
                        LOGGER.warn("[stockup] {}", StockupKeysInfo.migrationLog(action, legacyName));
                    }
                    break;
                }
            }
            if (applied) {
                continue;
            }
            // 2) 玩家没动过（还停在 KeyMapping 自己的默认值）→ 以配置为准（用户在设置界面改的组合键）
            if (mapping.matches(mapping.getDefaultKey())) {
                mapping.setKey(desired);
                if (firstApply) {
                    LOGGER.info("[stockup] {} 按配置设成 {}", action.label(), combo.displayName());
                }
                continue;
            }
            // 3) 玩家在 vanilla 控制里手动改过 → 保留他的选择
            if (firstApply) {
                LOGGER.info("[stockup] {} 保留了玩家自定义的按键（当前 {}，配置里的组合键 {}）",
                        action.label(), mapping.getTranslatedKeyMessage().getString(), combo.displayName());
            }
        }
    }

    /** 该组合键对应的键是否被别的 KeyMapping 占着（只能比"目标键"，修饰键前缀枚举不到）。 */
    public static String conflictOwner(StockupKeysInfo.KeyAction action, KeyBindings bindings) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null) {
            return "";
        }
        InputConstants.Key key = InputConstants.getKey(
                StockupKeysInfo.keyNameOf(bindings.of(action)));
        if (key == null) {
            return "";
        }
        KeyMapping self = mappingOf(action);
        for (KeyMapping other : mc.options.keyMappings) {
            if (other == self) {
                continue;
            }
            if (other.matches(key)) {
                return other.getTranslatedKeyMessage().getString();
            }
        }
        return "";
    }

    /** 界面上显示的组合键（修饰键取配置、字母键取配置，两者始终一致）。 */
    public static String displayCombo(StockupKeysInfo.KeyAction action, KeyBindings bindings) {
        return bindings.of(action).displayName();
    }

    // ------------------------------------------------------------ 组合键判定

    /** 该动作的组合键是否刚被按下（修饰键严格匹配）。 */
    public static boolean consume(StockupKeysInfo.KeyAction action, KeyBindings bindings) {
        KeyMapping mapping = mappingOf(action);
        boolean pressed = false;
        while (mapping.consumeClick()) {
            pressed = true;
        }
        if (!pressed) {
            return false;
        }
        KeyCombo combo = bindings.of(action);
        return combo.ctrl() == ctrlDown() && combo.alt() == altDown() && combo.shift() == shiftDown();
    }

    public static boolean ctrlDown() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) {
            return false;
        }
        return InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_LEFT_CONTROL)
                || InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_RIGHT_CONTROL);
    }

    public static boolean altDown() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) {
            return false;
        }
        return InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_LEFT_ALT)
                || InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_RIGHT_ALT);
    }

    public static boolean shiftDown() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) {
            return false;
        }
        return InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_LEFT_SHIFT)
                || InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_RIGHT_SHIFT);
    }

    // ------------------------------------------------------------ 捕获新组合键

    /** GLFW 键码 → 短 token（{@code GLFW_KEY_F7} → {@code f7}）。 */
    public static String tokenOf(int glfwKey) {
        if (glfwKey <= 0) {
            return "";
        }
        try {
            String name = InputConstants.Type.KEYSYM.getOrCreate(glfwKey).getName();
            String prefix = "key.keyboard.";
            return name.startsWith(prefix) ? name.substring(prefix.length()) : name;
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** 设置界面捕获到"按下的键 + 当前修饰键"后构造组合键；键不可用返回 null。 */
    public static KeyCombo capture(int glfwKey, boolean ctrl, boolean alt, boolean shift) {
        String token = tokenOf(glfwKey);
        if (token.isEmpty()) {
            return null;
        }
        KeyCombo combo = KeyCombo.of(ctrl, alt, shift, token);
        return combo.isValid() ? combo : null;
    }

    /** 把捕获到的组合键写进 KeyMapping（立即生效）。 */
    public static void applyOne(StockupKeysInfo.KeyAction action, KeyCombo combo) {
        if (combo == null) {
            return;
        }
        InputConstants.Key key = InputConstants.getKey(StockupKeysInfo.keyNameOf(combo));
        if (key != null) {
            mappingOf(action).setKey(key);
        }
    }

    /** 三个键位当前的显示（日志/调试用）。 */
    public static String describe() {
        return "大图=" + OPEN_BOARD.getTranslatedKeyMessage().getString()
                + " 设置=" + OPEN_SETTINGS.getTranslatedKeyMessage().getString()
                + " HUD=" + TOGGLE_HUD.getTranslatedKeyMessage().getString();
    }
}
