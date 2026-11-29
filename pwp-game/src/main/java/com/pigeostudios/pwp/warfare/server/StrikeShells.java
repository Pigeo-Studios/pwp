package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.match.StrikeArc;
import com.pwp.api.util.LogOnce;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Снаряды ударов командира — настоящие снаряды SBW (мина артиллерии, ракеты авиаудара), а не невидимый
 * {@code level.explode}: прилёт видно и слышно, урон — всем в радиусе, своим тоже (как в Squad). Снаряд ведётся
 * сервером по {@link StrikeArc} (дуга от своего мейна / заход по курсу) и за несколько тиков до цели отпускается —
 * дальше SBW сам врезается и взрывается. Нет SBW — обычный взрыв в точке (как раньше).
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class StrikeShells {
    private static final Logger LOG = LoggerFactory.getLogger(StrikeShells.class);

    /** За сколько тиков до цели отпустить снаряд (дальше летит сам и бьётся о поверхность). */
    private static final int RELEASE_BEFORE = 3;

    private static final ResourceLocation MORTAR_SHELL = new ResourceLocation("superbwarfare", "mortar_shell");
    /** Авиаудар — тяжёлый снаряд (снаряд танковой пушки SBW, фугасный); средние ракеты были слабыми. */
    private static final ResourceLocation ROCKET = new ResourceLocation("superbwarfare", "cannon_shell");

    /** Урон и радиус взрыва (NBT снаряда SBW: ExplosionDamage / Radius). */
    static final float ART_DAMAGE = 140F, ART_RADIUS = 9F;

    static final float CAS_DAMAGE = 260F, CAS_RADIUS = 11F;

    private record Guided(Entity e, StrikeArc arc, int t) {}

    private static final List<Guided> GUIDED = new ArrayList<>();

    /** Снаряды ударов командира (UUID → до какого серверного тика помнить): их тимкилл — не повод для лестницы. */
    private static final java.util.Map<java.util.UUID, Long> STRIKE_IDS = new java.util.HashMap<>();

    private static long now(ServerLevel level) {
        return com.pwp.api.time.GameClock.serverTicks(level.getServer());
    }

    /**
     * Урон нанёс снаряд удара командира ({@code direct} — прямой источник урона). Свои под ударом — тимкилл в статистике
     * командира, но без лестницы тимкиллов (бан за удар по зоне, где оказались свои, — перебор).
     */
    public static boolean isStrike(Entity direct) {
        return direct != null && STRIKE_IDS.containsKey(direct.getUUID());
    }

    private StrikeShells() {}

    /** Снаряд артиллерии в точку поверхности (x, y, z) — дугой со стороны {@code from} (свой мейн; null — с севера). */
    public static void artillery(ServerLevel level, double x, double y, double z, BlockPos from, java.util.UUID owner) {
        // от мейна (точка возрождения команды), но над его постройками (Y ≥ 200): дуга через всю карту,
        // чанки по пути держит sbwchunkload
        StrikeArc arc = from != null
                ? StrikeArc.fromMain(from.getX() + 0.5, from.getY(), from.getZ() + 0.5, x, y, z)
                : StrikeArc.plan(
                        x,
                        y,
                        z,
                        0,
                        0,
                        StrikeArc.ART_SPEED_H,
                        StrikeArc.ART_START_UP,
                        StrikeArc.ART_GRAVITY,
                        StrikeArc.ART_TICKS);
        launch(level, MORTAR_SHELL, arc, ART_DAMAGE, ART_RADIUS, x, y, z, 4.0F, owner);
    }

    /** Ракета авиаудара в точку — пологим пикированием по курсу захода {@code azimuth} (0 — север). */
    public static void rocket(ServerLevel level, double x, double y, double z, double azimuth, java.util.UUID owner) {
        double[] d = StrikeArc.dirOfAzimuth(azimuth);
        StrikeArc arc = StrikeArc.plan(
                x, y, z, d[0], d[1], StrikeArc.CAS_SPEED_H, StrikeArc.casStartUp(y), 0, StrikeArc.CAS_TICKS);
        launch(level, ROCKET, arc, CAS_DAMAGE, CAS_RADIUS, x, y, z, 6.5F, owner);
    }

    private static void launch(
            ServerLevel level,
            ResourceLocation id,
            StrikeArc arc,
            float damage,
            float radius,
            double x,
            double y,
            double z,
            float fallbackPower,
            java.util.UUID owner) {
        EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(id);
        Entity e = type == null || !ForgeRegistries.ENTITY_TYPES.containsKey(id) ? null : type.create(level);
        if (e == null) {
            level.explode(null, x, y + 0.5, z, fallbackPower, Level.ExplosionInteraction.NONE);
            return;
        }
        // старт — первая точка дуги над загруженным чанком (сущность в незагруженном чанке не тикает)
        int t0 = 0;
        while (t0 < arc.ticks() - 10 && !level.isLoaded(BlockPos.containing(arc.x(t0), 0, arc.z(t0)))) t0 += 2;
        try {
            CompoundTag tag = new CompoundTag();
            e.saveWithoutId(tag);
            tag.putFloat("Damage", damage);
            tag.putFloat("ExplosionDamage", damage);
            tag.putFloat("Radius", radius);
            // как в Squad: удар бьёт людей и технику, рельеф цел (взрыв SBW иначе выбивает воронки в земле)
            tag.putBoolean("ExplosionDestroy", false);
            // время жизни снаряда SBW (Life, по умолчанию 400 тиков) — с запасом на весь полёт
            tag.putInt("Life", arc.ticks() + 200);
            // владелец снаряда — командир: SBW берёт виновника взрыва из getOwner(), убийства засчитываются ему
            if (owner != null) tag.putUUID("Owner", owner);
            e.load(tag);
        } catch (RuntimeException ex) {
            LogOnce.warn(LOG, "strike-nbt", "Снаряд удара: не удалось задать урон SBW", ex);
        }
        place(e, arc, t0);
        // защита мейна стирает чужие сущности в зоне — снаряд удара стартует над мейном и не должен пропасть
        WarfareData.of(e).putBoolean(WarfareKeys.MAIN_ZONE_EXEMPT, true);
        level.addFreshEntity(e);
        STRIKE_IDS.put(e.getUUID(), now(level) + arc.ticks() + 600L);
        GUIDED.add(new Guided(e, arc, t0));
    }

    private static void place(Entity e, StrikeArc arc, int t) {
        e.setPos(arc.x(t), arc.y(t), arc.z(t));
        Vec3 v = new Vec3(arc.vx(), arc.vy(t), arc.vz());
        e.setDeltaMovement(v);
        double h = Math.sqrt(v.x * v.x + v.z * v.z);
        e.setYRot((float) (Math.toDegrees(Math.atan2(v.x, v.z))));
        e.setXRot((float) (Math.toDegrees(Math.atan2(v.y, h))));
        e.hurtMarked = true;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!STRIKE_IDS.isEmpty()) {
            long t = com.pwp.api.time.GameClock.serverTicks(event.getServer());
            STRIKE_IDS.values().removeIf(until -> until < t);
        }
        if (GUIDED.isEmpty()) return;
        List<Guided> next = new ArrayList<>(GUIDED.size());
        for (Guided g : GUIDED) {
            int t = g.t() + 1;
            // разорвался или пора отпустить — дальше SBW сам
            if (!g.e().isAlive() || t >= g.arc().ticks() - RELEASE_BEFORE) continue;
            place(g.e(), g.arc(), t);
            // свист мины за 1,5 с до разрыва — слышно в районе цели
            if (g.arc().gravity() > 0 && t == g.arc().ticks() - 30 && g.e().level() instanceof ServerLevel sl)
                AbilityEffects.shell(
                        sl,
                        g.arc().x(g.arc().ticks()),
                        g.arc().y(g.arc().ticks()),
                        g.arc().z(g.arc().ticks()));
            next.add(new Guided(g.e(), g.arc(), t));
        }
        GUIDED.clear();
        GUIDED.addAll(next);
    }

    @SubscribeEvent
    public static void onStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        GUIDED.clear();
        STRIKE_IDS.clear();
    }
}
