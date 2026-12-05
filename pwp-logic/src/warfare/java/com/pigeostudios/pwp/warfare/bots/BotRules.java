package com.pigeostudios.pwp.warfare.bots;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * Правила болванчиков (тестовые игроки на сервере): имена, uuid и сколько их можно держать, чтобы живым всегда
 * оставалось место. Чистая логика без Minecraft.
 */
public final class BotRules {
    /** Больше болванчиков сервер не держит (каждый грузит чанки и тикает как игрок); хватает забить матч. */
    public static final int MAX_BOTS = 99;

    /** Столько слотов боты оставляют живым, когда им велено не занимать слоты. */
    public static final int FREE_SLOTS = 2;

    private static final String PREFIX = "BOT_";

    private BotRules() {}

    /** Имя вида {@code BOT_01}. */
    public static String name(int number) {
        return PREFIX + (number < 10 ? "0" : "") + number;
    }

    public static boolean isBotName(String name) {
        if (name == null || name.length() != PREFIX.length() + 2 || !name.startsWith(PREFIX)) return false;
        return Character.isDigit(name.charAt(PREFIX.length())) && Character.isDigit(name.charAt(PREFIX.length() + 1));
    }

    /** Первое свободное имя; null — все {@link #MAX_BOTS} заняты. {@code taken} сравнивается без учёта регистра. */
    public static String freeName(Collection<String> taken) {
        Set<String> upper = new java.util.HashSet<>();
        for (String t : taken) upper.add(t.toUpperCase(java.util.Locale.ROOT));
        for (int i = 1; i <= MAX_BOTS; i++) {
            if (!upper.contains(name(i))) return name(i);
        }
        return null;
    }

    /**
     * Имя для бота, пришедшего с другого сервера: прежнее, если оно вида BOT_NN и свободно, иначе первое свободное.
     */
    public static String nameFor(String wanted, Collection<String> taken) {
        if (isBotName(wanted)) {
            boolean busy = false;
            for (String t : taken) busy |= t.equalsIgnoreCase(wanted);
            if (!busy) return wanted;
        }
        return freeName(taken);
    }

    /** Постоянный uuid имени; пространство имён своё — с uuid живых игроков не пересекается. */
    public static UUID uuidOf(String name) {
        return UUID.nameUUIDFromBytes(("PWPBot:" + name).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Сколько ботов ещё можно добавить.
     *
     * @param bots уже есть (вместе с очередью на появление)
     * @param online всего на сервере: живые, боты и очередь
     * @param keepFree сколько слотов оставить свободными (0 — можно забить сервер полностью)
     */
    public static int canAdd(int requested, int bots, int online, int maxPlayers, int keepFree) {
        int bySlots = maxPlayers - keepFree - online;
        return Math.max(0, Math.min(requested, Math.min(MAX_BOTS - bots, bySlots)));
    }

    /** Сколько ботов убрать, чтобы снова было {@link #FREE_SLOTS} свободных (после входа живого игрока). */
    public static int toEvict(int online, int maxPlayers, int bots) {
        return Math.max(0, Math.min(bots, FREE_SLOTS - (maxPlayers - online)));
    }
}
