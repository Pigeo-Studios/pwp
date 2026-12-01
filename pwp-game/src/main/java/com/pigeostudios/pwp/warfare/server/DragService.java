package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.events.DownedHandler;
import com.pigeostudios.pwp.warfare.events.MatchPauseGuard;
import com.pigeostudios.pwp.warfare.match.DragRules;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.util.PlayerFeedback;
import com.pwp.api.bot.Bots;
import com.pwp.api.net.Net;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * Перетаскивание раненого (фича 6): старт — Shift + ПКМ по лежачему союзнику без аптечки в руке
 * ({@code DownedHandler.onReviveInteract} зовёт {@link #tryStart}); раз в тик раненый ставится в
 * {@link DragRules#HOLD_DISTANCE} перед тащащим, если там нет стены ({@code noCollision}); обрывы — {@link DragRules#step}.
 * Клиентам обоих — {@link State}: тащащему нельзя вперёд и вбок, раненый смотрит на тащащего. Стрелять тащащему нельзя
 * ({@code MainZoneFireGuard.isFireBlocked}). Намерение — штатный пакет взаимодействия, всё проверяет сервер.
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare", bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class DragService {
    private DragService() {}

    private static final class Drag {
        final UUID target;
        final float startYaw;
        float lastYaw;

        Drag(UUID target, float yaw) {
            this.target = target;
            this.startYaw = yaw;
            this.lastYaw = yaw;
        }
    }

    /** тащащий → перетаскивание; раненый → тащащий. */
    private static final Map<UUID, Drag> BY_DRAGGER = new HashMap<>();

    private static final Map<UUID, UUID> BY_TARGET = new HashMap<>();

    public static boolean isDragging(ServerPlayer p) {
        return p != null && BY_DRAGGER.containsKey(p.getUUID());
    }

    public static boolean isDragged(ServerPlayer p) {
        return p != null && BY_TARGET.containsKey(p.getUUID());
    }

    /** Shift + ПКМ по раненому без аптечки. true — взаимодействие обработано (начали или отказали с причиной). */
    public static boolean tryStart(ServerPlayer dragger, ServerPlayer target) {
        if (isDragging(dragger)) return true; // уже тащит — повторный клик ничего не меняет
        boolean ally = dragger.getTeam() != null
                && target.getTeam() != null
                && dragger.getTeam().isAlliedTo(target.getTeam());
        DragRules.Deny deny = DragRules.canStart(
                ally,
                WarfareData.of(target).getBoolean(WarfareKeys.IS_DOWNED),
                WarfareData.of(dragger).getBoolean(WarfareKeys.IS_DOWNED),
                dragger.isPassenger(),
                Math.sqrt(dragger.distanceToSqr(target)),
                isDragged(target),
                MatchPauseGuard.isFrozen(dragger));
        if (deny != null) {
            PlayerFeedback.deny(dragger, deny.key());
            return true;
        }
        BY_DRAGGER.put(dragger.getUUID(), new Drag(target.getUUID(), dragger.getYRot()));
        BY_TARGET.put(target.getUUID(), dragger.getUUID());
        // как в AAS-описании: канал подъёма раненого сбрасывается
        DownedHandler.cancelRevivesOf(target);
        sendState(dragger, State.DRAGGING, target.getId());
        sendState(target, State.DRAGGED, dragger.getId());
        PlayerFeedback.info(dragger, "pwpwarfare.drag.started");
        return true;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || BY_DRAGGER.isEmpty()) return;
        MinecraftServer server = e.getServer();
        List<UUID> stop = new ArrayList<>();
        Map<UUID, DragRules.Step> why = new HashMap<>();
        for (Map.Entry<UUID, Drag> en : BY_DRAGGER.entrySet()) {
            ServerPlayer dragger = server.getPlayerList().getPlayer(en.getKey());
            Drag d = en.getValue();
            ServerPlayer target = server.getPlayerList().getPlayer(d.target);
            boolean ok = dragger != null
                    && target != null
                    && dragger.isAlive()
                    && target.isAlive()
                    && !dragger.isSpectator()
                    && dragger.level() == target.level()
                    && WarfareData.of(target).getBoolean(WarfareKeys.IS_DOWNED)
                    && !WarfareData.of(dragger).getBoolean(WarfareKeys.IS_DOWNED)
                    && !dragger.isPassenger()
                    && !target.isPassenger()
                    && !MatchPauseGuard.isFrozen(dragger);
            float yaw = dragger != null ? dragger.getYRot() : d.lastYaw;
            double dist = ok ? Math.sqrt(dragger.distanceToSqr(target)) : 0;
            DragRules.Step step = DragRules.step(ok, ok && dragger.isShiftKeyDown(), d.lastYaw, yaw, d.startYaw, dist);
            d.lastYaw = yaw;
            if (step != DragRules.Step.KEEP) {
                stop.add(en.getKey());
                why.put(en.getKey(), step);
                continue;
            }
            follow(dragger, target);
        }
        for (UUID id : stop) end(server, id, why.get(id));
    }

    /**
     * Раненого — в точку перед тащащим, на высоте тащащего; стена там — остаётся, где был. Живой раненый идёт за тащащим
     * сам ({@code ClientDrag}, без телепорта каждый тик — иначе у него дёргается картинка); сервер ставит его телепортом,
     * только если отстал ({@link DragRules#needsCorrection}). Болванчика клиента нет — его двигает сервер каждый тик.
     */
    private static void follow(ServerPlayer dragger, ServerPlayer target) {
        double[] p = DragRules.holdPoint(dragger.getX(), dragger.getZ(), dragger.getYRot());
        double x = p[0], y = dragger.getY(), z = p[1];
        if (!Bots.isBot(target) && !DragRules.needsCorrection(x - target.getX(), y - target.getY(), z - target.getZ()))
            return;
        AABB box = target.getBoundingBox().move(x - target.getX(), y - target.getY(), z - target.getZ());
        if (!target.level().noCollision(target, box)) return;
        if (target.distanceToSqr(x, y, z) < 1.0E-4) return;
        // поворот раненого не трогаем (относительный) — экран не дёргается, повернёт его клиент
        target.connection.teleport(x, y, z, 0F, 0F, EnumSet.of(RelativeMovement.X_ROT, RelativeMovement.Y_ROT));
    }

    private static void end(MinecraftServer server, UUID draggerId, DragRules.Step why) {
        Drag d = BY_DRAGGER.remove(draggerId);
        if (d == null) return;
        BY_TARGET.remove(d.target);
        ServerPlayer dragger = server.getPlayerList().getPlayer(draggerId);
        ServerPlayer target = server.getPlayerList().getPlayer(d.target);
        if (dragger != null) {
            sendState(dragger, State.NONE, -1);
            if (why == DragRules.Step.TURNED) PlayerFeedback.info(dragger, "pwpwarfare.drag.stop.turned");
            else if (why == DragRules.Step.TOO_FAR) PlayerFeedback.info(dragger, "pwpwarfare.drag.stop.far");
        }
        if (target != null) sendState(target, State.NONE, -1);
    }

    /** Админ, выход, смерть: снять перетаскивание игрока в любой роли. */
    public static void forget(ServerPlayer p) {
        MinecraftServer server = p.server;
        if (BY_DRAGGER.containsKey(p.getUUID())) end(server, p.getUUID(), DragRules.Step.BROKEN);
        UUID dragger = BY_TARGET.get(p.getUUID());
        if (dragger != null) end(server, dragger, DragRules.Step.BROKEN);
    }

    // ===================================================== сеть

    /** Роль игрока для клиента (номер — {@code ordinal}, порядок не менять). */
    public enum State {
        NONE,
        DRAGGING,
        DRAGGED
    }

    /** S2C: «ты тащишь / тебя тащат / ничего», {@code other} — id сущности второго. */
    public record Packet(byte role, int other) implements Net.S2C {
        public static void encode(Packet m, FriendlyByteBuf b) {
            b.writeByte(m.role);
            b.writeVarInt(m.other + 1);
        }

        public static Packet decode(FriendlyByteBuf b) {
            return new Packet(b.readByte(), b.readVarInt() - 1);
        }

        @Override
        public void handleClient() {
            com.pigeostudios.pwp.warfare.client.ClientDrag.set(role, other);
        }
    }

    private static void sendState(ServerPlayer p, State s, int other) {
        if (p.connection == null) return;
        PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p), new Packet((byte) s.ordinal(), other));
    }

    public static int register(SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .s2c(Packet.class, Packet::encode, Packet::decode)
                .nextId();
    }
}
