package com.example.stockup.client;

import com.example.stockup.core.StockupCommand;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code /stockup} 客户端命令注册（薄壳）：只做 brigadier 注册与聊天栏回显，
 * 参数解析、错误提示、状态文本全在纯 Java 的 {@link StockupCommand} 里。
 */
public final class StockupCommands {

    private StockupCommands() {
    }

    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommands.literal(StockupCommand.ROOT)
                        .executes(ctx -> run())
                        .then(ClientCommands.literal("help").executes(ctx -> run("help")))
                        .then(ClientCommands.literal("menu").executes(ctx -> run("menu")))
                        .then(ClientCommands.literal("status").executes(ctx -> run("status")))
                        .then(ClientCommands.literal("bind")
                                .executes(ctx -> run("bind"))
                                .then(ClientCommands.argument("code", StringArgumentType.greedyString())
                                        .executes(ctx -> runWithArgument("bind", StringArgumentType.getString(ctx, "code")))))
                        .then(ClientCommands.literal("url")
                                .executes(ctx -> run("url"))
                                .then(ClientCommands.argument("baseUrl", StringArgumentType.greedyString())
                                        .executes(ctx -> runWithArgument("url", StringArgumentType.getString(ctx, "baseUrl")))))
                        .then(ClientCommands.literal("token")
                                .executes(ctx -> run("token"))
                                .then(ClientCommands.argument("token", StringArgumentType.greedyString())
                                        .executes(ctx -> runWithArgument("token", StringArgumentType.getString(ctx, "token")))))));
    }

    /** greedyString 会把 "a b" 整串给过来；按空白拆开，交给核心层判"多参"。 */
    private static int runWithArgument(String sub, String rawArgument) {
        List<String> parts = new ArrayList<>();
        parts.add(sub);
        for (String part : rawArgument.trim().split("\\s+")) {
            if (!part.isEmpty()) {
                parts.add(part);
            }
        }
        return run(parts.toArray(new String[0]));
    }

    private static int run(String... args) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return 0;
        }
        StockupCommand.Parsed parsed = StockupCommand.parse(args);
        if (parsed.isError()) {
            feedback(mc, parsed.error());
            return 0;
        }
        switch (parsed.action()) {
            case HELP -> {
                for (String line : StockupCommand.helpLines()) {
                    feedback(mc, line);
                }
                return 1;
            }
            case STATUS -> {
                for (String line : StockupCommand.statusLines(StockupClient.statusView())) {
                    feedback(mc, line);
                }
                return 1;
            }
            case BIND -> {
                StockupClient.bind(parsed.argument());
                return 1;
            }
            case SET_URL -> {
                for (String line : StockupClient.setBaseUrl(parsed.argument())) {
                    feedback(mc, line);
                }
                return 1;
            }
            case SET_TOKEN -> {
                for (String line : StockupClient.setToken(parsed.argument())) {
                    feedback(mc, line);
                }
                return 1;
            }
            case MENU -> {
                StockupClient.openBoard();
                return 1;
            }
            default -> {
                return 0;
            }
        }
    }

    private static void feedback(Minecraft mc, String text) {
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(text));
        }
    }
}
