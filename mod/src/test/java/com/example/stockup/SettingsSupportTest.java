package com.example.stockup;

import com.example.stockup.core.Contract;
import com.example.stockup.core.HudSettings;
import com.example.stockup.core.Json;
import com.example.stockup.core.Reconnect;
import com.example.stockup.core.SecretMask;
import com.example.stockup.core.SettingsTab;
import com.example.stockup.core.StockupConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 1.3.0 的其余纯逻辑：紧凑模式持久化、设置标签、token 掩码、立即重连。 */
class SettingsSupportTest {

    private static final Contract.HandshakeResp BOUND =
            new Contract.HandshakeResp(true, true, "zxdnb");
    private static final Contract.HandshakeResp UNBOUND =
            new Contract.HandshakeResp(true, false, null);

    // ------------------------------------------------------------ 紧凑模式

    @Test
    @DisplayName("⑨ hud.compact：默认关、可切换、JSON 往返与容错")
    void compactSetting() {
        assertFalse(HudSettings.DEFAULT_COMPACT);
        assertFalse(HudSettings.defaults().compact(), "默认不是紧凑");
        assertEquals(18, HudSettings.defaults().rowHeight());
        assertEquals(18, HudSettings.defaults().iconSize());

        HudSettings compact = HudSettings.defaults().toggleCompact();
        assertTrue(compact.compact());
        assertEquals(14, compact.rowHeight(), "紧凑行高 14");
        assertEquals(16, compact.iconSize());
        assertFalse(compact.toggleCompact().compact(), "再切回来");

        Map<String, Object> json = compact.toJson();
        assertEquals(Boolean.TRUE, json.get("compact"));
        assertEquals(compact, HudSettings.fromJson(json), "往返一致");

        // 旧配置没有 compact 字段 → 默认 false（不算坏）
        assertEquals(false, HudSettings.fromJson(Map.of("opacity", 0.5)).compact());
        // 类型不对也容错
        assertEquals(false, HudSettings.fromJson(Map.of("compact", "不是布尔")).compact());
        assertEquals(true, HudSettings.fromJson(Map.of("compact", true)).compact());
    }

    @Test
    @DisplayName("⑨ hud.compact 写回配置文件后能读回来")
    void compactPersistsThroughFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(StockupConfig.FILE_NAME);
        StockupConfig.Resolved cfg = StockupConfig.load(file, Map.of(), null);

        assertFalse(cfg.hudOrDefault().compact());
        assertTrue(cfg.withHud(cfg.hudOrDefault().toggleCompact()).save());

        StockupConfig.Resolved reloaded = StockupConfig.load(file, Map.of(), null);
        assertTrue(reloaded.hudOrDefault().compact(), "重进游戏后紧凑模式还在");
        Map<String, Object> raw = Json.parseObject(Files.readString(file, StandardCharsets.UTF_8));
        assertEquals(Boolean.TRUE, Json.asObject(raw.get("hud")).get("compact"));
    }

    // ------------------------------------------------------------ 设置标签

    @Test
    @DisplayName("⑩ 设置标签：四页、默认外观、循环切换、按名字取")
    void settingsTabs() {
        assertEquals(4, SettingsTab.values().length);
        assertEquals(SettingsTab.APPEARANCE, SettingsTab.defaultTab());
        assertEquals("外观", SettingsTab.APPEARANCE.label());
        assertEquals("快捷键", SettingsTab.KEYS.label());
        assertEquals("连接与配对", SettingsTab.CONNECTION.label());
        assertEquals("关于", SettingsTab.ABOUT.label());

        assertEquals(SettingsTab.KEYS, SettingsTab.APPEARANCE.next());
        assertEquals(SettingsTab.CONNECTION, SettingsTab.KEYS.next());
        assertEquals(SettingsTab.ABOUT, SettingsTab.CONNECTION.next());
        assertEquals(SettingsTab.APPEARANCE, SettingsTab.ABOUT.next(), "循环回第一页");
        assertEquals(SettingsTab.ABOUT, SettingsTab.APPEARANCE.previous());

        assertEquals(SettingsTab.CONNECTION, SettingsTab.byLabel("连接与配对"));
        assertEquals(SettingsTab.defaultTab(), SettingsTab.byLabel("瞎写"));
        assertEquals(SettingsTab.defaultTab(), SettingsTab.byLabel(null));
    }

    // ------------------------------------------------------------ token 掩码

    @Test
    @DisplayName("⑪ token 掩码：露前 6 位、其余等号；短令牌全盖住；空则「未配置」")
    void tokenMask() {
        assertEquals("未配置", SecretMask.mask(null));
        assertEquals("未配置", SecretMask.mask("   "));

        // 13 位：露 6 位 + 7 个等号
        assertEquals("S3CRET=======", SecretMask.mask("S3CRET-abcdef"));
        assertFalse(SecretMask.mask("S3CRET-abcdef").contains("abcdef"), "后半段不能泄漏");

        // 短令牌一位都不许露
        assertEquals("===", SecretMask.mask("abc"));
        assertEquals("======", SecretMask.mask("abcdef"));

        // 超长令牌最多 12 个等号
        String longToken = "abcdef" + "x".repeat(40);
        assertEquals("abcdef" + "=".repeat(12), SecretMask.mask(longToken));

        assertEquals("已配置（S3CRET=======，共 13 位，来源：配置文件）",
                SecretMask.describe("S3CRET-abcdef", "配置文件"));
        assertEquals("未配置", SecretMask.describe("", "配置文件"));
        assertTrue(SecretMask.looksMasked("abc==="));
        assertFalse(SecretMask.looksMasked("abcdef"));

        // 界面里显示的是掩码，不是明文
        String shown = SecretMask.describe("REAL-TOKEN-1234", "环境变量");
        assertFalse(shown.contains("REAL-TOKEN-1234"), shown);
    }

    // ------------------------------------------------------------ 立即重连

    @Test
    @DisplayName("⑫ 立即重连：请求字段与契约一致、四种结果文案")
    void reconnectRequestAndTexts() {
        Contract.HandshakeReq req = Reconnect.request("uuid-1", "zxdnb", "26.2", "1.3.0");
        assertEquals(Set.of("playerUuid", "playerName", "mcVersion", "modVersion"), req.toJson().keySet());
        assertEquals("uuid-1", req.toJson().get("playerUuid"));
        assertEquals("26.2", req.toJson().get("mcVersion"));
        assertEquals("1.3.0", req.toJson().get("modVersion"));

        assertTrue(Reconnect.startedText(null).contains("http://127.0.0.1:8787"));
        assertTrue(Reconnect.startedText("http://mc:8787").contains("http://mc:8787"));

        assertEquals("重连成功：已配对（zxdnb）", Reconnect.resultText(BOUND, 0));
        assertEquals("重连成功：还没配对，网页领码后 /stockup bind <码>", Reconnect.resultText(UNBOUND, 0));
        assertTrue(Reconnect.resultText(null, 401).contains("token 无效"),
                Reconnect.resultText(null, 401));
        assertTrue(Reconnect.resultText(null, -1).contains("连不上"));
        assertEquals("重连失败：HTTP 500", Reconnect.resultText(null, 500));
        assertEquals("重连失败：服务端返回 ok=false",
                Reconnect.resultText(new Contract.HandshakeResp(false, false, null), 0));

        assertTrue(Reconnect.isBound(BOUND));
        assertFalse(Reconnect.isBound(UNBOUND));
        assertFalse(Reconnect.isBound(null));
    }

    @Test
    @DisplayName("⑫ 补充：重连失败不会把状态说成已配对")
    void reconnectFailureIsNotBound() {
        Contract.HandshakeResp failed = new Contract.HandshakeResp(false, true, "someone");
        assertFalse(Reconnect.isBound(failed), "ok=false 时哪怕 bound=true 也不算成功");
        assertTrue(Reconnect.resultText(failed, 0).contains("ok=false"));
    }
}
