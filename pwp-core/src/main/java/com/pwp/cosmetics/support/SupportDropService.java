package com.pwp.cosmetics.support;

import com.pwp.api.bot.Bots;
import com.pwp.api.cosmetics.SupportPerks;
import com.pwp.api.security.Supporters;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Высадка с вертолёта при входе в лобби ({@code docs/SUPPORT.md}, «Гвардия» или «Всем всё» 3): через 3 с после входа
 * над местом появления пролетает Ми-8 (vvp, аддон Superb Warfare) (декорация: без пилота, неуязвимый, по прямой), игрок «выпрыгивает»
 * из него и спускается с медленным падением (крылья «Гвардии» при этом раскрыты). Не чаще раза в 20 мин на игрока;
 * нет SBW — высадка без вертолёта. Вертолёт в мир не сохраняется: снимается после пролёта и при остановке сервера.
 */
@Mod.EventBusSubscriber(modid = com.pwp.api.PwpCoreMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SupportDropService {
    /** Ми-8: в сборке он из vvp (аддон SBW); старый id SBW — на случай другой сборки. */
    static final List<ResourceLocation> HELI =
            List.of(new ResourceLocation("vvp", "mi_8"), new ResourceLocation("superbwarfare", "mi_8"));

    static final String HELI_TAG = "pwp_drop_heli";

    private static final int DELAY_TICKS = 60;
    private static final int HEIGHT = 32;
    private static final int HELI_TICKS = 140;
    private static final double HELI_SPEED = 0.8;
    private static final long COOLDOWN_MS = 20 * 60_000L;

    private record Heli(Entity entity, double vx, int[] left) {}

    private static final Map<UUID, Long> PENDING = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST = new ConcurrentHashMap<>();
    private static final Set<UUID> FALLING = ConcurrentHashMap.newKeySet();
    private static final List<Heli> HELIS = new ArrayList<>();

    private SupportDropService() {}

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (!SupportFxService.enabled() || !(e.getEntity() instanceof ServerPlayer p) || Bots.isBot(p)) return;
        // ступень ещё может не прийти из core (AccessSync асинхронный) — проверяем в момент высадки
        PENDING.put(p.getUUID(), GameClock.serverTicks(p.server) + DELAY_TICKS);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        MinecraftServer server = e.getServer();
        long now = GameClock.serverTicks(server);
        if (!PENDING.isEmpty()) {
            for (Iterator<Map.Entry<UUID, Long>> it = PENDING.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<UUID, Long> en = it.next();
                if (now < en.getValue()) continue;
                it.remove();
                ServerPlayer p = server.getPlayerList().getPlayer(en.getKey());
                if (p != null && ready(p)) start(p);
            }
        }
        for (Iterator<Heli> it = HELIS.iterator(); it.hasNext(); ) {
            Heli h = it.next();
            Entity en = h.entity;
            if (en.isRemoved() || --h.left[0] <= 0) {
                en.discard();
                it.remove();
                continue;
            }
            en.setPos(en.getX() + h.vx, en.getY(), en.getZ());
            en.setDeltaMovement(h.vx, 0, 0);
            en.setYRot(-90F);
            en.hurtMarked = true;
        }
        if (!FALLING.isEmpty()) {
            for (Iterator<UUID> it = FALLING.iterator(); it.hasNext(); ) {
                ServerPlayer p = server.getPlayerList().getPlayer(it.next());
                if (p == null || p.onGround() || p.isInWater() || p.getAbilities().flying || p.isPassenger()) {
                    it.remove();
                    if (p != null) p.resetFallDistance();
                    continue;
                }
                p.resetFallDistance();
                MobEffectInstance cur = p.getEffect(MobEffects.SLOW_FALLING);
                if (cur == null || cur.getDuration() < 20)
                    p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 60, 0, false, false));
            }
        }
    }

    private static boolean ready(ServerPlayer p) {
        if (!SupportPerks.drop(Supporters.perkTier(p)) || p.isPassenger() || !p.isAlive()) return false;
        GameType mode = p.gameMode.getGameModeForPlayer();
        if (mode != GameType.SURVIVAL && mode != GameType.ADVENTURE) return false;
        Long last = LAST.get(p.getUUID());
        return last == null || GameClock.realMillis() - last >= COOLDOWN_MS;
    }

    private static void start(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        BlockPos spawn = level.getSharedSpawnPos();
        double x = spawn.getX() + 0.5 + (level.random.nextDouble() - 0.5) * 8;
        double z = spawn.getZ() + 0.5 + (level.random.nextDouble() - 0.5) * 8;
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
        double y = ground + HEIGHT;
        spawnHeli(level, x, y + 3, z);
        p.teleportTo(level, x, y, z, -90F, 15F);
        p.resetFallDistance();
        p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 60, 0, false, false));
        FALLING.add(p.getUUID());
        LAST.put(p.getUUID(), GameClock.realMillis());
        level.playSound(null, x, y, z, SoundEvents.ELYTRA_FLYING, SoundSource.PLAYERS, 0.5F, 1.2F);
        PlayerFeedback.info(p, "pwp_core.support.drop");
    }

    /** Ми-8 над точкой высадки (нет SBW — без вертолёта). */
    private static void spawnHeli(ServerLevel level, double x, double y, double z) {
        EntityType<?> type = null;
        for (ResourceLocation id : HELI) {
            if (ForgeRegistries.ENTITY_TYPES.containsKey(id)) {
                type = ForgeRegistries.ENTITY_TYPES.getValue(id);
                break;
            }
        }
        Entity h = type == null ? null : type.create(level);
        if (h == null) return;
        h.moveTo(x - HELI_SPEED * 10, y, z, -90F, 0F);
        h.setNoGravity(true);
        h.setInvulnerable(true);
        h.addTag(HELI_TAG);
        Heli heli = new Heli(h, HELI_SPEED, new int[] {HELI_TICKS});
        HELIS.add(heli); // до addFreshEntity: onJoinLevel пускает только вертолёты из списка
        if (!level.addFreshEntity(h)) HELIS.remove(heli);
    }

    /** Вертолёт высадки, оставшийся в мире после сбоя, в мир не пускаем. */
    @SubscribeEvent
    public static void onJoinLevel(EntityJoinLevelEvent e) {
        if (e.getLevel().isClientSide() || !e.getEntity().getTags().contains(HELI_TAG)) return;
        for (Heli h : HELIS) if (h.entity == e.getEntity()) return;
        e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        PENDING.remove(e.getEntity().getUUID());
        FALLING.remove(e.getEntity().getUUID());
        // кулдаун высадки — по давности, не по выходу (перезаход его не обходит); прошедшие — прочь
        long now = GameClock.realMillis();
        LAST.values().removeIf(t -> now - t >= COOLDOWN_MS);
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent e) {
        for (Heli h : HELIS) h.entity.discard();
        HELIS.clear();
        PENDING.clear();
        FALLING.clear();
    }
}
