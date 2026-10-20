package com.example.stockup;

import com.example.stockup.core.Json;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 打桩服务端：真的起 {@link HttpServer}（不是 mock 网络层），把模组真实发出的
 * method / path / query / X-Bridge-Token / body 原样记下来供断言，
 * 并按《任务书》第 4 节的语义实现 /api/v1/ingest（历史最大值只计增量 + 同 clientSeq 重投返回同结果）。
 */
final class StubBridgeServer implements AutoCloseable {

    /** 一条收到的请求。 */
    record Req(String method, String path, String query, String token, String body) {
        Map<String, Object> json() {
            return Json.parseObject(body);
        }
    }

    private final HttpServer server;
    private final List<Req> received = Collections.synchronizedList(new ArrayList<>());

    /** 期望的 token；null = 不校验。 */
    private volatile String expectedToken;

    /** 前 N 个请求直接失败（模拟断线/服务端没起来）。 */
    private final AtomicInteger failuresLeft = new AtomicInteger();
    private volatile int failureStatus = 503;

    /** 契约语义： (playerUuid|dimension|pos|materialId) → 历史最大已计数。 */
    private final Map<String, Long> history = new ConcurrentHashMap<>();
    /** 契约语义：同 clientSeq 重投返回同结果。 */
    private final Map<String, String> seqResponses = new ConcurrentHashMap<>();

    private volatile boolean handshakeBound = true;
    private volatile String handshakePlayerName = "zxdnb";
    private volatile String tasksJson = defaultTasks();
    /** /api/v1/pair 的可调响应。 */
    private volatile int pairStatus = 200;
    private volatile String pairBody = "{\"ok\":true,\"bound\":true,\"playerName\":\"zxdnb\"}";
    /** /api/v1/ingest 的响应覆盖（null = 走正常增量语义）。 */
    private volatile String ingestOverride;
    /** /api/v1/handshake 的响应覆盖（null = 正常体）。 */
    private volatile String handshakeBody;

    StubBridgeServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    /** 随机端口（契约默认 8787 由 ContractTest 单独断言常量）。 */
    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    // ------------------------------------------------------------ 测试控制

    void expectToken(String token) {
        this.expectedToken = token;
    }

    /** 让接下来 n 个请求返回 5xx（模拟断线/服务不可用）。 */
    void failNextRequests(int n) {
        failuresLeft.set(n);
    }

    void setFailureStatus(int status) {
        this.failureStatus = status;
    }

    void setHandshakeBound(boolean bound) {
        this.handshakeBound = bound;
    }

    void setHandshakePlayerName(String name) {
        this.handshakePlayerName = name;
    }

    void setTasksJson(String json) {
        this.tasksJson = json;
    }

    /** 设定 /api/v1/pair 的响应（测 200 / 404 / 其它错误）。 */
    void setPairResponse(int status, String body) {
        this.pairStatus = status;
        this.pairBody = body;
    }

    /** 覆盖 /api/v1/ingest 的响应体（测 ok=false / rejected）；传 null 恢复正常增量语义。 */
    void setIngestOverride(String body) {
        this.ingestOverride = body;
    }

    /** 覆盖 /api/v1/handshake 的响应体（测"响应体坏掉"）；传 null 恢复默认。 */
    void setHandshakeBody(String body) {
        this.handshakeBody = body;
    }

    List<Req> requests() {
        synchronized (received) {
            return List.copyOf(received);
        }
    }

    List<Req> requests(String path) {
        List<Req> out = new ArrayList<>();
        for (Req r : requests()) {
            if (r.path().equals(path)) {
                out.add(r);
            }
        }
        return out;
    }

    Req lastRequest() {
        List<Req> all = requests();
        if (all.isEmpty()) {
            throw new IllegalStateException("打桩服务端一个请求都没收到");
        }
        return all.get(all.size() - 1);
    }

    int requestCount() {
        return requests().size();
    }

    void clearRequests() {
        received.clear();
    }

    /** 某 materialId 的历史最大已计数（跨容器、跨请求累计）。 */
    long totalDelivered(String materialId) {
        long sum = 0L;
        for (Map.Entry<String, Long> e : history.entrySet()) {
            if (e.getKey().endsWith("|" + materialId)) {
                sum += e.getValue();
            }
        }
        return sum;
    }

    long totalDelivered(String playerUuid, String materialId) {
        long sum = 0L;
        for (Map.Entry<String, Long> e : history.entrySet()) {
            if (e.getKey().startsWith(playerUuid + "|") && e.getKey().endsWith("|" + materialId)) {
                sum += e.getValue();
            }
        }
        return sum;
    }

    @Override
    public void close() {
        server.stop(0);
    }

    // ------------------------------------------------------------ 打桩实现

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String query = exchange.getRequestURI().getRawQuery();
        String token = exchange.getRequestHeaders().getFirst("X-Bridge-Token");
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);

        received.add(new Req(exchange.getRequestMethod(), path, query, token, body));

        String expected = expectedToken;
        if (expected != null && !expected.equals(token)) {
            respond(exchange, 401, "{\"ok\":false}");
            return;
        }
        if (failuresLeft.getAndUpdate(n -> n > 0 ? n - 1 : 0) > 0) {
            respond(exchange, failureStatus, "{\"ok\":false,\"reason\":\"stub failure\"}");
            return;
        }

        switch (path) {
            case "/api/v1/handshake" -> respond(exchange, 200, handshakeBody != null ? handshakeBody
                    : "{\"ok\":true,\"bound\":" + handshakeBound
                    + ",\"playerName\":\"" + handshakePlayerName + "\"}");
            case "/api/v1/tasks" -> respond(exchange, 200, tasksJson);
            case "/api/v1/ingest" -> respond(exchange, 200,
                    ingestOverride != null ? ingestOverride : ingest(body));
            case "/api/v1/prepare" -> respond(exchange, 200, prepare(body));
            case "/api/health" -> respond(exchange, 200, "{\"ok\":true,\"version\":\"1.0.0-stub\"}");
            case "/api/v1/pair" -> respond(exchange, pairStatus, pairBody);
            default -> respond(exchange, 404, "{\"ok\":false}");
        }
    }

    /** 按契约语义处理入库：按 (playerUuid, dimension, containerPos, materialId) 记历史最大值、只计增量。 */
    private String ingest(String body) {
        Map<String, Object> req = Json.parseObject(body);
        long clientSeq = ((Number) req.get("clientSeq")).longValue();
        String cached = seqResponses.get(clientSeqKey(req, clientSeq));
        if (cached != null) {
            return cached;
        }
        String playerUuid = (String) req.get("playerUuid");
        String dimension = (String) req.get("dimension");
        List<?> pos = (List<?>) req.get("containerPos");
        String posKey = pos.get(0) + "," + pos.get(1) + "," + pos.get(2);

        List<String> accepted = new ArrayList<>();
        for (Object o : (List<?>) req.get("items")) {
            Map<?, ?> item = (Map<?, ?>) o;
            String materialId = (String) item.get("materialId");
            long count = ((Number) item.get("count")).longValue();
            String key = playerUuid + "|" + dimension + "|" + posKey + "|" + materialId;
            long prev = history.getOrDefault(key, 0L);
            long max = Math.max(prev, count);
            history.put(key, max);
            accepted.add("{\"materialId\":\"" + materialId + "\",\"accepted\":" + (max - prev)
                    + ",\"totalDelivered\":" + max + "}");
        }
        String response = "{\"ok\":true,\"accepted\":[" + String.join(",", accepted) + "],\"rejected\":[]}";
        seqResponses.put(clientSeqKey(req, clientSeq), response);
        return response;
    }

    private static String clientSeqKey(Map<String, Object> req, long clientSeq) {
        Object pos = req.get("containerPos");
        return req.get("playerUuid") + "#" + pos + "#" + clientSeq;
    }

    private String prepare(String body) {
        Map<String, Object> req = Json.parseObject(body);
        return "{\"ok\":true,\"prepared\":" + req.get("prepared") + "}";
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    /** 默认任务表：4 项，含 1 项已完成（缺数降序可断言）。 */
    static String defaultTasks() {
        return "{\"generatedAt\":1737000000000,"
                + "\"tasks\":["
                + task("minecraft:dirt", "泥土", 12094, 0, 0, 0, false)
                + "," + task("minecraft:azalea_leaves", "杜鹃树叶", 11407, 292, 292, 0, false)
                + "," + task("minecraft:grass_block", "草方块", 10410, 0, 0, 0, false)
                + "," + task("minecraft:ice", "冰", 1102, 1102, 1102, 1102, true)
                + "]}";
    }

    static String task(String materialId, String nameZh, long need, long prepared, long delivered,
                       long confirmed, boolean done) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("materialId", materialId);
        m.put("nameZh", nameZh);
        m.put("need", need);
        m.put("prepared", prepared);
        m.put("delivered", delivered);
        m.put("confirmed", confirmed);
        m.put("box", need / 1728);
        m.put("stack", (need % 1728) / 64);
        m.put("item", need % 64);
        m.put("done", done);
        return Json.write(m);
    }
}
