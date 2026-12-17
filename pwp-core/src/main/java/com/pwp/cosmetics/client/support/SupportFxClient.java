package com.pwp.cosmetics.client.support;

import com.pwp.api.cosmetics.SupportPerks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.particles.DustColorTransitionOptions;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

/**
 * Клиент: эффекты «Поддержки PWP» в лобби ({@link SupportPerks}, {@code docs/SUPPORT.md}). Список ступеней шлёт сервер
 * лобби ({@code SupportFxPacket}; на матче он пуст). Каждый тик — для ближайших {@link SupportPerks#MAX_PLAYERS}
 * в пределах {@link SupportPerks#RANGE} и по настройке «Эффекты поддержки»: дымовой след при ходьбе, цветной шлейф в
 * полёте, искры при взлёте, пружина позы крыльев (рисует {@link SupportWingsLayer}).
 *
 * <p>Летит ли чужой игрок, клиент не знает (способности не синхронизируются): «летит» — ступень с полётом и в воздухе
 * дольше прыжка без быстрого падения.
 */
@OnlyIn(Dist.CLIENT)
public final class SupportFxClient {
    /** Тиков в воздухе, после которых «Ветерана» и выше считаем летящим (прыжок — ~12). */
    private static final int AIR_TICKS_FLYING = 14;

    private static final Vector3f SMOKE = new Vector3f(0.52F, 0.52F, 0.49F);
    private static final Vector3f SIGNAL = new Vector3f(0.42F, 0.86F, 0.38F);
    private static final Vector3f BRASS = new Vector3f(0.88F, 0.72F, 0.34F);
    private static final Vector3f HAZE = new Vector3f(0.70F, 0.70F, 0.68F);

    private static final Map<UUID, Integer> TIERS = new ConcurrentHashMap<>();
    private static final Map<UUID, State> STATES = new HashMap<>();

    /** Что помним о игроке между тиками. */
    private static final class State {
        final SupportPerks.Wing wing = new SupportPerks.Wing();
        int airTicks;
        boolean flying;
        boolean shown;
    }

    private SupportFxClient() {}

    /** Список от сервера (полный). */
    public static void set(Map<UUID, Integer> tiers) {
        TIERS.clear();
        if (tiers != null) TIERS.putAll(tiers);
    }

    static int tier(UUID id) {
        return TIERS.getOrDefault(id, 0);
    }

    /** Поза крыльев игрока, если их сейчас рисовать (ступень, настройка, дальность); иначе null. */
    static SupportPerks.Wing wing(AbstractClientPlayer p) {
        if (!SupportPerks.wings(tier(p.getUUID()))) return null;
        State s = STATES.get(p.getUUID());
        return s == null || !s.shown ? null : s.wing;
    }

    private static SupportPerks.Show show() {
        return com.pwp.coreclient.settings.CoreUiSettings.SUPPORT_FX.get();
    }

    /** Подключение к клиенту: тик и слой крыльев. */
    @Mod.EventBusSubscriber(
            modid = com.pwp.api.PwpCoreMod.MODID,
            bus = Mod.EventBusSubscriber.Bus.FORGE,
            value = Dist.CLIENT)
    public static final class Ticks {
        private Ticks() {}

        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent e) {
            if (e.phase == TickEvent.Phase.END) tick();
        }

        @SubscribeEvent
        public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut e) {
            TIERS.clear();
            STATES.clear();
            WingMesh.clear();
        }
    }

    @Mod.EventBusSubscriber(
            modid = com.pwp.api.PwpCoreMod.MODID,
            bus = Mod.EventBusSubscriber.Bus.MOD,
            value = Dist.CLIENT)
    public static final class Setup {
        private Setup() {}

        @SubscribeEvent
        public static void onAddLayers(EntityRenderersEvent.AddLayers e) {
            for (String skin : e.getSkins()) {
                net.minecraft.client.renderer.entity.player.PlayerRenderer r = e.getSkin(skin);
                if (r == null) continue;
                r.addLayer(new SupportWingsLayer(r));
                r.addLayer(new PaintBodyLayer(r));
            }
        }
    }

    private static void tick() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null || mc.isPaused()) return;
        if (TIERS.isEmpty()) {
            STATES.clear();
            return;
        }
        SupportPerks.Show show = show();
        List<AbstractClientPlayer> near = new ArrayList<>();
        for (AbstractClientPlayer p : level.players()) {
            if (tier(p.getUUID()) == 0 || p.isSpectator()) continue;
            boolean mine = p == mc.player;
            if (!SupportPerks.visible(show, mine)) continue;
            if (!mine && p.distanceToSqr(mc.player) > SupportPerks.RANGE * SupportPerks.RANGE) continue;
            near.add(p);
        }
        near.sort(Comparator.comparingDouble(p -> p.distanceToSqr(mc.player)));
        if (near.size() > SupportPerks.MAX_PLAYERS) near = near.subList(0, SupportPerks.MAX_PLAYERS);
        for (State s : STATES.values()) s.shown = false;
        long t = level.getGameTime();
        for (AbstractClientPlayer p : near) {
            State s = STATES.computeIfAbsent(p.getUUID(), k -> new State());
            s.shown = true;
            tickPlayer(level, p, tier(p.getUUID()), s, t, p == mc.player);
        }
        STATES.keySet().removeIf(id -> !TIERS.containsKey(id));
    }

    private static void tickPlayer(ClientLevel level, AbstractClientPlayer p, int tier, State s, long t, boolean mine) {
        double dx = p.getX() - p.xo, dy = p.getY() - p.yo, dz = p.getZ() - p.zo;
        double hs = Math.sqrt(dx * dx + dz * dz);
        s.airTicks = p.onGround() ? 0 : s.airTicks + 1;
        boolean wasFlying = s.flying;
        s.flying = SupportPerks.flight(tier)
                && (mine ? p.getAbilities().flying : s.airTicks > AIR_TICKS_FLYING && dy > -0.5);
        SupportPerks.Motion m = new SupportPerks.Motion(s.flying, p.isCrouching(), p.onGround(), hs, dy);
        if (SupportPerks.wings(tier)) s.wing.tick(m);
        if (p.isInvisible()) return;
        // точка у спины (за корпусом) — шлейф идёт из-за лопаток
        float yaw = p.yBodyRot * Mth.DEG_TO_RAD;
        double bx = p.getX() + Mth.sin(yaw) * 0.35, bz = p.getZ() - Mth.cos(yaw) * 0.35;
        if (SupportPerks.trail(tier) && SupportPerks.trailTick(t, hs, s.flying)) {
            level.addParticle(
                    new DustParticleOptions(SMOKE, 1.1F),
                    p.getX() + (level.random.nextDouble() - 0.5) * 0.3,
                    p.getY() + 0.05,
                    p.getZ() + (level.random.nextDouble() - 0.5) * 0.3,
                    0,
                    0.02,
                    0);
        }
        if (SupportPerks.contrail(t, hs + Math.abs(dy), s.flying)) {
            Vector3f color = SupportPerks.wings(tier) ? BRASS : SIGNAL;
            level.addParticle(new DustColorTransitionOptions(color, HAZE, 1.4F), bx, p.getY() + 1.0, bz, 0, -0.02, 0);
        }
        // взлёт старшей ступени — сноп искр вниз
        if (SupportPerks.wings(tier) && s.flying && !wasFlying) {
            for (int i = 0; i < 12; i++) {
                level.addParticle(
                        ParticleTypes.FIREWORK,
                        bx,
                        p.getY() + 0.9,
                        bz,
                        (level.random.nextDouble() - 0.5) * 0.25,
                        -0.15 - level.random.nextDouble() * 0.1,
                        (level.random.nextDouble() - 0.5) * 0.25);
            }
        }
    }
}
