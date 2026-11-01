package com.example.stockup.core;

/**
 * 令牌掩码（1.3.0）：设置界面里**不显示明文 token**，只露前 6 位，其余用等号盖住。
 *
 * <p>例：{@code S3CRET-abcdef} → {@code S3CRET========}（长度 <= 6 时全盖住）。
 */
public final class SecretMask {

    private SecretMask() {
    }

    /** 露出来的前几位。 */
    public static final int VISIBLE_PREFIX = 6;
    /** 最多盖多少个等号（太长的 token 不无限铺）。 */
    public static final int MAX_MASKS = 12;

    /** 掩码文本；空白返回「未配置」。长度 <= 6 时**全部盖住**（短令牌不能露任何一位）。 */
    public static String mask(String token) {
        if (token == null || token.isBlank()) {
            return "未配置";
        }
        String value = token.trim();
        int prefix = value.length() <= VISIBLE_PREFIX ? 0 : VISIBLE_PREFIX;
        int rest = value.length() - prefix;
        int masks = Math.min(MAX_MASKS, Math.max(0, rest));
        StringBuilder sb = new StringBuilder(prefix + masks);
        sb.append(value, 0, prefix);
        for (int i = 0; i < masks; i++) {
            sb.append('=');
        }
        return sb.toString();
    }

    /** 带说明的一行：{@code 已配置（S3CRET========，共 13 位）}。 */
    public static String describe(String token, String source) {
        if (token == null || token.isBlank()) {
            return "未配置";
        }
        String src = source == null || source.isBlank() ? "" : "，来源：" + source;
        return "已配置（" + mask(token) + "，共 " + token.trim().length() + " 位" + src + "）";
    }

    /** 是不是已经"看起来像掩码"（界面上避免重复掩码）。 */
    public static boolean looksMasked(String text) {
        return text != null && text.contains("=");
    }
}
