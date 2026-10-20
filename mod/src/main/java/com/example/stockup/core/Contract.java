package com.example.stockup.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 《任务书》第 4 节**冻结契约**：端点常量 + 请求/响应 DTO。
 *
 * <p>路径、字段名与第 4 节逐字一致，一个字都不改。请求体一律由 {@code toJson()} 产出
 * LinkedHashMap，字段顺序固定，且**不多不少**正好是契约里列出的那些字段
 * （契约连通用例会断言 keySet 全等，多出未定义字段即失败）。
 */
public final class Contract {

    private Contract() {
    }

    // ---------------------------------------------------------------- 端点常量

    /** 只连本机 127.0.0.1:8787。 */
    public static final String HOST = "127.0.0.1";
    public static final int PORT = 8787;
    public static final String DEFAULT_BASE_URL = "http://" + HOST + ":" + PORT;

    public static final String PATH_HANDSHAKE = "/api/v1/handshake";
    public static final String PATH_TASKS = "/api/v1/tasks";
    public static final String PATH_INGEST = "/api/v1/ingest";
    public static final String PATH_PREPARE = "/api/v1/prepare";
    public static final String PATH_HEALTH = "/api/health";
    /** 场景升级新增：游戏内配对码绑定（其余 5 个端点一个字不改）。 */
    public static final String PATH_PAIR = "/api/v1/pair";

    /** 鉴权头名。 */
    public static final String TOKEN_HEADER = "X-Bridge-Token";
    /** 网页端启动后生成；读不到就用空 token 重试（见 PROGRESS.md）。 */
    public static final String DEFAULT_TOKEN_FILE = "F:\\xiangmu\\mod\\web\\data\\bridge-token.txt";

    public static final String METHOD_POST = "POST";
    public static final String METHOD_GET = "GET";

    // ---------------------------------------------------------------- 请求 DTO

    /** {@code POST /api/v1/handshake} → {ok, bound, playerName} */
    public record HandshakeReq(String playerUuid, String playerName, String mcVersion, String modVersion) {
        public Map<String, Object> toJson() {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("playerUuid", playerUuid);
            body.put("playerName", playerName);
            body.put("mcVersion", mcVersion);
            body.put("modVersion", modVersion);
            return body;
        }
    }

    /** {@code POST /api/v1/ingest} → {ok, accepted:[{materialId, accepted, totalDelivered}], rejected:[{materialId, reason}]} */
    public record IngestReq(String playerUuid, String dimension, int[] containerPos, String containerType,
                            long clientSeq, List<ItemCount> items) {

        public IngestReq {
            int[] pos = containerPos == null ? new int[] {0, 0, 0} : containerPos.clone();
            if (pos.length != 3) {
                throw new IllegalArgumentException("containerPos 必须是 [x,y,z]，实际长度 " + pos.length);
            }
            containerPos = pos;
            items = items == null ? List.of() : List.copyOf(items);
        }

        public Map<String, Object> toJson() {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("playerUuid", playerUuid);
            body.put("dimension", dimension);
            body.put("containerPos", new int[] {containerPos[0], containerPos[1], containerPos[2]});
            body.put("containerType", containerType);
            body.put("clientSeq", clientSeq);
            List<Object> arr = new ArrayList<>(items.size());
            for (ItemCount it : items) {
                arr.add(it.toJson());
            }
            body.put("items", arr);
            return body;
        }
    }

    /** items 数组元素：{materialId, count} */
    public record ItemCount(String materialId, long count) {
        public Map<String, Object> toJson() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("materialId", materialId);
            m.put("count", count);
            return m;
        }

        public static ItemCount fromJson(Map<String, Object> o) {
            return new ItemCount(Json.str(o, "materialId"), Json.num(o, "count"));
        }
    }

    /** {@code POST /api/v1/prepare} → {ok, prepared} */
    public record PrepareReq(String playerUuid, String materialId, long prepared) {

        /** 字段名与第 4 节逐字一致；prepared 不允许负数（越界直接夹到 0）。 */
        public PrepareReq {
            if (materialId == null || materialId.isBlank()) {
                throw new IllegalArgumentException("materialId 不能为空");
            }
            materialId = materialId.trim();
            prepared = Math.max(0L, prepared);
        }

        /** 大图界面「上报已备 +N」用：+1 / +1 组(64) / 自定义。 */
        public static PrepareReq of(String playerUuid, String materialId, long prepared) {
            return new PrepareReq(playerUuid, materialId, prepared);
        }

        public Map<String, Object> toJson() {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("playerUuid", playerUuid);
            body.put("materialId", materialId);
            body.put("prepared", prepared);
            return body;
        }
    }

    // ---------------------------------------------------------------- 响应 DTO

    /** {@code POST /api/v1/pair} 请求体 {code, playerUuid, playerName}。 */
    public record PairReq(String code, String playerUuid, String playerName) {
        public Map<String, Object> toJson() {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("code", code);
            body.put("playerUuid", playerUuid);
            body.put("playerName", playerName);
            return body;
        }
    }

    /**
     * {@code POST /api/v1/pair} 响应。
     * 成功 {@code {ok:true,bound:true,playerName}}；失败 {@code {ok:false,error:"code_not_found"}}
     * （失败体里可缺 bound / playerName，所以读取要比成功体宽松）。
     */
    public record PairResp(boolean ok, boolean bound, String playerName, String error) {

        public static PairResp fromJson(Map<String, Object> o) {
            return new PairResp(
                    Json.boolOr(o, "ok", false),
                    Json.boolOr(o, "bound", false),
                    Json.strOrNull(o, "playerName"),
                    Json.strOrNull(o, "error"));
        }
    }

    /** tasks 数组元素，10 个字段一个不少。 */
    public record TaskDto(String materialId, String nameZh, long need, long prepared, long delivered,
                          long confirmed, long box, long stack, long item, boolean done) {

        /**
         * 宽容解析（真实负载核对过：{@code need/prepared/delivered/confirmed/box/stack/item} 是数字、
         * {@code done} 是布尔、{@code nameZh} 是中文 UTF-8 字符串、{@code materialId} 带 {@code minecraft:} 前缀）。
         * 数字发成字符串也认；只有 {@code materialId} 缺失时抛（由调用方跳过这一条）。
         */
        public static TaskDto fromJson(Map<String, Object> o) {
            return new TaskDto(
                    Json.str(o, "materialId"),
                    Json.strOrNull(o, "nameZh"),
                    Json.numLenient(o, "need", 0L),
                    Json.numLenient(o, "prepared", 0L),
                    Json.numLenient(o, "delivered", 0L),
                    Json.numLenient(o, "confirmed", 0L),
                    Json.numLenient(o, "box", 0L),
                    Json.numLenient(o, "stack", 0L),
                    Json.numLenient(o, "item", 0L),
                    Json.boolOr(o, "done", false));
        }
    }

    /** {@code GET /api/v1/tasks?playerUuid=} → {generatedAt, tasks:[...]} */
    public record TasksResp(long generatedAt, List<TaskDto> tasks) {

        /**
         * 宽容解析（修 Bug 1）：
         * <ul>
         *   <li>{@code generatedAt} 可能是 ISO 8601 字符串或数字，解析不了按 0，**绝不抛异常**；</li>
         *   <li>{@code tasks} 缺失/不是数组 → 当空列表；</li>
         *   <li>单条任务数据坏了 → 跳过这一条，不拖垮整轮刷新。</li>
         * </ul>
         */
        public static TasksResp fromJson(Map<String, Object> o) {
            long generatedAt = Timestamps.parseEpochMillis(o.get("generatedAt"));
            List<TaskDto> tasks = new ArrayList<>();
            Object rawTasks = o.get("tasks");
            if (rawTasks instanceof List<?> list) {
                for (Object t : list) {
                    try {
                        tasks.add(TaskDto.fromJson(Json.asObject(t)));
                    } catch (RuntimeException skipped) {
                        // 单条坏数据（缺 materialId 之类）：跳过，不影响其它任务
                    }
                }
            }
            return new TasksResp(generatedAt, List.copyOf(tasks));
        }

        /** generatedAt 是不是没解析出来（给 debug 日志用）。 */
        public boolean generatedAtUnparsed() {
            return !Timestamps.parsed(generatedAt);
        }
    }

    /** {@code POST /api/v1/handshake} 响应 {ok, bound, playerName} */
    public record HandshakeResp(boolean ok, boolean bound, String playerName) {
        public static HandshakeResp fromJson(Map<String, Object> o) {
            return new HandshakeResp(Json.bool(o, "ok"), Json.bool(o, "bound"), Json.strOrNull(o, "playerName"));
        }
    }

    /** accepted 数组元素 {materialId, accepted, totalDelivered} */
    public record Accepted(String materialId, long accepted, long totalDelivered) {
        public static Accepted fromJson(Map<String, Object> o) {
            return new Accepted(Json.str(o, "materialId"), Json.num(o, "accepted"), Json.num(o, "totalDelivered"));
        }
    }

    /** rejected 数组元素 {materialId, reason} */
    public record Rejected(String materialId, String reason) {
        public static Rejected fromJson(Map<String, Object> o) {
            return new Rejected(Json.str(o, "materialId"), Json.str(o, "reason"));
        }
    }

    /** {@code POST /api/v1/ingest} 响应 {ok, accepted:[...], rejected:[...]} */
    public record IngestResp(boolean ok, List<Accepted> accepted, List<Rejected> rejected) {
        public static IngestResp fromJson(Map<String, Object> o) {
            List<Accepted> acc = new ArrayList<>();
            for (Object a : Json.arr(o, "accepted")) {
                acc.add(Accepted.fromJson(Json.asObject(a)));
            }
            List<Rejected> rej = new ArrayList<>();
            for (Object r : Json.arr(o, "rejected")) {
                rej.add(Rejected.fromJson(Json.asObject(r)));
            }
            return new IngestResp(Json.bool(o, "ok"), List.copyOf(acc), List.copyOf(rej));
        }
    }

    /** {@code POST /api/v1/prepare} 响应 {ok, prepared} */
    public record PrepareResp(boolean ok, long prepared) {
        public static PrepareResp fromJson(Map<String, Object> o) {
            return new PrepareResp(Json.bool(o, "ok"), Json.num(o, "prepared"));
        }
    }

    /** {@code GET /api/health} 响应 {ok, version} */
    public record HealthResp(boolean ok, String version) {
        public static HealthResp fromJson(Map<String, Object> o) {
            return new HealthResp(Json.bool(o, "ok"), Json.str(o, "version"));
        }
    }
}
