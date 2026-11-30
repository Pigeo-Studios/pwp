package com.pigeostudios.pwp.warfare.stats;

import com.pigeostudios.pwp.warfare.build.BuildLedger;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/**
 * Очки и XP за стройку (этап 4 ROADMAP) — серверная обёртка над {@link BuildLedger}: работа лопатой на своём каркасе
 * ({@link #work}, из {@code EntrenchingToolItem}) засчитывается, когда постройку достроили ({@link #completed} — из
 * тика блока или при появлении установки), и снимается, если свою постройку разобрали свои
 * ({@link #dismantledByOwnTeam}). Разбор и подкоп сами очков не дают. В памяти: матч = процесс сервера.
 */
public final class BuildCredit {
    private static final BuildLedger<String> LEDGER = new BuildLedger<>();

    private BuildCredit() {}

    static String key(Level level, BlockPos pos) {
        return level.dimension().location() + "|" + pos.asLong();
    }

    static String key(Entity e) {
        return "e|" + e.getUUID();
    }

    /** Тик работы лопатой игрока на недостроенном своём каркасе (творческий — не в зачёт). */
    public static void work(ServerPlayer p, BlockPos pos) {
        if (p.isCreative() || !MatchStatsTracker.get().isActive()) return;
        LEDGER.work(key(p.level(), pos), p.getStringUUID(), 1);
    }

    /** Блок-постройка достроена (стена, проволока, ФОБ, станция техники). */
    public static void completed(Level level, BlockPos pos) {
        if (level.isClientSide) return;
        credit(level.getServer(), LEDGER.complete(key(level, pos)), 1);
    }

    /**
     * ФОБ достроен: работа лопатой засчитывается как у любой постройки, а строителям и поставившему радио
     * ({@code ownerUuid}) — «ФОБ достроен» (раз на место и игрока, {@code TeamPlay.Once}).
     */
    public static void completedFob(Level level, BlockPos pos, String ownerUuid) {
        if (level.isClientSide) return;
        Map<String, Integer> work = LEDGER.complete(key(level, pos));
        credit(level.getServer(), work, 1);
        java.util.Set<String> builders = new java.util.LinkedHashSet<>(work.keySet());
        if (ownerUuid != null && !ownerUuid.isEmpty()) builders.add(ownerUuid);
        String place = key(level, pos);
        for (String uuid : builders) MatchStatsTracker.get().recordFobBuilt(level.getServer(), uuid, place);
    }

    /** Каркас установки стал сущностью ({@code Emplacements.tag}): засчитать и запомнить сущность для разбора. */
    public static void completedAs(Level level, BlockPos pos, Entity emplacement) {
        if (level.isClientSide) return;
        String k = key(level, pos);
        credit(level.getServer(), LEDGER.complete(k), 1);
        LEDGER.rekey(k, key(emplacement));
    }

    /** Свою достроенную постройку разобрали свои — засчитанная работа снимается. */
    public static void dismantledByOwnTeam(Level level, BlockPos pos) {
        if (level.isClientSide) return;
        credit(level.getServer(), LEDGER.revoke(key(level, pos)), -1);
    }

    /** Свою установку разобрали свои — засчитанная работа снимается. */
    public static void dismantledByOwnTeam(Entity emplacement) {
        if (emplacement.level().isClientSide) return;
        credit(emplacement.level().getServer(), LEDGER.revoke(key(emplacement)), -1);
    }

    private static void credit(MinecraftServer server, Map<String, Integer> work, int sign) {
        if (work.isEmpty()) return;
        MatchStatsTracker t = MatchStatsTracker.get();
        work.forEach((uuid, ticks) -> t.recordBuildWork(server, uuid, sign * ticks));
    }

    /** Новый матч — учёт с нуля. */
    static void clear() {
        LEDGER.clear();
    }
}
