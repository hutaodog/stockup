package com.example.stockup.client;

import com.example.stockup.core.BridgeClient;
import com.example.stockup.core.BridgeOutbox;
import com.example.stockup.core.ContainerScan;
import com.example.stockup.core.KeyBindings;
import com.example.stockup.core.ModSession;
import com.example.stockup.core.StockupCommand;
import com.example.stockup.core.StockupConfig;
import com.example.stockup.core.StockupKeysInfo;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * 模组入口（纯客户端，MC 26.2 / Fabric loader 0.19.5 / fabric-api 0.161.0+26.2）。
 *
 * <p>三件事：
 * <ol>
 *   <li>左上「我的备货任务」HUD，F6 开关；</li>
 *   <li>打开任意原版容器 → 顶部【开始入库】→ 扫描全部格子 → {@code POST /api/v1/ingest}
 *       → 按钮变【完成入库】+ 提示「完成入库OK」；</li>
 *   <li>每 5 秒 {@code POST /api/v1/handshake} + {@code GET /api/v1/tasks} 刷新 HUD，
 *       断线退避重试 3 次后进内存队列、恢复后按序补发。</li>
 * </ol>
 *
 * <p>所有网络 I/O 都在单线程后台执行器上，不碰渲染线程。
 */
public class StockupClient implements ClientModInitializer {

    public static final String MOD_ID = "stockup";
    /** 目标 MC 版本（任务书 §5：视频里是 26.1.2，按用户当前版本 26.2 做）。 */
    public static final String MC_VERSION = "26.2";
    public static final String MOD_VERSION = "1.3.1";

    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    /** 连接配置：config/stockup.json → 环境变量 → 旧 token 文件 → 默认值（见 {@link StockupConfig}）。 */
    private static StockupConfig.Resolved config;
    private static ModSession session;

    /** 最近一次右键的容器（UseBlockCallback 里记）。 */
    private static BlockPos lastContainerPos;
    private static String lastContainerType = "";
    private static boolean lastContainerSupported;

    /** 当前容器界面上的入库按钮（用于把文案刷成【完成入库】）。 */
    private static Button ingestButton;

    private static final ContainerPanel.State PANEL_STATE = new ContainerPanel.State();

    @Override
    public void onInitializeClient() {
        Path configFile = FabricLoader.getInstance().getConfigDir().resolve(StockupConfig.FILE_NAME);
        config = StockupConfig.loadDefault(configFile);
        LOGGER.info("[stockup] 连接配置 baseUrl={}（{}） token={}（{}） 配置文件={}{}",
                config.baseUrl(), config.baseUrlSource(),
                config.tokenConfigured() ? "已配置" : "未配置", config.tokenSource(),
                configFile, config.fileWritten() ? "（本次已自动创建）" : "");
        if (!config.tokenConfigured()) {
            LOGGER.warn("[stockup] 还没有桥接令牌：用 /stockup token <令牌> 填，或找管理员要");
        }
        LOGGER.info("[stockup] 读到的 HUD 设置：{}", config.hudOrDefault().toJson());

        // 1.1.0：两个组合键（Ctrl+G 大图 / Ctrl+H 开关 HUD），注册进「控制 → 备货清单」
        StockupKeys.register();
        // 1.2.0：配置里的 keys 段在启动时就应用到 KeyMapping（不用等进世界），玩家自定义的键则保留
        StockupKeys.applyBindings(config.keysOrDefault());

        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath(MOD_ID, "hud"),
                (extractor, deltaTracker) -> StockupHud.render(extractor, session));

        ClientTickEvents.END_CLIENT_TICK.register(StockupClient::onEndTick);
        UseBlockCallback.EVENT.register(StockupClient::onUseBlock);
        ScreenEvents.AFTER_INIT.register(StockupClient::onScreenInit);
        StockupCommands.register();

        LOGGER.info("[stockup] 初始化完成：备货 HUD({}) + 大图({}) + 设置({}) + 容器一键入库 + 5 秒心跳；显式容器类型 {} 种",
                StockupKeys.displayCombo(StockupKeysInfo.KeyAction.HUD, config.keysOrDefault()),
                StockupKeys.displayCombo(StockupKeysInfo.KeyAction.BOARD, config.keysOrDefault()),
                StockupKeys.displayCombo(StockupKeysInfo.KeyAction.SETTINGS, config.keysOrDefault()),
                VanillaContainers.explicitCount());
    }

    // ------------------------------------------------------------ 心跳 / 快捷键

    private static void onEndTick(Minecraft mc) {
        // 三个组合键（1.2.0）：Ctrl+F10 HUD / Ctrl+F7 大图 / Ctrl+F9 设置
        ModSession current = session(mc);
        if (current != null) {
            KeyBindings keys = current.keyBindings();
            if (StockupKeys.consume(StockupKeysInfo.KeyAction.HUD, keys)) {
                boolean visible = current.toggleHudVisible();
                if (mc.player != null) {
                    mc.player.sendSystemMessage(Component.literal(
                            visible ? "[备货] HUD 已显示（" + StockupKeys.displayCombo(
                                    StockupKeysInfo.KeyAction.HUD, keys) + " 隐藏）"
                                    : "[备货] HUD 已隐藏（" + StockupKeys.displayCombo(
                                    StockupKeysInfo.KeyAction.HUD, keys) + " 显示）"));
                }
            }
            if (StockupKeys.consume(StockupKeysInfo.KeyAction.BOARD, keys)) {
                openBoard();
            }
            if (StockupKeys.consume(StockupKeysInfo.KeyAction.SETTINGS, keys)) {
                openSettings();
            }
        }

        ModSession s = session(mc);
        if (s == null) {
            return;
        }
        s.tick(); // 内部判 5 秒到点：handshake + tasks；每次都先补发队列

        String message = s.consumeMessage();
        if (!message.isEmpty() && mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(message));
        }

        // 配对成功后把玩家名字记进配置文件（可选加分项：下次启动就能显示「已配对」）
        if (s.bound() && s.boundName() != null && !s.boundName().isBlank()
                && !s.boundName().equals(config.playerName())) {
            config = config.withPlayerName(s.boundName()).saved();
            boolean saved = config.save();
            LOGGER.info("[stockup] 配对成功，记录玩家名 {} 到配置文件：{}", s.boundName(), saved ? "已写入" : "写入失败");
        }

        Button button = ingestButton;
        if (button != null) {
            // 1.0.3 防连点：在途/冷却期内按钮直接置灰（状态机在 core/ModSession 里）
            button.active = !s.isIngestBusy();
            String label = s.buttonLabel();
            if (!label.equals(button.getMessage().getString())) {
                button.setMessage(Component.literal(label));
            }
        }
    }

    // ------------------------------------------------------------ 命令支持

    /** {@code /stockup status} 的数据。 */
    static StockupCommand.StatusView statusView() {
        ModSession s = session;
        return new StockupCommand.StatusView(
                config.baseUrl(),
                config.baseUrlSource(),
                config.tokenConfigured(),
                config.tokenSource(),
                s == null ? "未进世界" : s.playerUuid(),
                s == null ? "未进世界" : s.playerName(),
                s == null ? "还没开始心跳" : s.status(),
                s != null && s.bound(),
                s == null ? "" : s.boundName(),
                config.file() == null ? "(无)" : config.file().toString(),
                s == null ? "还没有任务" : s.hud().progressSummary(),
                s == null ? "未配对·未连接（还没进世界）" : s.pairStatusText());
    }

    /** {@code /stockup bind <code>}：配对码绑定（网络在后台线程做，结果下一 tick 打到聊天栏）。 */
    static void bind(String code) {
        Minecraft mc = Minecraft.getInstance();
        ModSession s = session(mc);
        if (s == null) {
            feedback(mc, "[备货] 还没进世界，先进游戏再配对");
            return;
        }
        feedback(mc, "[备货] 正在用配对码绑定 " + config.baseUrl() + " …");
        s.pairAsync(code);
    }

    /** {@code /stockup url <baseUrl>}：改地址并写回配置文件，随后重建会话。 */
    static List<String> setBaseUrl(String baseUrl) {
        config = config.withBaseUrl(baseUrl);
        boolean saved = config.save();
        applyConfig();
        if (!saved) {
            return List.of("[备货] 写 config/stockup.json 失败，" + baseUrl + " 只在本次运行内生效");
        }
        return StockupCommand.urlSavedLines(baseUrl);
    }

    /** {@code /stockup token <token>}：改令牌并写回配置文件。 */
    static List<String> setToken(String token) {
        config = config.withToken(token);
        boolean saved = config.save();
        applyConfig();
        if (!saved) {
            return List.of("[备货] 写 config/stockup.json 失败，令牌只在本次运行内生效");
        }
        return StockupCommand.tokenSavedLines(token.isBlank());
    }

    /** 配置变了 → 丢掉旧会话，下次 tick 用新配置重建（新 baseUrl 立刻生效）。 */
    private static void applyConfig() {
        session = null;
        ingestButton = null;
        LOGGER.info("[stockup] 配置已更新：baseUrl={} token={}", config.baseUrl(),
                config.tokenConfigured() ? "已配置" : "未配置");
    }

    private static void feedback(Minecraft mc, String text) {
        if (mc != null && mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(text));
        }
    }

    /** 玩家进世界后才建会话（身份来自当前玩家）。 */
    private static ModSession session(Minecraft mc) {
        if (session == null && mc != null && mc.player != null) {
            BridgeClient client = config.newClient();
            BridgeOutbox outbox = new BridgeOutbox(client, BridgeOutbox.defaultPolicy(), Thread::sleep,
                    new BridgeOutbox.Listener() {
                        @Override
                        public void onRetry(int attempt, BridgeClient.BridgeException error) {
                            LOGGER.warn("[stockup] 第 {} 次失败，退避重试：{}", attempt, error.getMessage());
                        }

                        @Override
                        public void onQueued(BridgeClient.OutboundCall call, BridgeClient.BridgeException error) {
                            LOGGER.warn("[stockup] {} 进内存队列等待补发：{}", call.label(), error.getMessage());
                        }

                        @Override
                        public void onFlushed(BridgeClient.OutboundCall call) {
                            LOGGER.info("[stockup] 补发成功：{}", call.label());
                        }
                    });
            Executor worker = Executors.newSingleThreadExecutor(r -> {
                Thread thread = new Thread(r, "stockup-bridge");
                thread.setDaemon(true);
                return thread;
            });
            session = new ModSession(client, outbox, worker, System::currentTimeMillis,
                    mc.player.getUUID().toString(), mc.player.getName().getString(), MC_VERSION, MOD_VERSION);
            // 修 Bug 2 的日志出口：核心层限流后只在这里吐 warn/debug，且异常永远不会打死桥接线程
            session.setDiagnostics(new ModSession.Diagnostics() {
                @Override
                public void warn(String message) {
                    LOGGER.warn(message);
                }

                @Override
                public void debug(String message) {
                    LOGGER.debug(message);
                }
            });
            LOGGER.info("[stockup] 会话建立：{} ({})", mc.player.getName().getString(), mc.player.getUUID());
            // 1.1.0：把配置文件里的 HUD 设置灌进来；之后每次设置改动都写回 config/stockup.json
            session.loadHudSettings(config.hudOrDefault());
            session.setSettingsListener(() -> {
                config = config.withHud(session.hudSettings());
                boolean saved = config.save();
                LOGGER.info("[stockup] HUD 设置已更新：{} → {}", session.hudSettings().toJson(),
                        saved ? "已写回配置文件" : "写配置文件失败（仅本次运行生效）");
            });
            // 1.2.0：快捷键绑定（配置为权威来源，设置界面改完立刻生效 + 写回）
            session.loadKeyBindings(config.keysOrDefault());
            StockupKeys.applyBindings(session.keyBindings());
            session.setKeyBindingsListener(() -> {
                config = config.withKeys(session.keyBindings());
                boolean saved = config.save();
                LOGGER.info("[stockup] 快捷键已更新：{} → {}（当前绑定：{}）", session.keyBindings().toJson(),
                        saved ? "已写回配置文件" : "写配置文件失败（仅本次运行生效）", StockupKeys.describe());
            });
        }
        return session;
    }

    // ------------------------------------------------------------ 界面（1.1.0）

    /** Ctrl+F7 / {@code /stockup menu}：打开备货任务大图。 */
    static void openBoard() {
        Minecraft mc = Minecraft.getInstance();
        ModSession s = session(mc);
        if (s == null) {
            feedback(mc, "[备货] 还没进世界，先进游戏再打开备货大图");
            return;
        }
        mc.setScreenAndShow(new TaskBoardScreen(s, parent ->
                mc.setScreenAndShow(new SettingsScreen(s, parent))));
    }

    /** Ctrl+F9 / 大图里的「设置」/ ModMenu：打开模组设置。 */
    static void openSettings() {
        Minecraft mc = Minecraft.getInstance();
        ModSession s = session;
        if (s == null) {
            feedback(mc, "[备货] 还没进世界，先进游戏再打开设置");
            return;
        }
        TaskBoardScreen board = new TaskBoardScreen(s, parent ->
                mc.setScreenAndShow(new SettingsScreen(s, parent)));
        mc.setScreenAndShow(new SettingsScreen(s, board));
    }

    /** 连接页显示用：明文令牌（界面自己用 SecretMask 掩码，不会直接显示）。 */
    static String rawToken() {
        return config == null ? "" : config.token();
    }
    /** ModMenu 的配置界面入口（没进世界也能开，只是只能看）。 */
    static Screen settingsScreenFor(Screen parent) {
        return new SettingsScreen(session, parent);
    }

    // ------------------------------------------------------------ 容器识别

    /** 右键方块时记下容器位置与类型（大箱子取坐标较小的一半）。 */
    private static InteractionResult onUseBlock(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
        if (hit != null && level != null) {
            BlockPos pos = hit.getBlockPos();
            BlockState state = level.getBlockState(pos);
            boolean supported = VanillaContainers.isSupported(state);
            lastContainerSupported = supported;
            lastContainerType = supported ? VanillaContainers.containerTypeOf(state) : "";
            BlockPos containerPos = pos.immutable();
            if (supported) {
                BlockPos other = otherChestHalf(level, pos, state);
                if (other != null) {
                    containerPos = fromArray(ContainerScan.minHalf(toArray(pos), toArray(other)));
                }
            }
            lastContainerPos = containerPos;
        }
        return InteractionResult.PASS;
    }

    /** 大箱子的另一半（同朝向且相邻的 ChestBlock）。 */
    private static BlockPos otherChestHalf(Level level, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof ChestBlock)) {
            return null;
        }
        Direction facing = state.getValue(ChestBlock.FACING);
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos other = pos.relative(direction);
            BlockState otherState = level.getBlockState(other);
            if (otherState.getBlock() instanceof ChestBlock && otherState.getValue(ChestBlock.FACING) == facing) {
                return other.immutable();
            }
        }
        return null;
    }

    private static int[] toArray(BlockPos pos) {
        return pos == null ? new int[] {0, 0, 0} : new int[] {pos.getX(), pos.getY(), pos.getZ()};
    }

    private static BlockPos fromArray(int[] pos) {
        return new BlockPos(pos[0], pos[1], pos[2]);
    }

    // ------------------------------------------------------------ 容器界面

    /** 任何原版容器界面：顶部加【开始入库】，左侧加只读检索面板。 */
    private static void onScreenInit(Minecraft mc, Screen screen, int width, int height) {
        if (!(screen instanceof AbstractContainerScreen<?>)) {
            return; // 石头等非容器根本没有容器界面；这里只处理容器界面
        }
        if (!lastContainerSupported) {
            return; // ④ 石头等非容器不出按钮
        }
        ModSession s = session(mc);
        if (s == null) {
            return;
        }

        Button button = ContainerPanel.ingestButton(width, s, () -> onIngestClick(screen, s));
        ingestButton = button;
        Screens.getWidgets(screen).add(button);

        if (ContainerPanel.fits(width, height)) {
            for (Button category : ContainerPanel.categoryButtons(PANEL_STATE)) {
                Screens.getWidgets(screen).add(category);
            }
            ScreenEvents.afterExtract(screen).register(
                    (rendered, extractor, mouseX, mouseY, tickDelta) -> ContainerPanel.render(extractor, session, PANEL_STATE));
        }
    }

    /** 点【开始入库】：扫描容器全部格子（大箱子 54 格）→ 汇总 → 上报。 */
    private static void onIngestClick(Screen screen, ModSession s) {
        // 1.0.3 防连点双保险：按钮已置灰，这里再挡一次（连点事件可能排队）
        if (s.isIngestBusy()) {
            LOGGER.info("[stockup] 入库进行中，忽略本次点击（剩余 {} ms）", s.ingestBusyRemainingMillis());
            return;
        }
        AbstractContainerMenu menu = null;
        if (screen instanceof MenuAccess<?> access) {
            menu = access.getMenu();
        }
        // 泛化：只排除玩家背包，其余原版 Container 全算容器内容
        List<ContainerScan.SlotView> slots = McSlots.containerSlots(menu);
        Minecraft mc = Minecraft.getInstance();
        String dimension = mc.level == null ? "minecraft:overworld" : mc.level.dimension().identifier().toString();
        LOGGER.info("[stockup] 开始入库：{} @{} 扫到 {} 格（{} 个非空）", lastContainerType, lastContainerPos,
                slots.size(), countUsed(slots));
        ModSession.IngestAcceptance acceptance =
                s.ingest(dimension, toArray(lastContainerPos), lastContainerType, slots);
        if (acceptance != ModSession.IngestAcceptance.STARTED) {
            LOGGER.info("[stockup] 本次点击未上报：{}", acceptance);
        }
    }

    private static int countUsed(List<ContainerScan.SlotView> slots) {
        int used = 0;
        for (ContainerScan.SlotView slot : slots) {
            if (slot.itemId() != null && !slot.itemId().isEmpty() && slot.count() > 0L) {
                used++;
            }
        }
        return used;
    }
}
