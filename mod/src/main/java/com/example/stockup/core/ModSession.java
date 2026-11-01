package com.example.stockup.core;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 一次游戏会话的模组状态机（纯 Java）：心跳、刷新 HUD、容器入库上报、断线补发。
 *
 * <p>MC 侧只做两件事：每个 client tick 调一次 {@link #tick(long)}；打开容器点按钮时调
 * {@link #ingest(String, int[], String, List)}。所有网络调用都丢给 {@link Executor}，
 * 游戏里传单线程后台执行器（不卡渲染线程），测试里传同步执行器（Runnable::run）保证确定性。
 */
public final class ModSession {

    public static final String BUTTON_READY = "开始入库";
    public static final String BUTTON_DONE = "完成入库";
    public static final String MESSAGE_OK = "完成入库OK";
    public static final String MESSAGE_QUEUED = "入库已入队，恢复后自动补发";
    public static final String MESSAGE_REJECTED = "入库被服务端拒绝";
    /** 1.0.3：入库进行中的按钮文案。 */
    public static final String BUTTON_BUSY = "正在入库…";
    /** 1.0.3：同容器同内容时的提示。 */
    public static final String MESSAGE_SKIPPED = "内容未变化，无需重复入库";
    /** 1.0.3：失败提示前缀（后面接原因）。 */
    public static final String MESSAGE_FAILED = "入库失败：";
    /** 1.0.3：按钮点击后的最小冷却窗，防连点。 */
    public static final long INGEST_MIN_BUSY_MILLIS = 1500L;

    /** 时间源，测试可注入。 */
    public interface Clock {
        long nowMillis();
    }

    /** 一次入库的结果快照（界面提示 + 测试断言用）。 */
    public record IngestOutcome(IngestState state, boolean sent, boolean queued, String containerType,
                                int itemKinds, long totalItems, String message) {
    }

    private final BridgeClient client;
    private final BridgeOutbox outbox;
    private final Executor executor;
    private final Clock clock;
    private final String playerUuid;
    private final String playerName;
    private final String mcVersion;
    private final String modVersion;
    private final HeartbeatScheduler heartbeat = new HeartbeatScheduler();
    private final AtomicLong clientSeq;
    private final StoreIndex store = new StoreIndex();

    private volatile HudModel hud = HudModel.empty();
    private volatile Contract.TasksResp tasks = new Contract.TasksResp(0L, List.of());
    private volatile String buttonLabel = BUTTON_READY;
    private volatile String message = "";
    private volatile String status = "未连接";
    /** 1.2.0：配对状态只由最近一次 handshake 的 bound 决定（playerName 仅作展示）。 */
    private volatile PairStatus pairStatus = PairStatus.UNKNOWN;
    private volatile Contract.HandshakeResp lastHandshake;
    private volatile String boundName;
    private volatile Contract.IngestResp lastIngest;
    private volatile IngestOutcome lastOutcome;
    private volatile int[] lastIngestPos;
    private volatile String lastPairError = "";

    /** 1.0.3 入库防连点状态。 */
    private final AtomicBoolean ingestInFlight = new AtomicBoolean();
    private volatile IngestState ingestState = IngestState.IDLE;
    private volatile long ingestBusyUntil;
    private volatile String ingestFingerprint = "";
    private final AtomicLong ignoredBusyCount = new AtomicLong();
    private final AtomicLong ignoredUnchangedCount = new AtomicLong();

    /** 1.1.0 HUD 显示设置（设置界面改这里，客户端负责持久化）。 */
    private volatile HudSettings hudSettings = HudSettings.defaults();
    private volatile Runnable settingsListener = () -> {
    };

    /** 1.2.0：三个快捷键的组合键绑定（设置界面里能改，客户端负责常驻生效 + 持久化）。 */
    private volatile KeyBindings keyBindings = KeyBindings.defaults();
    private volatile Runnable keyBindingsListener = () -> {
    };

    /** Bug 2 的兜底状态：连续失败计数 / 累计失败 / 被限流抑制的条数 / 最后一次错误。 */
    private final AtomicInteger consecutiveFailures = new AtomicInteger();
    private final AtomicLong totalFailures = new AtomicLong();
    private final AtomicLong suppressedFailures = new AtomicLong();
    private volatile String lastError = "";
    private volatile Diagnostics diagnostics = Diagnostics.noop();

    public ModSession(BridgeClient client, BridgeOutbox outbox, Executor executor, Clock clock,
                      String playerUuid, String playerName, String mcVersion, String modVersion) {
        this(client, outbox, executor, clock, playerUuid, playerName, mcVersion, modVersion,
                System.currentTimeMillis());
    }

    public ModSession(BridgeClient client, BridgeOutbox outbox, Executor executor, Clock clock,
                      String playerUuid, String playerName, String mcVersion, String modVersion, long clientSeqStart) {
        this.client = client;
        this.outbox = outbox;
        this.executor = executor == null ? Runnable::run : executor;
        this.clock = clock == null ? System::currentTimeMillis : clock;
        this.playerUuid = playerUuid;
        this.playerName = playerName;
        this.mcVersion = mcVersion;
        this.modVersion = modVersion;
        this.clientSeq = new AtomicLong(clientSeqStart);
    }

    // ---------------------------------------------------------------- 心跳

    /** 每个 client tick 调用（内部判 5 秒到点）。 */
    public void tick() {
        tick(clock.nowMillis());
    }

    /**
     * 到点就跑 handshake + tasks；任何 tick 都先把队列里积压的按序补发。
     *
     * <p><b>修 Bug 2</b>：提交任务本身、以及每一阶段（补发 / handshake / tasks）都各自兜住
     * {@link Throwable} —— 以前一个 {@code JsonException} 会把 {@code stockup-bridge} 线程打死，
     * 之后 HUD 永远停在"暂无备货任务"。现在任何异常只记一条限流的 warn，线程继续跑下一轮。
     */
    public void tick(long nowMillis) {
        boolean beat = heartbeat.due(nowMillis);
        if (beat) {
            heartbeat.markRun(nowMillis);
        }
        try {
            executor.execute(() -> guardedRound(beat));
        } catch (Throwable t) {
            onRoundFailure("提交刷新任务", t);
        }
    }

    /** 一轮刷新：每个阶段独立 try/catch，任何一步炸了都不影响后面的阶段和下一轮。 */
    private void guardedRound(boolean beat) {
        try {
            outbox.flush();
        } catch (Throwable t) {
            onRoundFailure("补发队列", t);
        }
        if (!beat) {
            return;
        }
        try {
            doHandshake();
        } catch (Throwable t) {
            onRoundFailure("heartbeat(handshake)", t);
        }
        try {
            doRefreshTasks();
        } catch (Throwable t) {
            onRoundFailure("刷新任务列表", t);
        }
    }

    /**
     * 握手：**配对状态唯一的权威来源**（1.2.0 修 bug：以前"已配对"会被本地缓存的 playerName 误导）。
     *
     * <ul>
     *   <li>响应 {@code bound=true} → {@link PairStatus#BOUND}</li>
     *   <li>响应 {@code bound=false} → {@link PairStatus#UNBOUND}（附可操作提示）</li>
     *   <li>请求失败 / 401 / 队列化 → {@link PairStatus#OFFLINE}，绝不乐观显示已配对</li>
     * </ul>
     * 这里还会把响应体存进 {@link #lastHandshake()}，界面/命令要显示"上次握手结果"直接读它。
     */
    private void doHandshake() {
        Contract.HandshakeReq req = new Contract.HandshakeReq(playerUuid, playerName, mcVersion, modVersion);
        BridgeOutbox.Delivery d = outbox.submit(
                BridgeClient.OutboundCall.post(Contract.PATH_HANDSHAKE, req.toJson(), "handshake"));
        if (!d.sent()) {
            pairStatus = PairStatus.OFFLINE;
            status = "离线·已入队";
            return;
        }
        try {
            Contract.HandshakeResp resp = Contract.HandshakeResp.fromJson(Json.parseObject(d.body()));
            lastHandshake = resp;
            pairStatus = resp.bound() ? PairStatus.BOUND : PairStatus.UNBOUND;
            boundName = resp.playerName() == null ? playerName : resp.playerName();
            status = resp.bound() ? "已连接" : "已连接·未配对";
        } catch (RuntimeException broken) {
            // 响应体坏了：拿不到 bound 就当没配对，别猜
            lastHandshake = null;
            pairStatus = PairStatus.OFFLINE;
            status = "握手响应异常";
            throw broken;
        }
    }

    private void doRefreshTasks() {
        try {
            Contract.TasksResp resp = client.fetchTasks(playerUuid);
            tasks = resp;
            hud = HudModel.build(resp.tasks(), hudSettings.sort());
            status = resp.generatedAtUnparsed() ? "已连接（时间戳未识别）" : "已连接";
            if (resp.generatedAtUnparsed()) {
                // 修 Bug 1 的 debug 线索：服务端 generatedAt 不是可解析的时间戳，按 0 处理，任务照常显示
                diagnostics.debug("服务端 generatedAt 不是可解析的时间戳，按 " + Timestamps.UNPARSED
                        + " 处理（任务列表照常显示，共 " + resp.tasks().size() + " 条）");
            }
            onRoundSuccess();
        } catch (BridgeClient.BridgeException e) {
            status = e.offline() ? "离线" : ("错误 " + e.statusCode());
        }
    }

    // ---------------------------------------------------------------- 异常兜底（Bug 2）

    /** 连续失败多少次日志里记一条（限流，别刷屏）。 */
    static final int LOG_THROTTLE = 20;

    /** 记录一次本轮失败：计数 + 限流日志 + 状态文本，绝不抛出。 */
    private void onRoundFailure(String stage, Throwable error) {
        int consecutive = consecutiveFailures.incrementAndGet();
        totalFailures.incrementAndGet();
        String message = error == null ? "unknown" : (error.getClass().getSimpleName()
                + (error.getMessage() == null ? "" : ": " + error.getMessage()));
        lastError = stage + " → " + message;
        status = "刷新失败（连续 " + consecutive + " 次）：" + message;
        if (consecutive == 1 || consecutive % LOG_THROTTLE == 0) {
            diagnostics.warn("[stockup] " + stage + " 失败（连续 " + consecutive + " 次，本次运行累计 "
                    + totalFailures.get() + " 次，已抑制 " + suppressedFailures.get() + " 条）：" + message
                    + "；线程继续跑下一轮");
        } else {
            suppressedFailures.incrementAndGet();
        }
    }

    /** 一轮成功：清零失败计数（下一次失败会重新记一条）。 */
    private void onRoundSuccess() {
        if (consecutiveFailures.getAndSet(0) != 0) {
            suppressedFailures.set(0L);
            diagnostics.debug("刷新恢复正常，失败计数已清零");
        }
    }

    /** 诊断日志出口（默认丢弃；客户端注入 LOGGER，测试注入收集器）。 */
    public interface Diagnostics {
        void warn(String message);

        void debug(String message);

        static Diagnostics noop() {
            return new Diagnostics() {
                @Override
                public void warn(String message) {
                }

                @Override
                public void debug(String message) {
                }
            };
        }
    }

    public void setDiagnostics(Diagnostics diagnostics) {
        this.diagnostics = diagnostics == null ? Diagnostics.noop() : diagnostics;
    }

    // ---------------------------------------------------------------- HUD 设置（1.1.0）

    /** 当前 HUD 显示设置。 */
    public HudSettings hudSettings() {
        return hudSettings;
    }

    /** 启动时把配置文件里读到的设置灌进来（不触发持久化）。 */
    public void loadHudSettings(HudSettings settings) {
        this.hudSettings = settings == null ? HudSettings.defaults() : settings;
        rebuildHud();
    }

    /** 设置界面改动：立即生效 + 通知客户端写回 config/stockup.json。 */
    public void updateHudSettings(HudSettings settings) {
        if (settings == null) {
            return;
        }
        this.hudSettings = settings;
        rebuildHud();
        Runnable listener = settingsListener;
        if (listener != null) {
            listener.run();
        }
    }

    /** Ctrl+H 切换显示（同样会持久化）。 */
    public boolean toggleHudVisible() {
        HudSettings next = hudSettings.withVisible(!hudSettings.visible());
        updateHudSettings(next);
        return next.visible();
    }

    public void setSettingsListener(Runnable listener) {
        this.settingsListener = listener == null ? () -> {
        } : listener;
    }

    /** 设置变了要按新排序重建 HUD。 */
    private void rebuildHud() {
        hud = HudModel.build(tasks.tasks(), hudSettings.sort());
    }

    /** 立刻跑一轮刷新（大图界面的「刷新」按钮 / R 键）。 */
    public void requestImmediateRefresh() {
        heartbeat.reset();
        tick();
    }

    /**
     * 设置界面「立即重连」（1.3.0）：同步发一次 handshake 并更新配对状态，返回结果文案。
     * 网络异常也返回文案（不抛），方便界面直接显示。
     */
    public String reconnectNow() {
        Contract.HandshakeReq req = Reconnect.request(playerUuid, playerName, mcVersion, modVersion);
        try {
            Contract.HandshakeResp resp = client.handshake(req);
            lastHandshake = resp;
            pairStatus = resp.bound() ? PairStatus.BOUND : PairStatus.UNBOUND;
            boundName = resp.playerName() == null ? playerName : resp.playerName();
            status = resp.bound() ? "已连接" : "已连接·未配对";
            return Reconnect.resultText(resp, 0);
        } catch (BridgeClient.BridgeException e) {
            pairStatus = PairStatus.OFFLINE;
            status = e.offline() ? "离线" : ("错误 " + e.statusCode());
            return Reconnect.resultText(null, e.statusCode());
        }
    }

    /** 命令/界面线程用：后台重连，结果打到消息队列。 */
    public void reconnectAsync() {
        executor.execute(() -> message = reconnectNow());
    }

    // ---------------------------------------------------------------- 快捷键绑定（1.2.0）

    public KeyBindings keyBindings() {
        return keyBindings;
    }

    /** 启动时把配置里的快捷键灌进来（不触发持久化）。 */
    public void loadKeyBindings(KeyBindings bindings) {
        this.keyBindings = bindings == null ? KeyBindings.defaults() : bindings;
    }

    /** 设置界面改了快捷键：立即生效（客户端重建 KeyMapping 键位）+ 通知持久化。 */
    public void updateKeyBindings(KeyBindings bindings) {
        if (bindings == null) {
            return;
        }
        this.keyBindings = bindings;
        Runnable listener = keyBindingsListener;
        if (listener != null) {
            listener.run();
        }
    }

    public void setKeyBindingsListener(Runnable listener) {
        this.keyBindingsListener = listener == null ? () -> {
        } : listener;
    }

    // ---------------------------------------------------------------- 入库

    /** 入库交互状态（1.0.3 防连点；MC 侧只读这个状态渲染按钮/提示）。 */
    public enum IngestState {
        /** 没在入库，按钮可点。 */
        IDLE,
        /** 请求在途，按钮显示「正在入库…」且不可点。 */
        RUNNING,
        /** 上报成功。 */
        DONE,
        /** 断线进队列，等待补发。 */
        QUEUED,
        /** 上报失败（服务端 ok=false 或响应解析不了/异常）。 */
        FAILED,
        /** 扫描结果与上次已上报的完全相同，跳过上报。 */
        SKIPPED
    }

    /** 本次点击的结果（用于测试与日志）。 */
    public enum IngestAcceptance {
        /** 真的开始上报了。 */
        STARTED,
        /** 在途/冷却期内，点击被忽略（不发请求）。 */
        IGNORED_BUSY,
        /** 同容器同内容，已上报过，跳过（不发请求）。 */
        IGNORED_UNCHANGED
    }

    /**
     * 一键入库：扫描容器当前全部内容 → POST /api/v1/ingest。
     *
     * <p><b>1.0.3 防连点</b>（用户 2 秒连点 11 次 → 11 条 ingest 的真实现场）：
     * <ul>
     *   <li>在途期间（以及点击后 {@value #INGEST_MIN_BUSY_MILLIS} ms 的最小冷却窗内）一律忽略，
     *       不发请求，按钮显示「正在入库…」；</li>
     *   <li>扫描结果与上次**成功上报/入队**的内容完全相同（同维度、同坐标、同类型、同 items）→
     *       直接跳过并提示「内容未变化，无需重复入库」；</li>
     *   <li>失败不更新指纹，所以修好服务端后还能再点一次重试。</li>
     * </ul>
     *
     * @param dimension     维度 id，如 {@code minecraft:overworld}
     * @param containerPos  [x,y,z]；大箱子传坐标较小的一半
     * @param containerType 完整方块 id，如 {@code minecraft:barrel}
     * @param slots         容器全部格子（大箱子 54 格）
     * @return 本次点击是"真发"还是被忽略
     */
    public IngestAcceptance ingest(String dimension, int[] containerPos, String containerType,
                                   List<ContainerScan.SlotView> slots) {
        long now = clock.nowMillis();
        if (isIngestBusy(now)) {
            ignoredBusyCount.incrementAndGet();
            return IngestAcceptance.IGNORED_BUSY;
        }

        ContainerScan.Result result = ContainerScan.scan(slots);
        String fingerprint = fingerprint(dimension, containerPos, containerType, result);
        if (fingerprint.equals(ingestFingerprint)) {
            // 同容器同内容：本地记账也不重复累加（否则检索面板的"已扫容量"会虚高）
            ingestState = IngestState.SKIPPED;
            message = MESSAGE_SKIPPED;
            ignoredUnchangedCount.incrementAndGet();
            return IngestAcceptance.IGNORED_UNCHANGED;
        }

        store.addScan(result);
        Contract.IngestReq req = new Contract.IngestReq(playerUuid, dimension, containerPos, containerType,
                clientSeq.incrementAndGet(), result.toItemCounts());
        ingestState = IngestState.RUNNING;
        ingestInFlight.set(true);
        ingestBusyUntil = now + INGEST_MIN_BUSY_MILLIS;
        try {
            executor.execute(() -> doIngest(req, fingerprint));
        } catch (RuntimeException rejected) {
            ingestInFlight.set(false);
            ingestState = IngestState.FAILED;
            message = MESSAGE_FAILED + rejected.getMessage();
            onRoundFailure("提交入库任务", rejected);
        }
        return IngestAcceptance.STARTED;
    }

    private void doIngest(Contract.IngestReq req, String fingerprint) {
        int kinds = req.items().size();
        long total = 0L;
        for (Contract.ItemCount it : req.items()) {
            total += it.count();
        }
        try {
            BridgeOutbox.Delivery d = outbox.submit(
                    BridgeClient.OutboundCall.post(Contract.PATH_INGEST, req.toJson(), "ingest"));
            if (!d.sent()) {
                // 已交给内存队列，指纹照记：避免误点把同一批内容排第二次
                ingestFingerprint = fingerprint;
                ingestState = IngestState.QUEUED;
                message = MESSAGE_QUEUED;
                lastOutcome = new IngestOutcome(IngestState.QUEUED, false, true, req.containerType(), kinds, total,
                        MESSAGE_QUEUED);
                return;
            }
            Contract.IngestResp resp = Contract.IngestResp.fromJson(Json.parseObject(d.body()));
            lastIngest = resp;
            if (resp.ok()) {
                ingestFingerprint = fingerprint;
                buttonLabel = BUTTON_DONE;
                lastIngestPos = req.containerPos();
                ingestState = IngestState.DONE;
                message = MESSAGE_OK;
                lastOutcome = new IngestOutcome(IngestState.DONE, true, false, req.containerType(), kinds, total,
                        MESSAGE_OK);
            } else {
                String reason = firstRejectReason(resp);
                ingestState = IngestState.FAILED;
                message = MESSAGE_FAILED + reason;
                lastOutcome = new IngestOutcome(IngestState.FAILED, false, false, req.containerType(), kinds, total,
                        message);
            }
        } catch (RuntimeException e) {
            // 响应坏了/解析不了也要给出失败提示，不能静默
            ingestState = IngestState.FAILED;
            message = MESSAGE_FAILED + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            lastOutcome = new IngestOutcome(IngestState.FAILED, false, false, req.containerType(), kinds, total,
                    message);
        } finally {
            ingestInFlight.set(false);
            long now = clock.nowMillis();
            ingestBusyUntil = Math.max(ingestBusyUntil, now);
        }
    }

    /** 服务端 rejected[0].reason，没有就给通用文案。 */
    private static String firstRejectReason(Contract.IngestResp resp) {
        if (resp != null && resp.rejected() != null && !resp.rejected().isEmpty()) {
            String reason = resp.rejected().get(0).reason();
            if (reason != null && !reason.isBlank()) {
                return "服务端拒绝（" + resp.rejected().get(0).materialId() + "：" + reason + "）";
            }
        }
        return "服务端返回 ok=false";
    }

    /**
     * 内容指纹：维度 | 坐标 | 容器类型 | items（按 materialId 排序，保证确定性）。
     * 相同指纹 = 同容器同内容，重复上报没有意义。
     */
    public static String fingerprint(String dimension, int[] containerPos, String containerType,
                                     ContainerScan.Result result) {
        StringBuilder sb = new StringBuilder(64);
        sb.append(dimension == null ? "" : dimension).append('|');
        if (containerPos != null && containerPos.length == 3) {
            sb.append(containerPos[0]).append(',').append(containerPos[1]).append(',').append(containerPos[2]);
        }
        sb.append('|').append(containerType == null ? "" : containerType).append('|');
        for (Contract.ItemCount it : result.toItemCounts()) {
            sb.append(it.materialId()).append('=').append(it.count()).append(';');
        }
        return sb.toString();
    }

    /** 现在是不是"入库中"（在途，或点击后的最小冷却窗还没过）。 */
    public boolean isIngestBusy() {
        return isIngestBusy(clock.nowMillis());
    }

    public boolean isIngestBusy(long nowMillis) {
        return ingestInFlight.get() || nowMillis < ingestBusyUntil;
    }

    /** 当前入库状态。 */
    public IngestState ingestState() {
        return ingestState;
    }

    /** 上次成功（或入队）上报的内容指纹；没上报过返回空串。 */
    public String ingestFingerprint() {
        return ingestFingerprint == null ? "" : ingestFingerprint;
    }

    /** 因"在途/冷却"被忽略的点击次数。 */
    public long ignoredBusyCount() {
        return ignoredBusyCount.get();
    }

    /** 因"内容未变化"被跳过的点击次数。 */
    public long ignoredUnchangedCount() {
        return ignoredUnchangedCount.get();
    }

    /** 入库冷却窗还没走完的剩余毫秒（给界面显示倒计时用）。 */
    public long ingestBusyRemainingMillis() {
        long remaining = ingestBusyUntil - clock.nowMillis();
        return remaining > 0L ? remaining : 0L;
    }

    /** POST /api/v1/prepare。 */
    public void prepare(String materialId, long prepared) {
        Contract.PrepareReq req = new Contract.PrepareReq(playerUuid, materialId, prepared);
        executor.execute(() -> outbox.submit(
                BridgeClient.OutboundCall.post(Contract.PATH_PREPARE, req.toJson(), "prepare")));
    }

    /** GET /api/health（网页端在线自检）。 */
    public String health() {
        try {
            Contract.HealthResp resp = client.health();
            return resp.ok() ? resp.version() : "";
        } catch (BridgeClient.BridgeException e) {
            return "";
        }
    }

    // ---------------------------------------------------------------- 配对码绑定

    /** 配对结果：success + 要显示给玩家的提示。 */
    public record PairOutcome(boolean success, boolean bound, String message, String boundName) {
    }

    /**
     * {@code POST /api/v1/pair}：用网页上领的配对码把游戏内 UUID 绑到网站账号。
     *
     * <p>200 {@code {ok:true,bound:true,playerName}} → 「配对成功：&lt;名字&gt;，…」；
     * 404 / {@code error=code_not_found} → 「配对码无效或已过期（网页上重新领一个）」；
     * 其它错误 → 原样显示服务端给的 error 字符串；连不上 → 显示异常信息。
     */
    public PairOutcome pair(String code) {
        Contract.PairReq req = new Contract.PairReq(code, playerUuid, playerName);
        try {
            BridgeClient.RawResponse raw = client.pairRaw(req);
            Contract.PairResp resp = parsePair(raw.body());
            if (raw.ok() && resp != null && resp.ok()) {
                // 配对码成功 = 服务端明确绑定成功（这是 BOUND 的另一条合法来源）
                pairStatus = PairStatus.BOUND;
                boundName = resp.playerName() == null || resp.playerName().isBlank() ? playerName : resp.playerName();
                status = "已连接";
                lastPairError = "";
                return new PairOutcome(true, true, StockupCommand.pairOk(boundName), boundName);
            }
            String message = pairErrorText(resp, raw.status());
            lastPairError = message;
            if (resp != null && "code_not_found".equals(resp.error())) {
                // 服务端明确说没这个码 → 这次绑定失败，就是"未配对"
                pairStatus = PairStatus.UNBOUND;
            }
            return new PairOutcome(false, false, message, null);
        } catch (BridgeClient.BridgeException e) {
            String message = "配对失败：" + e.getMessage();
            lastPairError = message;
            return new PairOutcome(false, false, message, null);
        }
    }

    /** 命令线程用：扔到后台执行器，结果走 {@link #consumeMessage()} 打到聊天栏，不卡渲染线程。 */
    public void pairAsync(String code) {
        executor.execute(() -> message = pair(code).message());
    }

    private static Contract.PairResp parsePair(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            return Contract.PairResp.fromJson(Json.parseObject(body));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String pairErrorText(Contract.PairResp resp, int status) {
        if (resp != null && resp.error() != null && !resp.error().isBlank()) {
            return "code_not_found".equals(resp.error()) ? StockupCommand.MSG_PAIR_INVALID : resp.error();
        }
        return "配对失败：HTTP " + status;
    }

    // ---------------------------------------------------------------- 读取

    public HudModel hud() {
        return hud;
    }

    public Contract.TasksResp tasks() {
        return tasks;
    }

    public StoreIndex store() {
        return store;
    }

    /**
     * 入库按钮文案：默认【开始入库】；请求在途时【正在入库…】（1.0.3，按钮同时被禁用）；
     * 成功入库后【完成入库】。
     */
    public String buttonLabel() {
        if (ingestState == IngestState.RUNNING) {
            return BUTTON_BUSY;
        }
        return buttonLabel;
    }

    /** 某个容器位置是否已经入库成功过（决定按钮文案）。 */
    public boolean isCompletedContainer(int[] pos) {
        int[] last = lastIngestPos;
        if (last == null || pos == null || pos.length != 3) {
            return false;
        }
        return last[0] == pos[0] && last[1] == pos[1] && last[2] == pos[2];
    }

    /** 取一次提示文本（取完清空，界面用）。 */
    public String consumeMessage() {
        String m = message;
        message = "";
        return m;
    }

    public String peekMessage() {
        return message;
    }

    public String status() {
        return status;
    }

    /** 配对状态枚举（1.2.0）。 */
    public enum PairStatus {
        /** 还没握手成功过。 */
        UNKNOWN,
        /** 握手失败 / 401 / 进队列：连接本身没通，谈不上配对。 */
        OFFLINE,
        /** 握手成功但服务端说 bound=false。 */
        UNBOUND,
        /** 握手成功且服务端说 bound=true。 */
        BOUND
    }

    /** 当前配对状态；只有 {@link PairStatus#BOUND} 才算"已配对"。 */
    public PairStatus pairStatus() {
        return pairStatus;
    }

    /** 最近一次成功的 handshake 响应（没成功过就是 null）。 */
    public Contract.HandshakeResp lastHandshake() {
        return lastHandshake;
    }

    /**
     * 界面上显示的配对状态文案。
     *
     * <p><b>只在 handshake 的 bound=true 时才说"已配对"</b>；bound=false 给可操作提示；
     * 连不上/没握手过就说"未配对·未连接"，绝不乐观显示。
     */
    public String pairStatusText() {
        return switch (pairStatus) {
            case BOUND -> "已配对" + (boundName == null || boundName.isBlank() ? "" : "：" + boundName);
            case UNBOUND -> "未配对：网页领码后 /stockup bind <码>";
            case OFFLINE -> "未配对·未连接（上次握手：" + status + "）";
            case UNKNOWN -> "未配对·未连接（还没握手成功）";
        };
    }

    /** 已配对 = 最近一次 handshake 明确 bound=true（或配对码成功）。 */
    public boolean bound() {
        return pairStatus == PairStatus.BOUND;
    }

    public String boundName() {
        return boundName;
    }

    public Contract.IngestResp lastIngest() {
        return lastIngest;
    }

    /** 上次配对失败的原因（成功时为空串）。 */
    public String lastPairError() {
        return lastPairError;
    }

    /** 连续失败轮数（成功一轮后清零）。 */
    public int consecutiveFailures() {
        return consecutiveFailures.get();
    }

    /** 本次运行累计失败轮数。 */
    public long totalFailures() {
        return totalFailures.get();
    }

    /** 被日志限流抑制掉的失败条数。 */
    public long suppressedFailures() {
        return suppressedFailures.get();
    }

    /** 最后一次失败的错误摘要（成功刷新后仍保留，方便 /stockup status 排查）。 */
    public String lastError() {
        return lastError;
    }

    public IngestOutcome lastOutcome() {
        return lastOutcome;
    }

    public int queuedCount() {
        return outbox.queuedCount();
    }

    public HeartbeatScheduler heartbeat() {
        return heartbeat;
    }

    public String playerUuid() {
        return playerUuid;
    }

    public String playerName() {
        return playerName;
    }

    public String mcVersion() {
        return mcVersion;
    }

    public String modVersion() {
        return modVersion;
    }
}
