package com.pigeostudios.pwp.warfare.kit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Варианты снаряжения в ките (выбор в деплое, как в Squad): у каждого слота вариантов — своё постоянное назначение,
 * без ручных меток. 41–44 — варианты ствола (слот 0), 45–46 — вторички (1), 47 — спец-оружия (3), 48 — гранат (2).
 * Метка {@code __ALT__<КАТЕГОРИЯ>} в {@code slotSkins} ставится сама при сохранении (её читают деплой и сервер), в
 * слотах 4–8 меток нет — это рюкзак. Раньше категорию выбирали кликом по букве над слотом (P/S/T/X/B) по кругу.
 */
public final class KitAltSlots {
    private KitAltSlots() {}

    public static final String PREFIX = "__ALT__";
    public static final int FIRST = 41;
    public static final int LAST = 48;

    /** Категория варианта по слоту; не слот вариантов — null. */
    public static String category(int slot) {
        if (slot >= 41 && slot <= 44) return "PRIMARY";
        if (slot == 45 || slot == 46) return "SECONDARY";
        if (slot == 47) return "SPECIAL";
        if (slot == 48) return "THROWABLE";
        return null;
    }

    /** Базовый слот хотбара, который вариант заменяет в деплое (0 — ствол, 1 — вторичка, 2 — гранаты, 3 — спец). */
    public static int baseSlot(String category) {
        return switch (category) {
            case "PRIMARY" -> 0;
            case "SECONDARY" -> 1;
            case "THROWABLE" -> 2;
            case "SPECIAL" -> 3;
            default -> -1;
        };
    }

    /** Замечание редактора к варианту: слот варианта и ключ lang {@code gui.pwpwarfare.kit_editor.issue.<key>}. */
    public record Issue(int slot, String key) {}

    /**
     * Что в вариантах, скорее всего, ошибка (редактор подсвечивает, сохранять не мешает):
     * {@code no_base} — вариант есть, а основного слота нет (в деплое вариант не к чему приложить);
     * {@code other_gun} — вариант ствола — другой ствол, а не тот же с другим прицелом (как в Squad варианты — обвесы).
     *
     * @param itemId слот → id предмета (пусто — нет)
     * @param gunId слот → GunId TaCZ (пусто — не ствол TaCZ)
     */
    public static List<Issue> issues(
            java.util.function.IntFunction<String> itemId, java.util.function.IntFunction<String> gunId) {
        List<Issue> out = new ArrayList<>();
        for (int slot = FIRST; slot <= LAST; slot++) {
            if (blank(itemId.apply(slot))) continue;
            int base = baseSlot(category(slot));
            if (blank(itemId.apply(base))) {
                out.add(new Issue(slot, "no_base"));
                continue;
            }
            String bg = gunId.apply(base);
            String ag = gunId.apply(slot);
            if (!blank(bg) && !blank(ag) && !bg.equals(ag)) out.add(new Issue(slot, "other_gun"));
        }
        return out;
    }

    private static boolean blank(String s) {
        return s == null || s.isEmpty();
    }

    /**
     * Проставить метки перед сохранением: в занятых слотах 41–48 — метка по назначению, в пустых и в 4–8 — убрать.
     * Остальное в списке слота (id скинов) не трогается.
     *
     * @param occupied слот → есть предмет
     */
    public static void applyMarkers(Map<Integer, List<String>> slotSkins, java.util.function.IntPredicate occupied) {
        for (int slot = 4; slot <= LAST; slot++) {
            if (slot == 9) slot = FIRST;
            List<String> list = new ArrayList<>(slotSkins.getOrDefault(slot, List.of()));
            list.removeIf(s -> s.startsWith(PREFIX));
            String cat = category(slot);
            if (cat != null && occupied.test(slot)) list.add(0, PREFIX + cat);
            if (list.isEmpty()) slotSkins.remove(slot);
            else slotSkins.put(slot, list);
        }
    }
}
