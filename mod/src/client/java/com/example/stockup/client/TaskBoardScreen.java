package com.example.stockup.client;

import com.example.stockup.core.Contract;
import com.example.stockup.core.HudSettings;
import com.example.stockup.core.ModSession;
import com.example.stockup.core.SortMode;
import com.example.stockup.core.TaskBoardModel;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 「备货任务大图」（1.1.0）：原生 Screen，全屏面板。
 *
 * <p>界面照任务书：标题区（项目名/连接状态/配对状态/最后刷新时间 + 刷新/设置/关闭）、
 * 列表（图标 + 中文名 + 已有/需 + 缺 + 进度条 + 超额标记）、
 * 筛选页签（全部/未完成/已完成，带条数）、排序切换、选中行上报已备（+1 / +1 组 / 自定义）、
 * 滚轮滚动、Esc 或 Ctrl+G 关闭、R 刷新。数据与文案全部来自纯 Java 的 {@link TaskBoardModel}。
 */
public class TaskBoardScreen extends Screen {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    private static final int PANEL_W = 560;
    private static final int ROW_H = 22;
    private static final int PAD = 6;
    private static final int BAR_W = 110;

    private static final int DIM = 0xC0000000;
    private static final int PANEL_BG = 0xF0121418;
    private static final int ROW_BG = 0xFF1B1E24;
    private static final int ROW_ALT_BG = 0xFF20242B;
    private static final int ROW_SELECTED = 0xFF2C3E55;
    private static final int HEADER_BG = 0xFF232833;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int TEXT_DIM = 0xFF9AA4B2;
    private static final int ORANGE = 0xFFFFA033;
    private static final int GREEN = 0xFF5BD75B;
    private static final int BAR_BG = 0xFF30363F;
    private static final int BAR_FILL = 0xFF4C8BF5;

    private final ModSession session;
    private final java.util.function.Consumer<Screen> openSettings;

    private TaskBoardModel.Filter filter = TaskBoardModel.Filter.ALL;
    private SortMode sort = SortMode.MISSING_DESC;
    private int scrollOffset;
    private int selectedIndex = -1;
    private EditBox amountBox;
    private String toast = "";
    private long toastUntilMillis;
    private int panelX;
    private int panelY;
    private int panelH;

    public TaskBoardScreen(ModSession session, java.util.function.Consumer<Screen> openSettings) {
        super(Component.literal("备货任务大图"));
        this.session = session;
        this.openSettings = openSettings;
        if (session != null) {
            this.sort = session.hudSettings().sort();
        }
    }

    // ------------------------------------------------------------ 构建

    @Override
    protected void init() {
        panelX = (width - PANEL_W) / 2;
        panelH = Math.max(220, height - 60);
        panelY = (height - panelH) / 2;

        int topY = panelY + 6;
        int right = panelX + PANEL_W - PAD;

        addRenderableWidget(Button.builder(Component.literal("刷新"), b -> refresh())
                .bounds(right - 168, topY, 52, 18).build());
        addRenderableWidget(Button.builder(Component.literal("设置"), b -> {
            if (openSettings != null) {
                openSettings.accept(this);
            }
        }).bounds(right - 112, topY, 52, 18).build());
        addRenderableWidget(Button.builder(Component.literal("关闭"), b -> onClose())
                .bounds(right - 56, topY, 52, 18).build());

        // 筛选页签 + 排序
        int tabY = panelY + 30;
        int tabX = panelX + PAD;
        for (TaskBoardModel.Filter value : TaskBoardModel.Filter.values()) {
            Button tab = Button.builder(Component.literal(filterLabel(value)), b -> {
                filter = value;
                scrollOffset = 0;
                selectedIndex = -1;
                rebuildWidgets();
            }).bounds(tabX, tabY, 92, 18).build();
            tab.active = filter != value;
            addRenderableWidget(tab);
            tabX += 96;
        }
        addRenderableWidget(Button.builder(Component.literal("排序：" + sort.displayName()), b -> {
            sort = sort.next();
            rebuildWidgets();
        }).bounds(tabX, tabY, 120, 18).build());

        // 底部操作：上报已备
        int bottomY = panelY + panelH - 24;
        TaskBoardModel model = model();
        TaskBoardModel.Entry selected = selectedEntry(model);

        Button plusOne = Button.builder(Component.literal("上报已备 +1"), b -> reportPrepare(1L))
                .bounds(panelX + PAD, bottomY, 96, 18).build();
        plusOne.active = selected != null;
        addRenderableWidget(plusOne);

        Button plusStack = Button.builder(Component.literal("+1 组(64)"), b -> reportPrepare(64L))
                .bounds(panelX + PAD + 100, bottomY, 76, 18).build();
        plusStack.active = selected != null;
        addRenderableWidget(plusStack);

        amountBox = new EditBox(font, panelX + PAD + 180, bottomY, 60, 18, Component.literal("数量"));
        amountBox.setMaxLength(7);
        amountBox.setValue("128");
        addRenderableWidget(amountBox);

        Button custom = Button.builder(Component.literal("上报自定义"), b -> reportPrepare(customAmount()))
                .bounds(panelX + PAD + 244, bottomY, 86, 18).build();
        custom.active = selected != null;
        addRenderableWidget(custom);

        addRenderableWidget(Button.builder(Component.literal("一键报满本页"), b -> reportPrepareRemaining())
                .bounds(panelX + PANEL_W - PAD - 100, bottomY, 100, 18).build());
    }

    private long customAmount() {
        try {
            return Math.max(0L, Long.parseLong(amountBox.getValue().trim()));
        } catch (NumberFormatException e) {
            return 1L;
        }
    }

    private String filterLabel(TaskBoardModel.Filter value) {
        TaskBoardModel model = model();
        return model.filterLabel(value);
    }

    // ------------------------------------------------------------ 数据

    private TaskBoardModel model() {
        List<Contract.TaskDto> tasks = session == null ? List.of() : session.tasks().tasks();
        return TaskBoardModel.build(tasks, filter, sort);
    }

    private TaskBoardModel.Entry selectedEntry(TaskBoardModel model) {
        List<TaskBoardModel.Entry> rows = model.entries();
        if (selectedIndex < 0 || selectedIndex >= rows.size()) {
            return null;
        }
        return rows.get(selectedIndex);
    }

    private int listTop() {
        return panelY + 52;
    }

    private int listBottom() {
        return panelY + panelH - 28;
    }

    private int visibleRows() {
        return Math.max(1, (listBottom() - listTop()) / ROW_H);
    }

    // ------------------------------------------------------------ 渲染

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, DIM);
        g.fill(panelX, panelY, panelX + PANEL_W, panelY + panelH, PANEL_BG);
        g.fill(panelX, panelY, panelX + PANEL_W, panelY + 46, HEADER_BG);

        // 标题区
        g.text(font, "备货任务大图", panelX + PAD, panelY + 7, TEXT, true);
        String project = "未命名项目";
        g.text(font, project, panelX + PAD + 92, panelY + 7, TEXT_DIM, true);

        String connection = session == null ? "未进入世界" : session.status();
        String pair = session != null && session.bound()
                ? "已配对" + (session.boundName() == null || session.boundName().isBlank()
                ? "" : "：" + session.boundName())
                : "未配对（/stockup bind）";
        long generatedAt = session == null ? 0L : session.tasks().generatedAt();
        String refreshed = generatedAt > 0L
                ? "最后刷新 " + TIME_FORMAT.format(Instant.ofEpochMilli(generatedAt))
                : "还没刷新成功";
        g.text(font, "状态：" + connection, panelX + PAD, panelY + 20, TEXT_DIM, true);
        g.text(font, pair, panelX + PAD + 130, panelY + 20, session != null && session.bound() ? GREEN : ORANGE, true);
        g.text(font, refreshed, panelX + PAD, panelY + 32, TEXT_DIM, true);
        g.text(font, "已选：" + (selectedIndex >= 0 ? "第 " + (selectedIndex + 1) + " 行" : "点一行选中"),
                panelX + PAD + 150, panelY + 32, TEXT_DIM, true);

        // 列表
        drawRows(g);

        // toast
        if (!toast.isEmpty() && System.currentTimeMillis() < toastUntilMillis) {
            int tw = font.width(toast) + 16;
            int tx = panelX + (PANEL_W - tw) / 2;
            int ty = panelY + panelH - 48;
            g.fill(tx, ty, tx + tw, ty + 16, 0xE0202430);
            g.text(font, toast, tx + 8, ty + 4, GREEN, true);
        }
    }

    private void drawRows(GuiGraphicsExtractor g) {
        TaskBoardModel model = model();
        List<TaskBoardModel.Entry> rows = model.entries();
        int top = listTop();
        int bottom = listBottom();

        if (rows.isEmpty()) {
            boolean connected = session != null && !"离线".equals(session.status());
            boolean hasTasks = session != null && !session.tasks().tasks().isEmpty();
            String empty = model.emptyText(connected, hasTasks);
            g.text(font, empty, panelX + PAD, top + 8, TEXT_DIM, true);
            g.text(font, "按 R 刷新，Esc 关闭", panelX + PAD, top + 22, TEXT_DIM, true);
            return;
        }

        int maxOffset = Math.max(0, rows.size() - visibleRows());
        if (scrollOffset > maxOffset) {
            scrollOffset = maxOffset;
        }
        if (scrollOffset < 0) {
            scrollOffset = 0;
        }

        g.enableScissor(panelX + 2, top, panelX + PANEL_W - 2, bottom);
        for (int i = 0; i < visibleRows() && scrollOffset + i < rows.size(); i++) {
            int index = scrollOffset + i;
            TaskBoardModel.Entry entry = rows.get(index);
            int y = top + i * ROW_H;
            int bg = index == selectedIndex ? ROW_SELECTED : (i % 2 == 0 ? ROW_BG : ROW_ALT_BG);
            g.fill(panelX + 4, y, panelX + PANEL_W - 4, y + ROW_H - 1, bg);

            // 图标（取不到就给一个占位方块）
            g.item(McSlots.iconOrPlaceholder(entry.materialId()), panelX + 8, y + 3);

            g.text(font, clip(entry.name(), 110), panelX + 28, y + 3, TEXT, true);
            g.text(font, entry.progressText(), panelX + 148, y + 3, TEXT_DIM, true);

            // 进度条
            int barX = panelX + 240;
            int barY = y + 6;
            g.fill(barX, barY, barX + BAR_W, barY + 5, BAR_BG);
            int fill = (int) Math.round(BAR_W * entry.progress());
            if (fill > 0) {
                g.fill(barX, barY, barX + fill, barY + 5, entry.done() ? GREEN : BAR_FILL);
            }

            String missing = entry.missingText();
            g.text(font, missing, panelX + PANEL_W - 12 - font.width(missing), y + 3,
                    entry.done() ? GREEN : ORANGE, true);

            String hint = entry.hintText();
            if (!hint.isEmpty()) {
                g.text(font, hint, panelX + PANEL_W - 12 - font.width(hint), y + 13, TEXT_DIM, true);
            }
        }
        g.disableScissor();

        // 滚动提示
        if (rows.size() > visibleRows()) {
            String scroll = (scrollOffset + 1) + "-" + Math.min(rows.size(), scrollOffset + visibleRows())
                    + " / " + rows.size() + "（滚轮翻页）";
            g.text(font, scroll, panelX + PANEL_W - 12 - font.width(scroll), panelY + panelH - 14, TEXT_DIM, true);
        } else {
            g.text(font, "共 " + rows.size() + " 条", panelX + PANEL_W - 12 - font.width("共 " + rows.size() + " 条"),
                    panelY + panelH - 14, TEXT_DIM, true);
        }
    }

    private String clip(String text, int maxWidth) {
        if (text == null) {
            return "";
        }
        if (font.width(text) <= maxWidth) {
            return text;
        }
        return font.plainSubstrByWidth(text, maxWidth - 6) + "…";
    }

    // ------------------------------------------------------------ 输入

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (super.mouseClicked(event, doubled)) {
            return true;
        }
        int top = listTop();
        TaskBoardModel model = model();
        int localY = (int) event.y() - top;
        if (event.y() >= top && event.y() < listBottom() && localY >= 0) {
            int index = scrollOffset + localY / ROW_H;
            if (index >= 0 && index < model.entries().size()) {
                selectedIndex = index;
                rebuildWidgets();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int maxOffset = Math.max(0, model().entries().size() - visibleRows());
        if (scrollY < 0) {
            scrollOffset = Math.min(maxOffset, scrollOffset + 1);
        } else if (scrollY > 0) {
            scrollOffset = Math.max(0, scrollOffset - 1);
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (key == GLFW.GLFW_KEY_R) {
            refresh();
            return true;
        }
        // 1.2.0：再按一次「备货大图」组合键就关掉（键位可改，所以比的是组合键）
        if (session != null) {
            com.example.stockup.core.KeyCombo boardCombo =
                    session.keyBindings().of(com.example.stockup.core.StockupKeysInfo.KeyAction.BOARD);
            String token = StockupKeys.tokenOf(key);
            if (token.equals(boardCombo.key())
                    && boardCombo.ctrl() == StockupKeys.ctrlDown()
                    && boardCombo.alt() == StockupKeys.altDown()
                    && boardCombo.shift() == StockupKeys.shiftDown()) {
                onClose();
                return true;
            }
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------ 动作

    private void refresh() {
        if (session != null) {
            session.requestImmediateRefresh();
        }
        showToast("已请求刷新");
    }

    private void reportPrepare(long amount) {
        TaskBoardModel.Entry entry = selectedEntry(model());
        if (entry == null) {
            showToast("先点一行选中材料");
            return;
        }
        if (session == null) {
            showToast("还没进世界");
            return;
        }
        session.prepare(entry.materialId(), amount);
        showToast("已上报 " + entry.name() + " +" + amount);
    }

    /** 「一键报满本页」：把当前筛选页里没备满的材料各报一次"缺多少"。 */
    private void reportPrepareRemaining() {
        if (session == null) {
            showToast("还没进世界");
            return;
        }
        int count = 0;
        for (TaskBoardModel.Entry entry : model().entries()) {
            if (!entry.done() && entry.missing() > 0L) {
                session.prepare(entry.materialId(), entry.missing());
                count++;
            }
        }
        showToast(count == 0 ? "本页没有需要上报的材料" : "已上报 " + count + " 条");
    }

    private void showToast(String message) {
        toast = message;
        toastUntilMillis = System.currentTimeMillis() + 2500L;
    }

    /** 渲染 HUD 用的设置（从会话里取，保证与设置界面同一份）。 */
    HudSettings hudSettings() {
        return session == null ? HudSettings.defaults() : session.hudSettings();
    }
}
