package com.example.stockup.core;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 三个快捷键的组合键绑定（1.2.0），存进 {@code config/stockup.json} 的 {@code keys} 段：
 * <pre>
 * "keys": { "openBoard": "ctrl+f7", "openSettings": "ctrl+f9", "toggleHud": "ctrl+f10" }
 * </pre>
 *
 * <p>容错：整段缺失 → 全用默认；某一行缺失/写坏（{@code "ctrl+"}、{@code "abc+"} 之类）→ 只那一行回默认。
 * 这样旧配置（没有 {@code keys}）不会被当成损坏文件。
 */
public record KeyBindings(KeyCombo openBoard, KeyCombo openSettings, KeyCombo toggleHud) {

    public KeyBindings {
        openBoard = openBoard != null && openBoard.isValid()
                ? openBoard : StockupKeysInfo.KeyAction.BOARD.defaultCombo();
        openSettings = openSettings != null && openSettings.isValid()
                ? openSettings : StockupKeysInfo.KeyAction.SETTINGS.defaultCombo();
        toggleHud = toggleHud != null && toggleHud.isValid()
                ? toggleHud : StockupKeysInfo.KeyAction.HUD.defaultCombo();
    }

    public static KeyBindings defaults() {
        return new KeyBindings(StockupKeysInfo.KeyAction.BOARD.defaultCombo(),
                StockupKeysInfo.KeyAction.SETTINGS.defaultCombo(),
                StockupKeysInfo.KeyAction.HUD.defaultCombo());
    }

    /** 按动作取（{@link StockupKeysInfo.KeyAction}）。 */
    public KeyCombo of(StockupKeysInfo.KeyAction action) {
        return switch (action) {
            case BOARD -> openBoard;
            case SETTINGS -> openSettings;
            case HUD -> toggleHud;
        };
    }

    /** 换掉某一个动作的组合键。 */
    public KeyBindings with(StockupKeysInfo.KeyAction action, KeyCombo combo) {
        return switch (action) {
            case BOARD -> new KeyBindings(combo, openSettings, toggleHud);
            case SETTINGS -> new KeyBindings(openBoard, combo, toggleHud);
            case HUD -> new KeyBindings(openBoard, openSettings, combo);
        };
    }

    public Map<String, Object> toJson() {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put(StockupKeysInfo.KeyAction.BOARD.jsonKey(), openBoard.format());
        json.put(StockupKeysInfo.KeyAction.SETTINGS.jsonKey(), openSettings.format());
        json.put(StockupKeysInfo.KeyAction.HUD.jsonKey(), toggleHud.format());
        return json;
    }

    /** 宽容读取：缺段/缺行/非法值各自回默认。 */
    public static KeyBindings fromJson(Map<String, Object> json) {
        if (json == null || json.isEmpty()) {
            return defaults();
        }
        KeyBindings base = defaults();
        KeyCombo board = parseOr(Json.strOrNull(json, StockupKeysInfo.KeyAction.BOARD.jsonKey()), base.openBoard());
        KeyCombo settings = parseOr(Json.strOrNull(json, StockupKeysInfo.KeyAction.SETTINGS.jsonKey()),
                base.openSettings());
        KeyCombo hud = parseOr(Json.strOrNull(json, StockupKeysInfo.KeyAction.HUD.jsonKey()), base.toggleHud());
        return new KeyBindings(board, settings, hud);
    }

    private static KeyCombo parseOr(String text, KeyCombo fallback) {
        KeyCombo parsed = KeyCombo.parse(text);
        return parsed == null ? fallback : parsed;
    }

    /** 界面上三行要显示的组合键。 */
    public Map<String, String> displayNames() {
        Map<String, String> out = new LinkedHashMap<>();
        out.put(StockupKeysInfo.KeyAction.BOARD.label(), openBoard.displayName());
        out.put(StockupKeysInfo.KeyAction.SETTINGS.label(), openSettings.displayName());
        out.put(StockupKeysInfo.KeyAction.HUD.label(), toggleHud.displayName());
        return out;
    }
}
