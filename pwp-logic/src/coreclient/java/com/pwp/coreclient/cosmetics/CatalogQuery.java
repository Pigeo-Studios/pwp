package com.pwp.coreclient.cosmetics;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Фильтр, поиск и сортировка витрины косметики («Арсенал», «Мой вид»): чистые правила, экран только рисует.
 * Поиск — по названию и тексту «как получить», без учёта регистра, «ё» = «е», все слова запроса должны найтись.
 * «Почти» — не получено и пройдено не меньше {@link #NEAR_SHARE} дорожки.
 */
public final class CatalogQuery {
    private CatalogQuery() {}

    /** С какой доли дорожки предмет считается «почти полученным». */
    public static final double NEAR_SHARE = 0.6;

    /** Состояние у игрока. */
    public enum Have {
        ALL,
        OWNED,
        NEAR,
        MISSING
    }

    /** Порядок плиток. */
    public enum Sort {
        /** Как раньше: надетое, своё, можно купить, закрытое ({@link Showcase#order}). */
        RECOMMENDED,
        /** Ближе к получению — раньше; своё и то, у чего нет дорожки, — в конце. */
        CLOSEST,
        /** Редкое — раньше. */
        RARITY,
        NAME
    }

    /**
     * Предмет для фильтра.
     *
     * @param text название и «как получить» (у скрытого неполученного — только подсказка: имя искать нельзя)
     * @param theme тематика или пусто
     * @param rarityRank чем выше, тем реже
     * @param share доля дорожки 0..1; меньше 0 — дорожки с числом нет
     */
    public record Entry(String text, String theme, int rarityRank, boolean owned, double share, boolean favorite) {}

    /** Запрос: пустая строка/тема и {@link Have#ALL} — без ограничения. */
    public record Query(String search, Have have, String theme, boolean favoritesOnly) {
        public static final Query NONE = new Query("", Have.ALL, "", false);

        public Query {
            search = search == null ? "" : search;
            have = have == null ? Have.ALL : have;
            theme = theme == null ? "" : theme;
        }

        /** Что-то ограничено (показывать «Сбросить фильтры»). */
        public boolean active() {
            return !norm(search).isEmpty() || have != Have.ALL || !theme.isEmpty() || favoritesOnly;
        }
    }

    /** Нижний регистр, «ё» → «е», пробелы по краям и повторные — убраны. */
    public static String norm(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT).replace('ё', 'е').trim().replaceAll("\\s+", " ");
    }

    public static boolean matches(Entry e, Query q) {
        if (q == null) return true;
        if (q.favoritesOnly() && !e.favorite()) return false;
        if (!q.theme().isEmpty() && !q.theme().equals(e.theme())) return false;
        switch (q.have()) {
            case OWNED -> {
                if (!e.owned()) return false;
            }
            case MISSING -> {
                if (e.owned()) return false;
            }
            case NEAR -> {
                if (e.owned() || e.share() < NEAR_SHARE) return false;
            }
            default -> {}
        }
        String need = norm(q.search());
        if (need.isEmpty()) return true;
        String text = norm(e.text());
        for (String word : need.split(" ")) if (!text.contains(word)) return false;
        return true;
    }

    /**
     * Порядок плиток: {@code recommended} — порядок витрины по умолчанию, он же решает равные случаи (сортировка
     * стабильная).
     */
    public static <T> Comparator<T> order(Sort sort, Function<T, Entry> entry, Comparator<T> recommended) {
        return switch (sort == null ? Sort.RECOMMENDED : sort) {
            case RECOMMENDED -> recommended;
            case CLOSEST -> Comparator.<T>comparingInt(t -> closestGroup(entry.apply(t)))
                    .thenComparingDouble(t -> -Math.max(0D, entry.apply(t).share()))
                    .thenComparing(recommended);
            case RARITY -> Comparator.<T>comparingInt(t -> -entry.apply(t).rarityRank())
                    .thenComparing(recommended);
            case NAME -> Comparator.<T, String>comparing(
                            t -> norm(entry.apply(t).text()))
                    .thenComparing(recommended);
        };
    }

    /** 0 — идёт к получению, 1 — не получено без дорожки, 2 — уже своё. */
    private static int closestGroup(Entry e) {
        if (e.owned()) return 2;
        return e.share() >= 0 ? 0 : 1;
    }

    /** Сколько осталось до порога (0 — дошёл). */
    public static long left(long cur, long n) {
        return Math.max(0, n - Math.max(0, cur));
    }

    /** Тематики, которые есть среди предметов, в порядке первого появления (пустые не считаются). */
    public static List<String> themes(Collection<Entry> entries) {
        List<String> out = new ArrayList<>();
        for (Entry e : entries) {
            if (e.theme() != null && !e.theme().isEmpty() && !out.contains(e.theme())) out.add(e.theme());
        }
        return out;
    }

    /** Сколько предметов проходит запрос. */
    public static int count(Collection<Entry> entries, Query q) {
        int n = 0;
        for (Entry e : entries) if (matches(e, q)) n++;
        return n;
    }
}
