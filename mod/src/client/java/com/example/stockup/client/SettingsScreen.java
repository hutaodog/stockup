package com.example.stockup.client;

import com.example.stockup.core.HudSettings;
import com.example.stockup.core.ModSession;
import com.example.stockup.core.StockupKeysInfo;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * 设置界面（1.1.0）：所有改动**即时生效并写回 {@code config/stockup.json}**。
 *
 * <p>可改：HUD 显示开关、透明度（5% 步进）、缩放（0.1× 步进，锚点固定在左上且不出屏）、
 * 每列行数（8/12/16）、背景板开关、排序方式。
 * 只读：baseUrl / token 是否已配置 / 自己的 UUID / 配对状态（改这些仍走 {@code /stockup url|token}）。
 */
public class SettingsScreen extends Screen {

    private static final int PANEL_W = 420;
    private static final int PAD = 8;
    private static final int DIM = 0xC0000000;
    private static final int PANEL_BG = 0xF0121418;
    private static final int HEADER_BG = 0xFF232833;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int TEXT_DIM = 0xFF9AA4B2;
    private static final int GREEN = 0xFF5BD75B;
    private static final int ORANGE = 0xFFFFA033;

    private final ModSession session;
    private final Screen parent;
    private int panelX;
    private int panelY;
    private int panelH;

    public SettingsScreen(ModSession session, Screen parent) {
        super(Component.literal("备货清单设置"));
        this.session = session;
        this.parent = parent;
    }

    private HudSettings settings() {
        return session == null ? HudSettings.defaults() : session.hudSettings();
    }

    private void apply(HudSettings next) {
        if (session != null) {
            session.updateHudSettings(next);
        }
    }

    @Override
    protected void init() {
        panelX = (width - PANEL_W) / 2;
        panelH = Math.max(220, height - 80);
        panelY = (height - panelH) / 2;

        HudSettings s = settings();
        int labelRight = panelX + 150;
        int y = panelY + 30;

        addRenderableWidget(Button.builder(Component.literal("HUD：" + (s.visible() ? "显示" : "隐藏")),
                b -> {
                    apply(settings().withVisible(!settings().visible()));
                    rebuildWidgets();
                }).bounds(labelRight, y, 96, 18).build());

        addRenderableWidget(Button.builder(Component.literal("-"), b -> {
            apply(settings().stepOpacity(-1));
            rebuildWidgets();
        }).bounds(labelRight, y + 24, 24, 18).build());
        addRenderableWidget(Button.builder(Component.literal("+"), b -> {
            apply(settings().stepOpacity(1));
            rebuildWidgets();
        }).bounds(labelRight + 28, y + 24, 24, 18).build());
        addRenderableWidget(Button.builder(Component.literal("重置"), b -> {
            apply(settings().withOpacity(HudSettings.DEFAULT_OPACITY));
            rebuildWidgets();
        }).bounds(labelRight + 56, y + 24, 44, 18).build());

        addRenderableWidget(Button.builder(Component.literal("-"), b -> {
            apply(settings().stepScale(-1));
            rebuildWidgets();
        }).bounds(labelRight, y + 48, 24, 18).build());
        addRenderableWidget(Button.builder(Component.literal("+"), b -> {
            apply(settings().stepScale(1));
            rebuildWidgets();
        }).bounds(labelRight + 28, y + 48, 24, 18).build());
        addRenderableWidget(Button.builder(Component.literal("重置"), b -> {
            apply(settings().withScale(HudSettings.DEFAULT_SCALE));
            rebuildWidgets();
        }).bounds(labelRight + 56, y + 48, 44, 18).build());

        addRenderableWidget(Button.builder(Component.literal("行数：" + s.maxRows()), b -> {
            apply(settings().nextMaxRows());
            rebuildWidgets();
        }).bounds(labelRight, y + 72, 96, 18).build());

        addRenderableWidget(Button.builder(Component.literal("背景板：" + (s.showBackground() ? "开" : "关")),
                b -> {
                    apply(settings().withShowBackground(!settings().showBackground()));
                    rebuildWidgets();
                }).bounds(labelRight, y + 96, 96, 18).build());

        addRenderableWidget(Button.builder(Component.literal("排序：" + s.sort().displayName()), b -> {
            apply(settings().withSort(settings().sort().next()));
            rebuildWidgets();
        }).bounds(labelRight, y + 120, 96, 18).build());

        // 底部
        addRenderableWidget(Button.builder(Component.literal("恢复默认"), b -> {
            apply(HudSettings.defaults());
            rebuildWidgets();
        }).bounds(panelX + PAD, panelY + panelH - 26, 82, 20).build());
        addRenderableWidget(Button.builder(Component.literal("返回大图"), b -> back())
                .bounds(panelX + PANEL_W - PAD - 82, panelY + panelH - 26, 82, 20).build());
    }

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
        g.text(font, "（透明度 5% 一档，缩放 0.1× 一档；左上角锚点固定，放大也不会跑出屏幕）",
                panelX + PAD, y + 146, TEXT_DIM, true);

        // 只读信息
        int infoY = panelY + panelH - 96;
        com.example.stockup.core.StockupCommand.StatusView view = StockupClient.statusView();
        g.text(font, "只读信息（要改请用 /stockup url|token）", panelX + PAD, infoY, TEXT_DIM, true);
        g.text(font, "baseUrl：" + view.baseUrl() + "（" + view.baseUrlSource() + "）",
                panelX + PAD, infoY + 13, TEXT, true);
        g.text(font, "令牌：" + (view.tokenConfigured() ? "已配置（" + view.tokenSource() + "）" : "未配置"),
                panelX + PAD, infoY + 25, view.tokenConfigured() ? GREEN : ORANGE, true);
        g.text(font, "UUID：" + view.playerUuid(), panelX + PAD, infoY + 37, TEXT, true);
        g.text(font, "配对：" + (view.bound()
                        ? "已配对" + (view.boundName() == null || view.boundName().isBlank()
                        ? "" : "：" + view.boundName())
                        : "未配对"),
                panelX + PAD, infoY + 49, view.bound() ? GREEN : ORANGE, true);
        g.text(font, "快捷键：" + String.join("　", StockupKeys.displayNames()),
                panelX + PAD, infoY + 61, TEXT_DIM, true);
        g.text(font, "Esc 返回", panelX + PAD, infoY + 73, TEXT_DIM, true);
    }

    private static String percent(double value) {
        return Math.round(value * 100.0) + "%";
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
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
        return List.of("HUD 显示", "透明度", "缩放", "每列行数", "背景板", "排序方式");
    }
}
