package com.example.stockup;

import com.example.stockup.core.BridgeClient;
import com.example.stockup.core.BridgeOutbox;
import com.example.stockup.core.ContainerScan;
import com.example.stockup.core.Contract;
import com.example.stockup.core.ModSession;
import com.example.stockup.core.StockupCommand;
import com.example.stockup.core.StockupConfig;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 场景升级：{@code POST /api/v1/pair} 配对码绑定 + **可配置 baseUrl**（所有端点都走配置里的地址）。
 */
class PairContractTest {

    private static final String UUID = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0";
    private static final String TOKEN = "player-token-abc";

    private StubBridgeServer stub;
    private ModSession session;
    private long now = 1_700_000_000_000L;

    @BeforeEach
    void setUp() throws IOException {
        stub = new StubBridgeServer();
        session = newSession(StockupConfig.of(stub.baseUrl(), TOKEN));
    }

    @AfterEach
    void tearDown() {
        stub.close();
    }

    /** 会话一律用「配置解析出来的客户端」，不再有任何硬编码地址。 */
    private ModSession newSession(StockupConfig.Resolved cfg) {
        BridgeClient client = cfg.newClient();
        BridgeOutbox outbox = new BridgeOutbox(client, BridgeOutbox.defaultPolicy(), millis -> {
        }, new BridgeOutbox.Listener() {
        });
        return new ModSession(client, outbox, Runnable::run, () -> now, UUID, "zxdnb", "26.2", "1.0.0", 500L);
    }

    @Test
    @DisplayName("POST /api/v1/pair：method/path/token/body 逐字段（{code,playerUuid,playerName}）")
    void pairSendsExactContractBody() {
        ModSession.PairOutcome outcome = session.pair("AB-123");

        StubBridgeServer.Req req = stub.lastRequest();
        assertEquals("POST", req.method());
        assertEquals("/api/v1/pair", req.path());
        assertEquals("/api/v1/pair", Contract.PATH_PAIR, "契约常量也要对得上");
        assertEquals(TOKEN, req.token(), "配对请求同样带 X-Bridge-Token");

        Map<String, Object> body = req.json();
        assertEquals(Set.of("code", "playerUuid", "playerName"), body.keySet(), "多一个字段都算违约");
        assertEquals("AB-123", body.get("code"));
        assertEquals(UUID, body.get("playerUuid"), "playerUuid 与 handshake 用的是同一个 UUID");
        assertEquals("zxdnb", body.get("playerName"));

        assertTrue(outcome.success());
        assertTrue(outcome.bound());
    }

    @Test
    @DisplayName("200 {ok:true,bound:true,playerName} → 配对成功提示 + HUD 显示已配对")
    void pairOkShowsSuccessMessage() {
        stub.setPairResponse(200, "{\"ok\":true,\"bound\":true,\"playerName\":\"zxdnb\"}");

        ModSession.PairOutcome outcome = session.pair("AB-123");

        assertTrue(outcome.success());
        assertEquals("配对成功：zxdnb，之后网页的认领会同步到你的 HUD", outcome.message());
        assertTrue(session.bound(), "会话要记住已配对（HUD 表头据此显示「已配对」）");
        assertEquals("zxdnb", session.boundName());
        assertEquals("", session.lastPairError());
    }

    @Test
    @DisplayName("404 {ok:false,error:code_not_found} → 「配对码无效或已过期（网页上重新领一个）」")
    void pairCodeNotFoundShowsInvalidMessage() {
        stub.setPairResponse(404, "{\"ok\":false,\"error\":\"code_not_found\"}");

        ModSession.PairOutcome outcome = session.pair("EXPIRED");

        assertFalse(outcome.success());
        assertEquals(StockupCommand.MSG_PAIR_INVALID, outcome.message());
        assertFalse(session.bound(), "配对失败不能标记已绑定");
        assertEquals(StockupCommand.MSG_PAIR_INVALID, session.lastPairError());
        assertEquals(1, stub.requests("/api/v1/pair").size(), "404 也是真发出去的请求");
    }

    @Test
    @DisplayName("其它错误码 → 原样显示服务端的 error 字符串")
    void pairOtherErrorShowsRawError() {
        stub.setPairResponse(500, "{\"ok\":false,\"error\":\"rate_limited\"}");

        ModSession.PairOutcome outcome = session.pair("AB-123");

        assertFalse(outcome.success());
        assertEquals("rate_limited", outcome.message(), "需求：其它错误显示原始 error 字符串");
        assertFalse(session.bound());
    }

    @Test
    @DisplayName("没有 error 字段的失败响应 → 回落到 HTTP 状态码提示，不抛异常")
    void pairWithoutErrorFieldFallsBackToStatus() {
        stub.setPairResponse(404, "{\"ok\":false}");

        ModSession.PairOutcome outcome = session.pair("AB-123");

        assertFalse(outcome.success());
        assertEquals("配对失败：HTTP 404", outcome.message());
        assertFalse(session.bound());
    }

    @Test
    @DisplayName("网络异常（端口没开）→ 配对失败提示，不抛异常")
    void pairNetworkErrorShowsFailureMessage() throws IOException {
        StubBridgeServer dead = new StubBridgeServer();
        String url = dead.baseUrl();
        dead.close();
        ModSession offline = newSession(StockupConfig.of(url, TOKEN));

        ModSession.PairOutcome outcome = offline.pair("AB-123");

        assertFalse(outcome.success());
        assertTrue(outcome.message().startsWith("配对失败："), outcome.message());
        assertTrue(outcome.message().contains("连不上"), outcome.message());
        assertFalse(offline.bound());
        assertEquals(outcome.message(), offline.lastPairError());
    }

    @Test
    @DisplayName("pairAsync 把结果丢进消息队列（游戏里下一 tick 打到聊天栏），不卡调用线程")
    void pairAsyncPutsMessageInChatQueue() {
        stub.setPairResponse(200, "{\"ok\":true,\"bound\":true,\"playerName\":\"zxdnb\"}");

        session.pairAsync("AB-123");

        assertEquals("配对成功：zxdnb，之后网页的认领会同步到你的 HUD", session.consumeMessage());
        assertEquals("", session.consumeMessage(), "取一次就清空");
        assertTrue(session.bound());
    }

    @Test
    @DisplayName("配置里的 baseUrl 对所有端点生效（打桩在随机端口，证明没硬编码 8787）")
    void configuredBaseUrlIsUsedByEveryEndpoint() {
        assertFalse(stub.baseUrl().endsWith(":8787"), "打桩服务端在随机端口上");

        session.tick(now); // handshake + tasks
        session.ingest("minecraft:overworld", new int[] {1, 2, 3}, "minecraft:barrel",
                List.of(new ContainerScan.SimpleSlot("minecraft:stone", 64)));
        session.prepare("minecraft:ice", 1102L);
        session.pair("AB-123");
        session.health();

        for (String path : List.of(Contract.PATH_HANDSHAKE, Contract.PATH_TASKS, Contract.PATH_INGEST,
                Contract.PATH_PREPARE, Contract.PATH_PAIR, Contract.PATH_HEALTH)) {
            List<StubBridgeServer.Req> hits = stub.requests(path);
            assertFalse(hits.isEmpty(), path + " 没有打到配置的地址上");
            for (StubBridgeServer.Req req : hits) {
                assertEquals(TOKEN, req.token(), path + " 少带/带错 X-Bridge-Token");
            }
        }
        assertEquals(1, stub.requests(Contract.PATH_PAIR).size());
        assertEquals(Set.of("code", "playerUuid", "playerName"), stub.requests(Contract.PATH_PAIR).get(0).json().keySet());
    }

    @Test
    @DisplayName("换 baseUrl 后请求跟着换打桩端口（配置可热改）")
    void switchingBaseUrlMovesTraffic() throws IOException {
        try (StubBridgeServer other = new StubBridgeServer()) {
            ModSession moved = newSession(StockupConfig.of(other.baseUrl(), "other-token"));
            session.tick(now);
            moved.tick(now);

            assertEquals(1, stub.requests(Contract.PATH_HANDSHAKE).size());
            assertEquals(1, other.requests(Contract.PATH_HANDSHAKE).size(), "新地址也要收到心跳");
            assertEquals("other-token", other.requests(Contract.PATH_HANDSHAKE).get(0).token());
        }
    }

    @Test
    @DisplayName("配对端点不影响其余 5 个冻结端点：ingest 请求体字段集合没变")
    void frozenEndpointsUnchanged() {
        List<ContainerScan.SlotView> slots = new ArrayList<>();
        for (int i = 0; i < 27; i++) {
            slots.add(new ContainerScan.SimpleSlot("minecraft:diamond", 64));
        }
        session.ingest("minecraft:overworld", new int[] {4, 5, 6}, "minecraft:barrel", slots);

        Map<String, Object> body = stub.lastRequest().json();
        assertEquals(Set.of("playerUuid", "dimension", "containerPos", "containerType", "clientSeq", "items"),
                body.keySet());
        assertEquals(1728L, ((Map<?, ?>) ((List<?>) body.get("items")).get(0)).get("count"));
        assertEquals(1728L, stub.totalDelivered(UUID, "minecraft:diamond"));
    }
}
