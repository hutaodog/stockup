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
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 会话级联调（同步执行器 + 假时钟，全确定性）：5 秒心跳、入库按钮状态、断线入队与恢复补发。
 */
class ModSessionTest {

    private static final String UUID = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0";

    private StubBridgeServer stub;
    private ModSession session;
    private long now = 1_700_000_000_000L;

    @BeforeEach
    void setUp() throws IOException {
        stub = new StubBridgeServer();
        BridgeClient client = new BridgeClient(stub.baseUrl(), "tok");
        BridgeOutbox outbox = new BridgeOutbox(client, BridgeOutbox.defaultPolicy(), millis -> {
        }, new BridgeOutbox.Listener() {
        });
        // 同步执行器：游戏里换成单线程后台执行器，测试里要确定性
        session = new ModSession(client, outbox, Runnable::run, () -> now, UUID, "zxdnb", "26.2", "1.0.0", 100L);
    }

    @AfterEach
    void tearDown() {
        stub.close();
    }

    /** 一个装满的木桶：27 格全是同一种物品。 */
    private static List<ContainerScan.SlotView> barrelWith(String itemId, long count) {
        List<ContainerScan.SlotView> slots = new ArrayList<>();
        for (int i = 0; i < 27; i++) {
            slots.add(new ContainerScan.SimpleSlot(itemId, count));
        }
        return slots;
    }

    @Test
    @DisplayName("心跳每 5 秒跑一次 handshake + tasks，4999ms 不跑")
    void heartbeatRunsEveryFiveSeconds() {
        session.tick(now);
        assertEquals(2, stub.requestCount(), "第一次 tick：handshake + tasks");
        assertEquals(1, stub.requests("/api/v1/handshake").size());
        assertEquals(1, stub.requests("/api/v1/tasks").size());
        assertEquals("已连接", session.status());
        assertTrue(session.bound());
        assertEquals("zxdnb", session.boundName());

        session.tick(now + 4999);
        assertEquals(2, stub.requestCount(), "不到 5 秒不重复心跳");

        session.tick(now + 5000);
        assertEquals(4, stub.requestCount(), "满 5 秒再来一轮");

        session.tick(now + 10_000L);
        assertEquals(6, stub.requestCount());
        assertEquals(3, stub.requests("/api/v1/tasks").size());
    }

    @Test
    @DisplayName("心跳刷新 HUD：tasks → 行/计数器/排序")
    void heartbeatRefreshesHud() {
        assertTrue(session.hud().isEmpty());
        session.tick(now);

        assertEquals(4, session.hud().total());
        assertEquals(1, session.hud().completed(), "只有冰（1102/1102）完成");
        assertEquals("1 完成 · 4", session.hud().counterText());
        assertEquals("minecraft:dirt", session.hud().visibleRows().get(0).materialId(), "缺 12094 最多的在最上");
        assertEquals("缺 12094", session.hud().visibleRows().get(0).right());
        assertEquals("已有 0 / 12094", session.hud().visibleRows().get(0).line2());
        assertEquals("✓ 已完成", session.hud().visibleRows().get(3).right(), "完成项沉底");
        assertEquals(1737000000000L, session.tasks().generatedAt());
    }

    @Test
    @DisplayName("点【开始入库】→ 上报契约体 → 按钮变【完成入库】+ 提示「完成入库OK」")
    void ingestTurnsButtonDoneAndShowsMessage() {
        assertEquals(ModSession.BUTTON_READY, session.buttonLabel());

        session.ingest("minecraft:overworld", new int[] {5, 64, -7}, "minecraft:barrel",
                barrelWith("minecraft:diamond", 64));

        List<StubBridgeServer.Req> sent = stub.requests("/api/v1/ingest");
        assertEquals(1, sent.size());
        Map<String, Object> body = sent.get(0).json();
        assertEquals(Set.of("playerUuid", "dimension", "containerPos", "containerType", "clientSeq", "items"),
                body.keySet());
        assertEquals("minecraft:barrel", body.get("containerType"));
        assertEquals(101L, body.get("clientSeq"), "clientSeq 单调递增");
        assertEquals(1728L, ((Map<?, ?>) ((List<?>) body.get("items")).get(0)).get("count"), "27 格 × 64");

        assertEquals(ModSession.BUTTON_DONE, session.buttonLabel());
        assertEquals(ModSession.MESSAGE_OK, session.consumeMessage());
        assertEquals("", session.consumeMessage(), "提示取一次就清空");
        assertTrue(session.isCompletedContainer(new int[] {5, 64, -7}));
        assertFalse(session.isCompletedContainer(new int[] {5, 64, -6}));
        assertNotNull(session.lastOutcome());
        assertTrue(session.lastOutcome().sent());
        assertEquals(1728L, session.store().count("minecraft:diamond"), "检索面板同时记账");
        assertEquals(1728L, session.store().scannedCapacity());
    }

    @Test
    @DisplayName("⑦ 断线：重试 3 次入队 → 按钮不变，恢复后自动补发")
    void offlineIngestQueuesThenFlushesOnRecovery() {
        stub.failNextRequests(3);

        session.ingest("minecraft:overworld", new int[] {1, 2, 3}, "minecraft:barrel",
                barrelWith("minecraft:stone", 64));

        assertEquals(ModSession.BUTTON_READY, session.buttonLabel(), "没发出去就不能显示【完成入库】");
        assertEquals(ModSession.MESSAGE_QUEUED, session.consumeMessage());
        assertEquals(1, session.queuedCount());
        assertEquals(3, stub.requests("/api/v1/ingest").size(), "退避重试 3 次");
        assertEquals(0L, stub.totalDelivered(UUID, "minecraft:stone"), "断线期间服务端没收到");

        stub.clearRequests();
        session.tick(now); // 恢复：下一次 tick 先按序补发

        assertEquals(0, session.queuedCount());
        assertEquals(1, stub.requests("/api/v1/ingest").size(), "补发真的发出去了");
        // 一个木桶 = 27 格 × 64 = 1728；补发过去的就是这个数（助手已改成填满 27 格）
        assertEquals(1728L, stub.totalDelivered(UUID, "minecraft:stone"));
    }

    @Test
    @DisplayName("prepare 走契约端点")
    void preparePostsContractBody() {
        session.prepare("minecraft:ice", 1102L);

        StubBridgeServer.Req req = stub.lastRequest();
        assertEquals("POST", req.method());
        assertEquals("/api/v1/prepare", req.path());
        assertEquals(Set.of("playerUuid", "materialId", "prepared"), req.json().keySet());
        assertEquals(1102L, req.json().get("prepared"));
    }

    @Test
    @DisplayName("连带不上也不算崩：health 返回空串")
    void healthReturnsEmptyWhenOffline() throws IOException {
        StubBridgeServer dead = new StubBridgeServer();
        String url = dead.baseUrl();
        dead.close();
        BridgeClient offline = new BridgeClient(url, "tok");
        BridgeOutbox outbox = new BridgeOutbox(offline, BridgeOutbox.defaultPolicy(), millis -> {
        }, new BridgeOutbox.Listener() {
        });
        ModSession s = new ModSession(offline, outbox, Runnable::run, () -> now, UUID, "zxdnb", "26.2", "1.0.0");

        assertEquals("", s.health());
    }

    @Test
    @DisplayName("大箱子入库：54 格一次上报、坐标取较小一半")
    void largeChestIngestUses54Slots() {
        List<ContainerScan.SlotView> slots = new ArrayList<>();
        for (int i = 0; i < 54; i++) {
            slots.add(new ContainerScan.SimpleSlot("minecraft:stone", 64));
        }

        session.ingest("minecraft:overworld", ContainerScan.minHalf(new int[] {100, 64, 200}, new int[] {99, 64, 200}),
                "minecraft:chest", slots);

        Map<String, Object> body = stub.lastRequest().json();
        assertEquals(List.of(99L, 64L, 200L), body.get("containerPos"));
        assertEquals(3456L, ((Map<?, ?>) ((List<?>) body.get("items")).get(0)).get("count"), "54 格 × 64");
        assertEquals(3456L, stub.totalDelivered(UUID, "minecraft:stone"));
        assertEquals(ModSession.BUTTON_DONE, session.buttonLabel());
    }
}
