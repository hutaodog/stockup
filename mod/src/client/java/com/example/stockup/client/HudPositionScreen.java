package com.example.stockup.client;

import com.example.stockup.core.HudLayout;
import com.example.stockup.core.HudModel;
import com.example.stockup.core.HudPositionDraft;
import com.example.stockup.core.HudSettings;
import com.example.stockup.core.ModSession;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * HUD 位置调整界面（1.3.1）：像 Xaero 小地图那样"进一个可拖的框，确认/取消"。
 *
 * <p>压暗背景 + 实时绘制**真实的 HUD 面板**（按当前透明度/缩放/紧凑/排序；没有数据就画占位行），
 * 面板外围 1px 高亮描边 + 四角小方块把手；左键在面板内按下拖动实时移动（自动夹在屏幕内），
 * 底部「确认 / 重置默认 / 取消」，Esc = 取消并还原打开前的坐标。
 *
 * <p>纯状态与换算都在 core 的 {@link HudPositionDraft} / {@link HudLayout}，这里只管绘制与输入。
 */
public class HudPositionScreen extends Screen {

    private static final int DIM = 0xB0000000;
    private static final int GUIDE = 0xFF7FB2FF;
    private static final int HANDLE_COLOR = 0xFF7FB2FF;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int TEXT_DIM = 0xFF9AA4B2;

    private final ModSession session;
    private final Screen parent;
    private HudPositionDraft draft;
    private final HudLayout.Metrics metrics;
    private final int scaledWidth;
    private final int scaledHeight;

    private boolean dragging;
    private double lastMouseX;
    private double lastMouseY;
    private String toast = "";
    private long toastUntil;

    public HudPositionScreen(ModSession session, Screen parent) {
        super(Component.literal("调整 HUD 位置"));
        this.session = session;
        this.parent = parent;
        HudSettings settings = session == null ? HudSettings.defaults() : session.hudSettings();
        // 用占位任务量估算面板尺寸（真实数据在 renderWith 里用实际行数）
        this.metrics = HudLayout.metrics(HudModel.MAX_ROWS, settings.maxRows(), settings.compact(),
                estimateNameWidth());
        this.scaledWidth = HudLayout.scaledWidth(metrics, settings.scale());
        this.scaledHeight = HudLayout.scaledHeight(metrics, settings.scale());
        this.draft = null;
    }

    /** 名字宽度给个保守值（面板宽度夹在 120–156，不影响可用性）。 */
    private static int estimateNameWidth() {
        return 60;
    }

    @Override
    protected void init() {
        // 屏幕尺寸这时才确定：用真实宽高建草稿（保留上次的位置）
        HudSettings settings = settingsNow();
        int w = HudLayout.scaledWidth(metrics, settings.scale());
        int h = HudLayout.scaledHeight(metrics, settings.scale());
        int wantX = draft == null ? settings.offsetX() : draft.x();
        int wantY = draft == null ? settings.offsetY() : draft.y();
        draft = new HudPositionDraft(settings, width, height, w, h);
        draft.moveTo(wantX, wantY);

        Button confirm = Button.builder(Component.literal("确认"), b -> {
            if (session != null) {
                session.updateHudSettings(draft.commit(settings));
            }
            showToast("已保存：(" + draft.x() + ", " + draft.y() + ")");
            if (minecraft != null) {
                minecraft.setScreenAndShow(parent);
            }
        }).bounds(width / 2 - 130, height - 40, 80, 20).build();
        addRenderableWidget(confirm);

        addRenderableWidget(Button.builder(Component.literal("重置默认"), b -> {
            draft.resetToDefault();
            rebuildWidgets();
        }).bounds(width / 2 - 44, height - 40, 90, 20).build());

        addRenderableWidget(Button.builder(Component.literal("取消"), b -> cancel())
                .bounds(width / 2 + 52, height - 40, 80, 20).build());
    }

    private HudSettings settingsNow() {
        return session == null ? HudSettings.defaults() : session.hudSettings();
    }



    private void cancel() {
        int[] restored = draft.cancel();
        showToast("已取消，还原到 (" + restored[0] + ", " + restored[1] + ")");
        if (minecraft != null) {
            minecraft.setScreenAndShow(parent);
        }
    }

    private void showToast(String message) {
        toast = message;
        toastUntil = System.currentTimeMillis() + 2500L;
    }

    // ------------------------------------------------------------ 渲染

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, DIM);

        HudSettings settings = settingsNow();
        HudSettings preview = settings.withOffset(draft.x(), draft.y());
        int[] area = HudLayout.drawArea(preview, metrics, g.guiWidth(), g.guiHeight());

        // 真实 HUD（数据没有就用占位行）
        StockupHud.renderWith(g, session, preview.withVisible(true), true);

        // 1px 高亮描边 + 四角把手
        outline(g, area[0], area[1], area[2], area[3], GUIDE);
        for (int[] handle : HudLayout.handles(area)) {
            g.fill(handle[0], handle[1], handle[0] + HudLayout.HANDLE, handle[1] + HudLayout.HANDLE,
                    HANDLE_COLOR);
        }

        // 顶部提示
        String hint = "左键拖动 HUD 到想要的位置，点「确认」保存";
        g.text(font, hint, (width - font.width(hint)) / 2, 12, TEXT, true);
        String coords = "当前坐标：(" + draft.x() + ", " + draft.y() + ")　可用范围 0.."
                + draft.maxX() + " × 0.." + draft.maxY()
                + (dragging ? "　（拖动中）" : "");
        g.text(font, coords, (width - font.width(coords)) / 2, 26, TEXT_DIM, true);

        if (!toast.isEmpty() && System.currentTimeMillis() < toastUntil) {
            g.text(font, toast, (width - font.width(toast)) / 2, height - 58, GUIDE, true);
        }
    }

    private static void outline(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
        g.fill(x1, y1, x2, y1 + 1, color);
        g.fill(x1, y2 - 1, x2, y2, color);
        g.fill(x1, y1, x1 + 1, y2, color);
        g.fill(x2 - 1, y1, x2, y2, color);
    }

    // ------------------------------------------------------------ 输入

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (super.mouseClicked(event, doubled)) {
            return true;
        }
        if (event.button() != 0) {
            return false;
        }
        int[] area = currentArea();
        if (HudLayout.hitTest(event.x(), event.y(), area)) {
            dragging = true;
            lastMouseX = event.x();
            lastMouseY = event.y();
            return true; // 拖动过程中不触发外部点击
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (!dragging) {
            return super.mouseDragged(event, dragX, dragY);
        }
        // 鼠标位移本身就已是 GUI 坐标，直接按位移挪草稿（夹在屏幕内）
        draft.moveBy(event.x() - lastMouseX, event.y() - lastMouseY);
        lastMouseX = event.x();
        lastMouseY = event.y();
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragging) {
            dragging = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    private int[] currentArea() {
        HudSettings preview = settingsNow().withOffset(draft.x(), draft.y());
        return HudLayout.drawArea(preview, metrics, width, height);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
            cancel();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** 当前草稿坐标（自测可读）。 */
    public int[] draftPosition() {
        return new int[] {draft.x(), draft.y()};
    }
}
