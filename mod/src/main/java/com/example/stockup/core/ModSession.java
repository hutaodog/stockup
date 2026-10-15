package com.example.stockup.core;

import java.util.List;
import java.util.concurrent.Executor;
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

    /** 时间源，测试可注入。 */
    public interface Clock {
        long nowMillis();
    }

    /** 一次入库的结果快照（界面提示 + 测试断言用）。 */
    public record IngestOutcome(boolean sent, boolean queued, String containerType, int itemKinds, long totalItems) {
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
    private volatile boolean bound;
    private volatile String boundName;
    private volatile Contract.IngestResp lastIngest;
    private volatile IngestOutcome lastOutcome;
    private volatile int[] lastIngestPos;
    private volatile String lastPairError = "";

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

    /** 到点就跑 handshake + tasks；任何 tick 都先把队列里积压的按序补发。 */
    public void tick(long nowMillis) {
        boolean beat = heartbeat.due(nowMillis);
        if (beat) {
            heartbeat.markRun(nowMillis);
        }
        executor.execute(() -> {
            outbox.flush();
            if (beat) {
                doHandshake();
                doRefreshTasks();
            }
        });
    }

    private void doHandshake() {
        Contract.HandshakeReq req = new Contract.HandshakeReq(playerUuid, playerName, mcVersion, modVersion);
        BridgeOutbox.Delivery d = outbox.submit(
                BridgeClient.OutboundCall.post(Contract.PATH_HANDSHAKE, req.toJson(), "handshake"));
        if (d.sent()) {
            Contract.HandshakeResp resp = Contract.HandshakeResp.fromJson(Json.parseObject(d.body()));
            bound = resp.bound();
            boundName = resp.playerName() == null ? playerName : resp.playerName();
            status = bound ? "已连接" : "已连接·未绑定";
        } else {
            status = "离线·已入队";
        }
    }

    private void doRefreshTasks() {
        try {
            Contract.TasksResp resp = client.fetchTasks(playerUuid);
            tasks = resp;
            hud = HudModel.build(resp.tasks());
            status = "已连接";
        } catch (BridgeClient.BridgeException e) {
            status = e.offline() ? "离线" : ("错误 " + e.statusCode());
        }
    }

    // ---------------------------------------------------------------- 入库

    /**
     * 一键入库：扫描容器当前全部内容 → POST /api/v1/ingest。
     *
     * @param dimension     维度 id，如 {@code minecraft:overworld}
     * @param containerPos  [x,y,z]；大箱子传坐标较小的一半
     * @param containerType 完整方块 id，如 {@code minecraft:barrel}
     * @param slots         容器全部格子（大箱子 54 格）
     */
    public void ingest(String dimension, int[] containerPos, String containerType,
                       List<ContainerScan.SlotView> slots) {
        ContainerScan.Result result = ContainerScan.scan(slots);
        store.addScan(result);
        Contract.IngestReq req = new Contract.IngestReq(playerUuid, dimension, containerPos, containerType,
                clientSeq.incrementAndGet(), result.toItemCounts());
        executor.execute(() -> doIngest(req));
    }

    private void doIngest(Contract.IngestReq req) {
        BridgeOutbox.Delivery d = outbox.submit(
                BridgeClient.OutboundCall.post(Contract.PATH_INGEST, req.toJson(), "ingest"));
        int kinds = req.items().size();
        long total = 0L;
        for (Contract.ItemCount it : req.items()) {
            total += it.count();
        }
        if (!d.sent()) {
            message = MESSAGE_QUEUED;
            lastOutcome = new IngestOutcome(false, true, req.containerType(), kinds, total);
            return;
        }
        Contract.IngestResp resp = Contract.IngestResp.fromJson(Json.parseObject(d.body()));
        lastIngest = resp;
        if (resp.ok()) {
            buttonLabel = BUTTON_DONE;
            message = MESSAGE_OK;
            lastIngestPos = req.containerPos();
            lastOutcome = new IngestOutcome(true, false, req.containerType(), kinds, total);
        } else {
            message = MESSAGE_REJECTED;
            lastOutcome = new IngestOutcome(false, false, req.containerType(), kinds, total);
        }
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
                bound = true;
                boundName = resp.playerName() == null || resp.playerName().isBlank() ? playerName : resp.playerName();
                status = "已连接";
                lastPairError = "";
                return new PairOutcome(true, true, StockupCommand.pairOk(boundName), boundName);
            }
            String message = pairErrorText(resp, raw.status());
            lastPairError = message;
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

    /** 入库按钮文案：默认【开始入库】，成功入库后变【完成入库】。 */
    public String buttonLabel() {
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

    public boolean bound() {
        return bound;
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
