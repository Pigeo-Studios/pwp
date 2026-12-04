package com.pigeostudios.pwp.warfare.hud;

import java.util.ArrayList;
import java.util.List;

/**
 * Порядок бойцов в списке отряда на HUD (UI-32, Squad {@code A_0450_squad_list_zoom.jpg}): сначала лидер отряда, затем
 * бойцы без звена (черта цвета отряда), затем звено «Браво» (лидер звена первым), затем «Чарли». Внутри группы — порядок
 * вступления (как в списке отряда сервера), строки не прыгают. Чистая логика без Minecraft.
 */
public final class SquadListOrder {
    private SquadListOrder() {}

    /** Группа строки: цвет черты слева. */
    public enum Group {
        LEAD,
        SQUAD,
        BRAVO,
        CHARLIE
    }

    /**
     * Строка списка.
     *
     * @param lead лидер отряда или лидер своего звена
     * @param self это игрок
     */
    public record Entry(String name, Group group, boolean lead, boolean self) {}

    /**
     * @param leader лидер отряда (может быть пуст)
     * @param members все бойцы отряда в порядке вступления
     * @param bravoLead лидер звена «Браво» ("" — нет)
     * @param bravo бойцы «Браво»
     * @param charlieLead лидер звена «Чарли»
     * @param charlie бойцы «Чарли»
     * @param me ник игрока
     */
    public static List<Entry> order(
            String leader,
            List<String> members,
            String bravoLead,
            List<String> bravo,
            String charlieLead,
            List<String> charlie,
            String me) {
        List<Entry> out = new ArrayList<>(members.size());
        String lead = leader == null ? "" : leader;
        if (!lead.isEmpty() && members.contains(lead)) out.add(new Entry(lead, Group.LEAD, true, lead.equals(me)));
        for (String m : members) {
            if (m.equals(lead) || inTeam(m, bravoLead, bravo) || inTeam(m, charlieLead, charlie)) continue;
            out.add(new Entry(m, Group.SQUAD, false, m.equals(me)));
        }
        team(out, members, lead, bravoLead, bravo, Group.BRAVO, me);
        team(out, members, lead, charlieLead, charlie, Group.CHARLIE, me);
        return out;
    }

    private static boolean inTeam(String m, String teamLead, List<String> team) {
        return (teamLead != null && m.equals(teamLead)) || team.contains(m);
    }

    private static void team(
            List<Entry> out,
            List<String> members,
            String squadLead,
            String teamLead,
            List<String> team,
            Group g,
            String me) {
        String tl = teamLead == null ? "" : teamLead;
        if (!tl.isEmpty() && !tl.equals(squadLead) && members.contains(tl) && !listed(out, tl))
            out.add(new Entry(tl, g, true, tl.equals(me)));
        for (String m : members) {
            if (m.equals(squadLead) || m.equals(tl) || !team.contains(m) || listed(out, m)) continue;
            out.add(new Entry(m, g, false, m.equals(me)));
        }
    }

    /** Уже в списке (битые данные: боец в двух звеньях) — второй раз не выводим. */
    private static boolean listed(List<Entry> out, String name) {
        for (Entry e : out) if (e.name().equals(name)) return true;
        return false;
    }
}
