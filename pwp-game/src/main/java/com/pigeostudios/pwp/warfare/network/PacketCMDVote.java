package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.server.PacketThrottle;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.util.PlayerFeedback;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent.Context;

// Пакет голосования за кандидата в командиры
// Отправляется лидерами отрядов для голосования "за" или "против"
public class PacketCMDVote {
    private final boolean agree;

    public PacketCMDVote(boolean agree) {
        this.agree = agree;
    }

    public static void encode(PacketCMDVote msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.agree);
    }

    public static PacketCMDVote decode(FriendlyByteBuf buf) {
        return new PacketCMDVote(buf.readBoolean());
    }

    /** Голос рассылается всем — антиспам: пачка 4, дальше раз в секунду. */
    private static final PacketThrottle SPAM = new PacketThrottle(4, 1000);

    // Обрабатывает голос: проверяет, является ли игрок лидером отряда,
    // и записывает голос за или против кандидата в командиры
    public static void handle(PacketCMDVote msg, Supplier<Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player != null && player.getTeam() != null) {
                WarfareWorldData data = WarfareWorldData.get(player.serverLevel());
                String team = player.getTeam().getName().toUpperCase();
                boolean isBlue = team.equals("BLUE");
                if (!WarfareData.of(player).getBoolean(WarfareKeys.IS_SQUAD_LEADER)) {
                    PlayerFeedback.deny(player, "pwpwarfare.msg.cmd_vote.not_leader");
                    return;
                }
                boolean active = isBlue ? data.squadRegistry.blueCmdVoteActive : data.squadRegistry.redCmdVoteActive;
                if (!active) {
                    PlayerFeedback.deny(player, "pwpwarfare.msg.admin_cmd.no_vote");
                    return;
                }
                String candidate =
                        isBlue ? data.squadRegistry.blueCmdCandidateName : data.squadRegistry.redCmdCandidateName;
                if (player.getScoreboardName().equals(candidate)) {
                    PlayerFeedback.deny(player, "pwpwarfare.msg.cmd_vote.self");
                    return;
                }
                var votes = isBlue ? data.squadRegistry.blueCmdVotes : data.squadRegistry.redCmdVotes;
                // тот же голос — состояние не меняется, рассылать нечего
                if (Boolean.valueOf(msg.agree).equals(votes.get(player.getUUID()))) return;
                if (!SPAM.allow(player)) return;
                if (isBlue) {
                    data.squadRegistry.blueCmdVotes.put(player.getUUID(), msg.agree);
                } else {
                    data.squadRegistry.redCmdVotes.put(player.getUUID(), msg.agree);
                }
                data.setDirty();
                PacketHandler.sendToAllClients(player.serverLevel(), data);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
