package com.pwp.api.social;

import net.minecraft.network.chat.Component;

/**
 * Текст события клана ({@code clan_history}: вид, кто, кого, число) — одна раскладка для строки в чате клана (сервер,
 * {@code ClanService}) и ленты «Прогресс» экрана клана. Ключ — {@code pwp_core.clan.feed.<вид>} с аргументами
 * {@code %1$s} кто, {@code %2$s} кого, {@code %3$s} число; у {@code quest_done} третий — название задания, у
 * {@code contract_*} — название контракта и ступень.
 */
public final class ClanFeedText {
    private ClanFeedText() {}

    public static Component of(String kind, String actor, String target, String detail) {
        String k = kind != null && kind.matches("[a-z_]{1,24}") ? kind : "unknown";
        Object third = nz(detail);
        if ("quest_done".equals(k) && detail != null && detail.matches("[a-z_]{1,32}"))
            third = Component.translatable("pwp_core.clan.quest." + detail);
        if (k.startsWith("contract_") && detail != null && detail.matches("[a-z_]{1,24}(:[a-z]{1,8})?")) {
            // контракт: detail «вид» или «вид:ступень» (ClanContracts)
            String[] p = detail.split(":");
            Component name = Component.translatable("pwp_core.clan.contract." + p[0]);
            ClanContracts.Tier t = p.length > 1 ? tier(p[1]) : null;
            third = t == null
                    ? name
                    : Component.translatable(
                            "pwp_core.clan.contract.with_tier",
                            name,
                            Component.translatable("pwp_core.clan.contract.tier." + t.ordinal()));
            // выбран сам (первым дошёл до бронзы) — без «кто выбрал»
            if ("contract_chosen".equals(k) && nz(actor).isEmpty()) k = "contract_chosen_auto";
        }
        return Component.translatable("pwp_core.clan.feed." + k, nz(actor), nz(target), third);
    }

    private static ClanContracts.Tier tier(String id) {
        for (ClanContracts.Tier t : ClanContracts.Tier.values()) if (t.id().equals(id)) return t;
        return null;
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
