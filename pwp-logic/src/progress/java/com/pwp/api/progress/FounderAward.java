package com.pwp.api.progress;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * Награда «Основатель» участнику закрытой беты (этап 6): титул каждому, кто сыграл матч, пока бета идёт. Срок — в
 * конфиге core {@code beta.founderUntil} (дата {@code yyyy-MM-dd}, включительно, по Москве); пусто — награда не
 * выдаётся (по умолчанию выключено, владелец включает на время беты).
 *
 * <p>Формат записи (её подхватит этап «косметика: титулы и нашивки»): строка {@code player_cosmetics} с
 * {@code skin_id} = {@link #ITEM_ID}, {@code slot_type} = {@link #SLOT}, {@code rarity} = {@link #RARITY},
 * {@code source} = {@link #SOURCE}, {@code tradeable = 0}, {@code deletable = 0}; одна на игрока.
 */
public final class FounderAward {
    public static final String ITEM_ID = "title_founder";
    public static final String SLOT = "TITLE";
    public static final String RARITY = "LEGENDARY";
    public static final String SOURCE = "BETA";

    private FounderAward() {}

    /** Последний день беты из конфига; пусто или не дата — null (награда выключена). */
    public static LocalDate until(String config) {
        if (config == null || config.isBlank()) return null;
        try {
            return LocalDate.parse(config.trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** Выдать ли за матч режима {@code mode}, сохранённый в момент {@code epochMs}, при сроке {@code untilConfig}. */
    public static boolean eligible(String mode, long epochMs, String untilConfig) {
        LocalDate until = until(untilConfig);
        if (until == null || !WeeklyQuests.counts(mode)) return false;
        long end = until.plusDays(1).atStartOfDay(WeeklyQuests.ZONE).toInstant().toEpochMilli();
        return epochMs < end;
    }
}
