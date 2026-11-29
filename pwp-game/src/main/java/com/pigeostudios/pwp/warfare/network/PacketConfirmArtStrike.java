package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent.Context;

// Пакет подтверждения или отклонения артиллерийского удара командиром
// Отправляется командиром в ответ на запрос артиллерии
public class PacketConfirmArtStrike {
    private final boolean accept;

    public PacketConfirmArtStrike(boolean accept) {
        this.accept = accept;
    }

    public static void encode(PacketConfirmArtStrike msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.accept);
    }

    public static PacketConfirmArtStrike decode(FriendlyByteBuf buf) {
        return new PacketConfirmArtStrike(buf.readBoolean());
    }

    // Обрабатывает решение командира: при подтверждении создаёт активный
    // артиллерийский удар в указанной позиции и оповещает всех игроков
    public static void handle(PacketConfirmArtStrike msg, Supplier<Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player != null) {
                ServerLevel level = player.serverLevel();
                WarfareWorldData data = WarfareWorldData.get(level);
                String team =
                        player.getTeam() != null ? player.getTeam().getName().toUpperCase() : "";
                int mySquadId = WarfareData.of(player).getInt(WarfareKeys.SQUAD_ID);
                boolean isSL = WarfareData.of(player).getBoolean(WarfareKeys.IS_SQUAD_LEADER);
                int teamCmdId = team.equals("BLUE") ? data.squadRegistry.blueCMDId : data.squadRegistry.redCMDId;
                if (mySquadId == teamCmdId && teamCmdId != -1 && isSL) {
                    WarfareWorldData.ArtStrikeRequest request =
                            team.equals("BLUE") ? data.match.blueArtRequest : data.match.redArtRequest;
                    if (request != null) {
                        if (msg.accept) {
                            // одна точка: способность командира «Артналёт» (кулдаун, сообщение команде)
                            String err = com.pigeostudios.pwp.warfare.server.CommanderAbilities.use(
                                    player,
                                    com.pigeostudios.pwp.warfare.match.CommanderRules.Ability.ARTILLERY,
                                    request.pos.getX(),
                                    request.pos.getZ(),
                                    Float.NaN);
                            if (err != null) {
                                // на кулдауне/далеко — запрос остаётся, командир ответит позже
                                if (!err.isEmpty()) com.pigeostudios.pwp.warfare.util.PlayerFeedback.deny(player, err);
                                return;
                            }
                        }

                        if (team.equals("BLUE")) {
                            data.match.blueArtRequest = null;
                        } else {
                            data.match.redArtRequest = null;
                        }

                        data.markers.activeMarkers.removeIf(
                                m -> m.type.equals("Artillery Request") && m.team.equals(team));
                        data.setDirty();
                        PacketHandler.sendToAllClients(level, data);
                    }
                }
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
