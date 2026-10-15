package com.example.stockup;

import com.example.stockup.core.BridgeClient;
import com.example.stockup.core.BridgeConfig;
import com.example.stockup.core.Contract;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** token 读取：读不到就用空 token 继续请求（契约要求），拿到 401 也不崩。 */
class BridgeConfigTest {

    private static final String UUID = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0";

    @Test
    @DisplayName("token 文件不存在 → 空 token + tokenLoaded=false，不抛异常")
    void missingTokenFileIsNotFatal(@TempDir Path dir) throws IOException {
        BridgeConfig cfg = BridgeConfig.load(null, dir.resolve("bridge-token.txt"));

        assertFalse(cfg.tokenLoaded());
        assertEquals("", cfg.token());
        assertEquals(Contract.DEFAULT_BASE_URL, cfg.baseUrl(), "base url 回落到契约默认值");

        // 空 token 照样把请求发出去，服务端回 401
        try (StubBridgeServer stub = new StubBridgeServer()) {
            stub.expectToken("real-token");
            BridgeClient client = new BridgeClient(stub.baseUrl(), cfg.token());
            BridgeClient.BridgeException e = assertThrows(BridgeClient.BridgeException.class,
                    () -> client.handshake(new Contract.HandshakeReq(UUID, "zxdnb", "26.2", "1.0.0")));
            assertEquals(401, e.statusCode());
            assertEquals("", stub.lastRequest().token(), "发出去的就是空 token");
        }
    }

    @Test
    @DisplayName("token 文件存在 → 读出内容（去掉首尾空白）并真的用上")
    void readsTokenFromFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("bridge-token.txt");
        Files.writeString(file, "  abc123token\n", StandardCharsets.UTF_8);

        BridgeConfig cfg = BridgeConfig.load(Contract.DEFAULT_BASE_URL, file);

        assertTrue(cfg.tokenLoaded());
        assertEquals("abc123token", cfg.token());

        try (StubBridgeServer stub = new StubBridgeServer()) {
            stub.expectToken("abc123token");
            BridgeClient client = new BridgeClient(stub.baseUrl(), cfg.token());
            assertTrue(client.handshake(new Contract.HandshakeReq(UUID, "zxdnb", "26.2", "1.0.0")).ok());
            assertEquals("abc123token", stub.lastRequest().token());
        }
    }

    @Test
    @DisplayName("空白 token 文件按读不到处理")
    void blankTokenFileIsTreatedAsMissing(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("bridge-token.txt");
        Files.writeString(file, "   \n\n", StandardCharsets.UTF_8);

        BridgeConfig cfg = BridgeConfig.load("http://127.0.0.1:9999", file);

        assertFalse(cfg.tokenLoaded());
        assertEquals("", cfg.token());
        assertEquals("http://127.0.0.1:9999", cfg.baseUrl());
    }

    @Test
    @DisplayName("默认配置指向契约里的 token 文件与 8787")
    void defaultConfigPointsAtContractPaths() {
        BridgeConfig cfg = BridgeConfig.loadDefault();

        assertEquals("http://127.0.0.1:8787", cfg.baseUrl());
        assertEquals("F:\\xiangmu\\mod\\web\\data\\bridge-token.txt", cfg.tokenFile());
        assertTrue(cfg.describe().contains("8787"));
        assertEquals(Contract.DEFAULT_BASE_URL, BridgeConfig.of(null, "t").baseUrl());
    }
}
