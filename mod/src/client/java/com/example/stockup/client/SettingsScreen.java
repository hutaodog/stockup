package com.example.stockup.client;

import com.example.stockup.core.HudSettings;
import com.example.stockup.core.KeyBindings;
import com.example.stockup.core.KeyCombo;
import com.example.stockup.core.ModSession;
import com.example.stockup.core.Reconnect;
import com.example.stockup.core.SecretMask;
import com.example.stockup.core.SettingsTab;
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
 * 设置界面（1.3.0）：四个标签页 —— 外观 / 快捷键 / 连接与配对 / 关于。
 *
 * <p>所有改动即时生效并写回 {@code config/stockup.json}；连接与配对页只读（改 token 不在这里做，
 * 避免误操作），只提供「立即重连」与「打开任务大图」两个按钮。
 */
public class SettingsScreen extends Screen {

    private static final int PANEL_W = 470;
    private static final int PAD = 8;
    private static final int TAB_H = 18;
    private static final int DIM = 0xC0000000;
    private static final int PANEL_BG = 0xF0121418;
    private static final int HEADER_BG = 0xFF232833;
    private static final int ROW_BG = 0xFF1B1E24;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int TEXT_DIM = 0xFF9AA4B2;
    private static final int GREEN = 0xFF5BD75B;
    private static final int ORANGE = 0xFFFFA033;
    private static final int WARN = 0xFFE8C24D;
    private static final int LINK = 0xFF7FB2FF;

    private static final String PROJECT_URL = "https://github.com/";

    private final ModSession session;
    private final Screen parent;
    private SettingsTab tab = SettingsTab.defaultTab();
    private int panelX;
    private int panelY;
    private int panelH;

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
        panelH = Math.max(280, height - 50);
        panelY = (height - panelH) / 2;

        int tabX = panelX + PAD;
        int tabY = panelY + 24;
        int tabW = (PANEL_W - PAD * 2 - 3 * 4) / 4;
        for (SettingsTab value : SettingsTab.values()) {
            Button button = Button.builder(Component.literal(value.label()), b -> {
                tab = value;
                capturing = null;
                rebuildWidgets();
            }).bounds(tabX, tabY, tabW, TAB_H).build();
            button.active = tab != value;
            addRenderableWidget(button);
            tabX += tabW + 4;
        }

        switch (tab) {
            case APPEARANCE -> initAppearance();
            case KEYS -> initKeys();
            case CONNECTION -> initConnection();
            case ABOUT -> initAbout();
        }

        addRenderableWidget(Button.builder(Component.literal("恢复默认"), b -> {
            apply(HudSettings.defaults());
            if (editable()) {
                for (StockupKeysInfo.KeyAction action : StockupKeysInfo.KeyAction.values()) {
                    applyKey(action, action.defaultCombo(), false);
                }
            }
            rebuildWidgets();
        }).bounds(panelX + PAD, panelY + panelH - 26, 82, 20).build());

        addRenderableWidget(Button.builder(Component.literal("返回"), b -> back())
                .bounds(panelX + PANEL_W - PAD - 82, panelY + panelH - 26, 82, 20).build());
    }

    private int contentY() {
        return panelY + 24 + TAB_H + 10;
    }

    private void initAppearance() {
        HudSettings s = settings();
        int x = panelX + 150;
        int y = contentY();
        addRenderableWidget(button(x, y, 96, "HUD：" + (s.visible() ? "显示" : "隐藏"),
                () -> settings().withVisible(!settings().visible())));
        addRenderableWidget(button(x, y + 24, 24, "-", () -> settings().stepOpacity(-1)));
        addRenderableWidget(button(x + 28, y + 24, 24, "+", () -> settings().stepOpacity(1)));
        addRenderableWidget(button(x + 56, y + 24, 44, "重置",
                () -> settings().withOpacity(HudSettings.DEFAULT_OPACITY)));
        addRenderableWidget(button(x, y + 48, 24, "-", () -> settings().stepScale(-1)));
        addRenderableWidget(button(x + 28, y + 48, 24, "+", () -> settings().stepScale(1)));
        addRenderableWidget(button(x + 56, y + 48, 44, "重置",
                () -> settings().withScale(HudSettings.DEFAULT_SCALE)));
        addRenderableWidget(button(x, y + 72, 96, "行数：" + s.maxRows(), () -> settings().nextMaxRows()));
        addRenderableWidget(button(x, y + 96, 96, "紧凑模式：" + (s.compact() ? "开" : "关"),
                () -> settings().toggleCompact()));
        addRenderableWidget(button(x, y + 120, 96, "背景板：" + (s.showBackground() ? "开" : "关"),
                () -> settings().withShowBackground(!settings().showBackground())));
        addRenderableWidget(button(x, y + 144, 96, "排序：" + s.sort().displayName(),
                () -> settings().withSort(settings().sort().next())));
        // 1.3.1：位置调整
        addRenderableWidget(button(x, y + 168, 96, "调整位置…", null, () -> {
            if (minecraft != null) {
                minecraft.setScreenAndShow(new HudPositionScreen(session, this));
            }
        }));
    }

    private void initKeys() {
        int x = panelX + 150;
        int y = contentY() + 8;
        for (StockupKeysInfo.KeyAction action : StockupKeysInfo.KeyAction.values()) {
            String label = capturing == action ? "按下新的组合键…"
                    : StockupKeys.displayCombo(action, bindings());
            Button button = Button.builder(Component.literal(label), b -> {
                capturing = action;
                showToast("按下新的组合键（Ctrl/Alt/Shift + 任意键），Esc 取消");
                rebuildWidgets();
            }).bounds(x, y, 150, 18).build();
            button.active = editable();
            addRenderableWidget(button);
            y += 22;
        }
    }

    private void initConnection() {
        int y = contentY() + 78;
        Button reconnect = Button.builder(Component.literal("立即重连"), b -> {
            if (session != null) {
                session.reconnectAsync();
                showToast("正在重连…结果会打到聊天栏");
            }
        }).bounds(panelX + PAD, y, 90, 18).build();
        reconnect.active = editable();
        addRenderableWidget(reconnect);

        Button board = Button.builder(Component.literal("打开任务大图"), b -> {
            if (session != null) {
                StockupClient.openBoard();
            }
        }).bounds(panelX + PAD + 96, y, 110, 18).build();
        board.active = editable();
        addRenderableWidget(board);
    }

    private void initAbout() {
        int y = contentY() + 70;
        addRenderableWidget(Button.builder(Component.literal("打开项目主页"), b -> {
            if (minecraft != null) {
                net.minecraft.util.Util.getPlatform().openUri(PROJECT_URL);
            }
        }).bounds(panelX + PAD, y, 110, 18).build());
    }

    private Button button(int x, int y, int w, String label, java.util.function.Supplier<HudSettings> next) {
        return button(x, y, w, label, next, null);
    }

    /** {@code action} 非空时按钮不写设置、只执行动作（比如「调整位置…」）。 */
    private Button button(int x, int y, int w, String label, java.util.function.Supplier<HudSettings> next,
                          Runnable action) {
        Button button = Button.builder(Component.literal(label), b -> {
            if (action != null) {
                action.run();
                return;
            }
            if (next != null) {
                apply(next.get());
            }
            rebuildWidgets();
        }).bounds(x, y, w, 18).build();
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
        g.fill(panelX, panelY, panelX + PANEL_W, panelY + 22, HEADER_BG);
        g.text(font, "备货清单设置", panelX + PAD, panelY + 7, TEXT, true);
        g.text(font, "改完立即生效并写回 config/stockup.json", panelX + PAD + 92, panelY + 7, TEXT_DIM, true);

        String current = "当前页：" + tab.label();
        g.text(font, current, panelX + PANEL_W - PAD - font.width(current), panelY + 7, TEXT_DIM, true);

        switch (tab) {
            case APPEARANCE -> drawAppearance(g);
            case KEYS -> drawKeys(g);
            case CONNECTION -> drawConnection(g);
            case ABOUT -> drawAbout(g);
        }

        if (!toast.isEmpty() && System.currentTimeMillis() < toastUntil) {
            int tw = font.width(toast) + 12;
            int tx = panelX + (PANEL_W - tw) / 2;
            int ty = panelY + panelH - 40;
            g.fill(tx, ty, tx + tw, ty + 16, 0xE0202430);
            g.text(font, toast, tx + 6, ty + 4, WARN, true);
        }
    }

    private void drawAppearance(GuiGraphicsExtractor g) {
        HudSettings s = settings();
        int y = contentY();
        g.text(font, "HUD 显示", panelX + PAD, y + 5, TEXT, true);
        g.text(font, "透明度", panelX + PAD, y + 29, TEXT, true);
        g.text(font, Math.round(s.opacity() * 100) + "%", panelX + 150 + 104, y + 29, GREEN, true);
        g.text(font, "缩放", panelX + PAD, y + 53, TEXT, true);
        g.text(font, String.format("%.2f×", s.scale()), panelX + 150 + 104, y + 53, GREEN, true);
        g.text(font, "每列行数", panelX + PAD, y + 77, TEXT, true);
        g.text(font, "紧凑模式", panelX + PAD, y + 101, TEXT, true);
        g.text(font, "行高 " + s.rowHeight() + "px", panelX + 150 + 104, y + 101, TEXT_DIM, true);
        g.text(font, "背景板", panelX + PAD, y + 125, TEXT, true);
        g.text(font, "排序方式", panelX + PAD, y + 149, TEXT, true);
        g.text(font, "HUD 位置", panelX + PAD, y + 173, TEXT, true);
        g.text(font, "(" + s.offsetX() + ", " + s.offsetY() + ")",
                panelX + 150 + 104, y + 173, GREEN, true);
        g.text(font, "（透明度 5% 一档、缩放 0.1× 一档；位置越界会自动夹回屏幕内）",
                panelX + PAD, y + 194, TEXT_DIM, true);
    }

    private void drawKeys(GuiGraphicsExtractor g) {
        int y = contentY() + 8;
        g.text(font, "三个快捷键，点右边按钮改键", panelX + PAD, contentY() - 4, TEXT_DIM, true);
        for (StockupKeysInfo.KeyAction action : StockupKeysInfo.KeyAction.values()) {
            g.fill(panelX + 4, y, panelX + 146, y + 18, capturing == action ? 0xFF3A4A2A : ROW_BG);
            g.text(font, action.label(), panelX + PAD, y + 5, TEXT, true);
            y += 22;
        }
        if (!editable()) {
            g.text(font, "还没进世界：现在只能看，进世界后才能改", panelX + PAD, y + 6, WARN, true);
        } else if (capturing != null) {
            g.text(font, "正在捕获「" + capturing.label() + "」：按下 Ctrl/Alt/Shift + 任意键，Esc 取消",
                    panelX + PAD, y + 6, WARN, true);
        } else {
            g.text(font, "冲突提示：目标键被别的模组占用时会显示占用者（修饰键前缀无法检测）",
                    panelX + PAD, y + 6, TEXT_DIM, true);
        }
    }

    private void drawConnection(GuiGraphicsExtractor g) {
        StockupCommand.StatusView view = StockupClient.statusView();
        int y = contentY();
        g.text(font, "连接与配对（只读；改连接请用 /stockup url|token）", panelX + PAD, y, TEXT_DIM, true);
        g.text(font, "baseUrl：" + view.baseUrl() + "（" + view.baseUrlSource() + "）",
                panelX + PAD, y + 16, TEXT, true);
        g.text(font, "令牌：" + SecretMask.describe(StockupClient.rawToken(), view.tokenSource()),
                panelX + PAD, y + 30, view.tokenConfigured() ? GREEN : ORANGE, true);
        g.text(font, "UUID：" + view.playerUuid(), panelX + PAD, y + 44, TEXT, true);
        g.text(font, "配对：" + view.pairText(), panelX + PAD, y + 58,
                view.bound() ? GREEN : ORANGE, true);
        g.text(font, "怎么配对：网页上领配对码 → 游戏里 /stockup bind <码>", panelX + PAD, y + 104, TEXT_DIM, true);
        g.text(font, "改地址：/stockup url <地址>　改令牌：/stockup token <令牌>（会写回配置文件）",
                panelX + PAD, y + 116, TEXT_DIM, true);
    }

    private void drawAbout(GuiGraphicsExtractor g) {
        int y = contentY();
        g.text(font, "Stockup Bridge（备货清单）", panelX + PAD, y, TEXT, true);
        g.text(font, "版本：" + StockupClient.MOD_VERSION + "　模组 id：" + StockupClient.MOD_ID,
                panelX + PAD, y + 14, TEXT_DIM, true);
        g.text(font, "MC 版本：" + StockupClient.MC_VERSION + "　纯客户端（不需要装在服务端）",
                panelX + PAD, y + 28, TEXT_DIM, true);
        g.text(font, "网页端与模组通过 HTTP 契约连接（" + com.example.stockup.core.Contract.DEFAULT_BASE_URL
                        + "，鉴权头 " + com.example.stockup.core.Contract.TOKEN_HEADER + "）",
                panelX + PAD, y + 42, TEXT_DIM, true);
        g.text(font, "项目主页：" + PROJECT_URL, panelX + PAD, y + 56, LINK, true);
        g.text(font, "快捷键速查：", panelX + PAD, y + 78, TEXT, true);
        int ky = y + 92;
        for (StockupKeysInfo.KeyAction action : StockupKeysInfo.KeyAction.values()) {
            g.text(font, action.label() + "　" + StockupKeys.displayCombo(action, bindings()),
                    panelX + PAD + 8, ky, TEXT_DIM, true);
            ky += 14;
        }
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
        if (key == GLFW.GLFW_KEY_TAB) {
            tab = tab.next();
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

    /** 页签顺序（给文档/自测参考）。 */
    public static List<String> tabs() {
        return List.of(SettingsTab.APPEARANCE.label(), SettingsTab.KEYS.label(),
                SettingsTab.CONNECTION.label(), SettingsTab.ABOUT.label());
    }

    /** 当前标签页（自测可读）。 */
    public SettingsTab currentTab() {
        return tab;
    }

    /** 重连结果文案（与 core 同一份逻辑，界面直接用）。 */
    static String reconnectText(com.example.stockup.core.Contract.HandshakeResp resp, int status) {
        return Reconnect.resultText(resp, status);
    }
}
