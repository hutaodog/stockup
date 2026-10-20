package com.example.stockup.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 手写极小 JSON 读写器（不引第三方库：C 盘只剩 0.36GB、外网 ~230KB/s，能不下依赖就不下）。
 *
 * <p>写：{@link #write(Object)} 支持 Map / Iterable / Object[] / int[] / long[] / String / Number / Boolean / null。
 * <p>读：{@link #parse(String)} 产出 LinkedHashMap / ArrayList / String / Long / Double / Boolean / null。
 *
 * <p>只覆盖本模组用到的那点 JSON：扁平对象 + 数组 + 字符串/数字/布尔/null，够对接《任务书》第 4 节契约。
 */
public final class Json {

    private Json() {
    }

    /** JSON 解析失败（含"契约字段缺失"这类结构性错误）。 */
    public static class JsonException extends RuntimeException {
        public JsonException(String message) {
            super(message);
        }
    }

    // ------------------------------------------------------------------ 写

    public static String write(Object value) {
        StringBuilder sb = new StringBuilder(128);
        writeValue(sb, value);
        return sb.toString();
    }

    private static void writeValue(StringBuilder sb, Object value) {
        if (value == null) {
            sb.append("null");
            return;
        }
        if (value instanceof String s) {
            writeString(sb, s);
            return;
        }
        if (value instanceof Boolean b) {
            sb.append(b.booleanValue() ? "true" : "false");
            return;
        }
        if (value instanceof Double || value instanceof Float) {
            double d = ((Number) value).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                sb.append("null");
            } else if (d == Math.rint(d) && Math.abs(d) < 1.0e15) {
                sb.append((long) d);
            } else {
                sb.append(d);
            }
            return;
        }
        if (value instanceof Number n) {
            sb.append(n.toString());
            return;
        }
        if (value instanceof Map<?, ?> map) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                writeString(sb, String.valueOf(e.getKey()));
                sb.append(':');
                writeValue(sb, e.getValue());
            }
            sb.append('}');
            return;
        }
        if (value instanceof Iterable<?> it) {
            sb.append('[');
            boolean first = true;
            for (Object o : it) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                writeValue(sb, o);
            }
            sb.append(']');
            return;
        }
        if (value instanceof Object[] arr) {
            sb.append('[');
            for (int i = 0; i < arr.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                writeValue(sb, arr[i]);
            }
            sb.append(']');
            return;
        }
        if (value instanceof int[] arr) {
            sb.append('[');
            for (int i = 0; i < arr.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(arr[i]);
            }
            sb.append(']');
            return;
        }
        if (value instanceof long[] arr) {
            sb.append('[');
            for (int i = 0; i < arr.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(arr[i]);
            }
            sb.append(']');
            return;
        }
        writeString(sb, String.valueOf(value));
    }

    private static void writeString(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }

    // ------------------------------------------------------------------ 读

    public static Object parse(String text) {
        if (text == null) {
            throw new JsonException("JSON 文本为 null");
        }
        Parser p = new Parser(text);
        Object v = p.parseValue();
        p.skipWhitespace();
        if (!p.atEnd()) {
            throw new JsonException("JSON 尾部有多余内容，位置 " + p.pos);
        }
        return v;
    }

    public static Map<String, Object> parseObject(String text) {
        return asObject(parse(text));
    }

    private static final class Parser {
        private final String s;
        private int pos;

        Parser(String s) {
            this.s = s;
        }

        boolean atEnd() {
            return pos >= s.length();
        }

        void skipWhitespace() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        Object parseValue() {
            skipWhitespace();
            if (atEnd()) {
                throw new JsonException("JSON 意外结束");
            }
            char c = s.charAt(pos);
            return switch (c) {
                case '{' -> parseObjectValue();
                case '[' -> parseArrayValue();
                case '"' -> parseStringValue();
                case 't' -> {
                    expectLiteral("true");
                    yield Boolean.TRUE;
                }
                case 'f' -> {
                    expectLiteral("false");
                    yield Boolean.FALSE;
                }
                case 'n' -> {
                    expectLiteral("null");
                    yield null;
                }
                default -> parseNumberValue();
            };
        }

        private void expectLiteral(String literal) {
            if (!s.startsWith(literal, pos)) {
                throw new JsonException("位置 " + pos + " 期望 " + literal);
            }
            pos += literal.length();
        }

        private Map<String, Object> parseObjectValue() {
            Map<String, Object> map = new LinkedHashMap<>();
            pos++; // '{'
            skipWhitespace();
            if (!atEnd() && s.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (true) {
                skipWhitespace();
                if (atEnd() || s.charAt(pos) != '"') {
                    throw new JsonException("位置 " + pos + " 期望对象键");
                }
                String key = parseStringValue();
                skipWhitespace();
                if (atEnd() || s.charAt(pos) != ':') {
                    throw new JsonException("位置 " + pos + " 期望 ':'");
                }
                pos++;
                map.put(key, parseValue());
                skipWhitespace();
                if (atEnd()) {
                    throw new JsonException("对象未闭合");
                }
                char c = s.charAt(pos);
                if (c == ',') {
                    pos++;
                    continue;
                }
                if (c == '}') {
                    pos++;
                    return map;
                }
                throw new JsonException("位置 " + pos + " 期望 ',' 或 '}'");
            }
        }

        private List<Object> parseArrayValue() {
            List<Object> list = new ArrayList<>();
            pos++; // '['
            skipWhitespace();
            if (!atEnd() && s.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (true) {
                list.add(parseValue());
                skipWhitespace();
                if (atEnd()) {
                    throw new JsonException("数组未闭合");
                }
                char c = s.charAt(pos);
                if (c == ',') {
                    pos++;
                    continue;
                }
                if (c == ']') {
                    pos++;
                    return list;
                }
                throw new JsonException("位置 " + pos + " 期望 ',' 或 ']'");
            }
        }

        private String parseStringValue() {
            pos++; // '"'
            StringBuilder sb = new StringBuilder();
            while (true) {
                if (atEnd()) {
                    throw new JsonException("字符串未闭合");
                }
                char c = s.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                if (atEnd()) {
                    throw new JsonException("转义未完成");
                }
                char e = s.charAt(pos++);
                switch (e) {
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    case '/' -> sb.append('/');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'u' -> {
                        if (pos + 4 > s.length()) {
                            throw new JsonException("\\u 转义不完整");
                        }
                        String hex = s.substring(pos, pos + 4);
                        pos += 4;
                        try {
                            sb.append((char) Integer.parseInt(hex, 16));
                        } catch (NumberFormatException nfe) {
                            throw new JsonException("非法 \\u 转义: " + hex);
                        }
                    }
                    default -> throw new JsonException("非法转义 \\" + e);
                }
            }
        }

        private Object parseNumberValue() {
            int start = pos;
            if (!atEnd() && (s.charAt(pos) == '-' || s.charAt(pos) == '+')) {
                pos++;
            }
            boolean floating = false;
            while (!atEnd()) {
                char c = s.charAt(pos);
                if (c >= '0' && c <= '9') {
                    pos++;
                } else if (c == '.' || c == 'e' || c == 'E' || c == '-' || c == '+') {
                    if (c == '.' || c == 'e' || c == 'E') {
                        floating = true;
                    }
                    pos++;
                } else {
                    break;
                }
            }
            String raw = s.substring(start, pos);
            if (raw.isEmpty() || "-".equals(raw) || "+".equals(raw)) {
                throw new JsonException("位置 " + start + " 不是合法 JSON 值");
            }
            try {
                return floating ? (Object) Double.valueOf(raw) : (Object) Long.valueOf(raw);
            } catch (NumberFormatException nfe) {
                throw new JsonException("非法数字: " + raw);
            }
        }
    }

    // ------------------------------------------------------------------ 取值

    @SuppressWarnings("unchecked")
    public static Map<String, Object> asObject(Object value) {
        if (value instanceof Map<?, ?> m) {
            return (Map<String, Object>) m;
        }
        throw new JsonException("期望 JSON 对象，实际是 " + describe(value));
    }

    @SuppressWarnings("unchecked")
    public static List<Object> asArray(Object value) {
        if (value instanceof List<?> l) {
            return (List<Object>) l;
        }
        throw new JsonException("期望 JSON 数组，实际是 " + describe(value));
    }

    /** 契约字段：必须存在且是字符串。 */
    public static String str(Map<String, Object> o, String key) {
        Object v = o.get(key);
        if (v instanceof String s) {
            return s;
        }
        throw new JsonException("契约字段 " + key + " 缺失或不是字符串: " + describe(v));
    }

    /** 允许缺失/null 的字符串（例如 nameZh 允许为空 → 调用方回退英文 ID）。 */
    public static String strOrNull(Map<String, Object> o, String key) {
        Object v = o.get(key);
        return v instanceof String s ? s : null;
    }

    /** 契约字段：必须存在且是数字。 */
    public static long num(Map<String, Object> o, String key) {
        Object v = o.get(key);
        if (v instanceof Number n) {
            return n.longValue();
        }
        throw new JsonException("契约字段 " + key + " 缺失或不是数字: " + describe(v));
    }

    /** 契约字段：必须存在且是布尔。 */
    public static boolean bool(Map<String, Object> o, String key) {
        Object v = o.get(key);
        if (v instanceof Boolean b) {
            return b.booleanValue();
        }
        throw new JsonException("契约字段 " + key + " 缺失或不是布尔: " + describe(v));
    }

    /** 允许缺失/null 的布尔（失败响应里可能没有这个字段），缺失取默认值。 */
    public static boolean boolOr(Map<String, Object> o, String key, boolean fallback) {
        Object v = o.get(key);
        return v instanceof Boolean b ? b.booleanValue() : fallback;
    }

    /** 允许缺失/null 的数字，缺失取默认值。 */
    public static long numOr(Map<String, Object> o, String key, long fallback) {
        Object v = o.get(key);
        return v instanceof Number n ? n.longValue() : fallback;
    }

    /**
     * 宽容取数字：Number 直接用；数字字符串（{@code "1760"}）也认；其余返回 fallback。
     * 响应侧用它（真实服务端偶尔把数字发成字符串），请求侧仍用严格的 {@link #num}。
     */
    public static long numLenient(Map<String, Object> o, String key, long fallback) {
        return numLenient(o.get(key), fallback);
    }

    public static long numLenient(Object value, long fallback) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        if (value instanceof Boolean b) {
            return b.booleanValue() ? 1L : 0L;
        }
        if (value instanceof String s) {
            String text = s.trim();
            if (text.isEmpty()) {
                return fallback;
            }
            try {
                return Long.parseLong(text);
            } catch (NumberFormatException ignored) {
                try {
                    return (long) Double.parseDouble(text);
                } catch (NumberFormatException ignored2) {
                    return fallback;
                }
            }
        }
        return fallback;
    }

    /** 契约字段：必须存在且是数组。 */
    public static List<Object> arr(Map<String, Object> o, String key) {
        Object v = o.get(key);
        if (v instanceof List<?> l) {
            return asArray(l);
        }
        throw new JsonException("契约字段 " + key + " 缺失或不是数组: " + describe(v));
    }

    private static String describe(Object v) {
        if (v == null) {
            return "null（缺字段）";
        }
        return v.getClass().getSimpleName() + "=" + v;
    }
}
