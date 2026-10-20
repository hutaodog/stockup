package com.example.stockup.client;

import com.example.stockup.core.HudSettings;
import com.example.stockup.core.KeyBindings;
import com.example.stockup.core.KeyCombo;
import com.example.stockup.core.ModSession;
import com.example.stockup.core.StockupCommand;
import com.example.stockup.core.StockupKeysInfo;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * 设置界面（1.2.0）：HUD 外观 + **快捷键**，所有改动即时生效并写回 {@code config/stockup.json}。
 *
 * <p>可改：HUD 显示、透明度（5% 步进）、缩放（0.1× 步进）、每列行数、背景板、排序、
 * 三个快捷键（点右边按钮进入「按下新的组合键…」捕获态，支持 Ctrl/Alt/Shift + 任意键，Esc 取消）。
 * 只读：baseUrl / token 状态 / UUID / 配对状态（改这些仍走 {@code /stockup url|token}）。
 */
public class SettingsScreen extends Screen {

    private static final int PANEL_W = 460;
    private static final int PAD = 8;
    private static final int DIM = 0xC0000000;
    private static final int PANEL_BG = 0xF0121418;
    private static final int HEADER_BG = 0xFF232833;
    private static final int ROW_BG = 0xFF1B1E24;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int TEXT_DIM = 0xFF9AA4B2;
    private static final int GREEN = 0xFF5BD75B;
    private static final int ORANGE = 0xFFFFA033;
    private static final int WARN = 0xFFE8C24D;

    private final ModSession session;
    private final Screen parent;
    private int panelX;
    private int panelY;
    private int panelH;

    /** 正在捕获新组合键的动作；null = 不在捕获态。 */
    private StockupKeysInfo.KeyAction capturing;
    private String toast = "";
    private long toastUntil;

    public SettingsScreen(ModSession session, Screen parent) {
        super(Component.literal("备货清单设置"));
        this.session = session;
        this.parent = parent;
    }

    private boolean editable() {
        return session != null;
    }

    private HudSettings settings() {
        return session == null ? HudSettings.defaults() : session.hudSettings();
    }

    private KeyBindings bindings() {
        return session == null ? KeyBindings.defaults() : session.keyBindings();
    }

    private void apply(HudSettings next) {
        if (session != null) {
            session.updateHudSettings(next);
        }
    }

    // ------------------------------------------------------------ 构建

    @Override
    protected void init() {
        panelX = (width - PANEL_W) / 2;
        panelH = Math.max(260, height - 60);
        panelY = (height - panelH) / 2;

        HudSettings s = settings();
        int x = panelX + 150;
        int y = panelY + 30;

        addRenderableWidget(toggle(x, y, 96, "HUD：" + (s.visible() ? "显示" : "隐藏"),
                () -> s.withVisible(!settings().visible())));

        addRenderableWidget(step(x, y + 24, "-", () -> settings().stepOpacity(-1)));
        addRenderableWidget(step(x + 28, y + 24, "+", () -> settings().stepOpacity(1)));
        addRenderableWidget(step(x + 56, y + 24, "重置", () -> settings().withOpacity(HudSettings.DEFAULT_OPACITY)));

        addRenderableWidget(step(x, y + 48, "-", () -> settings().stepScale(-1)));
        addRenderableWidget(step(x + 28, y + 48, "+", () -> settings().stepScale(1)));
        addRenderableWidget(step(x + 56, y + 48, "重置", () -> settings().withScale(HudSettings.DEFAULT_SCALE)));

        addRenderableWidget(toggle(x, y + 72, 96, "行数：" + s.maxRows(), () -> settings().nextMaxRows()));
        addRenderableWidget(toggle(x, y + 96, 96, "背景板：" + (s.showBackground() ? "开" : "关"),
                () -> settings().withShowBackground(!settings().showBackground())));
        addRenderableWidget(toggle(x, y + 120, 96, "排序：" + s.sort().displayName(),
                () -> settings().withSort(settings().sort().next())));

        // 快捷键三行：点一下就进捕获态
        int keyY = y + 150;
        for (StockupKeysInfo.KeyAction action : StockupKeysInfo.KeyAction.values()) {
            String label = capturing == action ? "按下新的组合键…"
                    : StockupKeys.displayCombo(action, bindings());
            Button button = Button.builder(Component.literal(label), b -> {
                capturing = action;
                showToast("按下新的组合键（Ctrl/Alt/Shift + 任意键），Esc 取消");
                rebuildWidgets();
            }).bounds(x, keyY, 150, 18).build();
            button.active = editable();
            addRenderableWidget(button);
            keyY += 22;
        }

        Button reset = Button.builder(Component.literal("恢复默认"), b -> {
            apply(HudSettings.defaults());
            if (editable()) {
                for (StockupKeysInfo.KeyAction action : StockupKeysInfo.KeyAction.values()) {
                    applyKey(action, action.defaultCombo(), false);
                }
            }
            rebuildWidgets();
        }).bounds(panelX + PAD, panelY + panelH - 26, 82, 20).build();
        reset.active = editable();
        addRenderableWidget(reset);

        addRenderableWidget(Button.builder(Component.literal("返回"), b -> back())
                .bounds(panelX + PANEL_W - PAD - 82, panelY + panelH - 26, 82, 20).build());
    }

    private Button toggle(int x, int y, int w, String label, java.util.function.Supplier<HudSettings> next) {
        Button button = Button.builder(Component.literal(label), b -> {
            apply(next.get());
            rebuildWidgets();
        }).bounds(x, y, w, 18).build();
        button.active = editable();
        return button;
    }

    private Button step(int x, int y, String label, java.util.function.Supplier<HudSettings> next) {
        Button button = Button.builder(Component.literal(label), b -> {
            apply(next.get());
            rebuildWidgets();
        }).bounds(x, y, label.length() > 1 ? 44 : 24, 18).build();
        button.active = editable();
        return button;
    }

    // ------------------------------------------------------------ 键位改动

    private void applyKey(StockupKeysInfo.KeyAction action, KeyCombo combo, boolean withToast) {
        if (combo == null || session == null) {
            showToast("这个键用不了，换一个");
            return;
        }
        session.updateKeyBindings(session.keyBindings().with(action, combo));
        StockupKeys.applyOne(action, combo);
        if (withToast) {
            String owner = StockupKeys.conflictOwner(action, session.keyBindings());
            showToast(owner.isEmpty()
                    ? action.label() + " 已设为 " + combo.displayName()
                    : action.label() + " 已设为 " + combo.displayName() + "；"
                            + StockupKeysInfo.conflictWarning(owner));
        }
    }

    private void showToast(String message) {
        toast = message;
        toastUntil = System.currentTimeMillis() + 3000L;
    }

    // ------------------------------------------------------------ 渲染

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, DIM);
        g.fill(panelX, panelY, panelX + PANEL_W, panelY + panelH, PANEL_BG);
        g.fill(panelX, panelY, panelX + PANEL_W, panelY + 24, HEADER_BG);
        g.text(font, "备货清单设置", panelX + PAD, panelY + 8, TEXT, true);
        g.text(font, "改完立即生效并写回 config/stockup.json", panelX + PAD + 92, panelY + 8, TEXT_DIM, true);

        HudSettings s = settings();
        int y = panelY + 30;
        g.text(font, "HUD 显示", panelX + PAD, y + 5, TEXT, true);
        g.text(font, "透明度", panelX + PAD, y + 29, TEXT, true);
        g.text(font, percent(s.opacity()), panelX + 150 + 104, y + 29, GREEN, true);
        g.text(font, "缩放", panelX + PAD, y + 53, TEXT, true);
        g.text(font, String.format("%.2f×", s.scale()), panelX + 150 + 104, y + 53, GREEN, true);
        g.text(font, "每列行数", panelX + PAD, y + 77, TEXT, true);
        g.text(font, "背景板", panelX + PAD, y + 101, TEXT, true);
        g.text(font, "排序方式", panelX + PAD, y + 125, TEXT, true);

        // 快捷键区块
        int keyY = y + 150;
        g.fill(panelX + 4, keyY - 10, panelX + PANEL_W - 4, keyY - 9, 0x40FFFFFF);
        for (StockupKeysInfo.KeyAction action : StockupKeysInfo.KeyAction.values()) {
            g.fill(panelX + 4, keyY, panelX + 146, keyY + 18,
                    capturing == action ? 0xFF3A4A2A : ROW_BG);
            g.text(font, action.label(), panelX + PAD, keyY + 5, TEXT, true);
            keyY += 22;
        }

        if (!editable()) {
            g.text(font, "还没进世界：现在只能看，进世界后才能改", panelX + PAD, keyY + 2, WARN, true);
        } else if (capturing != null) {
            g.text(font, "正在捕获「" + capturing.label() + "」的新组合键…（Esc 取消）",
                    panelX + PAD, keyY + 2, WARN, true);
        } else {
            g.text(font, "点右边按钮改键（Ctrl/Alt/Shift + 任意键）", panelX + PAD, keyY + 2, TEXT_DIM, true);
        }

        // 只读信息
        StockupCommand.StatusView view = StockupClient.statusView();
        int infoY = keyY + 16;
        g.text(font, "只读信息（要改请用 /stockup url|token）", panelX + PAD, infoY, TEXT_DIM, true);
        g.text(font, "baseUrl：" + view.baseUrl() + "（" + view.baseUrlSource() + "）",
                panelX + PAD, infoY + 12, TEXT, true);
        g.text(font, "令牌：" + (view.tokenConfigured() ? "已配置（" + view.tokenSource() + "）" : "未配置"),
                panelX + PAD, infoY + 24, view.tokenConfigured() ? GREEN : ORANGE, true);
        g.text(font, "UUID：" + view.playerUuid(), panelX + PAD, infoY + 36, TEXT, true);
        g.text(font, "配对：" + view.pairText(), panelX + PAD, infoY + 48,
                view.bound() ? GREEN : ORANGE, true);

        if (!toast.isEmpty() && System.currentTimeMillis() < toastUntil) {
            int tw = font.width(toast) + 12;
            int tx = panelX + (PANEL_W - tw) / 2;
            int ty = panelY + panelH - 40;
            g.fill(tx, ty, tx + tw, ty + 16, 0xE0202430);
            g.text(font, toast, tx + 6, ty + 4, WARN, true);
        }
    }

    private static String percent(double value) {
        return Math.round(value * 100.0) + "%";
    }

    // ------------------------------------------------------------ 输入

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (capturing != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                capturing = null;
                showToast("已取消按键捕获");
                rebuildWidgets();
                return true;
            }
            // 只按修饰键不算，继续等
            if (key == GLFW.GLFW_KEY_LEFT_CONTROL || key == GLFW.GLFW_KEY_RIGHT_CONTROL
                    || key == GLFW.GLFW_KEY_LEFT_SHIFT || key == GLFW.GLFW_KEY_RIGHT_SHIFT
                    || key == GLFW.GLFW_KEY_LEFT_ALT || key == GLFW.GLFW_KEY_RIGHT_ALT) {
                return true;
            }
            KeyCombo combo = StockupKeys.capture(key, StockupKeys.ctrlDown(), StockupKeys.altDown(),
                    StockupKeys.shiftDown());
            StockupKeysInfo.KeyAction action = capturing;
            capturing = null;
            applyKey(action, combo, true);
            rebuildWidgets();
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            back();
            return true;
        }
        return super.keyPressed(event);
    }

    private void back() {
        if (minecraft != null) {
            minecraft.setScreenAndShow(parent);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** 设置项顺序（给文档/自测参考）。 */
    public static List<String> items() {
        return List.of("HUD 显示", "透明度", "缩放", "每列行数", "背景板", "排序方式",
                "快捷键：备货大图", "快捷键：模组设置", "快捷键：隐藏/显示 HUD");
    }
}
