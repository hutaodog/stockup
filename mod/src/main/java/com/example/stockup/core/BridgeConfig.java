package com.example.stockup.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 桥接连接配置：base url + 鉴权 token。
 *
 * <p>契约：只连 127.0.0.1:8787；token 读 {@code F:\xiangmu\mod\web\data\bridge-token.txt}
 * （网页端启动后生成）。**读不到就记 PROGRESS.md 并用空 token 重试**（见 {@link #tokenLoaded()}）。
 */
public final class BridgeConfig {

    private final String baseUrl;
    private final String token;
    private final boolean tokenLoaded;
    private final String tokenFile;

    private BridgeConfig(String baseUrl, String token, boolean tokenLoaded, String tokenFile) {
        this.baseUrl = baseUrl;
        this.token = token;
        this.tokenLoaded = tokenLoaded;
        this.tokenFile = tokenFile;
    }

    /** 默认：127.0.0.1:8787 + 契约里的 token 文件路径。 */
    public static BridgeConfig loadDefault() {
        return load(Contract.DEFAULT_BASE_URL, Paths.get(Contract.DEFAULT_TOKEN_FILE));
    }

    public static BridgeConfig load(String baseUrl, Path tokenFile) {
        String base = baseUrl == null || baseUrl.isBlank() ? Contract.DEFAULT_BASE_URL : baseUrl.trim();
        String token = "";
        boolean loaded = false;
        if (tokenFile != null) {
            try {
                if (Files.isRegularFile(tokenFile)) {
                    String raw = Files.readString(tokenFile, StandardCharsets.UTF_8).trim();
                    if (!raw.isEmpty()) {
                        token = raw;
                        loaded = true;
                    }
                }
            } catch (IOException | RuntimeException e) {
                // 读不到不致命：空 token 继续请求，服务端会回 401（契约），日志里能看见。
                token = "";
                loaded = false;
            }
        }
        return new BridgeConfig(base, token, loaded, tokenFile == null ? "" : tokenFile.toString());
    }

    public static BridgeConfig of(String baseUrl, String token) {
        String base = baseUrl == null || baseUrl.isBlank() ? Contract.DEFAULT_BASE_URL : baseUrl.trim();
        return new BridgeConfig(base, token == null ? "" : token, token != null && !token.isEmpty(), "<memory>");
    }

    public String baseUrl() {
        return baseUrl;
    }

    public String token() {
        return token;
    }

    /** token 文件是否真的读到了内容。 */
    public boolean tokenLoaded() {
        return tokenLoaded;
    }

    public String tokenFile() {
        return tokenFile;
    }

    /** 按本配置建客户端。 */
    public BridgeClient newClient() {
        return new BridgeClient(baseUrl, token);
    }

    public String describe() {
        return "baseUrl=" + baseUrl + " tokenFile=" + tokenFile + " tokenLoaded=" + tokenLoaded;
    }
}
