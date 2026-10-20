package com.example.stockup;

import com.example.stockup.core.BridgeClient;
import com.example.stockup.core.BridgeOutbox;
import com.example.stockup.core.ContainerScan;
import com.example.stockup.core.Contract;
import com.example.stockup.core.ModSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 1.0.3 防连点：用户 2 秒连点 11 次 → 服务端收到 11 条 ingest 的真实现场。
 *
 * <p>状态机全在 {@link ModSession}（core 层），这里用打桩服务端数真实请求条数。
 */
class IngestGuardTest {

    private static final String UUID = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0";
    private static final int[] POS = {12, 64, -30};

    private StubBridgeServer stub;
    private BridgeClient client;
    private final AtomicLong clock = new AtomicLong(1_700_000_000_000L);

    @BeforeEach
    void setUp() throws IOException {
        stub = new StubBridgeServer();
        client = new BridgeClient(stub.baseUrl(), "tok");
    }

    @AfterEach
    void tearDown() {
        stub.close();
    }

    private ModSession session(Executor executor) {
        BridgeOutbox outbox = new BridgeOutbox(client, BridgeOutbox.defaultPolicy(), millis -> {
        }, new BridgeOutbox.Listener() {
        });
        return new ModSession(client, outbox, executor, clock::get, UUID, "zxdnb", "26.2", "1.0.3", 900L);
    }

    /** 装满的木桶：27 格 × count。 */
    private static List<ContainerScan.SlotView> barrel(String itemId, long count) {
        List<ContainerScan.SlotView> slots = new ArrayList<>();
        for (int i = 0; i < 27; i++) {
            slots.add(new ContainerScan.SimpleSlot(itemId, count));
        }
        return slots;
    }

    @Test
    @DisplayName("① 连点 11 次同一容器 → 只发出 1 条 ingest（其余全被忽略）")
    void rapidClicksSendOnlyOneRequest() {
        ModSession session = session(Runnable::run);
        List<ContainerScan.SlotView> slots = barrel("minecraft:sand", 64);

        ModSession.IngestAcceptance first =
                session.ingest("minecraft:overworld", POS, "minecraft:barrel", slots);
        assertEquals(ModSession.IngestAcceptance.STARTED, first);

        // 用户现场：2 秒内连点 11 次
        for (int i = 0; i < 10; i++) {
            assertEquals(ModSession.IngestAcceptance.IGNORED_BUSY,
                    session.ingest("minecraft:overworld", POS, "minecraft:barrel", slots),
                    "第 " + (i + 2) + " 次点击必须被忽略");
        }

        assertEquals(1, stub.requests(Contract.PATH_INGEST).size(), "11 次点击只许发 1 条 ingest");
        assertEquals(10, session.ignoredBusyCount());
        assertEquals(1728L, stub.totalDelivered(UUID, "minecraft:sand"), "服务端台账也只有一份");
        assertEquals(ModSession.IngestState.DONE, session.ingestState());
    }

    @Test
    @DisplayName("② 请求在途时点击被忽略，按钮显示「正在入库…」，响应回来后变【完成入库】")
    void clicksDuringFlightAreIgnored() {
        List<Runnable> pending = new ArrayList<>();
        ModSession session = session(pending::add);
        List<ContainerScan.SlotView> slots = barrel("minecraft:sand", 64);

        assertEquals(ModSession.IngestAcceptance.STARTED,
                session.ingest("minecraft:overworld", POS, "minecraft:barrel", slots));

        // 请求还在后台线程手里，一条都没发出去
        assertEquals(0, stub.requestCount(), "执行器还没跑，不该有请求");
        assertTrue(session.isIngestBusy(), "在途期间必须是忙");
        assertEquals(ModSession.BUTTON_BUSY, session.buttonLabel(), "在途期间按钮文案是「正在入库…」");
        assertEquals(ModSession.IngestState.RUNNING, session.ingestState());

        assertEquals(ModSession.IngestAcceptance.IGNORED_BUSY,
                session.ingest("minecraft:overworld", POS, "minecraft:barrel", slots), "在途期间点击被忽略");
        assertEquals(0, stub.requestCount());

        pending.forEach(Runnable::run); // 响应回来

        assertEquals(1, stub.requests(Contract.PATH_INGEST).size(), "只发一条");
        assertEquals(ModSession.BUTTON_DONE, session.buttonLabel(), "成功后按钮变【完成入库】");
        assertEquals(ModSession.MESSAGE_OK, session.consumeMessage());
        assertTrue(session.isIngestBusy(), "响应虽回来，但 1.5 秒冷却窗还没过");

        clock.addAndGet(ModSession.INGEST_MIN_BUSY_MILLIS);
        assertFalse(session.isIngestBusy(), "冷却窗过后解禁");
    }

    @Test
    @DisplayName("③ 内容没变时不发请求，只提示「内容未变化，无需重复入库」")
    void unchangedContentIsSkippedWithoutRequest() {
        ModSession session = session(Runnable::run);
        List<ContainerScan.SlotView> slots = barrel("minecraft:sand", 64);

        session.ingest("minecraft:overworld", POS, "minecraft:barrel", slots);
        assertEquals(1, stub.requests(Contract.PATH_INGEST).size());
        session.consumeMessage();

        // 等冷却窗过去（此时按钮可以点了）
        clock.addAndGet(ModSession.INGEST_MIN_BUSY_MILLIS + 100L);
        assertFalse(session.isIngestBusy());

        ModSession.IngestAcceptance again =
                session.ingest("minecraft:overworld", POS, "minecraft:barrel", slots);

        assertEquals(ModSession.IngestAcceptance.IGNORED_UNCHANGED, again);
        assertEquals(1, stub.requests(Contract.PATH_INGEST).size(), "内容没变，一条新请求都不许发");
        assertEquals(ModSession.MESSAGE_SKIPPED, session.consumeMessage());
        assertEquals(ModSession.IngestState.SKIPPED, session.ingestState());
        assertEquals(1, session.ignoredUnchangedCount());

        // 内容变了（同容器、数量不同）→ 允许再上报
        clock.addAndGet(ModSession.INGEST_MIN_BUSY_MILLIS);
        assertEquals(ModSession.IngestAcceptance.STARTED,
                session.ingest("minecraft:overworld", POS, "minecraft:barrel", barrel("minecraft:sand", 32)));
        assertEquals(2, stub.requests(Contract.PATH_INGEST).size(), "内容真的变了就该发");
    }

    @Test
    @DisplayName("③ 补充：换容器（同内容不同坐标）也算内容变化，照常上报")
    void differentContainerIsNotSkipped() {
        ModSession session = session(Runnable::run);
        List<ContainerScan.SlotView> slots = barrel("minecraft:sand", 64);

        session.ingest("minecraft:overworld", new int[] {1, 2, 3}, "minecraft:barrel", slots);
        clock.addAndGet(ModSession.INGEST_MIN_BUSY_MILLIS);
        session.ingest("minecraft:overworld", new int[] {1, 2, 4}, "minecraft:barrel", slots);

        assertEquals(2, stub.requests(Contract.PATH_INGEST).size());
    }

    @Test
    @DisplayName("⑤ 服务端 ok=false → 显示失败原因，按钮不变成【完成入库】，且允许重试")
    void failureShowsReasonAndAllowsRetry() {
        stub.setIngestOverride("{\"ok\":false,\"accepted\":[],\"rejected\":["
                + "{\"materialId\":\"minecraft:sand\",\"reason\":\"unknown_material\"}]}");
        ModSession session = session(Runnable::run);
        List<ContainerScan.SlotView> slots = barrel("minecraft:sand", 64);

        session.ingest("minecraft:overworld", POS, "minecraft:barrel", slots);

        assertEquals(ModSession.IngestState.FAILED, session.ingestState());
        String message = session.consumeMessage();
        assertTrue(message.startsWith(ModSession.MESSAGE_FAILED), "失败要有失败提示：" + message);
        assertTrue(message.contains("unknown_material"), "要带上服务端给的原因：" + message);
        assertFalse(session.lastOutcome().sent());
        assertEquals(ModSession.IngestState.FAILED, session.lastOutcome().state());
        assertEquals(ModSession.BUTTON_READY, session.buttonLabel(), "失败不许显示【完成入库】");
        assertFalse(session.isCompletedContainer(POS));

        // 失败不记指纹 → 冷却窗过后还能重试
        clock.addAndGet(ModSession.INGEST_MIN_BUSY_MILLIS);
        stub.setIngestOverride(null);
        assertEquals(ModSession.IngestAcceptance.STARTED,
                session.ingest("minecraft:overworld", POS, "minecraft:barrel", slots), "失败后要允许重试");
        assertEquals(2, stub.requests(Contract.PATH_INGEST).size());
        assertEquals(ModSession.IngestState.DONE, session.ingestState());
        assertEquals(ModSession.MESSAGE_OK, session.consumeMessage());
    }

    @Test
    @DisplayName("⑤ 补充：响应不是 JSON → 同样是失败状态，不静默")
    void malformedResponseBecomesFailure() {
        stub.setIngestOverride("not a json at all");
        ModSession session = session(Runnable::run);

        session.ingest("minecraft:overworld", POS, "minecraft:barrel", barrel("minecraft:sand", 64));

        assertEquals(ModSession.IngestState.FAILED, session.ingestState());
        assertTrue(session.consumeMessage().startsWith(ModSession.MESSAGE_FAILED));
        assertEquals(ModSession.BUTTON_READY, session.buttonLabel());
    }

    @Test
    @DisplayName("指纹：维度/坐标/类型/内容任一变化都算变化；结果与 items 顺序无关")
    void fingerprintIsDeterministic() {
        ContainerScan.Result a = ContainerScan.scan(barrel("minecraft:sand", 64));
        ContainerScan.Result b = ContainerScan.scan(barrel("minecraft:sand", 64));
        String fa = ModSession.fingerprint("minecraft:overworld", POS, "minecraft:barrel", a);
        assertEquals(fa, ModSession.fingerprint("minecraft:overworld", POS, "minecraft:barrel", b),
                "同内容必须得到同指纹");

        assertTrue(fa.contains("1728"), fa);
        assertTrue(fa.contains("minecraft:sand"), fa);

        assertFalse(fa.equals(ModSession.fingerprint("minecraft:the_nether", POS, "minecraft:barrel", a)),
                "换维度算变化");
        assertFalse(fa.equals(ModSession.fingerprint("minecraft:overworld", new int[] {1, 2, 3},
                "minecraft:barrel", a)), "换坐标算变化");
        assertFalse(fa.equals(ModSession.fingerprint("minecraft:overworld", POS, "minecraft:chest", a)),
                "换容器类型算变化");
        assertFalse(fa.equals(ModSession.fingerprint("minecraft:overworld", POS, "minecraft:barrel",
                ContainerScan.scan(barrel("minecraft:sand", 32)))), "换内容算变化");
    }
}
