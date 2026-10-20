package com.example.stockup;

import com.example.stockup.core.BridgeClient;
import com.example.stockup.core.Contract;
import com.example.stockup.core.HudSettings;
import com.example.stockup.core.Json;
import com.example.stockup.core.KeyBindings;
import com.example.stockup.core.KeyCombo;
import com.example.stockup.core.SortMode;
import com.example.stockup.core.StockupConfig;
import com.example.stockup.core.StockupKeysInfo;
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

    // ------------------------------------------------------------ 1.1.0：hud 子配置

    @Test
    @DisplayName("② 旧配置没有 hud 字段 → 补默认值，且不算损坏、不丢 baseUrl/token")
    void legacyConfigWithoutHudGetsDefaults(@TempDir Path dir) throws IOException {
        Path file = write(dir, "{\"baseUrl\":\"http://old-host:8787\",\"token\":\"OLD-TOK\"}");

        StockupConfig.Resolved cfg = StockupConfig.load(file, Map.of(), null);

        assertFalse(cfg.fileCorrupted(), "缺 hud 字段不是损坏文件");
        assertEquals("http://old-host:8787", cfg.baseUrl(), "连接信息必须保住");
        assertEquals("OLD-TOK", cfg.token());
        assertEquals(HudSettings.defaults(), cfg.hudOrDefault());
        assertTrue(cfg.hudOrDefault().visible());
        assertEquals(0.85, cfg.hudOrDefault().opacity(), 1e-9);
    }

    @Test
    @DisplayName("② 设置持久化往返：改完写回、重进游戏读回来一模一样")
    void hudSettingsRoundTripThroughFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(StockupConfig.FILE_NAME);
        StockupConfig.Resolved cfg = StockupConfig.load(file, Map.of(), null);

        HudSettings changed = cfg.hudOrDefault()
                .withVisible(false)
                .withOpacity(0.4)
                .withScale(1.6)
                .withMaxRows(16)
                .withShowBackground(false)
                .withSort(SortMode.NAME);

        StockupConfig.Resolved updated = cfg.withHud(changed);
        assertTrue(updated.save(), "写回要成功");

        // 模拟重进游戏
        StockupConfig.Resolved reloaded = StockupConfig.load(file, Map.of(), null);
        assertEquals(changed, reloaded.hudOrDefault(), "重进游戏后设置必须还在");

        // 文件里确实是嵌套结构
        Map<String, Object> raw = Json.parseObject(Files.readString(file, StandardCharsets.UTF_8));
        Map<String, Object> hud = Json.asObject(raw.get("hud"));
        assertEquals(Boolean.FALSE, hud.get("visible"));
        assertEquals(0.4, ((Number) hud.get("opacity")).doubleValue(), 1e-9);
        assertEquals(1.6, ((Number) hud.get("scale")).doubleValue(), 1e-9);
        assertEquals(16L, hud.get("maxRows"));
        assertEquals("name", hud.get("sort"));

        // 改连接信息时 hud 不能被冲掉
        StockupConfig.Resolved afterUrl = reloaded.withBaseUrl("http://new:8787");
        assertTrue(afterUrl.save());
        assertEquals(changed, StockupConfig.load(file, Map.of(), null).hudOrDefault());
        assertEquals("http://new:8787", StockupConfig.load(file, Map.of(), null).baseUrl());
    }

    @Test
    @DisplayName("② hud 子对象里多余字段/类型不对也容错（不许当损坏）")
    void hudPartialOrUnknownFieldsAreTolerated(@TempDir Path dir) throws IOException {
        Path file = write(dir, "{\"baseUrl\":\"http://x:1\",\"token\":\"T\",\"hud\":{"
                + "\"opacity\":0.5,\"unknownFuture\":true,\"maxRows\":\"12\",\"sort\":\"NAME\"}}");

        StockupConfig.Resolved cfg = StockupConfig.load(file, Map.of(), null);

        assertFalse(cfg.fileCorrupted());
        assertEquals("http://x:1", cfg.baseUrl());
        assertEquals(0.5, cfg.hudOrDefault().opacity(), 1e-9);
        assertEquals(12, cfg.hudOrDefault().maxRows(), "字符串数字也要认");
        assertEquals(SortMode.NAME, cfg.hudOrDefault().sort());
        assertEquals(true, cfg.hudOrDefault().visible(), "缺的字段用默认值");
    }

    @Test
    @DisplayName("② 旧配置没有 keys 段 → 补默认 Ctrl+F7/F9/F10，且不算损坏")
    void legacyConfigWithoutKeysGetsDefaults(@TempDir Path dir) throws IOException {
        Path file = write(dir, "{\"baseUrl\":\"http://old:8787\",\"token\":\"T\",\"playerName\":\"Ayanami005\","
                + "\"hud\":{\"opacity\":0.5}}");

        StockupConfig.Resolved cfg = StockupConfig.load(file, Map.of(), null);

        assertFalse(cfg.fileCorrupted(), "缺 keys 段不是损坏文件");
        assertEquals("http://old:8787", cfg.baseUrl(), "连接信息必须保住");
        assertEquals(KeyBindings.defaults(), cfg.keysOrDefault());
        assertEquals("ctrl+f7", cfg.keysOrDefault().openBoard().format());
        assertEquals("ctrl+f9", cfg.keysOrDefault().openSettings().format());
        assertEquals("ctrl+f10", cfg.keysOrDefault().toggleHud().format());
        // 旧配置里的 playerName 只是展示用，不影响任何配对判断（配对逻辑见 PairStatusTest）
        assertEquals("Ayanami005", cfg.playerName());
    }

    @Test
    @DisplayName("② 快捷键持久化往返：改完写回、重进游戏读回来一模一样")
    void keyBindingsRoundTripThroughFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(StockupConfig.FILE_NAME);
        StockupConfig.Resolved cfg = StockupConfig.load(file, Map.of(), null);

        KeyBindings custom = cfg.keysOrDefault()
                .with(StockupKeysInfo.KeyAction.BOARD, KeyCombo.parse("alt+b"))
                .with(StockupKeysInfo.KeyAction.SETTINGS, KeyCombo.parse("f8"))
                .with(StockupKeysInfo.KeyAction.HUD, KeyCombo.parse("ctrl+shift+h"));

        assertTrue(cfg.withKeys(custom).save(), "写回要成功");

        StockupConfig.Resolved reloaded = StockupConfig.load(file, Map.of(), null);
        assertEquals(custom, reloaded.keysOrDefault(), "重进游戏后快捷键必须还在");
        assertEquals("alt+b", reloaded.keysOrDefault().openBoard().format());
        assertEquals("f8", reloaded.keysOrDefault().openSettings().format());
        assertEquals("ctrl+shift+h", reloaded.keysOrDefault().toggleHud().format());

        // 文件里是 keys 子对象
        Map<String, Object> raw = Json.parseObject(Files.readString(file, StandardCharsets.UTF_8));
        Map<String, Object> keys = Json.asObject(raw.get("keys"));
        assertEquals("alt+b", keys.get("openBoard"));
        assertEquals("f8", keys.get("openSettings"));
        assertEquals("ctrl+shift+h", keys.get("toggleHud"));

        // 改连接信息/改 HUD 设置时 keys 不能被冲掉
        StockupConfig.Resolved afterUrl = reloaded.withBaseUrl("http://new2:8787");
        assertTrue(afterUrl.save());
        assertEquals(custom, StockupConfig.load(file, Map.of(), null).keysOrDefault());
    }
}

