package com.pwp.coreserver.social;

import com.google.gson.JsonObject;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

/**
 * Фолбэк кланов в чате (главное — карточка «Клан» в «Меню PWP»): {@code /clan create <тег> <имя>},
 * {@code /clan invite <ник>}, {@code /clan apply <тег>}, {@code /clan leave}, {@code /cc <текст>} — чат клана.
 */
public final class ClanCommands {
    private ClanCommands() {}

    private static int act(CommandSourceStack src, String action, JsonObject body) throws CommandSyntaxException {
        ServerPlayer p = src.getPlayerOrException();
        ClanService.action(p, action, body);
        return Command.SINGLE_SUCCESS;
    }

    private static JsonObject obj(String... kv) {
        JsonObject o = new JsonObject();
        for (int i = 0; i + 1 < kv.length; i += 2) o.addProperty(kv[i], kv[i + 1]);
        return o;
    }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("clan")
                .then(Commands.literal("create")
                        .then(Commands.argument("tag", StringArgumentType.word())
                                .then(Commands.argument("name", StringArgumentType.greedyString())
                                        .executes(c -> act(
                                                c.getSource(),
                                                "create",
                                                obj(
                                                        "tag", StringArgumentType.getString(c, "tag"),
                                                        "name", StringArgumentType.getString(c, "name")))))))
                .then(Commands.literal("invite")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .executes(c -> act(
                                        c.getSource(),
                                        "invite",
                                        obj("target", StringArgumentType.getString(c, "player"))))))
                .then(Commands.literal("apply")
                        .then(Commands.argument("tag", StringArgumentType.word())
                                .executes(c -> act(
                                        c.getSource(), "apply", obj("tag", StringArgumentType.getString(c, "tag"))))))
                .then(Commands.literal("leave").executes(c -> act(c.getSource(), "leave", new JsonObject()))));
        d.register(Commands.literal("cc")
                .then(Commands.argument("text", StringArgumentType.greedyString())
                        .executes(c -> {
                            ClanService.chat(
                                    c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "text"));
                            return Command.SINGLE_SUCCESS;
                        })));
    }
}
