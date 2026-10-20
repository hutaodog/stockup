package com.example.stockup.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 游戏内命令 {@code /stockup ...} 的参数解析与文案（纯 Java，可单测）。
 *
 * <p>MC 侧只负责把 brigadier 收到的参数交给 {@link #parse(String...)}，再把返回的文案打进聊天栏；
 * 解析规则、错误提示、状态文本全在这里，所以能不起游戏就测。
 */
public final class StockupCommand {

    private StockupCommand() {
    }

    public static final String ROOT = "stockup";
    private static final String PREFIX = "[备货] ";

    /** 解析出来的动作。 */
    public enum Action { HELP, STATUS, BIND, SET_URL, SET_TOKEN, MENU }

    /**
     * 解析结果。
     *
     * @param action  要做什么
     * @param argument 参数（bind 的配对码 / url 的地址 / token 的令牌）
     * @param error    非 null 表示解析失败，内容是要显示给玩家的提示
     */
    public record Parsed(Action action, String argument, String error) {
        public boolean isError() {
            return error != null;
        }
    }

    // ---------------------------------------------------------------- 文案常量

    public static final String MSG_PAIR_OK_PREFIX = "配对成功：";
    public static final String MSG_PAIR_OK_SUFFIX = "，之后网页的认领会同步到你的 HUD";
    /** 404 / error=code_not_found 时提示。 */
    public static final String MSG_PAIR_INVALID = "配对码无效或已过期（网页上重新领一个）";

    public static String pairOk(String name) {
        return MSG_PAIR_OK_PREFIX + (name == null || name.isBlank() ? "玩家" : name) + MSG_PAIR_OK_SUFFIX;
    }

    // ---------------------------------------------------------------- 解析

    public static Parsed parse(String... args) {
        if (args == null || args.length == 0) {
            return new Parsed(Action.HELP, "", null);
        }
        String sub = args[0] == null ? "" : args[0].trim().toLowerCase(Locale.ROOT);
        switch (sub) {
            case "":
            case "help":
            case "?":
                return new Parsed(Action.HELP, "", null);
            case "status":
                if (args.length > 1) {
                    return error("用法：/stockup status（后面不带参数）");
                }
                return new Parsed(Action.STATUS, "", null);
            case "menu":
                if (args.length > 1) {
                    return error("用法：/stockup menu（后面不带参数，直接开备货大图）");
                }
                return new Parsed(Action.MENU, "", null);
            case "bind":
                if (args.length < 2 || isBlank(args[1])) {
                    return error("用法：/stockup bind <配对码>（配对码在网页上领）");
                }
                if (args.length > 2) {
                    return error("配对码不能带空格，请只填一串码：/stockup bind <配对码>");
                }
                return new Parsed(Action.BIND, args[1].trim(), null);
            case "url":
                if (args.length < 2 || isBlank(args[1])) {
                    return error("用法：/stockup url <baseUrl>，例如 /stockup url http://你的域名:8787");
                }
                if (args.length > 2) {
                    return error("地址不能带空格：/stockup url <baseUrl>");
                }
                return new Parsed(Action.SET_URL, stripTrailingSlash(args[1].trim()), null);
            case "token":
                if (args.length < 2 || isBlank(args[1])) {
                    return error("用法：/stockup token <令牌>（找管理员要）");
                }
                if (args.length > 2) {
                    return error("令牌不能带空格：/stockup token <令牌>");
                }
                return new Parsed(Action.SET_TOKEN, args[1].trim(), null);
            default:
                return error("未知子命令：" + args[0] + "（可用：status / bind / url / token）");
        }
    }

    private static Parsed error(String message) {
        return new Parsed(Action.HELP, "", message);
    }

    // ---------------------------------------------------------------- 状态 / 帮助

    /**
     * {@code /stockup status} 的数据来源。
     *
     * @param progress 进度摘要（{@link HudModel#progressSummary()}；HUD 行里不显示 confirmed，
     *                 但在这里保留「网页已确认」信息，方便排查"为什么行尾有（网页待确认）"）
     * @param pairText 配对状态文案（1.2.0：只来自 handshake 的 bound，见 {@code ModSession#pairStatusText()}）
     */
    public record StatusView(String baseUrl, String baseUrlSource, boolean tokenConfigured, String tokenSource,
                             String playerUuid, String playerName, String lastHandshake, boolean bound,
                             String boundName, String configFile, String progress, String pairText) {
    }

    public static List<String> statusLines(StatusView view) {
        List<String> lines = new ArrayList<>();
        lines.add(PREFIX + "连接地址：" + view.baseUrl() + "（来源：" + view.baseUrlSource() + "）");
        lines.add(PREFIX + "桥接令牌：" + (view.tokenConfigured() ? "已配置（" + view.tokenSource() + "）" : "未配置")
                + "，配置文件：" + view.configFile());
        lines.add(PREFIX + "玩家：" + view.playerName() + "（" + view.playerUuid() + "）");
        lines.add(PREFIX + "上次握手：" + view.lastHandshake());
        lines.add(PREFIX + "配对状态：" + (view.pairText() == null || view.pairText().isBlank()
                ? (view.bound() ? "已配对" + (view.boundName() == null ? "" : "：" + view.boundName())
                : "未配对，用 /stockup bind <配对码> 绑定")
                : view.pairText()));
        lines.add(PREFIX + "进度：" + (view.progress() == null || view.progress().isBlank()
                ? "还没有任务" : view.progress()));
        return lines;
    }

    public static List<String> helpLines() {
        List<String> lines = new ArrayList<>();
        lines.add(PREFIX + "备货模组命令：");
        lines.add("  /stockup menu —— 打开「备货任务大图」（也能按 "
                + StockupKeysInfo.KeyAction.BOARD.defaultCombo().displayName() + "）");
        lines.add("  /stockup status —— 看连接地址、令牌、UUID、上次握手、配对状态");
        lines.add("  /stockup bind <配对码> —— 用网页上领的配对码绑定你的账号");
        lines.add("  /stockup url <baseUrl> —— 改网站地址并写回 config/stockup.json");
        lines.add("  /stockup token <令牌> —— 改桥接令牌并写回 config/stockup.json");
        lines.add("  快捷键：大图 " + StockupKeysInfo.KeyAction.BOARD.defaultCombo().displayName()
                + "，设置 " + StockupKeysInfo.KeyAction.SETTINGS.defaultCombo().displayName()
                + "，HUD " + StockupKeysInfo.KeyAction.HUD.defaultCombo().displayName()
                + "（可在 模组设置 里改）");
        return lines;
    }

    public static List<String> urlSavedLines(String baseUrl) {
        List<String> lines = new ArrayList<>();
        lines.add(PREFIX + "网站地址已改为 " + baseUrl + "，已写回 config/stockup.json");
        lines.add(PREFIX + "重新连接中…（下次心跳生效）");
        return lines;
    }

    public static List<String> tokenSavedLines(boolean blank) {
        List<String> lines = new ArrayList<>();
        lines.add(blank
                ? PREFIX + "桥接令牌已清空，已写回 config/stockup.json"
                : PREFIX + "桥接令牌已更新，已写回 config/stockup.json");
        lines.add(PREFIX + "重新连接中…（下次心跳生效）");
        return lines;
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String stripTrailingSlash(String s) {
        String out = s;
        while (out.endsWith("/")) {
            out = out.substring(0, out.length() - 1);
        }
        return out;
    }
}
