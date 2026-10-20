package com.example.stockup.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import net.minecraft.client.gui.screens.Screen;

/**
 * ModMenu 可选集成（1.2.0）：在「模组」列表里点本模组的齿轮 → 打开设置界面。
 *
 * <p>**不硬依赖 ModMenu**：{@code fabric.mod.json} 里只在 {@code entrypoints.modmenu} 声明、
 * 并放进 {@code suggests}，所以没装 ModMenu 时这个类<b>根本不会被加载</b>，
 * 其它功能（HUD / 大图 / 快捷键 / 命令）完全照常。
 * 编译期依赖用 {@code compileOnly files('libs/modmenu-20.0.3.jar')}，不会打进我们的 jar。
 */
public class ModMenuIntegration implements ModMenuApi {

    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return (Screen parent) -> StockupClient.settingsScreenFor(parent);
    }
}
