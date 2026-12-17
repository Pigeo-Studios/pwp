package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.build.ShovelRules;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.events.MatchPauseGuard;
import com.pigeostudios.pwp.warfare.item.EntrenchingToolItem;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.net.Net;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;

/**
 * Установки, построенные лопатой (миномёт, ПТРК, РЭБ, мини-РЭБ, пулемёты): после постройки это сущности SBW/FPV, а
 * не блоки, и лопата их не разбирала. При постройке сущность помечается ({@link #tag}: вид, команда, цена); ЛКМ
 * лопатой по ней ({@link Dig}) — шаг разбора своей / подкопа вражеской, как у блоков ({@link ShovelRules#onAttack}).
 * Разобрал свою — половина цены возвращается в ближайший свой ФОБ.
 */
public final class Emplacements {
    private Emplacements() {}

    /** Тиков удержания ЛКМ на свою установку (враг — вдвое дольше, как у блоков). */
    static final int DISMANTLE_TICKS = 100;

    private static final double REACH_SQ = 5.5 * 5.5;

    private record Progress(long lastTick, int ticks) {}

    private static final Map<UUID, Progress> PROGRESS = new HashMap<>();
    private static final Map<UUID, Long> LAST_PLAYER_TICK = new HashMap<>();

    /** Пометить построенную установку: вид (для подписи), команда строителя и цена (для возврата при разборе). */
    public static void tag(Entity e, String team, String kind, int cost) {
        WarfareData d = WarfareData.of(e);
        d.putString(WarfareKeys.EMPLACEMENT, kind);
        d.putInt(WarfareKeys.EMPLACEMENT_COST, Math.max(0, cost));
        if (team != null && !team.isEmpty()) d.putString(WarfareKeys.VEHICLE_TEAM, team);
    }

    public static boolean is(Entity e) {
        return e != null && WarfareData.of(e).contains(WarfareKeys.EMPLACEMENT);
    }

    public record Dig(int entityId) implements Net.C2S {
        public static void encode(Dig m, FriendlyByteBuf b) {
            b.writeVarInt(m.entityId);
        }

        public static Dig decode(FriendlyByteBuf b) {
            return new Dig(b.readVarInt());
        }

        @Override
        public void handle(ServerPlayer sender) {
            dig(sender, entityId);
        }
    }

    static void dig(ServerPlayer p, int entityId) {
        if (!(p.getMainHandItem().getItem() instanceof EntrenchingToolItem)) return; // битый ввод — молча
        // мёртвый, раненый, наблюдатель не копает — молча, как PacketBuildRequest (меню у них закрыто)
        if (p.isSpectator() || p.isDeadOrDying() || com.pigeostudios.pwp.warfare.util.Downed.is(p)) return;
        if (MatchPauseGuard.isFrozen(p)) {
            PlayerFeedback.deny(p, "pwpwarfare.pause.denied");
            return;
        }
        ServerLevel level = p.serverLevel();
        Entity e = level.getEntity(entityId);
        if (!is(e) || !e.isAlive() || p.getEyePosition().distanceToSqr(e.position()) > REACH_SQ) return;
        long now = GameClock.serverTicks(p.server);
        prune(now);
        Long last = LAST_PLAYER_TICK.put(p.getUUID(), now);
        if (last != null && last == now) return;
        String team = p.getTeam() != null ? p.getTeam().getName() : "NEUTRAL";
        String owner = WarfareData.of(e).getString(WarfareKeys.VEHICLE_TEAM);
        boolean enemy = !owner.isEmpty() && !owner.equalsIgnoreCase(team) && !p.isCreative();
        if (ShovelRules.onAttack(true, enemy) == ShovelRules.Action.NONE) return;
        // экипаж внутри — не разбирать из-под него
        if (!e.getPassengers().isEmpty()) {
            PlayerFeedback.deny(p, "pwpwarfare.emplacement.occupied");
            return;
        }
        Progress pr = PROGRESS.get(e.getUUID());
        int ticks = pr == null || now - pr.lastTick() > 40 ? 0 : pr.ticks();
        ticks += p.isCreative() ? 25 : 1;
        int need = enemy ? DISMANTLE_TICKS * 2 : DISMANTLE_TICKS;
        PROGRESS.put(e.getUUID(), new Progress(now, ticks));
        if (now % 20 == 10)
            level.playSound(
                    null,
                    p.getX(),
                    p.getY(),
                    p.getZ(),
                    (net.minecraft.sounds.SoundEvent) com.pigeostudios.pwp.warfare.sound.ModSounds.SHOVEL_DIG.get(),
                    SoundSource.PLAYERS,
                    1.0F,
                    1.0F);
        int pct = Math.min(100, ticks * 100 / need);
        p.displayClientMessage(
                Component.translatable(
                        enemy ? "pwpwarfare.emplacement.digging" : "pwpwarfare.emplacement.dismantling", pct),
                true);
        if (ticks < need) return;
        PROGRESS.remove(e.getUUID());
        int refund = enemy ? 0 : WarfareData.of(e).getInt(WarfareKeys.EMPLACEMENT_COST) / 2;
        if (!enemy) com.pigeostudios.pwp.warfare.stats.BuildCredit.dismantledByOwnTeam(e);
        e.discard();
        if (refund > 0 && refundToFob(level, p, team, refund)) {
            PlayerFeedback.info(p, "pwpwarfare.emplacement.refunded", refund);
        } else {
            PlayerFeedback.info(p, enemy ? "pwpwarfare.emplacement.destroyed" : "pwpwarfare.emplacement.removed");
        }
    }

    /**
     * Убрать устаревшие записи (установка исчезла, игрок ушёл): прогресс старше 40 тиков и так считается с нуля, а
     * метка игрока нужна только в том же тике — без них поведение то же, карты не растут до рестарта.
     */
    private static void prune(long now) {
        PROGRESS.values().removeIf(pr -> now - pr.lastTick() > 40);
        LAST_PLAYER_TICK.values().removeIf(t -> now - t > 40);
    }

    /** Вернуть стройку в ближайший свой достроенный ФОБ в радиусе стройки; false — ФОБа рядом нет. */
    private static boolean refundToFob(ServerLevel level, ServerPlayer p, String team, int amount) {
        double r = WarfareConfig.HUB_BUILD_RADIUS.get();
        WarfareWorldData data = WarfareWorldData.get(level);
        for (WarfareWorldData.HubInfo h : data.structures.hubs) {
            if (!h.constructed || !h.team.equalsIgnoreCase(team)) continue;
            if (h.pos.distToCenterSqr(p.position()) > r * r) continue;
            if (level.getBlockEntity(h.pos) instanceof HubBlockEntity hub) {
                hub.addMaterials(amount);
                h.materials = hub.getMaterials();
                data.setDirty();
                return true;
            }
        }
        return false;
    }

    /** В самый конец канала warfare. */
    public static int register(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(Dig.class, Dig::encode, Dig::decode)
                .nextId();
    }
}
