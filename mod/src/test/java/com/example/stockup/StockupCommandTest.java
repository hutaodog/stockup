package com.example.stockup;

import com.example.stockup.core.StockupCommand;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code /stockup} 命令的参数解析与文案（纯 Java，不起游戏就能测）。 */
class StockupCommandTest {

    @Test
    @DisplayName("无参数 / help / ? → 显示帮助，不算错误")
    void helpIsShownForNoArgs() {
        for (String[] args : new String[][] {{}, {"help"}, {"?"}, {""}}) {
            StockupCommand.Parsed parsed = StockupCommand.parse(args);
            assertEquals(StockupCommand.Action.HELP, parsed.action());
            assertFalse(parsed.isError(), "帮助不是错误");
        }
        List<String> help = StockupCommand.helpLines();
        assertTrue(help.get(0).contains("/stockup") || help.get(0).contains("备货"));
        assertTrue(help.stream().anyMatch(l -> l.contains("/stockup status")));
        assertTrue(help.stream().anyMatch(l -> l.contains("/stockup bind")));
        assertTrue(help.stream().anyMatch(l -> l.contains("/stockup url")));
        assertTrue(help.stream().anyMatch(l -> l.contains("/stockup token")));
    }

    @Test
    @DisplayName("bind：缺参报错，多参报错，正好一个才算对")
    void bindRequiresExactlyOneCode() {
        StockupCommand.Parsed missing = StockupCommand.parse("bind");
        assertTrue(missing.isError());
        assertTrue(missing.error().contains("bind"), "错误提示要带用法：" + missing.error());
        assertTrue(StockupCommand.parse("bind", "").isError());
        assertTrue(StockupCommand.parse("bind", "   ").isError());

        StockupCommand.Parsed tooMany = StockupCommand.parse("bind", "ABC", "DEF");
        assertTrue(tooMany.isError());
        assertTrue(tooMany.error().contains("空格"), "多参要提示不能带空格：" + tooMany.error());

        StockupCommand.Parsed ok = StockupCommand.parse("bind", "  AB-123  ");
        assertFalse(ok.isError());
        assertEquals(StockupCommand.Action.BIND, ok.action());
        assertEquals("AB-123", ok.argument(), "配对码要 trim");
    }

    @Test
    @DisplayName("url：缺参/多参报错，正常值去掉尾部斜杠")
    void urlParsing() {
        StockupCommand.Parsed ok = StockupCommand.parse("url", "http://203.0.113.9:8787/");
        assertFalse(ok.isError());
        assertEquals(StockupCommand.Action.SET_URL, ok.action());
        assertEquals("http://203.0.113.9:8787", ok.argument());

        assertTrue(StockupCommand.parse("url").isError());
        assertTrue(StockupCommand.parse("url", "  ").isError());
        assertTrue(StockupCommand.parse("url", "http://a:1", "extra").isError());
    }

    @Test
    @DisplayName("token：缺参/多参报错，正常值原样带出")
    void tokenParsing() {
        StockupCommand.Parsed ok = StockupCommand.parse("token", " S3CRET ");
        assertFalse(ok.isError());
        assertEquals(StockupCommand.Action.SET_TOKEN, ok.action());
        assertEquals("S3CRET", ok.argument());

        assertTrue(StockupCommand.parse("token").isError());
        assertTrue(StockupCommand.parse("token", "a", "b").isError());
    }

    @Test
    @DisplayName("status：不吃参数；未知子命令给出可用列表")
    void statusAndUnknownSubcommand() {
        StockupCommand.Parsed status = StockupCommand.parse("status");
        assertFalse(status.isError());
        assertEquals(StockupCommand.Action.STATUS, status.action());

        assertTrue(StockupCommand.parse("status", "extra").isError());

        StockupCommand.Parsed unknown = StockupCommand.parse("frobnicate");
        assertTrue(unknown.isError());
        assertTrue(unknown.error().contains("frobnicate"), "要回显玩家输入：" + unknown.error());
        assertTrue(unknown.error().contains("status"), "要提示可用子命令");
    }

    @Test
    @DisplayName("配对文案逐字对需求：成功前缀后缀 + 失效提示")
    void pairMessagesMatchSpec() {
        assertEquals("配对成功：zxdnb，之后网页的认领会同步到你的 HUD", StockupCommand.pairOk("zxdnb"));
        assertEquals("配对码无效或已过期（网页上重新领一个）", StockupCommand.MSG_PAIR_INVALID);
        assertEquals("配对成功：玩家，之后网页的认领会同步到你的 HUD", StockupCommand.pairOk(null));
    }

    @Test
    @DisplayName("status 文本覆盖 baseUrl/token/UUID/名字/上次握手/配对状态/进度")
    void statusLinesCoverEverything() {
        StockupCommand.StatusView view = new StockupCommand.StatusView(
                "http://mc.example.com:8787", "配置文件", true, "配置文件",
                "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0", "zxdnb", "已连接", true, "zxdnb",
                "F:\\gd\\config\\stockup.json", "3 完成 / 24 总，已入库 812，其中 2 条待网页确认（已确认 512）",
                "已配对：zxdnb");

        List<String> lines = StockupCommand.statusLines(view);

        assertEquals(6, lines.size(), "1.0.2 多了一行进度（在这里保留 confirmed 信息）");
        String all = String.join("\n", lines);
        assertTrue(all.contains("http://mc.example.com:8787"), all);
        assertTrue(all.contains("配置文件"), all);
        assertTrue(all.contains("已配置"), all);
        assertTrue(all.contains("0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0"), all);
        assertTrue(all.contains("zxdnb"), all);
        assertTrue(all.contains("已连接"), all);
        assertTrue(all.contains("已配对"), all);
        assertTrue(all.contains("3 完成 / 24 总"), all);
        assertTrue(all.contains("待网页确认"), "进度行要保留网页确认信息：" + all);

        StockupCommand.StatusView fresh = new StockupCommand.StatusView(
                "http://127.0.0.1:8787", "默认值", false, "未配置",
                "uuid", "name", "未连接", false, "", "(无)", "", "未配对：网页领码后 /stockup bind <码>");
        String freshText = String.join("\n", StockupCommand.statusLines(fresh));
        assertTrue(freshText.contains("未配置"), freshText);
        assertTrue(freshText.contains("/stockup bind"), "未配对时要提示怎么配对：" + freshText);
        assertTrue(freshText.contains("未配对"), "1.2.0：配对状态以 handshake 的 bound 为准：" + freshText);
        assertFalse(freshText.contains("已配对"), "没绑定就不能说已配对：" + freshText);
    }
}
