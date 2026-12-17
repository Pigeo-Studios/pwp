package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.map.MapGrid;
import com.pigeostudios.pwp.warfare.map.MapMarks;
import com.pigeostudios.pwp.warfare.match.SupportRequests;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketNotification;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;

/**
 * Очередь запросов поддержки у командира ({@link SupportRequests}): лидер отряда просит арту, разведку, сброс или
 * удар; командир отвечает на самый старый (плашка в {@code SideHud}); не ответил за 60 с — запрос гаснет. Запросы
 * хранятся в {@code MatchState.artRequests} (сохраняются с миром), перерывы отрядов — в памяти по часам матча без пауз
 * ({@code MatchPauseGuard.matchTicks}).
 */
public final class SupportRequestService {
    private SupportRequestService() {}

    /** «команда|отряд» → серверный тик, до которого отряд не просит снова. */
    private static final Map<String, Long> COOLDOWN = new ConcurrentHashMap<>();

    private static String key(String team, int squad) {
        return team + "|" + squad;
    }

    /** Лидер отряда просит поддержку в точке. */
    public static void request(ServerPlayer player, SupportRequests.Kind kind, int x, int z) {
        if (player.getTeam() == null || kind == null) return;
        if (!WarfareData.of(player).getBoolean(WarfareKeys.IS_SQUAD_LEADER) && !PwpPermissions.isAdmin(player)) {
            PlayerFeedback.deny(player, "pwpwarfare.msg.marker.artillery_sl_only");
            return;
        }
        ServerLevel level = player.serverLevel();
        WarfareWorldData data = WarfareWorldData.get(level);
        String team = player.getTeam().getName().toUpperCase();
        int squadId = WarfareData.of(player).getInt(WarfareKeys.SQUAD_ID);
        long now = com.pigeostudios.pwp.warfare.events.MatchPauseGuard.matchTicks(player.server);
        int cd = SupportRequests.cooldownSeconds(now, COOLDOWN.getOrDefault(key(team, squadId), 0L));
        if (cd > 0) {
            PlayerFeedback.deny(player, "pwpwarfare.msg.marker.artillery_wait", cd);
            return;
        }
        var requests = data.match.artRequests(team);
        var previous =
                requests.stream().filter(r -> r.squadId == squadId).findFirst().orElse(null);
        if (previous != null) {
            int wait = SupportRequests.repeatWaitSeconds(previous.timer);
            if (wait > 0) {
                PlayerFeedback.deny(player, "pwpwarfare.msg.marker.artillery_wait", wait);
                return;
            }
            requests.remove(previous);
            removeMarker(data, team, previous);
        }

        BlockPos pos = new BlockPos(x, 64, z);
        var request = new WarfareWorldData.ArtStrikeRequest(player.getScoreboardName(), pos);
        request.squadId = squadId;
        request.kind = kind;
        requests.add(request);
        var marker = new WarfareWorldData.MapMarker(
                pos, kind.markerType, team, GameClock.worldTicks(level) + MapMarks.Kind.ART_REQUEST.life);
        marker.squadId = squadId;
        data.markers.activeMarkers.add(marker);
        StaffLog.request(player, kind.name().toLowerCase(java.util.Locale.ROOT), pos);

        int cmdId = team.equals("BLUE") ? data.squadRegistry.blueCMDId : data.squadRegistry.redCMDId;
        Component msg = Component.translatable(
                        "pwpwarfare.msg.marker.support_requested",
                        Component.translatable(kind.langKey()),
                        MapGrid.kpKeypad(
                                x + 0.5,
                                z + 0.5,
                                data.match.mapCenterX,
                                data.match.mapCenterZ,
                                data.match.mapSizeBlocks))
                .withStyle(ChatFormatting.GOLD);
        for (ServerPlayer p : level.players()) {
            if (p.getTeam() == null || !p.getTeam().getName().equalsIgnoreCase(team)) continue;
            int pSq = WarfareData.of(p).getInt(WarfareKeys.SQUAD_ID);
            if (WarfareData.of(p).getBoolean(WarfareKeys.IS_SQUAD_LEADER) || pSq == cmdId && cmdId != -1) {
                p.sendSystemMessage(msg);
            }
        }
        data.setDirty();
        PacketHandler.sendToAllClients(level, data);
    }

    /** Ответ командира на самый старый запрос команды. */
    public static void answer(ServerPlayer player, boolean accept) {
        ServerLevel level = player.serverLevel();
        WarfareWorldData data = WarfareWorldData.get(level);
        String team = player.getTeam() != null ? player.getTeam().getName().toUpperCase() : "";
        int mySquadId = WarfareData.of(player).getInt(WarfareKeys.SQUAD_ID);
        boolean isSL = WarfareData.of(player).getBoolean(WarfareKeys.IS_SQUAD_LEADER);
        int teamCmdId = team.equals("BLUE") ? data.squadRegistry.blueCMDId : data.squadRegistry.redCMDId;
        if (mySquadId != teamCmdId || teamCmdId == -1 || !isSL) return;
        WarfareWorldData.ArtStrikeRequest request = data.match.artRequest(team);
        if (request == null) return;
        if (accept) {
            // та же способность командира с тем же кулдауном (арта — круг по умолчанию, CAS — заход от командира)
            String err = CommanderAbilities.use(
                    player, request.kind.ability, request.pos.getX(), request.pos.getZ(), Float.NaN);
            if (err != null) {
                // на кулдауне/не у ХАБа — запрос остаётся, командир ответит позже (или он погаснет)
                if (!err.isEmpty()) PlayerFeedback.deny(player, err);
                return;
            }
        }
        finish(
                level,
                data,
                team,
                request,
                accept ? SupportRequests.Outcome.ACCEPTED : SupportRequests.Outcome.REJECTED);
        data.match.artRequests(team).remove(request);
        data.setDirty();
        PacketHandler.sendToAllClients(level, data);
    }

    /** Раз в тик матча: запросы без ответа гаснут (отряду — «не ответил»). */
    public static void tick(ServerLevel level, WarfareWorldData data) {
        boolean changed = false;
        for (String team : new String[] {"BLUE", "RED"}) {
            for (Iterator<WarfareWorldData.ArtStrikeRequest> it =
                            data.match.artRequests(team).iterator();
                    it.hasNext(); ) {
                var request = it.next();
                if (--request.timer > 0) continue;
                it.remove();
                finish(level, data, team, request, SupportRequests.Outcome.EXPIRED);
                changed = true;
            }
        }
        if (changed) {
            data.setDirty();
            PacketHandler.sendToAllClients(level, data);
        }
    }

    /** Запрос кончился: метка снята, отряду — перерыв и тост с исходом. */
    private static void finish(
            ServerLevel level,
            WarfareWorldData data,
            String team,
            WarfareWorldData.ArtStrikeRequest request,
            SupportRequests.Outcome outcome) {
        removeMarker(data, team, request);
        MinecraftServer server = level.getServer();
        COOLDOWN.put(
                key(team, request.squadId),
                SupportRequests.cooldownUntil(com.pigeostudios.pwp.warfare.events.MatchPauseGuard.matchTicks(server)));
        var toast = new PacketNotification(
                SupportRequests.toastKey(outcome, request.kind),
                outcome == SupportRequests.Outcome.ACCEPTED ? (byte) 0 : (byte) 1);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.getTeam() == null || !p.getTeam().getName().equalsIgnoreCase(team)) continue;
            if (WarfareData.of(p).getInt(WarfareKeys.SQUAD_ID) != request.squadId) continue;
            PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p), toast);
        }
    }

    /**
     * Снять с карты метку именно этого запроса — по отряду заказчика (два отряда могли попросить в одну точку); метка
     * из старого мира без отряда — по точке.
     */
    public static void removeMarker(WarfareWorldData data, String team, WarfareWorldData.ArtStrikeRequest r) {
        data.markers.activeMarkers.removeIf(m -> SupportRequests.ofMarker(m.type) != null
                && m.team.equals(team)
                && (m.squadId >= 0 ? m.squadId == r.squadId : m.pos.equals(r.pos)));
    }

    /** Новый бой: перерывы отрядов сброшены. */
    public static void reset() {
        COOLDOWN.clear();
    }
}
