package com.example.stockup;

import com.example.stockup.core.BridgeClient;
import com.example.stockup.core.BridgeOutbox;
import com.example.stockup.core.Contract;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ⑦ 断线退避重试 3 次后进内存队列；恢复后按序补发。 */
class BridgeOutboxTest {

    private static final String UUID = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0";

    private StubBridgeServer stub;
    private BridgeClient client;

    /** 记录被要求的退避时长，测试不真的睡。 */
    private final List<Long> slept = new ArrayList<>();
    private final AtomicInteger retryCallbacks = new AtomicInteger();
    private final AtomicInteger queuedCallbacks = new AtomicInteger();
    private final AtomicInteger flushedCallbacks = new AtomicInteger();

    private BridgeOutbox outbox;

    @BeforeEach
    void setUp() throws IOException {
        stub = new StubBridgeServer();
        client = new BridgeClient(stub.baseUrl(), "tok");
        outbox = new BridgeOutbox(client, BridgeOutbox.defaultPolicy(),
                millis -> slept.add(millis),
                new BridgeOutbox.Listener() {
                    @Override
                    public void onRetry(int attempt, BridgeClient.BridgeException error) {
                        retryCallbacks.incrementAndGet();
                    }

                    @Override
                    public void onQueued(BridgeClient.OutboundCall call, BridgeClient.BridgeException error) {
                        queuedCallbacks.incrementAndGet();
                    }

                    @Override
                    public void onFlushed(BridgeClient.OutboundCall call) {
                        flushedCallbacks.incrementAndGet();
                    }
                });
    }

    @AfterEach
    void tearDown() {
        stub.close();
    }

    private static BridgeClient.OutboundCall ingest(String materialId, long count, long clientSeq) {
        return BridgeClient.OutboundCall.post(Contract.PATH_INGEST,
                new Contract.IngestReq(UUID, "minecraft:overworld", new int[] {0, 64, 0}, "minecraft:barrel",
                        clientSeq, List.of(new Contract.ItemCount(materialId, count))).toJson(),
                "ingest");
    }

    @Test
    @DisplayName("⑦ 断线重试 3 次后入队（正好 3 次请求，不是 1 次也不是 4 次）")
    void retriesThreeTimesThenQueues() {
        stub.failNextRequests(3);

        BridgeOutbox.Delivery d = outbox.submit(ingest("minecraft:diamond", 1728L, 1L));

        assertEquals(BridgeOutbox.Outcome.QUEUED, d.outcome());
        assertEquals(3, outbox.lastAttempts(), "最多 3 次尝试");
        assertEquals(3, stub.requests("/api/v1/ingest").size(), "3 次都真的打到了服务端");
        assertEquals(1, outbox.queuedCount(), "失败后进内存队列");
        assertEquals(2, retryCallbacks.get(), "两次退避重试回调");
        assertEquals(1, queuedCallbacks.get());
        assertEquals(List.of(500L, 1000L), slept, "退避 500ms → 1000ms");
        assertEquals(0, flushedCallbacks.get());
        assertEquals(503, outbox.lastError().statusCode());
    }

    @Test
    @DisplayName("⑦ 恢复后按序补发，队列清空")
    void flushSendsQueuedInOrderAfterRecovery() {
        stub.failNextRequests(3);
        assertEquals(BridgeOutbox.Outcome.QUEUED, outbox.submit(ingest("minecraft:stone", 64L, 1L)).outcome());
        stub.failNextRequests(3);
        assertEquals(BridgeOutbox.Outcome.QUEUED, outbox.submit(ingest("minecraft:dirt", 128L, 2L)).outcome());
        assertEquals(2, outbox.queuedCount());
        assertEquals(2, outbox.pending().size());
        List<?> queuedItems = (List<?>) outbox.pending().get(0).body().get("items");
        assertEquals("minecraft:stone", ((Map<?, ?>) queuedItems.get(0)).get("materialId"),
                "FIFO：先入队的排前面");

        stub.clearRequests();
        int sent = outbox.flush();

        assertEquals(2, sent, "恢复后两条都补发出去");
        assertEquals(0, outbox.queuedCount());
        assertEquals(2, flushedCallbacks.get());
        List<StubBridgeServer.Req> got = stub.requests("/api/v1/ingest");
        assertEquals(2, got.size());
        assertEquals(1L, got.get(0).json().get("clientSeq"), "按序：先发 1 再发 2");
        assertEquals(2L, got.get(1).json().get("clientSeq"));
        assertEquals(64L, stub.totalDelivered(UUID, "minecraft:stone"));
        assertEquals(128L, stub.totalDelivered(UUID, "minecraft:dirt"));
    }

    @Test
    @DisplayName("一次就成功 → 不入队、不退避")
    void successOnFirstTryDoesNotQueue() {
        BridgeOutbox.Delivery d = outbox.submit(ingest("minecraft:ice", 1102L, 9L));

        assertTrue(d.sent());
        assertEquals(1, outbox.lastAttempts());
        assertEquals(0, outbox.queuedCount());
        assertTrue(slept.isEmpty(), "没失败就不该睡");
        assertEquals(0, retryCallbacks.get());
        assertTrue(d.body().contains("\"ok\":true"));
        assertEquals(1, stub.requests("/api/v1/ingest").size());
    }

    @Test
    @DisplayName("重试后成功 → 不入队，尝试次数 3")
    void succeedsOnThirdAttempt() {
        stub.failNextRequests(2);

        BridgeOutbox.Delivery d = outbox.submit(ingest("minecraft:sand", 309L, 4L));

        assertTrue(d.sent());
        assertEquals(3, outbox.lastAttempts(), "第 3 次才成功");
        assertEquals(0, outbox.queuedCount());
        assertEquals(3, stub.requests("/api/v1/ingest").size());
        assertEquals(List.of(500L, 1000L), slept);
    }

    @Test
    @DisplayName("补发途中再次失败 → 停住并保持顺序，不丢条目")
    void flushStopsAtFirstFailureAndKeepsOrder() {
        stub.failNextRequests(3);
        outbox.submit(ingest("minecraft:stone", 64L, 1L));
        stub.failNextRequests(3);
        outbox.submit(ingest("minecraft:dirt", 128L, 2L));
        stub.failNextRequests(3);
        outbox.submit(ingest("minecraft:sand", 256L, 3L));
        assertEquals(3, outbox.queuedCount());

        stub.failNextRequests(1); // 补发第一条就失败
        int sent = outbox.flush();

        assertEquals(0, sent);
        assertEquals(3, outbox.queuedCount(), "一条都不许丢");
        assertEquals(1L, outbox.pending().get(0).body().get("clientSeq"));
        assertEquals(3L, outbox.pending().get(2).body().get("clientSeq"));

        assertEquals(3, outbox.flush(), "服务恢复后一次补完");
        assertEquals(0, outbox.queuedCount());
    }

    @Test
    @DisplayName("连不上（端口没开）也算离线：入队并把异常标成 offline")
    void connectionRefusedIsOffline() throws IOException {
        // 起一个服务再关掉，拿到一个确定没人监听的端口
        StubBridgeServer dead = new StubBridgeServer();
        String url = dead.baseUrl();
        dead.close();

        BridgeOutbox offline = new BridgeOutbox(new BridgeClient(url, "tok", Duration.ofMillis(800)),
                BridgeOutbox.defaultPolicy(), millis -> {
                }, new BridgeOutbox.Listener() {
                });

        BridgeOutbox.Delivery d = offline.submit(ingest("minecraft:diamond", 1L, 1L));

        assertEquals(BridgeOutbox.Outcome.QUEUED, d.outcome());
        assertEquals(3, offline.lastAttempts());
        assertTrue(offline.lastError().offline(), "连不上 → statusCode = -1");
        assertEquals(1, offline.queuedCount());
    }

    @Test
    @DisplayName("RetryPolicy 参数：默认 3 次、退避 500/1000")
    void defaultPolicyShape() {
        BridgeOutbox.RetryPolicy p = BridgeOutbox.defaultPolicy();
        assertEquals(3, p.maxAttempts());
        assertEquals(500L, p.delayMillisAfterAttempt(1));
        assertEquals(1000L, p.delayMillisAfterAttempt(2));
        assertThrows(IllegalArgumentException.class, () -> new BridgeOutbox.RetryPolicy(0, List.of()));
    }
}
