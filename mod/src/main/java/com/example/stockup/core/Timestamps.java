package com.example.stockup.core;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

/**
 * 时间戳宽容解析（修 Bug 1：真实服务端把 {@code generatedAt} 发成 ISO 8601 字符串
 * {@code "2026-10-20T12:24:20.064Z"}，而冻结契约只写了字段名、没规定类型）。
 *
 * <p>能吃：数字（epoch 毫秒）、纯数字字符串、ISO 8601（{@code Z} / 带偏移 / 无时区按 UTC）。
 * 解析不了**一律返回 0**，绝不抛异常 —— 面板宁愿没时间戳，也不能因为一个字段崩掉整轮刷新。
 */
public final class Timestamps {

    private Timestamps() {
    }

    /** 解析失败时的返回值。 */
    public static final long UNPARSED = 0L;

    /** 把任意 JSON 值（Number / String / 其它）解析成 epoch 毫秒；失败返回 0。 */
    public static long parseEpochMillis(Object value) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        if (!(value instanceof String raw)) {
            return UNPARSED;
        }
        String text = raw.trim();
        if (text.isEmpty()) {
            return UNPARSED;
        }
        if (isDigits(text)) {
            try {
                return Long.parseLong(text);
            } catch (NumberFormatException e) {
                return UNPARSED;
            }
        }
        try {
            return Instant.parse(text).toEpochMilli();
        } catch (DateTimeParseException ignored) {
            // 继续试下一种格式
        }
        try {
            return OffsetDateTime.parse(text).toInstant().toEpochMilli();
        } catch (DateTimeParseException ignored) {
            // 继续试下一种格式
        }
        try {
            return LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli();
        } catch (DateTimeParseException ignored) {
            // 全都不是：按"没时间戳"处理
        }
        return UNPARSED;
    }

    /** 是否解析出了时间戳。 */
    public static boolean parsed(long epochMillis) {
        return epochMillis != UNPARSED;
    }

    private static boolean isDigits(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }
}
