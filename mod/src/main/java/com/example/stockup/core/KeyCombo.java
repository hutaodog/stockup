package com.example.stockup.core;

import java.util.Locale;

/**
 * 组合键（1.2.0）：{@code ctrl+f7} / {@code alt+x} / {@code f8} 这种字符串的解析与格式化。
 *
 * <p>纯 Java（不依赖 GLFW / MC），所以解析规则、非法值回退、显示文案都能单测。
 * {@code key} 存的是<b>短 token</b>（{@code f7} / {@code x} / {@code semicolon}），
 * 由客户端负责把 token 翻成 vanilla 的 {@code key.keyboard.*} 名字（见 {@code StockupKeys}）。
 */
public record KeyCombo(boolean ctrl, boolean alt, boolean shift, String key) {

    /** 可识别成"键"的 token 形状：字母、数字、{@code f1..f24}、以及少数标点名。 */
    public KeyCombo {
        key = key == null ? "" : key.trim().toLowerCase(Locale.ROOT);
    }

    public static KeyCombo of(boolean ctrl, boolean alt, boolean shift, String key) {
        return new KeyCombo(ctrl, alt, shift, key);
    }

    public boolean isValid() {
        return !key.isEmpty() && key.matches("[a-z0-9.]+");
    }

    /**
     * 解析 {@code "ctrl+f7"} / {@code "alt+x"} / {@code "f8"}。
     * 修饰键可任意顺序、可只写 {@code control}；解析不了返回 {@code null}（调用方回默认值）。
     */
    public static KeyCombo parse(String text) {
        if (text == null) {
            return null;
        }
        String raw = text.trim();
        if (raw.isEmpty()) {
            return null;
        }
        boolean ctrl = false;
        boolean alt = false;
        boolean shift = false;
        String keyToken = null;
        for (String part : raw.split("\\+")) {
            String token = part.trim().toLowerCase(Locale.ROOT);
            if (token.isEmpty()) {
                // "ctrl++f7" / "ctrl+" 这种
                return null;
            }
            if (token.equals("ctrl") || token.equals("control")) {
                if (ctrl) {
                    return null; // 重复修饰键也算非法
                }
                ctrl = true;
            } else if (token.equals("alt")) {
                if (alt) {
                    return null;
                }
                alt = true;
            } else if (token.equals("shift")) {
                if (shift) {
                    return null;
                }
                shift = true;
            } else {
                if (keyToken != null) {
                    // 两个"键"：ctrl+f7+x
                    return null;
                }
                keyToken = token;
            }
        }
        if (keyToken == null) {
            return null;
        }
        KeyCombo combo = new KeyCombo(ctrl, alt, shift, keyToken);
        return combo.isValid() ? combo : null;
    }

    /** 存进配置的规范写法，如 {@code ctrl+f7}。 */
    public String format() {
        StringBuilder sb = new StringBuilder();
        if (ctrl) {
            sb.append("ctrl+");
        }
        if (alt) {
            sb.append("alt+");
        }
        if (shift) {
            sb.append("shift+");
        }
        return sb.append(key).toString();
    }

    /** 给人看的显示名，如 {@code Ctrl+F7}。 */
    public String displayName() {
        StringBuilder sb = new StringBuilder();
        if (ctrl) {
            sb.append("Ctrl+");
        }
        if (alt) {
            sb.append("Alt+");
        }
        if (shift) {
            sb.append("Shift+");
        }
        return sb.append(key.toUpperCase(Locale.ROOT)).toString();
    }

    /** 只有修饰键前缀不同、键相同的组合算"同一个目标键"（冲突检测用）。 */
    public boolean sameKey(KeyCombo other) {
        return other != null && key.equals(other.key);
    }

    @Override
    public String toString() {
        return format();
    }
}
