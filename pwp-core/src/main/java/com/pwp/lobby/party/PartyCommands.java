package com.pwp.lobby.party;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.pwp.api.social.PartyBook;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

/**
 * Фолбэк пати командами (основной путь — карточка «Пати» в «Меню PWP» и «Главная» лобби):
 * {@code /party create|invite <ник>|accept|decline|join <код>|leave|kick <ник>|lead <ник>|code|disband|split}.
 */
public final class PartyCommands {
    private PartyCommands() {}

    private interface Act {
        void run(ServerPlayer p);
    }

    private static int run(CommandSourceStack src, Act act)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        act.run(src.getPlayerOrException());
        return Command.SINGLE_SUCCESS;
    }

    /** uuid участника своей пати по нику (для kick/lead); нет — ник как есть (книга откажет «не в пати»). */
    private static String memberId(ServerPlayer p, String name) {
        PartyBook.Party party = PartyService.book().partyOf(p.getStringUUID());
        if (party != null) {
            for (PartyBook.Member m : party.members()) if (m.name.equalsIgnoreCase(name)) return m.id;
        }
        return name;
    }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("party")
                .then(Commands.literal("create").executes(c -> run(c.getSource(), PartyService::create)))
                .then(Commands.literal("invite")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .executes(c -> run(
                                        c.getSource(),
                                        p -> PartyService.invite(p, StringArgumentType.getString(c, "player"))))))
                .then(Commands.literal("accept").executes(c -> run(c.getSource(), p -> PartyService.answer(p, true))))
                .then(Commands.literal("decline").executes(c -> run(c.getSource(), p -> PartyService.answer(p, false))))
                .then(Commands.literal("join")
                        .then(Commands.argument("code", StringArgumentType.word())
                                .executes(c -> run(
                                        c.getSource(),
                                        p -> PartyService.joinByCode(p, StringArgumentType.getString(c, "code"))))))
                .then(Commands.literal("leave").executes(c -> run(c.getSource(), PartyService::leave)))
                .then(Commands.literal("kick")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .executes(c -> run(
                                        c.getSource(),
                                        p -> PartyService.kick(
                                                p, memberId(p, StringArgumentType.getString(c, "player")))))))
                .then(Commands.literal("lead")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .executes(c -> run(
                                        c.getSource(),
                                        p -> PartyService.promote(
                                                p, memberId(p, StringArgumentType.getString(c, "player")))))))
                .then(Commands.literal("code").executes(c -> run(c.getSource(), PartyService::newCode)))
                .then(Commands.literal("disband").executes(c -> run(c.getSource(), PartyService::disband)))
                .then(Commands.literal("split").executes(c -> run(c.getSource(), PartyService::split))));
    }
}
