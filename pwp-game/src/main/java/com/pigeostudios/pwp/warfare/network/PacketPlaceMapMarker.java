package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.match.ArtyRequests;
import com.pigeostudios.pwp.warfare.util.PlayerFeedback;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.time.GameClock;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent.Context;

// Пакет размещения маркера на карте
// Поддерживает типы: артиллерийский запрос, общий маркер и другие
public class PacketPlaceMapMarker {
    private final int x;
    private final int z;
    private final String type;

    public PacketPlaceMapMarker(int x, int z, String type) {
        this.x = x;
        this.z = z;
        this.type = type;
    }

    public static void encode(PacketPlaceMapMarker msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.x);
        buf.writeInt(msg.z);
        buf.writeUtf(msg.type);
    }

    public static PacketPlaceMapMarker decode(FriendlyByteBuf buf) {
        return new PacketPlaceMapMarker(buf.readInt(), buf.readInt(), buf.readUtf());
    }

    // Обрабатывает размещение маркера: проверяет права (для артиллерии),
    // добавляет маркер в мир и оповещает команду
    public static void handle(PacketPlaceMapMarker msg, Supplier<Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player != null && player.getTeam() != null) {
                ServerLevel level = player.serverLevel();
                WarfareWorldData data = WarfareWorldData.get(level);
                String team = player.getTeam().getName().toUpperCase();
                String pName = player.getScoreboardName();
                if (msg.type.equals("Artillery Request")) {
                    if (!WarfareData.of(player).getBoolean(WarfareKeys.IS_SQUAD_LEADER)
                            && !PwpPermissions.isAdmin(player)) {
                        PlayerFeedback.deny(player, "pwpwarfare.msg.marker.artillery_sl_only");
                        return;
                    }

                    int squadId = WarfareData.of(player).getInt(WarfareKeys.SQUAD_ID);
                    var requests = data.match.artRequests(team);
                    var previous = requests.stream()
                            .filter(r -> r.squadId == squadId)
                            .findFirst()
                            .orElse(null);
                    if (previous != null) {
                        int wait = ArtyRequests.repeatWaitSeconds(previous.timer);
                        if (wait > 0) {
                            PlayerFeedback.deny(player, "pwpwarfare.msg.marker.artillery_wait", wait);
                            return;
                        }
                        requests.remove(previous);
                        removeRequestMarker(data, team, previous.pos);
                    }

                    BlockPos strikePos = new BlockPos(msg.x, 64, msg.z);
                    var request = new WarfareWorldData.ArtStrikeRequest(pName, strikePos);
                    request.squadId = squadId;
                    requests.add(request);

                    data.markers.activeMarkers.add(new WarfareWorldData.MapMarker(
                            strikePos,
                            "Artillery Request",
                            team,
                            GameClock.worldTicks(level)
                                    + com.pigeostudios.pwp.warfare.map.MapMarks.Kind.ART_REQUEST.life));
                    int cmdId = team.equals("BLUE") ? data.squadRegistry.blueCMDId : data.squadRegistry.redCMDId;

                    for (ServerPlayer p : level.players()) {
                        if (p.getTeam() != null
                                && p.getTeam().getName().toUpperCase().equals(team)) {
                            int pSqId = WarfareData.of(p).getInt(WarfareKeys.SQUAD_ID);
                            if (WarfareData.of(p).getBoolean(WarfareKeys.IS_SQUAD_LEADER)
                                    || pSqId == cmdId && cmdId != -1) {
                                p.sendSystemMessage(Component.translatable(
                                                "pwpwarfare.msg.marker.artillery_requested",
                                                com.pigeostudios.pwp.warfare.map.MapGrid.kpKeypad(
                                                        msg.x + 0.5,
                                                        msg.z + 0.5,
                                                        data.match.mapCenterX,
                                                        data.match.mapCenterZ,
                                                        data.match.mapSizeBlocks))
                                        .withStyle(ChatFormatting.GOLD));
                            }
                        }
                    }

                    data.setDirty();
                    PacketHandler.sendToAllClients(level, data);
                }
                // прочие метки — MarkerManager (ПКМ на карте); здесь только запрос арты
            }
        });
        ctx.get().setPacketHandled(true);
    }

    /** Снять с карты метку именно этого запроса (у других отрядов — свои). */
    public static void removeRequestMarker(WarfareWorldData data, String team, BlockPos pos) {
        data.markers.activeMarkers.removeIf(
                m -> m.type.equals("Artillery Request") && m.team.equals(team) && m.pos.equals(pos));
    }
}
