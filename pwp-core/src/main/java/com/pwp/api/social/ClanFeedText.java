package com.pwp.api.social;

import net.minecraft.network.chat.Component;

/**
 * Текст события клана ({@code clan_history}: вид, кто, кого, число) — одна раскладка для строки в чате клана (сервер,
 * {@code ClanService}) и ленты «Прогресс» экрана клана. Ключ — {@code pwp_core.clan.feed.<вид>} с аргументами
 * {@code %1$s} кто, {@code %2$s} кого, {@code %3$s} число; у {@code quest_done} третий — название задания.
 */
public final class ClanFeedText {
    private ClanFeedText() {}

    public static Component of(String kind, String actor, String target, String detail) {
        String k = kind != null && kind.matches("[a-z_]{1,24}") ? kind : "unknown";
        Object third = "quest_done".equals(k) && detail != null && detail.matches("[a-z_]{1,32}")
                ? Component.translatable("pwp_core.clan.quest." + detail)
                : nz(detail);
        return Component.translatable("pwp_core.clan.feed." + k, nz(actor), nz(target), third);
    }

    /** Системная строка чата клана «вид|кто|кого|число» ({@code ClanRepository.history}). */
    public static Component ofLine(String text) {
        String[] f = ((text == null ? "" : text) + "|||").split(java.util.regex.Pattern.quote("|"), -1);
        return of(f[0], f[1], f[2], f[3]);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
