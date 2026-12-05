package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent.Context;

// Пакет чата: общий (ALL), командный (TEAM) и отрядный (SQUAD)
// Позволяет игрокам общаться в различных каналах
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

    // Отправляет сообщение в соответствующий канал: mode 0-ALL, 1-TEAM, 2-SQUAD
    public static void processChat(ServerPlayer sender, String message, int mode) {
        // антиспам и фильтр мата — единая точка для всех каналов (этап 10c, pwp-core ChatGuard)
        message = com.pwp.coreserver.community.ChatGuard.filter(sender, message);
        if (message == null) return;
        com.pigeostudios.pwp.warfare.server.AfkTicker.touch(sender);
        String senderName = sender.getScoreboardName();
        // «[TAG] Ник» — тег клана в чате, как в Squad (кланы, docs/SOCIAL_PLAN.md)
        MutableComponent shownName = Component.empty()
                .withStyle(ChatFormatting.WHITE)
                .append(com.pwp.coreserver.social.ClanService.taggedName(sender.getUUID(), senderName))
                .append(": ");
        String senderTeam = sender.getTeam() != null ? sender.getTeam().getName() : "NEUTRAL";
        // без команды (лобби, только что зашёл) командного канала нет — пишем в общий, а не отказываем
        if (senderTeam.equals("NEUTRAL") && mode == 1) mode = 0;
        if (mode == 0) {
            MutableComponent formattedMessage = Component.translatable("pwpwarfare.chat.prefix.all")
                    .withStyle(ChatFormatting.LIGHT_PURPLE)
                    .append(shownName.copy())
                    .append(Component.literal(message).withStyle(ChatFormatting.LIGHT_PURPLE));
            // кто заблокировал отправителя (друзья, docs/SOCIAL_PLAN.md §6.2), его строк не видит
            for (ServerPlayer p : List.copyOf(sender.server.getPlayerList().getPlayers())) {
                if (!blocked(p, sender)) p.sendSystemMessage(formattedMessage);
            }
        } else if (mode == 1) {
            if (senderTeam.equals("NEUTRAL")) {
                sender.sendSystemMessage(
                        Component.translatable("pwpwarfare.chat.no_team").withStyle(ChatFormatting.RED));
                return;
            }

            MutableComponent formattedMessage = Component.translatable("pwpwarfare.chat.prefix.team")
                    .withStyle(ChatFormatting.BLUE)
                    .append(shownName.copy())
                    .append(Component.literal(message).withStyle(ChatFormatting.BLUE));

            for (ServerPlayer p : sender.server.getPlayerList().getPlayers()) {
                if (p.getTeam() != null && p.getTeam().getName().equalsIgnoreCase(senderTeam) && !blocked(p, sender)) {
                    p.sendSystemMessage(formattedMessage);
                }
            }
        } else if (mode == 2) {
            WarfareWorldData data =
                    WarfareWorldData.get(sender.serverLevel().getServer().overworld());
            WarfareWorldData.Squad playerSquad = null;

            for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
                if (s.members.contains(senderName)) {
                    playerSquad = s;
                    break;
                }
            }

            if (playerSquad == null) {
                sender.sendSystemMessage(
                        Component.translatable("pwpwarfare.chat.no_squad").withStyle(ChatFormatting.RED));
                return;
            }

            MutableComponent formattedMessage = Component.translatable("pwpwarfare.chat.prefix.squad")
                    .withStyle(ChatFormatting.GREEN)
                    .append(shownName.copy())
                    .append(Component.literal(message).withStyle(ChatFormatting.GREEN));

            for (String memberName : playerSquad.members) {
                ServerPlayer member = sender.server.getPlayerList().getPlayerByName(memberName);
                if (member != null && !blocked(member, sender)) {
                    member.sendSystemMessage(formattedMessage);
                }
            }
        }
    }

    private static boolean blocked(ServerPlayer reader, ServerPlayer sender) {
        return reader != sender && com.pwp.coreserver.social.FriendService.blocks(reader.getUUID(), sender.getUUID());
    }
}
