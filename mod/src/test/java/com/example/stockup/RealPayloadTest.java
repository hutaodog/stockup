package com.example.stockup;

import com.example.stockup.core.BridgeClient;
import com.example.stockup.core.BridgeOutbox;
import com.example.stockup.core.Contract;
import com.example.stockup.core.ModSession;
import com.example.stockup.core.Timestamps;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 用户实机抓到的真实负载回归（1.0.1 修的两个 bug）：
 * <ul>
 *   <li><b>Bug 1</b>：{@code generatedAt} 是 ISO 8601 <b>字符串</b>，以前按数字解析 → JsonException → 任务永远为空；</li>
 *   <li><b>Bug 2</b>：一次异常把 {@code stockup-bridge} 线程打死，之后 HUD 再也不刷新。</li>
 * </ul>
 */
class RealPayloadTest {

    private static final String UUID = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0";

    /** "2026-10-20T12:24:20.064Z" 对应的 epoch 毫秒（硬编码，防止和实现用同一套 API 自证）。 */
    private static final long ISO_EPOCH_MILLIS = 1792499060064L;

    /** 真实抓包的负载（6 条任务，含中文 nameZh、box/stack/item 换算）。 */
    static final String REAL_ISO_PAYLOAD = """
            {"generatedAt":"2026-10-20T12:24:20.064Z","tasks":[\
            {"materialId":"minecraft:dirt","nameZh":"泥土","need":1760,"prepared":0,"delivered":0,"confirmed":0,"box":1,"stack":0,"item":32,"done":false},\
            {"materialId":"minecraft:stone","nameZh":"石头","need":3520,"prepared":0,"delivered":0,"confirmed":0,"box":2,"stack":1,"item":0,"done":false},\
            {"materialId":"minecraft:oak_planks","nameZh":"橡木木板","need":2048,"prepared":0,"delivered":0,"confirmed":0,"box":1,"stack":5,"item":0,"done":false},\
            {"materialId":"minecraft:glass","nameZh":"玻璃","need":864,"prepared":0,"delivered":0,"confirmed":0,"box":0,"stack":13,"item":32,"done":false},\
            {"materialId":"minecraft:white_wool","nameZh":"白色羊毛","need":512,"prepared":128,"delivered":128,"confirmed":0,"box":0,"stack":8,"item":0,"done":false},\
            {"materialId":"minecraft:torch","nameZh":"火把","need":64,"prepared":64,"delivered":64,"confirmed":64,"box":0,"stack":1,"item":0,"done":true}\
            ]}""";

    private StubBridgeServer stub;
    private BridgeClient client;

    @BeforeEach
    void setUp() throws IOException {
        stub = new StubBridgeServer();
        client = new BridgeClient(stub.baseUrl(), "tok");
    }

    @AfterEach
    void tearDown() {
        stub.close();
    }

    // ------------------------------------------------------------ Bug 1：generatedAt 宽容

    @Test
    @DisplayName("① 真实负载：generatedAt 是 ISO 字符串 → 解析出 6 条任务（含中文名）")
    void isoTimestampPayloadParsesAllTasks() {
        stub.setTasksJson(REAL_ISO_PAYLOAD);

        Contract.TasksResp resp = client.fetchTasks(UUID);

        assertEquals(ISO_EPOCH_MILLIS, resp.generatedAt(), "ISO 8601 要换算成 epoch 毫秒");
        assertFalse(resp.generatedAtUnparsed());
        assertEquals(6, resp.tasks().size(), "6 条任务一条都不能丢");

        Contract.TaskDto dirt = resp.tasks().get(0);
        assertEquals("minecraft:dirt", dirt.materialId());
        assertEquals("泥土", dirt.nameZh(), "中文 nameZh 要按 UTF-8 正确读出");
        assertEquals(1760L, dirt.need());
        assertEquals(0L, dirt.delivered());
        assertEquals(1L, dirt.box());
        assertEquals(0L, dirt.stack());
        assertEquals(32L, dirt.item());
        assertFalse(dirt.done());

        Contract.TaskDto glass = resp.tasks().get(3);
        assertEquals("玻璃", glass.nameZh());
        assertEquals(13L, glass.stack());
        assertEquals(32L, glass.item());

        Contract.TaskDto wool = resp.tasks().get(4);
        assertEquals(128L, wool.delivered());
        assertFalse(wool.done(), "delivered 128 < need 512，未完成");

        Contract.TaskDto torch = resp.tasks().get(5);
        assertEquals(64L, torch.confirmed());
        assertTrue(torch.done());
    }

    @Test
    @DisplayName("② 老负载：generatedAt 是数字 → 仍然解析（向后兼容）")
    void numericTimestampStillWorks() {
        stub.setTasksJson("{\"generatedAt\":1737000000000,\"tasks\":["
                + "{\"materialId\":\"minecraft:dirt\",\"nameZh\":\"泥土\",\"need\":1760,\"prepared\":0,"
                + "\"delivered\":0,\"confirmed\":0,\"box\":1,\"stack\":0,\"item\":32,\"done\":false}]}");

        Contract.TasksResp resp = client.fetchTasks(UUID);

        assertEquals(1737000000000L, resp.generatedAt());
        assertFalse(resp.generatedAtUnparsed());
        assertEquals(1, resp.tasks().size());
        assertEquals("泥土", resp.tasks().get(0).nameZh());
    }

    @Test
    @DisplayName("③ generatedAt 是垃圾字符串 → 不抛异常、generatedAt=0、任务照常解析")
    void garbageTimestampFallsBackToZero() {
        stub.setTasksJson(REAL_ISO_PAYLOAD.replace("\"2026-10-20T12:24:20.064Z\"", "\"abc\""));

        Contract.TasksResp resp = client.fetchTasks(UUID);

        assertEquals(Timestamps.UNPARSED, resp.generatedAt());
        assertTrue(resp.generatedAtUnparsed());
        assertEquals(6, resp.tasks().size(), "时间戳坏了也不能影响任务列表");
        assertEquals("泥土", resp.tasks().get(0).nameZh());
    }

    @Test
    @DisplayName("时间戳各种形态：数字 / 数字字符串 / 带偏移 / 无时区 / null / 空串")
    void timestampShapesAreTolerated() {
        assertEquals(1737000000000L, Timestamps.parseEpochMillis(1737000000000L));
        assertEquals(1737000000000L, Timestamps.parseEpochMillis("1737000000000"));
        assertEquals(ISO_EPOCH_MILLIS, Timestamps.parseEpochMillis("2026-10-20T12:24:20.064Z"));
        assertEquals(ISO_EPOCH_MILLIS, Timestamps.parseEpochMillis(" 2026-10-20T12:24:20.064Z "));
        assertEquals(1792499060000L, Timestamps.parseEpochMillis("2026-10-20T20:24:20+08:00"),
                "带偏移的同一个时刻");
        assertEquals(1792499060000L, Timestamps.parseEpochMillis("2026-10-20T12:24:20"),
                "无时区按 UTC 解析（不带毫秒）");
        assertEquals(0L, Timestamps.parseEpochMillis("abc"));
        assertEquals(0L, Timestamps.parseEpochMillis(""));
        assertEquals(0L, Timestamps.parseEpochMillis(null));
        assertEquals(0L, Timestamps.parseEpochMillis(Map.of()), "非数字非字符串也不许抛");

        long noZone = Timestamps.parseEpochMillis("2026-10-20T12:24:20");
        assertTrue(noZone > 0L, "无时区字符串应按 UTC 解析出正数，实际 " + noZone);
    }

    @Test
    @DisplayName("tasks[] 字段形态核对：数字字符串也认，缺 materialId 的坏条目被跳过")
    void taskFieldShapesAreTolerated() {
        stub.setTasksJson("{\"generatedAt\":\"2026-10-20T12:24:20.064Z\",\"tasks\":["
                + "{\"materialId\":\"minecraft:stone\",\"nameZh\":\"石头\",\"need\":\"3520\",\"prepared\":\"0\","
                + "\"delivered\":\"128\",\"confirmed\":0,\"box\":2,\"stack\":1,\"item\":0,\"done\":false},"
                + "{\"nameZh\":\"没有 materialId 的坏条目\",\"need\":1},"
                + "{\"materialId\":\"minecraft:torch\",\"nameZh\":\"火把\",\"need\":64,\"done\":true}]}");

        Contract.TasksResp resp = client.fetchTasks(UUID);

        assertEquals(2, resp.tasks().size(), "坏条目跳过，好的照留");
        assertEquals("minecraft:stone", resp.tasks().get(0).materialId());
        assertEquals(3520L, resp.tasks().get(0).need(), "数字字符串要能转");
        assertEquals(128L, resp.tasks().get(0).delivered());
        assertEquals("minecraft:torch", resp.tasks().get(1).materialId());
        assertTrue(resp.tasks().get(1).done());
    }

    @Test
    @DisplayName("tasks 缺失 / 不是数组 / 空对象 → 空列表，不抛异常")
    void missingTasksFieldIsTolerated() {
        stub.setTasksJson("{\"generatedAt\":\"2026-10-20T12:24:20.064Z\"}");
        assertEquals(0, client.fetchTasks(UUID).tasks().size());

        stub.setTasksJson("{\"generatedAt\":1,\"tasks\":\"oops\"}");
        assertEquals(0, client.fetchTasks(UUID).tasks().size());

        stub.setTasksJson("{}");
        Contract.TasksResp empty = client.fetchTasks(UUID);
        assertEquals(0L, empty.generatedAt());
        assertEquals(0, empty.tasks().size());
    }

    // ------------------------------------------------------------ Bug 2：异常不中断轮询

    @Test
    @DisplayName("④ 先打坏负载再打好负载：线程活着，下一轮任务能正常刷出来")
    void badPayloadDoesNotKillThePollingThread() throws Exception {
        List<String> warnings = Collections.synchronizedList(new ArrayList<>());
        List<String> debugs = Collections.synchronizedList(new ArrayList<>());
        ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "stockup-bridge-test");
            thread.setDaemon(true);
            return thread;
        });
        try {
            AtomicLong clock = new AtomicLong(1_700_000_000_000L);
            ModSession session = new ModSession(client,
                    new BridgeOutbox(client, BridgeOutbox.defaultPolicy(), millis -> {
                    }, new BridgeOutbox.Listener() {
                    }),
                    worker, clock::get, UUID, "zxdnb", "26.2", "1.0.1", 200L);
            session.setDiagnostics(new ModSession.Diagnostics() {
                @Override
                public void warn(String message) {
                    warnings.add(message);
                }

                @Override
                public void debug(String message) {
                    debugs.add(message);
                }
            });

            // 第一轮：服务端返回的不是 JSON —— 以前这里 JsonException 会把线程打死
            stub.setTasksJson("这不是 JSON，服务端 500 时吐的 HTML");
            assertFalse(worker.isShutdown());
            session.tick(clock.get());
            pollUntil(() -> session.consecutiveFailures() >= 1, 2000);

            assertTrue(session.hud().isEmpty(), "坏负载这一轮 HUD 还是空的（但线程没死）");
            assertEquals(1, session.consecutiveFailures(), "连续失败计数 +1");
            assertEquals(1, warnings.size(), "第一次失败要记一条 warn");
            assertTrue(warnings.get(0).contains("线程继续跑下一轮"), warnings.get(0));
            assertFalse(worker.isShutdown(), "线程不许被异常打死");

            // 第二轮：换成真实好负载 —— 必须能正常刷出来
            stub.setTasksJson(REAL_ISO_PAYLOAD);
            clock.addAndGet(5_000L);
            session.tick(clock.get());
            pollUntil(() -> session.hud().total() == 6, 2000);

            assertEquals(6, session.hud().total(), "第 4 条验收：坏负载之后好负载必须能解析出 6 条");
            assertEquals(1, session.hud().completed(), "火把 done=true");
            assertEquals("石头", session.hud().rows().get(0).name(),
                    "按缺降序：石头(3520) > 橡木木板(2048) > 泥土(1760) …");
            assertEquals(0, session.consecutiveFailures(), "成功一轮后失败计数清零");
            assertFalse(worker.isShutdown());
            assertTrue(session.status().startsWith("已连接"), session.status());
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    @DisplayName("连续失败时 warn 限流（只记第 1 条，其余抑制），成功后计数清零")
    void failureLogsAreThrottled() {
        List<String> warnings = new ArrayList<>();
        AtomicLong clock = new AtomicLong(1_700_000_000_000L);
        ModSession session = new ModSession(client,
                new BridgeOutbox(client, BridgeOutbox.defaultPolicy(), millis -> {
                }, new BridgeOutbox.Listener() {
                }),
                Runnable::run, clock::get, UUID, "zxdnb", "26.2", "1.0.1", 300L);
        session.setDiagnostics(new ModSession.Diagnostics() {
            @Override
            public void warn(String message) {
                warnings.add(message);
            }

            @Override
            public void debug(String message) {
            }
        });

        stub.setTasksJson("坏坏坏");
        for (int i = 0; i < 5; i++) {
            session.tick(clock.get());
            clock.addAndGet(5_000L);
        }

        assertEquals(5, session.consecutiveFailures());
        assertEquals(5, session.totalFailures());
        assertEquals(1, warnings.size(), "5 次失败只许记 1 条 warn（别刷屏）");
        assertEquals(4, session.suppressedFailures());
        assertNotNull(session.lastError());
        assertTrue(session.lastError().contains("Json"), "lastError 要能定位到 Json 问题：" + session.lastError());

        stub.setTasksJson(REAL_ISO_PAYLOAD);
        session.tick(clock.get());

        assertEquals(6, session.hud().total());
        assertEquals(0, session.consecutiveFailures(), "成功后清零");
        assertEquals(0, session.suppressedFailures());
    }

    @Test
    @DisplayName("generatedAt 解析不了时打一条 debug（不打扰玩家）")
    void unparsedTimestampIsLoggedAtDebug() {
        List<String> debugs = new ArrayList<>();
        ModSession session = new ModSession(client,
                new BridgeOutbox(client, BridgeOutbox.defaultPolicy(), millis -> {
                }, new BridgeOutbox.Listener() {
                }),
                Runnable::run, () -> 1_700_000_000_000L, UUID, "zxdnb", "26.2", "1.0.1", 400L);
        session.setDiagnostics(new ModSession.Diagnostics() {
            @Override
            public void warn(String message) {
            }

            @Override
            public void debug(String message) {
                debugs.add(message);
            }
        });

        stub.setTasksJson(REAL_ISO_PAYLOAD.replace("\"2026-10-20T12:24:20.064Z\"", "\"definitely-not-a-time\""));
        session.tick(1_700_000_000_000L);

        assertEquals(6, session.hud().total(), "时间戳坏了任务照样显示");
        assertTrue(debugs.stream().anyMatch(d -> d.contains("generatedAt")), debugs.toString());
    }

    @Test
    @DisplayName("ISO 字符串与 Instant 一致（同一时刻的两种写法自洽）")
    void isoParsingMatchesJavaTime() {
        String iso = "2026-10-20T12:24:20.064Z";
        assertEquals(ISO_EPOCH_MILLIS, Instant.parse(iso).toEpochMilli(), "硬编码常量本身要自洽");
        assertEquals(Instant.parse(iso).toEpochMilli(), Timestamps.parseEpochMillis(iso));
    }

    /** 轮询等待（真线程用）。 */
    private static void pollUntil(java.util.function.BooleanSupplier condition, long timeoutMillis)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(10L);
        }
    }
}
