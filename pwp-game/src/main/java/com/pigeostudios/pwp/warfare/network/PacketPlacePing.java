package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.map.RayChunks;
import com.pigeostudios.pwp.warfare.server.MarkerManager;
import com.pigeostudios.pwp.warfare.server.PacketThrottle;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ClipContext.Block;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent.Context;

// Пакет размещения пинга отряда (обычный или маркер перемещения)
// Отправляется лидерами отделений для указания целей
public class PacketPlacePing {
    private final boolean isMoveMarker;

    public PacketPlacePing(boolean isMoveMarker) {
        this.isMoveMarker = isMoveMarker;
    }

    public static void encode(PacketPlacePing msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.isMoveMarker);
    }

    public static PacketPlacePing decode(FriendlyByteBuf buf) {
        return new PacketPlacePing(buf.readBoolean());
    }

    /** Пинг рассылает отряды всем игрокам: пачка 5, дальше один за 0,3 с. */
    private static final PacketThrottle SPAM = new PacketThrottle(5, 300);

    /** Когда боец последний раз ставил «Наблюдать» (тики мира); в памяти, вышедшего забывает {@link #forget}. */
    private static final java.util.Map<java.util.UUID, Long> OBSERVE_AT =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** Игрок вышел с сервера — забыть его метку «Наблюдать». */
    public static void forget(java.util.UUID player) {
        OBSERVE_AT.remove(player);
    }

    private static boolean observe(ServerPlayer player, WarfareWorldData.Squad s, BlockPos target, long time) {
        Long last = OBSERVE_AT.get(player.getUUID());
        long wait = com.pigeostudios.pwp.warfare.map.MapMarks.observeWait(time, last == null ? -1 : last);
        if (wait > 0) {
            com.pwp.api.util.PlayerFeedback.deny(player, "pwpwarfare.msg.observe.cooldown", (wait + 19) / 20);
            return false;
        }
        boolean alive = s.pingPos != null && time < s.pingExpiry;
        if (!com.pigeostudios.pwp.warfare.map.MapMarks.observeReplaces(alive, s.pingByMember)) {
            com.pwp.api.util.PlayerFeedback.deny(player, "pwpwarfare.msg.observe.leader_ping");
            return false;
        }
        OBSERVE_AT.put(player.getUUID(), time);
        s.pingPos = target;
        s.pingExpiry = time + com.pigeostudios.pwp.warfare.map.MapMarks.Kind.PING.life;
        s.pingByMember = true;
        return true;
    }

    // Выполняет рейкаст и устанавливает пинг или маркер перемещения отряда
    public static void handle(PacketPlacePing msg, Supplier<Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player != null) {
                // мёртвый, раненый, наблюдатель, пауза — пинг не ставят (как метки, MarkerManager)
                String deny = MarkerManager.stateDenyKey(player);
                if (deny != null) {
                    com.pwp.api.util.PlayerFeedback.deny(player, deny);
                    return;
                }
                // пинг рассылает отряды всем — антиспам
                if (!SPAM.allow(player)) return;
                WarfareWorldData data = WarfareWorldData.get(player.serverLevel());
                String pName = player.getScoreboardName();
                Vec3 eyePos = player.getEyePosition();
                Vec3 reachVec = eyePos.add(player.getLookAngle().scale(300.0));
                // луч не уходит в незагруженные чанки: серверный clip грузил бы их синхронно (RayChunks)
                ServerLevel level = player.serverLevel();
                double frac = RayChunks.loadedFraction(
                        eyePos.x, eyePos.z, reachVec.x, reachVec.z, (cx, cz) -> level.hasChunk(cx, cz));
                if (frac < 1) {
                    if (frac <= 0) return;
                    reachVec = eyePos.add(reachVec.subtract(eyePos).scale(Math.max(0, frac - 0.5 / 300.0)));
                }
                BlockHitResult hit =
                        player.level().clip(new ClipContext(eyePos, reachVec, Block.COLLIDER, Fluid.NONE, player));
                if (hit.getType() == Type.BLOCK) {
                    BlockPos target = hit.getBlockPos().relative(hit.getDirection());

                    for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
                        if (s.members.contains(pName)) {
                            long time = GameClock.worldTicks(player.level());
                            if (s.leader.equals(pName)) {
                                if (msg.isMoveMarker) {
                                    s.marker = new WarfareWorldData.SquadMarker(
                                            target.getX(), target.getY(), target.getZ(), 0, time + 12000L, true);
                                } else {
                                    s.pingPos = target;
                                    s.pingExpiry = time + com.pigeostudios.pwp.warfare.map.MapMarks.Kind.PING.life;
                                    s.pingByMember = false;
                                }
                            } else if (s.bravoLeader.equals(pName)) {
                                if (msg.isMoveMarker) {
                                    s.bravoMarker = new WarfareWorldData.SquadMarker(
                                            target.getX(), target.getY(), target.getZ(), 0, time + 12000L, true);
                                } else {
                                    s.bravoPingPos = target;
                                    s.bravoPingExpiry = time + com.pigeostudios.pwp.warfare.map.MapMarks.Kind.PING.life;
                                }
                            } else {
                                if (!s.charlieLeader.equals(pName)) {
                                    // «Наблюдать»: рядовой боец — в общий пинг отряда (MapMarks.observe*)
                                    if (msg.isMoveMarker || !observe(player, s, target, time)) break;
                                    data.setDirty();
                                    PacketHandler.syncSquadsAll(data.squadRegistry.squads);
                                    break;
                                }

                                if (msg.isMoveMarker) {
                                    s.charlieMarker = new WarfareWorldData.SquadMarker(
                                            target.getX(), target.getY(), target.getZ(), 0, time + 12000L, true);
                                } else {
                                    s.charliePingPos = target;
                                    s.charliePingExpiry =
                                            time + com.pigeostudios.pwp.warfare.map.MapMarks.Kind.PING.life;
                                }
                            }

                            data.setDirty();
                            PacketHandler.syncSquadsAll(data.squadRegistry.squads);
                            break;
                        }
                    }
                }
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
