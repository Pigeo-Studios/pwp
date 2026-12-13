package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.chat.ChatChannel;
import com.pwp.api.util.PlayerFeedback;
import com.pwp.coreserver.chat.ChatLines;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent.Context;

// Маршрут чата матча: общий (ALL), командный (TEAM) и отрядный (SQUAD). Сам пакет — старый путь (не шлётся
// клиентом с волны 3: строка ввода и чат меню K шлют ChatNet.Say), оставлен ради порядка регистрации канала.
public class PacketSquadChat {
    private final String message;
    private final int mode;

    public PacketSquadChat(String message, int mode) {
        this.message = message;
        this.mode = mode;
    }

    public static void encode(PacketSquadChat msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.message);
        buf.writeInt(msg.mode);
    }

    public static PacketSquadChat decode(FriendlyByteBuf buf) {
        return new PacketSquadChat(buf.readUtf(), buf.readInt());
    }

    public static void handle(PacketSquadChat msg, Supplier<Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer sender = ctx.get().getSender();
            if (sender != null) {
                processChat(sender, msg.message, msg.mode);
            }
        });
        ctx.get().setPacketHandled(true);
    }

    /** Строка ввода (Tab-канал, {@code ChatNet.Say}) → тот же маршрут. */
    public static void route(ServerPlayer sender, String message, ChatChannel channel) {
        processChat(sender, message, channel == ChatChannel.TEAM ? 1 : channel == ChatChannel.SQUAD ? 2 : 0);
    }

    /** Отряд отправителя (по нику) или null. */
    public static WarfareWorldData.Squad squadOf(ServerPlayer p) {
        WarfareWorldData data = WarfareWorldData.get(p.serverLevel().getServer().overworld());
        String name = p.getScoreboardName();
        for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
            if (s.members.contains(name)) return s;
        }
        return null;
    }

    // Отправляет сообщение в соответствующий канал: mode 0-ALL, 1-TEAM, 2-SQUAD. Кому — как раньше; строка —
    // структурой через ChatLines (pwp-core): клиент сам рисует аватарку, плашку канала, тег и ник цветом стороны.
    public static void processChat(ServerPlayer sender, String message, int mode) {
        // антиспам и фильтр мата — единая точка для всех каналов (этап 10c, pwp-core ChatGuard)
        message = com.pwp.coreserver.community.ChatGuard.filter(sender, message);
        if (message == null) return;
        com.pigeostudios.pwp.warfare.server.AfkTicker.touch(sender);
        String senderTeam = sender.getTeam() != null ? sender.getTeam().getName() : "NEUTRAL";
        // без команды (лобби, только что зашёл) командного канала нет — пишем в общий, а не отказываем
        if (senderTeam.equals("NEUTRAL") && mode == 1) mode = 0;
        if (mode == 0) {
            // кто заблокировал отправителя (друзья, docs/SOCIAL_PLAN.md §6.2), его строк не видит
            for (ServerPlayer p : List.copyOf(sender.server.getPlayerList().getPlayers())) {
                if (!blocked(p, sender)) ChatLines.send(p, ChatChannel.ALL, sender, message);
            }
        } else if (mode == 1) {
            for (ServerPlayer p : sender.server.getPlayerList().getPlayers()) {
                if (p.getTeam() != null && p.getTeam().getName().equalsIgnoreCase(senderTeam) && !blocked(p, sender)) {
                    ChatLines.send(p, ChatChannel.TEAM, sender, message);
                }
            }
        } else if (mode == 2) {
            WarfareWorldData.Squad playerSquad = squadOf(sender);
            if (playerSquad == null) {
                PlayerFeedback.deny(sender, "pwpwarfare.chat.no_squad");
                return;
            }
            for (String memberName : playerSquad.members) {
                ServerPlayer member = sender.server.getPlayerList().getPlayerByName(memberName);
                if (member != null && !blocked(member, sender)) {
                    ChatLines.send(member, ChatChannel.SQUAD, sender, message);
                }
            }
        }
    }

    private static boolean blocked(ServerPlayer reader, ServerPlayer sender) {
        return reader != sender && com.pwp.coreserver.social.FriendService.blocks(reader.getUUID(), sender.getUUID());
    }
}
