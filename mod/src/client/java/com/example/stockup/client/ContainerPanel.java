package com.example.stockup.client;

import com.example.stockup.core.HudModel;
import com.example.stockup.core.ItemCategory;
import com.example.stockup.core.ModSession;
import com.example.stockup.core.StoreIndex;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * 入库 GUI：容器界面顶部的【开始入库】按钮 + 左侧只读检索面板。
 *
 * <p>面板照 {@code analysis\crops\store_A.jpg / store_B.jpg / store_C.jpg} 做：
 * 搜索框 + 左侧竖排分类 + 物品网格 + 底部「&lt;分类&gt; 已用 / 已扫容器总容量」。
 * 最简实现：只读、不拖拽（任务书 §2 允许最简实现）。
 */
public final class ContainerPanel {

    /** 面板可变状态：当前分类 + 搜索词。 */
    public static final class State {
        private ItemCategory category = ItemCategory.ALL;
        private String query = "";

        public ItemCategory category() {
            return category;
        }

        public void setCategory(ItemCategory category) {
            this.category = category == null ? ItemCategory.ALL : category;
        }

        public String query() {
            return query;
        }

        public void setQuery(String query) {
            this.query = query == null ? "" : query;
        }
    }

    private static final int PANEL_X = 4;
    private static final int PANEL_Y = 46;
    private static final int PANEL_W = 152;
    private static final int PANEL_H = 178;
    private static final int SEARCH_H = 14;
    private static final int CAT_BUTTON_W = 46;
    private static final int CAT_BUTTON_H = 15;
    private static final int GRID_X = PANEL_X + 52;
    private static final int GRID_Y = PANEL_Y + 21;
    private static final int CELL = 22;
    private static final int GRID_COLS = 4;
    private static final int GRID_ROWS = 7;

    private static final int BG = 0xC0202020;
    private static final int SLOT_BG = 0x66FFFFFF;
    private static final int SEARCH_BG = 0xFF101010;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int TEXT_DIM = 0xFFA0A0A0;

    private ContainerPanel() {
    }

    /** 容器界面顶部加【开始入库】按钮（照 store_C.jpg：按钮浮在容器 GUI 上方）。 */
    public static Button ingestButton(int screenWidth, ModSession session, Runnable onPress) {
        int width = 120;
        int x = (screenWidth - width) / 2;
        Button button = Button.builder(Component.literal(session.buttonLabel()), b -> onPress.run())
                .bounds(x, 6, width, 20)
                .build();
        return button;
    }

    /** 左侧竖排分类按钮（6 分类 + 最下面漏斗 = 全部）。 */
    public static List<Button> categoryButtons(State state) {
        Button[] buttons = new Button[ItemCategory.values().length];
        ItemCategory[] values = ItemCategory.values();
        for (int i = 0; i < values.length; i++) {
            ItemCategory category = values[i];
            int y = PANEL_Y + 21 + i * (CAT_BUTTON_H + 2);
            buttons[i] = Button.builder(Component.literal(category.displayName()), b -> state.setCategory(category))
                    .bounds(PANEL_X + 4, y, CAT_BUTTON_W, CAT_BUTTON_H)
                    .build();
        }
        return List.of(buttons);
    }

    /** 画只读检索面板（在容器界面之上）。 */
    public static void render(GuiGraphicsExtractor g, ModSession session, State state) {
        if (g == null || session == null) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        StoreIndex store = session.store();

        g.fill(PANEL_X, PANEL_Y, PANEL_X + PANEL_W, PANEL_Y + PANEL_H, BG);
        // 搜索框（只读）
        g.fill(PANEL_X + 4, PANEL_Y + 4, PANEL_X + PANEL_W - 4, PANEL_Y + 4 + SEARCH_H, SEARCH_BG);
        String queryText = state.query().isEmpty() ? "搜索物品..." : state.query();
        g.text(font, queryText, PANEL_X + 7, PANEL_Y + 7, state.query().isEmpty() ? TEXT_DIM : TEXT, true);

        // 物品网格
        List<StoreIndex.GridEntry> entries = store.grid(state.category(), state.query(), GRID_COLS * GRID_ROWS);
        for (int i = 0; i < GRID_COLS * GRID_ROWS; i++) {
            int cx = GRID_X + (i % GRID_COLS) * CELL;
            int cy = GRID_Y + (i / GRID_COLS) * CELL;
            g.fill(cx, cy, cx + CELL - 2, cy + CELL - 2, SLOT_BG);
            if (i >= entries.size()) {
                continue;
            }
            StoreIndex.GridEntry entry = entries.get(i);
            ItemStack icon = McSlots.iconFor(entry.materialId());
            if (!icon.isEmpty()) {
                g.item(icon, cx + 2, cy + 1);
            }
            String count = entry.count() > 999 ? (entry.count() / 1000) + "k" : Long.toString(entry.count());
            g.text(font, count, cx + CELL - 3 - font.width(count), cy + CELL - 12, TEXT, true);
        }

        // 底部：<分类> 已用 / 已扫容器总容量
        String line = store.panelLine(state.category());
        g.text(font, line, PANEL_X + 4, PANEL_Y + PANEL_H - 12, TEXT, true);
        String hint = store.scannedContainers() + " 个容器";
        g.text(font, hint, PANEL_X + PANEL_W - 4 - font.width(hint), PANEL_Y + PANEL_H - 12, TEXT_DIM, true);
    }

    public static int panelRight() {
        return PANEL_X + PANEL_W;
    }

    /** HUD 与检索面板不重叠的占位（诊断用）。 */
    public static int hudBottom() {
        return PANEL_Y;
    }

    public static int panelWidth() {
        return PANEL_W;
    }

    public static int panelHeight() {
        return PANEL_H;
    }

    /** 面板只画在容器界面里，且容器要够宽。 */
    public static boolean fits(int screenWidth, int screenHeight) {
        return screenWidth >= PANEL_X + PANEL_W + HudModel.COLUMN_COUNT * 2 && screenHeight >= PANEL_Y + PANEL_H;
    }
}
