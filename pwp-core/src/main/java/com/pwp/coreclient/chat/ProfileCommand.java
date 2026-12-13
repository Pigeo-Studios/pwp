package com.pwp.coreclient.chat;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.pwp.coreclient.social.SocialHubScreen;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Клик по нику в чате ({@link ClientChat#format}: {@code /pwpplayer <uuid> <ник>}) — профиль игрока с действиями.
 * Клиентская команда: на сервер ничего не уходит, профиль экран спросит сам ({@code playerProfile}).
 */
@Mod.EventBusSubscriber(
        modid = com.pwp.api.PwpCoreMod.MODID,
        value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ProfileCommand {
    private ProfileCommand() {}

    @SubscribeEvent
    public static void onRegister(RegisterClientCommandsEvent e) {
        e.getDispatcher()
                .register(Commands.literal("pwpplayer")
                        .then(Commands.argument("uuid", StringArgumentType.word())
                                .executes(c -> open(StringArgumentType.getString(c, "uuid"), ""))
                                .then(Commands.argument("nick", StringArgumentType.word())
                                        .executes(c -> open(
                                                StringArgumentType.getString(c, "uuid"),
                                                StringArgumentType.getString(c, "nick"))))));
    }

    static int open(String uuid, String nick) {
        try {
            UUID.fromString(uuid);
        } catch (IllegalArgumentException ex) {
            return 0; // заведомо битый ввод (не из строки чата)
        }
        Minecraft mc = Minecraft.getInstance();
        // следующим кадром: экран чата ещё дорабатывает клик
        mc.tell(() -> mc.setScreen(SocialHubScreen.profile(null, uuid, nick)));
        return 1;
    }
}
