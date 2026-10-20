package com.example.stockup;

import com.example.stockup.core.BridgeClient;
import com.example.stockup.core.ContainerScan;
import com.example.stockup.core.Contract;
import com.example.stockup.core.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 契约连通：起真的 {@code com.sun.net.httpserver.HttpServer}，断言模组真实发出的
 * method / path / X-Bridge-Token / body 与《任务书》第 4 节**完全一致**（多出未定义字段也算失败）。
 */
class BridgeContractTest {

    private static final String UUID = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0";
    private static final String TOKEN = "test-bridge-token";

    private StubBridgeServer stub;
    private BridgeClient client;

    @BeforeEach
    void setUp() throws IOException {
        stub = new StubBridgeServer();
        client = new BridgeClient(stub.baseUrl(), TOKEN);
    }

    @AfterEach
    void tearDown() {
        stub.close();
    }

    @Test
    @DisplayName("冻结常量：路径 / 端口 / 头名 与第 4 节逐字一致")
    void frozenConstantsMatchSpec() {
        assertEquals("/api/v1/handshake", Contract.PATH_HANDSHAKE);
        assertEquals("/api/v1/tasks", Contract.PATH_TASKS);
        assertEquals("/api/v1/ingest", Contract.PATH_INGEST);
        assertEquals("/api/v1/prepare", Contract.PATH_PREPARE);
        assertEquals("/api/health", Contract.PATH_HEALTH);
        assertEquals("X-Bridge-Token", Contract.TOKEN_HEADER);
        assertEquals("127.0.0.1", Contract.HOST);
        assertEquals(8787, Contract.PORT);
        assertEquals("http://127.0.0.1:8787", Contract.DEFAULT_BASE_URL);
        assertEquals("F:\\xiangmu\\mod\\web\\data\\bridge-token.txt", Contract.DEFAULT_TOKEN_FILE);
        assertEquals("http://127.0.0.1:8787", new BridgeClient().baseUrl(), "默认只连本机 8787");
    }

    @Test
    @DisplayName("POST /api/v1/handshake：method/path/token/body 逐字段断言")
    void handshakeSendsExactRequest() {
        Contract.HandshakeResp resp = client.handshake(
                new Contract.HandshakeReq(UUID, "zxdnb", "26.2", "1.0.0"));

        StubBridgeServer.Req req = stub.lastRequest();
        assertEquals("POST", req.method());
        assertEquals("/api/v1/handshake", req.path());
        assertEquals(TOKEN, req.token(), "X-Bridge-Token 必须原样发出");
        assertTrue(req.body().contains("\"playerUuid\":\"" + UUID + "\""));

        Map<String, Object> body = req.json();
        assertEquals(Set.of("playerUuid", "playerName", "mcVersion", "modVersion"), body.keySet(),
                "多一个字段或少一个字段都算违约");
        assertEquals(UUID, body.get("playerUuid"));
        assertEquals("zxdnb", body.get("playerName"));
        assertEquals("26.2", body.get("mcVersion"));
        assertEquals("1.0.0", body.get("modVersion"));

        assertTrue(resp.ok());
        assertTrue(resp.bound());
        assertEquals("zxdnb", resp.playerName());
    }

    @Test
    @DisplayName("GET /api/v1/tasks?playerUuid=：query 与响应 10 字段")
    void tasksSendsGetWithPlayerUuid() {
        Contract.TasksResp resp = client.fetchTasks(UUID);

        StubBridgeServer.Req req = stub.lastRequest();
        assertEquals("GET", req.method());
        assertEquals("/api/v1/tasks", req.path());
        assertEquals("playerUuid=" + UUID, req.query());
        assertEquals(TOKEN, req.token());
        assertEquals("", req.body(), "GET 不带 body");

        assertEquals(1737000000000L, resp.generatedAt());
        assertEquals(4, resp.tasks().size());
        Contract.TaskDto first = resp.tasks().get(0);
        assertEquals("minecraft:dirt", first.materialId());
        assertEquals("泥土", first.nameZh());
        assertEquals(12094L, first.need());
        assertEquals(0L, first.prepared());
        assertEquals(0L, first.delivered());
        assertEquals(0L, first.confirmed());
        // 12094 = 6 盒(10368) + 26 组(1664) + 62 个
        assertEquals(6L, first.box());
        assertEquals(26L, first.stack());
        assertEquals(62L, first.item());
        assertFalse(first.done(), "缺 12094，未完成");

        // 响应侧从 1.0.1 起是"宽容"的（冻结契约没规定类型，真实服务端会发 ISO 字符串）：
        // 少字段不再抛，缺的数字按 0、缺 materialId 的条目被跳过。请求侧仍然逐字严格，见上面的 keySet 断言。
        stub.setTasksJson("{\"generatedAt\":1,\"tasks\":[{\"materialId\":\"x\"}]}");
        Contract.TasksResp lenient = client.fetchTasks(UUID);
        assertEquals(1, lenient.tasks().size());
        assertEquals("x", lenient.tasks().get(0).materialId());
        assertEquals(0L, lenient.tasks().get(0).need());

        // 请求体字段名一个都不能少（这条永远不放松）
        assertEquals(Set.of("playerUuid", "playerName", "mcVersion", "modVersion"),
                new Contract.HandshakeReq(UUID, "zxdnb", "26.2", "1.0.1").toJson().keySet());
    }

    @Test
    @DisplayName("POST /api/v1/ingest：6 个字段 + items 元素 2 个字段，一个不多一个不少")
    void ingestSendsExactRequest() {
        List<ContainerScan.SlotView> slots = new ArrayList<>();
        for (int i = 0; i < 27; i++) {
            slots.add(new ContainerScan.SimpleSlot("minecraft:diamond", 64));
        }
        ContainerScan.Result scanned = ContainerScan.scan(slots);

        Contract.IngestReq req = new Contract.IngestReq(UUID, "minecraft:overworld",
                new int[] {-42, 70, 13}, "minecraft:barrel", 1001L, scanned.toItemCounts());
        Contract.IngestResp resp = client.ingest(req);

        StubBridgeServer.Req sent = stub.lastRequest();
        assertEquals("POST", sent.method());
        assertEquals("/api/v1/ingest", sent.path());
        assertEquals(TOKEN, sent.token());

        Map<String, Object> body = sent.json();
        assertEquals(Set.of("playerUuid", "dimension", "containerPos", "containerType", "clientSeq", "items"),
                body.keySet());
        assertEquals(UUID, body.get("playerUuid"));
        assertEquals("minecraft:overworld", body.get("dimension"));
        assertEquals("minecraft:barrel", body.get("containerType"));
        assertEquals(1001L, body.get("clientSeq"));
        assertEquals(List.of(-42L, 70L, 13L), Json.asArray(body.get("containerPos")), "containerPos = [x,y,z]");

        List<Object> items = Json.asArray(body.get("items"));
        assertEquals(1, items.size());
        Map<String, Object> item = Json.asObject(items.get(0));
        assertEquals(Set.of("materialId", "count"), item.keySet(), "items 元素只许有 materialId/count");
        assertEquals("minecraft:diamond", item.get("materialId"));
        assertEquals(1728L, item.get("count"), "27 格 × 64");

        assertTrue(resp.ok());
        assertEquals(1, resp.accepted().size());
        assertEquals("minecraft:diamond", resp.accepted().get(0).materialId());
        assertEquals(1728L, resp.accepted().get(0).accepted());
        assertEquals(1728L, resp.accepted().get(0).totalDelivered());
        assertTrue(resp.rejected().isEmpty());
    }

    @Test
    @DisplayName("POST /api/v1/prepare：3 个字段")
    void prepareSendsExactRequest() {
        Contract.PrepareResp resp = client.prepare(new Contract.PrepareReq(UUID, "minecraft:ice", 512L));

        StubBridgeServer.Req req = stub.lastRequest();
        assertEquals("POST", req.method());
        assertEquals("/api/v1/prepare", req.path());
        Map<String, Object> body = req.json();
        assertEquals(Set.of("playerUuid", "materialId", "prepared"), body.keySet());
        assertEquals("minecraft:ice", body.get("materialId"));
        assertEquals(512L, body.get("prepared"));

        assertTrue(resp.ok());
        assertEquals(512L, resp.prepared());
    }

    @Test
    @DisplayName("GET /api/health：{ok, version}")
    void healthSendsGet() {
        Contract.HealthResp resp = client.health();

        StubBridgeServer.Req req = stub.lastRequest();
        assertEquals("GET", req.method());
        assertEquals("/api/health", req.path());
        assertEquals(TOKEN, req.token());
        assertTrue(resp.ok());
        assertEquals("1.0.0-stub", resp.version());
    }

    @Test
    @DisplayName("token 错 → 401，客户端抛 BridgeException 且能识别 unauthorized")
    void wrongTokenGets401() {
        stub.expectToken("correct-token");
        BridgeClient bad = new BridgeClient(stub.baseUrl(), "wrong-token");

        BridgeClient.BridgeException e = assertThrows(BridgeClient.BridgeException.class,
                () -> bad.handshake(new Contract.HandshakeReq(UUID, "zxdnb", "26.2", "1.0.0")));
        assertEquals(401, e.statusCode());
        assertTrue(e.unauthorized());
        assertFalse(e.offline());
        assertEquals("/api/v1/handshake", stub.lastRequest().path(), "401 也是真发出去的请求");
    }

    @Test
    @DisplayName("⑤ 同 clientSeq 重投只计一次（服务端历史最大值语义）")
    void sameClientSeqIsCountedOnce() {
        List<ContainerScan.SlotView> slots = new ArrayList<>();
        for (int i = 0; i < 27; i++) {
            slots.add(new ContainerScan.SimpleSlot("minecraft:diamond", 64));
        }
        Contract.IngestReq req = new Contract.IngestReq(UUID, "minecraft:overworld",
                new int[] {10, 64, 10}, "minecraft:barrel", 7788L,
                ContainerScan.scan(slots).toItemCounts());

        Contract.IngestResp first = client.ingest(req);
        Contract.IngestResp second = client.ingest(req); // 同一个 clientSeq 原样重投

        assertEquals(2, stub.requests("/api/v1/ingest").size(), "两次都真的发出去了");
        assertEquals(7788L, stub.requests("/api/v1/ingest").get(0).json().get("clientSeq"));
        assertEquals(7788L, stub.requests("/api/v1/ingest").get(1).json().get("clientSeq"));

        assertEquals(1728L, first.accepted().get(0).totalDelivered());
        assertEquals(1728L, second.accepted().get(0).totalDelivered(), "重投返回同结果");
        assertEquals(1728L, stub.totalDelivered(UUID, "minecraft:diamond"), "历史最大已计数没有被翻倍");
    }

    @Test
    @DisplayName("容器内容变少不会把已计数退回去（服务端按历史最大值记增量）")
    void shrinkingContainerOnlyCountsIncrement() {
        Contract.IngestReq full = new Contract.IngestReq(UUID, "minecraft:overworld", new int[] {1, 2, 3},
                "minecraft:chest", 1L, List.of(new Contract.ItemCount("minecraft:diamond", 640L)));
        client.ingest(full);

        Contract.IngestReq shrunk = new Contract.IngestReq(UUID, "minecraft:overworld", new int[] {1, 2, 3},
                "minecraft:chest", 2L, List.of(new Contract.ItemCount("minecraft:diamond", 100L)));
        Contract.IngestResp resp = client.ingest(shrunk);

        assertEquals(0L, resp.accepted().get(0).accepted(), "比历史最大值少 → 只计 0 增量");
        assertEquals(640L, resp.accepted().get(0).totalDelivered());
        assertEquals(640L, stub.totalDelivered(UUID, "minecraft:diamond"));
    }

    @Test
    @DisplayName("大箱子两半合成一次上报：54 格、containerPos 取较小一半")
    void largeChestIngestUses54SlotsAndSmallerHalf() {
        List<ContainerScan.SlotView> slots = new ArrayList<>();
        for (int i = 0; i < 54; i++) {
            slots.add(new ContainerScan.SimpleSlot(i < 27 ? "minecraft:oak_planks" : "minecraft:stone", 64));
        }
        ContainerScan.Result r = ContainerScan.scan(slots);
        int[] pos = ContainerScan.minHalf(new int[] {11, 63, 7}, new int[] {10, 63, 7});

        Contract.IngestReq req = new Contract.IngestReq(UUID, "minecraft:overworld", pos,
                ContainerTypesContainerType(), 42L, r.toItemCounts());
        client.ingest(req);

        Map<String, Object> body = stub.lastRequest().json();
        assertEquals(List.of(10L, 63L, 7L), Json.asArray(body.get("containerPos")));
        List<Object> items = Json.asArray(body.get("items"));
        assertEquals(2, items.size());
        assertEquals(3456L, r.capacity(), "54 × 64");

        Map<String, Object> planks = Json.asObject(items.get(0));
        Map<String, Object> stone = Json.asObject(items.get(1));
        assertEquals(1728L, planks.get("count"));
        assertEquals(1728L, stone.get("count"));
        assertNotNull(body.get("clientSeq"));
    }

    private static String ContainerTypesContainerType() {
        return com.example.stockup.core.ContainerTypes.containerTypeOf("chest");
    }

    @Test
    @DisplayName("每个契约端点的请求字段集合都被逐字固定（防漏字段/防多字段）")
    void allEndpointsExposeOnlyContractFields() {
        Map<String, Set<String>> expected = new LinkedHashMap<>();
        expected.put(Contract.PATH_HANDSHAKE, Set.of("playerUuid", "playerName", "mcVersion", "modVersion"));
        expected.put(Contract.PATH_INGEST, Set.of("playerUuid", "dimension", "containerPos", "containerType",
                "clientSeq", "items"));
        expected.put(Contract.PATH_PREPARE, Set.of("playerUuid", "materialId", "prepared"));

        client.handshake(new Contract.HandshakeReq(UUID, "zxdnb", "26.2", "1.0.0"));
        client.ingest(new Contract.IngestReq(UUID, "minecraft:overworld", new int[] {0, 0, 0},
                "minecraft:barrel", 5L, List.of(new Contract.ItemCount("minecraft:ice", 1102L))));
        client.prepare(new Contract.PrepareReq(UUID, "minecraft:ice", 3L));

        for (Map.Entry<String, Set<String>> e : expected.entrySet()) {
            List<StubBridgeServer.Req> sent = stub.requests(e.getKey());
            assertFalse(sent.isEmpty(), e.getKey() + " 没收到请求");
            for (StubBridgeServer.Req req : sent) {
                assertEquals(e.getValue(), req.json().keySet(), e.getKey() + " 字段集合不符");
            }
        }
    }
}
