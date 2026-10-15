package com.example.stockup;

import com.example.stockup.core.BridgeClient;
import com.example.stockup.core.Contract;
import com.example.stockup.core.Json;
import com.example.stockup.core.StockupConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 外网部署用的可配置连接信息：{@code config/stockup.json} 首次自动创建，
 * 读取优先级 配置文件 → 环境变量 → 旧 token 文件 → 默认值；损坏 JSON 不崩只回退。
 */
class StockupConfigTest {

    private static Path write(Path dir, String content) throws IOException {
        Path file = dir.resolve(StockupConfig.FILE_NAME);
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    @DisplayName("首次启动自动创建配置文件（含 baseUrl 默认值 + _comment 说明）")
    void createsConfigFileOnFirstLaunch(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(StockupConfig.FILE_NAME);
        assertFalse(Files.exists(file), "前置条件：文件还不存在");

        StockupConfig.Resolved cfg = StockupConfig.load(file, Map.of(), null);

        assertTrue(Files.exists(file), "首次启动必须自动创建配置文件");
        assertFalse(cfg.fileExisted());
        assertTrue(cfg.fileWritten());
        assertEquals("http://127.0.0.1:8787", cfg.baseUrl(), "默认地址仍是本机 8787");
        assertEquals(StockupConfig.SOURCE_DEFAULT, cfg.baseUrlSource());
        assertEquals("", cfg.token());
        assertEquals(StockupConfig.SOURCE_NONE, cfg.tokenSource());
        assertFalse(cfg.tokenConfigured());

        String text = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(text.contains("\"baseUrl\":\"http://127.0.0.1:8787\""), "实际内容：" + text);
        assertTrue(text.contains("\"_comment\""), "模板要带说明字段");
        assertTrue(text.contains("\"token\":\"\""));

        // 第二次打开：文件已存在，不再重写
        StockupConfig.Resolved again = StockupConfig.load(file, Map.of(), null);
        assertTrue(again.fileExisted());
        assertFalse(again.fileWritten());
    }

    @Test
    @DisplayName("从配置文件读取 baseUrl/token/playerName（并 trim）")
    void readsValuesFromConfigFile(@TempDir Path dir) throws IOException {
        Path file = write(dir, "{\"baseUrl\":\"http://mc.example.com:8787\",\"token\":\"  SECRET-1  \","
                + "\"playerName\":\"zxdnb\"}");

        StockupConfig.Resolved cfg = StockupConfig.load(file,
                Map.of(StockupConfig.ENV_BASE_URL, "http://env:1", StockupConfig.ENV_TOKEN, "ENVTOK"), null);

        assertEquals("http://mc.example.com:8787", cfg.baseUrl());
        assertEquals(StockupConfig.SOURCE_CONFIG_FILE, cfg.baseUrlSource());
        assertEquals("SECRET-1", cfg.token(), "首尾空白要 trim");
        assertEquals(StockupConfig.SOURCE_CONFIG_FILE, cfg.tokenSource());
        assertEquals("zxdnb", cfg.playerName());
        assertTrue(cfg.tokenConfigured());

        BridgeClient client = cfg.newClient();
        assertEquals("http://mc.example.com:8787", client.baseUrl(), "客户端必须用配置里的地址");
        assertEquals("SECRET-1", client.token());
    }

    @Test
    @DisplayName("配置文件留空时回退环境变量 STOCKUP_BASE_URL / STOCKUP_TOKEN")
    void envIsUsedWhenConfigFileBlank(@TempDir Path dir) throws IOException {
        Path file = write(dir, "{\"baseUrl\":\"\",\"token\":\"\"}");

        StockupConfig.Resolved cfg = StockupConfig.load(file,
                Map.of(StockupConfig.ENV_BASE_URL, "http://203.0.113.9:8787", StockupConfig.ENV_TOKEN, "ENV-TOK"), null);

        assertEquals("http://203.0.113.9:8787", cfg.baseUrl());
        assertEquals(StockupConfig.SOURCE_ENV, cfg.baseUrlSource());
        assertEquals("ENV-TOK", cfg.token());
        assertEquals(StockupConfig.SOURCE_ENV, cfg.tokenSource());
    }

    @Test
    @DisplayName("配置文件与环境变量都有值时，配置文件优先（按任务书优先级）")
    void configFileWinsOverEnv(@TempDir Path dir) throws IOException {
        Path file = write(dir, "{\"baseUrl\":\"http://file-host:8787\",\"token\":\"FILE-TOK\"}");

        StockupConfig.Resolved cfg = StockupConfig.load(file,
                Map.of(StockupConfig.ENV_BASE_URL, "http://env-host:8787", StockupConfig.ENV_TOKEN, "ENV-TOK"), null);

        assertEquals("http://file-host:8787", cfg.baseUrl());
        assertEquals(StockupConfig.SOURCE_CONFIG_FILE, cfg.baseUrlSource());
        assertEquals("FILE-TOK", cfg.token());
        assertEquals(StockupConfig.SOURCE_CONFIG_FILE, cfg.tokenSource());
    }

    @Test
    @DisplayName("配置没给 token 时用旧的本地 token 文件兜底（保留兼容）")
    void legacyTokenFileIsFallback(@TempDir Path dir) throws IOException {
        Path file = write(dir, "{\"baseUrl\":\"http://mc.example.com:8787\",\"token\":\"\"}");
        Path legacy = dir.resolve("bridge-token.txt");
        Files.writeString(legacy, "LEGACY-TOK\n", StandardCharsets.UTF_8);

        StockupConfig.Resolved cfg = StockupConfig.load(file, Map.of(), legacy);

        assertEquals("LEGACY-TOK", cfg.token());
        assertEquals(StockupConfig.SOURCE_LEGACY_FILE, cfg.tokenSource());
        assertEquals("http://mc.example.com:8787", cfg.baseUrl(), "baseUrl 不受旧 token 文件影响");
    }

    @Test
    @DisplayName("配置文件损坏（非法 JSON）→ 不抛异常，回退默认值并标记 corrupted")
    void corruptJsonFallsBackToDefaults(@TempDir Path dir) throws IOException {
        Path file = write(dir, "{ 这不是 JSON,,, ");

        StockupConfig.Resolved cfg = StockupConfig.load(file, Map.of(), null);

        assertTrue(cfg.fileCorrupted(), "要标记出文件坏了");
        assertEquals(Contract.DEFAULT_BASE_URL, cfg.baseUrl());
        assertEquals(StockupConfig.SOURCE_DEFAULT, cfg.baseUrlSource());
        assertEquals("", cfg.token());
        assertEquals(StockupConfig.SOURCE_NONE, cfg.tokenSource());

        // 坏文件 + 环境变量 → 环境变量仍然生效
        StockupConfig.Resolved withEnv = StockupConfig.load(file,
                Map.of(StockupConfig.ENV_TOKEN, "ENV-TOK"), null);
        assertEquals("ENV-TOK", withEnv.token());
        assertEquals(StockupConfig.SOURCE_ENV, withEnv.tokenSource());
    }

    @Test
    @DisplayName("字段缺失/为 null 也能读（不炸），_comment 被忽略")
    void missingFieldsAreTolerated(@TempDir Path dir) throws IOException {
        Path file = write(dir, "{\"_comment\":\"随便写\",\"baseUrl\":\"http://only-base:8787\"}");

        StockupConfig.Resolved cfg = StockupConfig.load(file, Map.of(), null);

        assertEquals("http://only-base:8787", cfg.baseUrl());
        assertEquals("", cfg.token());
        assertEquals("", cfg.playerName());

        Path file2 = dir.resolve("second.json");
        Files.writeString(file2, "{\"baseUrl\":null,\"token\":null,\"playerName\":null}", StandardCharsets.UTF_8);
        StockupConfig.Resolved cfg2 = StockupConfig.load(file2, Map.of(), null);
        assertEquals(Contract.DEFAULT_BASE_URL, cfg2.baseUrl());
        assertEquals("", cfg2.token());
    }

    @Test
    @DisplayName("保存回配置文件：改地址/令牌/玩家名后能原样读回")
    void saveRoundTrip(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("nested").resolve(StockupConfig.FILE_NAME);

        assertTrue(StockupConfig.save(file, "http://new-host:8787", "NEW-TOK", "zxdnb"), "父目录要自动创建");
        StockupConfig.Resolved cfg = StockupConfig.load(file, Map.of(), null);
        assertEquals("http://new-host:8787", cfg.baseUrl());
        assertEquals("NEW-TOK", cfg.token());
        assertEquals("zxdnb", cfg.playerName());

        // withXxx + save() 的组合（/stockup url、/stockup token、配对成功记名字都走这条路）
        StockupConfig.Resolved changed = cfg.withBaseUrl("http://another:9000").withToken("T2").withPlayerName("abc");
        assertTrue(changed.save());
        StockupConfig.Resolved reloaded = StockupConfig.load(file, Map.of(), null);
        assertEquals("http://another:9000", reloaded.baseUrl());
        assertEquals("T2", reloaded.token());
        assertEquals("abc", reloaded.playerName());

        // 写出来的确实是合法 JSON
        Map<String, Object> raw = Json.parseObject(Files.readString(file, StandardCharsets.UTF_8));
        assertEquals("http://another:9000", raw.get("baseUrl"));
        assertEquals("T2", raw.get("token"));
    }

    @Test
    @DisplayName("of() 直接给参数：空值回落默认地址")
    void ofFallsBackToDefaultBaseUrl() {
        StockupConfig.Resolved cfg = StockupConfig.of(null, "TOK");
        assertEquals(Contract.DEFAULT_BASE_URL, cfg.baseUrl());
        assertEquals("TOK", cfg.token());
        assertTrue(cfg.tokenConfigured());
        assertEquals("http://x:1", StockupConfig.of("http://x:1", "").baseUrl());
        assertFalse(StockupConfig.of("http://x:1", "").tokenConfigured());
    }
}
