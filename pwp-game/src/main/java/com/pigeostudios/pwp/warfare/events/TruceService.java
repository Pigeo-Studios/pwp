package com.pigeostudios.pwp.warfare.events;

import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.holiday.TruceSchedule;
import com.pwp.api.time.GameClock;
import com.pwp.coreserver.holiday.SeasonState;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Праздничное перемирие в бою ({@code docs/HOLIDAY_EVENTS_PLAN.md} §5.1): момент из события core
 * ({@link SeasonState#moments()}, по умолчанию полночь по Киеву, 3 мин). За {@link TruceSchedule#WARN_SECONDS} —
 * предупреждение; в момент — пауза матча ({@link MatchPauseGuard}: позиции, огонь и урон закрыты, таймеры и тикеты
 * стоят), поздравление и салют (в лобби — только салют); после — пауза снимается, если её ставило перемирие, а не админ. Награду «кто был в
 * бою» отправляет core {@link SeasonState}.
 */
@EventBusSubscriber(modid = "pwpwarfare")
public final class TruceService {
    private static final Logger LOG = LoggerFactory.getLogger(TruceService.class);

    private TruceService() {}

    /** Ключ момента, на который поставлена пауза (null — пауза не наша). */
    private static String pausedBy;

    /** Админ переключал паузу во время нашей: конец перемирия её не снимает (пауза теперь админа). */
    private static boolean adminTookOver;

    private static final Set<String> WARNED = new HashSet<>();
    private static final Set<String> STARTED = new HashSet<>();

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        long ticks = GameClock.serverTicks(server);
        if (ticks % 20 != 0) return;
        ServerLevel level = server.overworld();
        WarfareWorldData data = WarfareWorldData.get(level);
        if (data == null) return;
        long now = GameClock.realMillis();
        List<TruceSchedule.Moment> moments = SeasonState.moments();
        String eventId = SeasonState.eventId();

        TruceSchedule.Moment soon = TruceSchedule.upcoming(moments, now, TruceSchedule.WARN_SECONDS);
        if (soon != null && WARNED.add(eventId + ":" + soon.id())) {
            long secs = Math.max(1, (soon.startMs() - now) / 1000);
            tellAll(server, Component.translatable("pwp_core.truce.soon", secs));
        }

        TruceSchedule.Moment active = TruceSchedule.active(moments, now);
        if (active != null) {
            String key = eventId + ":" + active.id();
            if (STARTED.add(key)) {
                tellAll(server, Component.translatable("pwp_core.truce.start", (active.endMs() - now) / 1000));
                LOG.info("Праздники: перемирие {} началось", key);
            }
            if (pausedBy == null && data.match.isGameStarted && !data.match.isPaused) {
                setPaused(level, data, true);
                pausedBy = key;
            }
            // салют — и в лобби, и в бою
            if (ticks % 40 == 0) fireworks(level);
            return;
        }
        if (pausedBy != null) {
            String was = pausedBy;
            pausedBy = null;
            boolean admin = adminTookOver;
            adminTookOver = false;
            if (data.match.isPaused && !admin) setPaused(level, data, false);
            tellAll(server, Component.translatable("pwp_core.truce.end"));
            LOG.info("Праздники: перемирие {} окончено", was);
        }
    }

    private static void setPaused(ServerLevel level, WarfareWorldData data, boolean paused) {
        MatchPauseGuard.setPaused(level, paused);
        PacketHandler.sendToAllClients(level, data);
    }

    /**
     * Админ переключил паузу ({@code MatchAdmin.togglePause}): если сейчас перемирие держит паузу, она становится
     * админской — по концу перемирия не снимается, а снятая админом не ставится заново до конца этого перемирия.
     */
    public static void onAdminPause() {
        if (pausedBy != null) adminTookOver = true;
    }

    /** Идёт ли сейчас момент перемирия (по расписанию события core). */
    public static boolean truceActive() {
        return TruceSchedule.active(SeasonState.moments(), GameClock.realMillis()) != null;
    }

    /** Поздравление всем на сервере (общий момент, не дела команды — не {@code tellTeam}). */
    private static void tellAll(MinecraftServer server, Component msg) {
        for (ServerPlayer p : new ArrayList<>(server.getPlayerList().getPlayers())) p.sendSystemMessage(msg);
    }

    /** По салюту над каждым третьим игроком (не больше 12 за раз — без лавины сущностей). */
    private static void fireworks(ServerLevel level) {
        RandomSource r = level.getRandom();
        int launched = 0;
        for (ServerPlayer p : level.players()) {
            if (launched >= 12) break;
            if (r.nextInt(3) != 0) continue;
            double x = p.getX() + r.nextInt(17) - 8;
            double z = p.getZ() + r.nextInt(17) - 8;
            double y = p.getY() + 2;
            level.addFreshEntity(new FireworkRocketEntity(level, x, y, z, rocket(r)));
            launched++;
        }
    }

    private static ItemStack rocket(RandomSource r) {
        ItemStack s = new ItemStack(Items.FIREWORK_ROCKET);
        CompoundTag fw = new CompoundTag();
        fw.putByte("Flight", (byte) (2 + r.nextInt(2)));
        ListTag ex = new ListTag();
        CompoundTag e = new CompoundTag();
        e.putByte("Type", (byte) r.nextInt(5));
        int[][] palettes = {{0xFFD700, 0xFF3030}, {0x9FD8FF, 0xFFFFFF}, {0x30FF60, 0xFFD700}, {0xFF66CC, 0x9FD8FF}};
        e.putIntArray("Colors", palettes[r.nextInt(palettes.length)]);
        e.putBoolean("Trail", r.nextBoolean());
        e.putBoolean("Flicker", r.nextBoolean());
        ex.add(e);
        fw.put("Explosions", ex);
        s.getOrCreateTag().put("Fireworks", fw);
        return s;
    }
}
