package com.example.stockup.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 客户端连接配置（场景升级：网站要部署到服务器给几十个外网玩家用）。
 *
 * <p>配置文件 {@code <gameDir>/config/stockup.json}，首次启动自动创建：
 * <pre>
 * {
 *   "_comment": "…说明…",
 *   "baseUrl": "http://127.0.0.1:8787",
 *   "token": "",
 *   "playerName": ""
 * }
 * </pre>
 *
 * <p><b>读取优先级（逐字段独立回退）</b>：
 * <ol>
 *   <li>配置文件（非空值）</li>
 *   <li>环境变量 {@code STOCKUP_BASE_URL} / {@code STOCKUP_TOKEN}</li>
 *   <li>旧的本地 token 文件 {@link Contract#DEFAULT_TOKEN_FILE}（兼容保留）</li>
 *   <li>默认值（baseUrl 回落 {@code http://127.0.0.1:8787}；token 末位兜底为空串 → 用空 token 重试）</li>
 * </ol>
 * 注意：自动创建的模板里 baseUrl 写的是默认值（非空），所以按"配置文件优先"的规则它会盖过
 * {@code STOCKUP_BASE_URL}；想让环境变量生效就把文件里的 baseUrl 置空，或用 {@code /stockup url <地址>} 直接改。
 * token 模板默认是空串，所以环境变量/旧 token 文件能正常接管。
 */
public final class StockupConfig {

    private StockupConfig() {
    }

    public static final String FILE_NAME = "stockup.json";
    public static final String ENV_BASE_URL = "STOCKUP_BASE_URL";
    public static final String ENV_TOKEN = "STOCKUP_TOKEN";

    /** 配置来源（给 /stockup status 显示）。 */
    public static final String SOURCE_CONFIG_FILE = "配置文件";
    public static final String SOURCE_ENV = "环境变量";
    public static final String SOURCE_LEGACY_FILE = "本地 token 文件";
    public static final String SOURCE_DEFAULT = "默认值";
    public static final String SOURCE_NONE = "未配置";

    private static final String COMMENT = "备货模组连接配置：baseUrl=网站地址（外网玩家填服务器地址，"
            + "如 http://你的域名:8787）；token=管理员分发的桥接令牌；playerName=配对成功后自动记录。"
            + "改完保存即可，游戏内也能用 /stockup url <地址>、/stockup token <令牌> 修改。"
            + "baseUrl 留空则回退环境变量 STOCKUP_BASE_URL，再回退默认 http://127.0.0.1:8787。";

    /** 解析结果。 */
    public record Resolved(String baseUrl, String baseUrlSource, String token, String tokenSource,
                           String playerName, Path file, boolean fileExisted, boolean fileCorrupted,
                           boolean fileWritten, HudSettings hud, KeyBindings keys) {

        public boolean tokenConfigured() {
            return token != null && !token.isEmpty();
        }

        /** 按解析结果建客户端（所有端点都走这个 baseUrl）。 */
        public BridgeClient newClient() {
            return new BridgeClient(baseUrl, token);
        }

        public BridgeConfig toBridgeConfig() {
            return BridgeConfig.of(baseUrl, token);
        }

        /** 写回配置文件（baseUrl / token / playerName / hud / keys 一起写）。 */
        public boolean save() {
            return StockupConfig.save(file, baseUrl, token, playerName, hud, keys);
        }

        /** 改地址后写回。 */
        public Resolved withBaseUrl(String newBaseUrl) {
            return new Resolved(newBaseUrl, SOURCE_CONFIG_FILE, token, tokenSource, playerName, file,
                    fileExisted, fileCorrupted, false, hud, keys);
        }

        public Resolved withToken(String newToken) {
            return new Resolved(baseUrl, baseUrlSource, newToken, SOURCE_CONFIG_FILE, playerName, file,
                    fileExisted, fileCorrupted, false, hud, keys);
        }

        public Resolved withPlayerName(String newName) {
            return new Resolved(baseUrl, baseUrlSource, token, tokenSource, newName, file,
                    fileExisted, fileCorrupted, false, hud, keys);
        }

        /** 改 HUD 设置（设置界面每次改动都走这里 + save()）。 */
        public Resolved withHud(HudSettings newHud) {
            return new Resolved(baseUrl, baseUrlSource, token, tokenSource, playerName, file,
                    fileExisted, fileCorrupted, false, newHud == null ? HudSettings.defaults() : newHud, keys);
        }

        /** 改快捷键（1.2.0）。 */
        public Resolved withKeys(KeyBindings newKeys) {
            return new Resolved(baseUrl, baseUrlSource, token, tokenSource, playerName, file,
                    fileExisted, fileCorrupted, false, hud, newKeys == null ? KeyBindings.defaults() : newKeys);
        }

        public Resolved saved() {
            return new Resolved(baseUrl, baseUrlSource, token, tokenSource, playerName, file,
                    fileExisted, fileCorrupted, true, hud, keys);
        }

        public KeyBindings keysOrDefault() {
            return keys == null ? KeyBindings.defaults() : keys;
        }

        public HudSettings hudOrDefault() {
            return hud == null ? HudSettings.defaults() : hud;
        }
    }

    /** {@code <gameDir>/config/stockup.json}。 */
    public static Path defaultFile(Path gameDir, String configDirName) {
        return gameDir.resolve(configDirName).resolve(FILE_NAME);
    }

    /** 直接给定连接参数（测试/一次性用），不落盘；HUD 设置取默认。 */
    public static Resolved of(String baseUrl, String token) {
        return of(baseUrl, token, HudSettings.defaults());
    }

    public static Resolved of(String baseUrl, String token, HudSettings hud) {
        String base = baseUrl == null || baseUrl.isBlank() ? Contract.DEFAULT_BASE_URL : baseUrl.trim();
        String tok = token == null ? "" : token.trim();
        return new Resolved(base, tok.isEmpty() ? SOURCE_DEFAULT : SOURCE_CONFIG_FILE, tok,
                tok.isEmpty() ? SOURCE_NONE : SOURCE_CONFIG_FILE, "", null, true, false, false,
                hud == null ? HudSettings.defaults() : hud, KeyBindings.defaults());
    }

    /** 默认加载：配置文件 + 系统环境变量 + 旧 token 文件。 */
    public static Resolved loadDefault(Path configFile) {
        return load(configFile, System.getenv(), Path.of(Contract.DEFAULT_TOKEN_FILE));
    }

    /**
     * 按优先级解析配置；配置文件不存在时**自动创建**模板。
     *
     * @param configFile      {@code config/stockup.json}，可为 null
     * @param env             环境变量表（测试可注入）
     * @param legacyTokenFile 旧的本地 token 文件，可为 null
     */
    public static Resolved load(Path configFile, Map<String, String> env, Path legacyTokenFile) {
        Map<String, String> fileValues = new LinkedHashMap<>();
        HudSettings hud = HudSettings.defaults();
        KeyBindings keys = KeyBindings.defaults();
        boolean existed = false;
        boolean corrupted = false;
        if (configFile != null && Files.isRegularFile(configFile)) {
            existed = true;
            try {
                Map<String, Object> json = Json.parseObject(Files.readString(configFile, StandardCharsets.UTF_8));
                putIfPresent(fileValues, "baseUrl", Json.strOrNull(json, "baseUrl"));
                putIfPresent(fileValues, "token", Json.strOrNull(json, "token"));
                putIfPresent(fileValues, "playerName", Json.strOrNull(json, "playerName"));
                // 旧配置没有 hud / keys 字段 → 用默认值补（不算损坏）；多出/缺少子字段也容错
                Object rawHud = json.get("hud");
                if (rawHud instanceof Map<?, ?>) {
                    hud = HudSettings.fromJson(Json.asObject(rawHud));
                }
                Object rawKeys = json.get("keys");
                if (rawKeys instanceof Map<?, ?>) {
                    keys = KeyBindings.fromJson(Json.asObject(rawKeys));
                }
            } catch (IOException | RuntimeException e) {
                // 损坏的 JSON：不崩，整份文件当没读到，继续走环境变量/默认值
                fileValues.clear();
                hud = HudSettings.defaults();
                keys = KeyBindings.defaults();
                corrupted = true;
            }
        }

        Map<String, String> environment = env == null ? Map.of() : env;

        String baseUrl = blankToNull(fileValues.get("baseUrl"));
        String baseUrlSource = SOURCE_CONFIG_FILE;
        if (baseUrl == null) {
            baseUrl = blankToNull(environment.get(ENV_BASE_URL));
            baseUrlSource = SOURCE_ENV;
        }
        if (baseUrl == null) {
            baseUrl = Contract.DEFAULT_BASE_URL;
            baseUrlSource = SOURCE_DEFAULT;
        }

        String token = blankToNull(fileValues.get("token"));
        String tokenSource = SOURCE_CONFIG_FILE;
        if (token == null) {
            token = blankToNull(environment.get(ENV_TOKEN));
            tokenSource = SOURCE_ENV;
        }
        if (token == null && legacyTokenFile != null && Files.isRegularFile(legacyTokenFile)) {
            try {
                token = blankToNull(Files.readString(legacyTokenFile, StandardCharsets.UTF_8));
                if (token != null) {
                    tokenSource = SOURCE_LEGACY_FILE;
                }
            } catch (IOException | RuntimeException ignored) {
                token = null;
            }
        }
        if (token == null) {
            token = "";
            tokenSource = SOURCE_NONE;
        }

        String playerName = fileValues.getOrDefault("playerName", "");
        boolean written = false;
        if (configFile != null && !existed) {
            // 首次启动自动创建（若环境变量已给出值就写进模板，省得玩家再手改）
            String seedBase = blankToNull(environment.get(ENV_BASE_URL));
            written = save(configFile, seedBase == null ? Contract.DEFAULT_BASE_URL : seedBase,
                    tokenSource.equals(SOURCE_ENV) ? token : "", "", hud, keys);
        }

        return new Resolved(baseUrl, baseUrlSource, token, tokenSource, playerName, configFile, existed,
                corrupted, written, hud, keys);
    }

    /** 写配置文件（父目录自动建）。HUD 设置/快捷键取默认值。 */
    public static boolean save(Path configFile, String baseUrl, String token, String playerName) {
        return save(configFile, baseUrl, token, playerName, HudSettings.defaults(), KeyBindings.defaults());
    }

    /** 写配置文件（父目录自动建），HUD 设置写进 {@code "hud"}、快捷键写进 {@code "keys"}。 */
    public static boolean save(Path configFile, String baseUrl, String token, String playerName,
                               HudSettings hud) {
        return save(configFile, baseUrl, token, playerName, hud, KeyBindings.defaults());
    }

    public static boolean save(Path configFile, String baseUrl, String token, String playerName,
                               HudSettings hud, KeyBindings keys) {
        if (configFile == null) {
            return false;
        }
        try {
            Path parent = configFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Map<String, Object> json = new LinkedHashMap<>();
            json.put("_comment", COMMENT);
            json.put("baseUrl", baseUrl == null ? "" : baseUrl);
            json.put("token", token == null ? "" : token);
            json.put("playerName", playerName == null ? "" : playerName);
            json.put("hud", (hud == null ? HudSettings.defaults() : hud).toJson());
            json.put("keys", (keys == null ? KeyBindings.defaults() : keys).toJson());
            Files.writeString(configFile, Json.write(json) + System.lineSeparator(), StandardCharsets.UTF_8);
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** 首次启动创建的模板内容（文档/测试用）。 */
    public static String templateJson() {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("_comment", COMMENT);
        json.put("baseUrl", Contract.DEFAULT_BASE_URL);
        json.put("token", "");
        json.put("playerName", "");
        json.put("hud", HudSettings.defaults().toJson());
        json.put("keys", KeyBindings.defaults().toJson());
        return Json.write(json);
    }

    public static String comment() {
        return COMMENT;
    }

    private static void putIfPresent(Map<String, String> target, String key, String value) {
        if (value != null) {
            target.put(key, value.trim());
        }
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
