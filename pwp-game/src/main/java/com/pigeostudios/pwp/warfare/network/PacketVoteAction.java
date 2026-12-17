package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.server.PacketThrottle;
import com.pigeostudios.pwp.warfare.util.Teams;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.util.PlayerFeedback;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent.Context;

// Пакет голосования (за/против) при общих голосованиях
// Используется для механик демократического принятия решений
public class PacketVoteAction {
    private final boolean agree;

    public PacketVoteAction(boolean agree) {
        this.agree = agree;
    }

    public static void encode(PacketVoteAction msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.agree);
    }

    public static PacketVoteAction decode(FriendlyByteBuf buf) {
        return new PacketVoteAction(buf.readBoolean());
    }

    /** Голос рассылается всем — антиспам: пачка 4, дальше раз в секунду. */
    private static final PacketThrottle SPAM = new PacketThrottle(4, 1000);

    // Записывает голос игрока и синхронизирует данные с клиентами
    public static void handle(PacketVoteAction msg, Supplier<Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player != null && player.getTeam() != null) {
                WarfareWorldData data = WarfareWorldData.get(player.serverLevel());
                if (!data.match.voteActive) {
                    PlayerFeedback.deny(player, "pwpwarfare.msg.admin_cmd.no_vote");
                    return;
                }
                // голосуют только участники матча (BLUE/RED): прочие команды подсчёт и так не видит
                if (Teams.of(player).isEmpty() || player.isSpectator()) {
                    PlayerFeedback.deny(player, "pwpwarfare.msg.marker.no_team");
                    return;
                }
                // тот же голос — состояние не меняется, рассылать нечего
                if (Boolean.valueOf(msg.agree).equals(data.match.votes.get(player.getUUID()))) return;
                if (!SPAM.allow(player)) return;
                data.match.votes.put(player.getUUID(), msg.agree);
                data.setDirty();
                PacketHandler.sendToAllClients(player.serverLevel(), data);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
