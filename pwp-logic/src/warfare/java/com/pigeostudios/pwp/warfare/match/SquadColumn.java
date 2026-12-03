package com.pigeostudios.pwp.warfare.match;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Колонка отрядов меню K как в Squad (UI_BEHAVIOR_GAPS Q6–Q8, Q11): что можно сделать с бойцом (меню и зоны
 * перетаскивания — один список), меню строки отряда по ПКМ, список «Без отряда» и геометрия зон перетаскивания. Только
 * то, что показывать; права и отказы с причиной проверяет сервер ({@code SquadActions}, {@code SquadInviteService}).
 *
 * <p>Ключи действий бойца совпадают с хвостами lang {@code gui.pwpwarfare.squad.menu.<ключ>}: «promote», «set_bravo»,
 * «set_charlie», «add_bravo», «add_charlie», «remove_ft», «kick», «disband», «pass_bravo», «pass_charlie».
 */
public final class SquadColumn {
    private SquadColumn() {}

    /** Сдвиг мыши (GUI px), после которого нажатие на бойца — перетаскивание, а не клик. */
    public static final int DRAG_SLOP = 4;

    /** Зона «исключить» — красная (как у Squad). */
    public static final String KICK = "kick";

    /** Бойцы отряда по звеньям — то, что клиент знает о составе. */
    public record Squad(
            String leader,
            Collection<String> members,
            String bravoLeader,
            Collection<String> bravo,
            String charlieLeader,
            Collection<String> charlie) {
        boolean inBravo(String n) {
            return n.equals(bravoLeader) || bravo.contains(n);
        }

        boolean inCharlie(String n) {
            return n.equals(charlieLeader) || charlie.contains(n);
        }
    }

    /**
     * Действия {@code me} над бойцом {@code target} своего отряда. Лидер — передать лидерство, назначить командиром
     * звена, перевести в звено / убрать из звена, исключить (и в меню — распустить отряд); командир звена — передать
     * своё звено, взять в своё звено, убрать из звена. Действия-«ничего» (перевести в звено, где он уже есть) не
     * предлагаются. {@code drag} — зоны перетаскивания: без «распустить» (это не о бойце).
     */
    public static List<String> memberActions(Squad s, String me, String target, boolean drag) {
        List<String> out = new ArrayList<>();
        if (s == null || me == null || target == null || me.equals(target)) return out;
        if (!s.members().contains(me) || !s.members().contains(target)) return out;
        boolean inB = s.inBravo(target), inC = s.inCharlie(target);
        if (me.equals(s.leader())) {
            out.add("promote");
            if (!target.equals(s.bravoLeader())) out.add("set_bravo");
            if (!target.equals(s.charlieLeader())) out.add("set_charlie");
            if (!inB) out.add("add_bravo");
            if (!inC) out.add("add_charlie");
            if (inB || inC) out.add("remove_ft");
            out.add(KICK);
            if (!drag) out.add("disband");
        } else if (target.equals(s.leader())) {
            return out;
        } else if (me.equals(s.bravoLeader())) {
            out.add("pass_bravo");
            if (!inB) out.add("add_bravo");
            if (inB || inC) out.add("remove_ft");
        } else if (me.equals(s.charlieLeader())) {
            out.add("pass_charlie");
            if (!inC) out.add("add_charlie");
            if (inB || inC) out.add("remove_ft");
        }
        return out;
    }

    /**
     * Меню строки отряда по ПКМ (Squad: Toggle Lock, Disband, Leave Squad). Лидер — закрыть/открыть, позвать игрока
     * без отряда, распустить, покинуть; боец — покинуть; чужой отряд, пока ты без отряда, — вступить (если открыт и не
     * полон). Пусто — меню не открывать.
     */
    public static List<String> rowMenu(
            boolean mine, boolean leader, boolean locked, boolean inSquad, int size, int max) {
        List<String> out = new ArrayList<>();
        if (mine) {
            if (leader) {
                out.add(locked ? "unlock" : "lock");
                out.add("invite");
                out.add("disband");
            }
            out.add("leave");
        } else if (!inSquad && !locked && size < max) {
            out.add("join");
        }
        return out;
    }

    /**
     * «Без отряда» (Squad: свёрнутый ⌃ UNASSIGNED внизу колонки): союзники, которых нет ни в одном отряде, по нику без
     * учёта регистра. Обезличенные метки разведки («?N») и пустые ники — не игроки.
     */
    public static List<String> unassigned(Collection<String> allies, Collection<? extends Collection<String>> squads) {
        Set<String> taken = new HashSet<>();
        for (Collection<String> m : squads) taken.addAll(m);
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String a : allies) {
            if (a == null || a.isEmpty() || a.startsWith("?") || taken.contains(a) || !seen.add(a)) continue;
            out.add(a);
        }
        out.sort((x, y) -> {
            int c = x.toLowerCase(Locale.ROOT).compareTo(y.toLowerCase(Locale.ROOT));
            return c != 0 ? c : x.compareTo(y);
        });
        return out;
    }

    /** Кнопка «Позвать» у игрока без отряда: только лидеру и не у себя (полный отряд и прочее — причина с сервера). */
    public static boolean canInvite(boolean leader, String me, String target) {
        return leader && me != null && target != null && !me.equals(target);
    }

    /** Нажатие стало перетаскиванием: мышь ушла дальше {@link #DRAG_SLOP}. */
    public static boolean dragStarted(double sx, double sy, double mx, double my) {
        return Math.hypot(mx - sx, my - sy) > DRAG_SLOP;
    }

    /**
     * Высота полосы-зоны: зоны делят колонку поровну, но не выше {@code maxH} и не ниже {@code minH} (не влезли — нижние
     * уходят за край, {@link #zoneAt} их не находит).
     */
    public static int bandH(int areaH, int count, int minH, int maxH) {
        if (count <= 0) return 0;
        return Math.max(minH, Math.min(maxH, areaH / count));
    }

    /**
     * Номер зоны под курсором: полосы высотой {@code bandH} подряд от {@code top} (без зазоров), не ниже {@code bottom};
     * мимо — -1 (отпустил мимо — ничего, как у Squad).
     */
    public static int zoneAt(int top, int bottom, int bandH, int count, double y) {
        if (bandH <= 0 || y < top || y >= bottom) return -1;
        int i = (int) Math.floor((y - top) / bandH);
        if (i < 0 || i >= count || top + (i + 1) * bandH > bottom) return -1;
        return i;
    }
}
