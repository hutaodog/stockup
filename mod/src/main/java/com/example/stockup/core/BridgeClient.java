package com.example.stockup.core;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/**
 * 桥接客户端：打《任务书》第 4 节的 5 个端点。
 *
 * <p>真实实现（不是桩）：JDK 自带 {@link HttpClient}，只连 {@link Contract#DEFAULT_BASE_URL} 所在的
 * 127.0.0.1:8787，每次请求都带 {@code X-Bridge-Token} 头。
 * 测试用 {@code com.sun.net.httpserver.HttpServer} 起真服务端，断言真实发出的
 * method / path / token / body —— 网络层没有被 mock 掉。
 */
public class BridgeClient {

    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(5);

    private final String baseUrl;
    private final String token;
    private final HttpClient http;
    private final Duration timeout;

    public BridgeClient() {
        this(Contract.DEFAULT_BASE_URL, "");
    }

    public BridgeClient(String baseUrl, String token) {
        this(baseUrl, token, DEFAULT_TIMEOUT);
    }

    public BridgeClient(String baseUrl, String token, Duration timeout) {
        String base = baseUrl == null || baseUrl.isEmpty() ? Contract.DEFAULT_BASE_URL : baseUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        this.baseUrl = base;
        this.token = token == null ? "" : token.trim();
        this.timeout = timeout == null ? DEFAULT_TIMEOUT : timeout;
        this.http = HttpClient.newBuilder()
                .connectTimeout(this.timeout)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    public String baseUrl() {
        return baseUrl;
    }

    public String token() {
        return token;
    }

    /** 网络/HTTP 失败。statusCode = -1 表示连不上（超时、拒绝连接）。 */
    public static class BridgeException extends RuntimeException {
        private final int statusCode;

        public BridgeException(String message, int statusCode, Throwable cause) {
            super(message, cause);
            this.statusCode = statusCode;
        }

        public int statusCode() {
            return statusCode;
        }

        public boolean unauthorized() {
            return statusCode == 401;
        }

        public boolean offline() {
            return statusCode < 0;
        }
    }

    /** 一个可排队补发的出站调用。 */
    public record OutboundCall(String method, String path, String query, Map<String, Object> body, String label) {

        public static OutboundCall post(String path, Map<String, Object> body, String label) {
            return new OutboundCall(Contract.METHOD_POST, path, null, body, label);
        }

        public static OutboundCall get(String path, String query, String label) {
            return new OutboundCall(Contract.METHOD_GET, path, query, null, label);
        }

        public String urlPath() {
            return query == null || query.isEmpty() ? path : path + "?" + query;
        }
    }

    /** 出站调用（供重试队列复用）。 */
    public String send(OutboundCall call) {
        return sendRaw(call.method(), call.path(), call.query(), call.body());
    }

    /** 最底层：返回响应体字符串，非 2xx 抛 {@link BridgeException}。 */
    public String sendRaw(String method, String path, String query, Map<String, Object> body) {
        RawResponse resp = sendRawStatus(method, path, query, body);
        if (!resp.ok()) {
            throw new BridgeException("HTTP " + resp.status() + " ← " + path + " body=" + abbrev(resp.body()),
                    resp.status(), null);
        }
        return resp.body();
    }

    /** 发请求并原样返回状态码 + 响应体；只有连不上/被中断才抛异常（配对要读 404 的 body）。 */
    public RawResponse sendRawStatus(String method, String path, String query, Map<String, Object> body) {
        String url = baseUrl + path + (query == null || query.isEmpty() ? "" : "?" + query);
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(timeout)
                .header(Contract.TOKEN_HEADER, token)
                .header("Accept", "application/json");
        if (Contract.METHOD_GET.equals(method)) {
            builder.GET();
        } else {
            String payload = body == null ? "{}" : Json.write(body);
            builder.header("Content-Type", "application/json; charset=utf-8");
            builder.method(method, HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));
        }
        try {
            HttpResponse<String> resp = http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new RawResponse(resp.statusCode(), resp.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BridgeException("被中断: " + path, -1, e);
        } catch (Exception e) {
            throw new BridgeException("连不上 " + url + " (" + e.getClass().getSimpleName() + ": " + e.getMessage() + ")",
                    -1, e);
        }
    }

    /** HTTP 响应（含状态码）。 */
    public record RawResponse(int status, String body) {
        public boolean ok() {
            return status / 100 == 2;
        }
    }

    private static String abbrev(String s) {
        if (s == null) {
            return "";
        }
        return s.length() <= 200 ? s : s.substring(0, 200) + "...";
    }

    // ---------------------------------------------------------------- 契约端点

    /** POST /api/v1/handshake（幂等） */
    public Contract.HandshakeResp handshake(Contract.HandshakeReq req) {
        String raw = sendRaw(Contract.METHOD_POST, Contract.PATH_HANDSHAKE, null, req.toJson());
        return Contract.HandshakeResp.fromJson(Json.parseObject(raw));
    }

    /** GET /api/v1/tasks?playerUuid= */
    public Contract.TasksResp fetchTasks(String playerUuid) {
        String query = "playerUuid=" + encode(playerUuid == null ? "" : playerUuid);
        String raw = sendRaw(Contract.METHOD_GET, Contract.PATH_TASKS, query, null);
        return Contract.TasksResp.fromJson(Json.parseObject(raw));
    }

    /** POST /api/v1/ingest */
    public Contract.IngestResp ingest(Contract.IngestReq req) {
        String raw = sendRaw(Contract.METHOD_POST, Contract.PATH_INGEST, null, req.toJson());
        return Contract.IngestResp.fromJson(Json.parseObject(raw));
    }

    /** POST /api/v1/prepare */
    public Contract.PrepareResp prepare(Contract.PrepareReq req) {
        String raw = sendRaw(Contract.METHOD_POST, Contract.PATH_PREPARE, null, req.toJson());
        return Contract.PrepareResp.fromJson(Json.parseObject(raw));
    }

    /** GET /api/health */
    public Contract.HealthResp health() {
        String raw = sendRaw(Contract.METHOD_GET, Contract.PATH_HEALTH, null, null);
        return Contract.HealthResp.fromJson(Json.parseObject(raw));
    }

    /**
     * POST /api/v1/pair —— 返回原始状态码 + body，由调用方决定 200 / 404 怎么提示。
     * 连不上仍然抛 {@link BridgeException}。
     */
    public RawResponse pairRaw(Contract.PairReq req) {
        return sendRawStatus(Contract.METHOD_POST, Contract.PATH_PAIR, null, req.toJson());
    }

    private static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
