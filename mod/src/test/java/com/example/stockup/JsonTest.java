package com.example.stockup;

import com.example.stockup.core.Json;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 手写 JSON 的读写：转义、嵌套、契约字段严格取值。 */
class JsonTest {

    @Test
    @DisplayName("写出的 JSON 能原样读回（含中文与转义字符）")
    void roundTripEscapesAndParses() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("playerName", "啊\"引号\"\\反斜杠\n换行");
        body.put("count", 1728);
        body.put("neg", -3);
        body.put("ratio", 1.25);
        body.put("done", true);
        body.put("nothing", null);
        body.put("containerPos", new int[] {10, 64, -3});
        body.put("items", List.of(Map.of("materialId", "minecraft:diamond", "count", 64)));

        String json = Json.write(body);
        assertTrue(json.startsWith("{"));
        Map<String, Object> parsed = Json.parseObject(json);

        assertEquals("啊\"引号\"\\反斜杠\n换行", parsed.get("playerName"));
        assertEquals(1728L, parsed.get("count"));
        assertEquals(-3L, parsed.get("neg"));
        assertEquals(1.25, parsed.get("ratio"));
        assertEquals(Boolean.TRUE, parsed.get("done"));
        assertTrue(parsed.containsKey("nothing"));
        assertEquals(null, parsed.get("nothing"));

        List<Object> pos = Json.asArray(parsed.get("containerPos"));
        assertEquals(3, pos.size());
        assertEquals(10L, pos.get(0));
        assertEquals(-3L, pos.get(2));

        Map<String, Object> item = Json.asObject(Json.asArray(parsed.get("items")).get(0));
        assertEquals("minecraft:diamond", item.get("materialId"));
        assertEquals(64L, item.get("count"));
    }

    @Test
    @DisplayName("解析：嵌套对象/数组、空对象、科学计数、\\u 转义")
    void parsesNestedStructures() {
        Map<String, Object> o = Json.parseObject(
                "{\"a\":{\"b\":[1,2,{\"c\":true}]},\"empty\":{},\"e\":1.5e3,\"u\":\"\\u4e2d\\u6587\"}");
        assertEquals("中文", o.get("u"));
        assertEquals(1500.0, o.get("e"));
        assertEquals(0, ((Map<?, ?>) o.get("empty")).size());
        List<Object> b = Json.asArray(Json.asObject(o.get("a")).get("b"));
        assertEquals(3, b.size());
        assertEquals(Boolean.TRUE, Json.asObject(b.get(2)).get("c"));
    }

    @Test
    @DisplayName("非法 JSON 抛异常（不是静默返回 null）")
    void invalidJsonThrows() {
        assertThrows(Json.JsonException.class, () -> Json.parse("{\"a\":1} trailing"));
        assertThrows(Json.JsonException.class, () -> Json.parse("{\"a\":}"));
        assertThrows(Json.JsonException.class, () -> Json.parse("{\"a\":1"));
        assertThrows(Json.JsonException.class, () -> Json.parse("[1,2"));
        assertThrows(Json.JsonException.class, () -> Json.parse(""));
        assertThrows(Json.JsonException.class, () -> Json.asObject(Json.parse("[1]")));
    }

    @Test
    @DisplayName("契约字段严格取值：缺字段/类型不对直接抛")
    void contractFieldReadersAreStrict() {
        Map<String, Object> o = Json.parseObject("{\"need\":10,\"done\":true,\"materialId\":\"x\",\"nameZh\":null}");

        assertEquals(10L, Json.num(o, "need"));
        assertEquals(Boolean.TRUE, Json.bool(o, "done"));
        assertEquals("x", Json.str(o, "materialId"));
        assertEquals(null, Json.strOrNull(o, "nameZh"));

        assertThrows(Json.JsonException.class, () -> Json.num(o, "missing"));
        assertThrows(Json.JsonException.class, () -> Json.str(o, "nameZh"), "null 不算字符串");
        assertThrows(Json.JsonException.class, () -> Json.bool(o, "need"), "数字不是布尔");
        assertThrows(Json.JsonException.class, () -> Json.num(o, "materialId"), "字符串不是数字");
        assertThrows(Json.JsonException.class, () -> Json.arr(o, "missing"));
    }

    @Test
    @DisplayName("Map 字段顺序 = 写入顺序（契约体可逐字比对）")
    void writerKeepsInsertionOrder() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("playerUuid", "u");
        body.put("dimension", "minecraft:overworld");
        assertEquals("{\"playerUuid\":\"u\",\"dimension\":\"minecraft:overworld\"}", Json.write(body));
    }
}
