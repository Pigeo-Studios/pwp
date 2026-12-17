package ru.lavafrai.uncomplicatedfpv.util;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.NotNull;

/**
 * Прогрузка чанков по пути полёта Шахеда — регион-тикетами со своим типом и таймаутом.
 *
 * <p>Раньше был {@code setChunkForced}: форс пишется в сохранение мира, а счётчики жили только в памяти — после краша
 * или остановки сервера в полёте чанки оставались форсированы навсегда, а снятие при счёте 0 снимало и чужой форс
 * (танкодром лобби). Регион-тикет не сохраняется и сам истекает через {@link #TIMEOUT_TICKS} без продления.</p>
 *
 * <p>Значение тикета — id сущности: у каждого Шахеда свой тикет, снятие одного не трогает чужие. Уровень — как у
 * ванильного форса (дистанция 2): сам чанк тикает сущности.</p>
 */
public final class ChunkLoadManager {
    /** Тикет без продления живёт столько тиков; Шахед продлевает свои каждый тик. */
    private static final int TIMEOUT_TICKS = 40;

    /** Дистанция как у ванильного FORCED (уровень 31 — тик сущностей в самом чанке). */
    private static final int DISTANCE = 2;

    private static final TicketType<Integer> SHAHED_TICKET =
            TicketType.create("uncomplicatedfpv:shahed", Integer::compareTo, TIMEOUT_TICKS);

    private ChunkLoadManager() {}

    /** Ставит или продлевает тикет владельца на чанке (повторный вызов только обновляет время). */
    public static void hold(@NotNull ServerLevel level, @NotNull ChunkPos pos, int ownerId) {
        level.getChunkSource().addRegionTicket(SHAHED_TICKET, pos, DISTANCE, ownerId);
    }

    /** Снимает тикет владельца с чанка; чужие тикеты и форс не трогает. */
    public static void release(@NotNull ServerLevel level, @NotNull ChunkPos pos, int ownerId) {
        level.getChunkSource().removeRegionTicket(SHAHED_TICKET, pos, DISTANCE, ownerId);
    }
}
