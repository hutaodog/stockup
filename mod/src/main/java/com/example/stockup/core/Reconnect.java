package com.example.stockup.core;

/**
 * 设置界面「立即重连」按钮（1.3.0）：把"触发一次 handshake 并给出结果文案"这件事放在 core，能单测。
 */
public final class Reconnect {

    private Reconnect() {
    }

    /** 重连用的握手请求（和心跳里发的是同一个体，字段不变）。 */
    public static Contract.HandshakeReq request(String playerUuid, String playerName,
                                                String mcVersion, String modVersion) {
        return new Contract.HandshakeReq(playerUuid, playerName, mcVersion, modVersion);
    }

    /** 点下按钮立刻给的反馈。 */
    public static String startedText(String baseUrl) {
        return "正在重连 " + (baseUrl == null || baseUrl.isBlank() ? Contract.DEFAULT_BASE_URL : baseUrl) + " …";
    }

    /**
     * 重连结果文案（给聊天栏/toast）。
     *
     * @param resp 成功解析到的响应；为 null 表示请求失败
     * @param errorStatus 失败时的 HTTP 状态码（-1 = 连不上）
     */
    public static String resultText(Contract.HandshakeResp resp, int errorStatus) {
        if (resp == null) {
            if (errorStatus == 401) {
                return "重连失败：token 无效（401），用 /stockup token <令牌> 换一个";
            }
            if (errorStatus < 0) {
                return "重连失败：连不上网页端（检查 baseUrl / 网页端是否在跑）";
            }
            return "重连失败：HTTP " + errorStatus;
        }
        if (!resp.ok()) {
            return "重连失败：服务端返回 ok=false";
        }
        if (resp.bound()) {
            return "重连成功：已配对" + (resp.playerName() == null || resp.playerName().isBlank()
                    ? "" : "（" + resp.playerName() + "）");
        }
        return "重连成功：还没配对，网页领码后 /stockup bind <码>";
    }

    /** 结果是否为"成功且已配对"（界面用来选颜色）。 */
    public static boolean isBound(Contract.HandshakeResp resp) {
        return resp != null && resp.ok() && resp.bound();
    }
}
