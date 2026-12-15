package com.pwp.api.lobby;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Random;

/**
 * Голосование лобби за стороны: две колонки вариантов (команда 1 и команда 2), игрок выбирает по одной фракции в
 * каждой. Колонки считаются <b>отдельно</b> — как их показывает экран (счётчик под каждым флагом). Раньше победителем
 * была самая частая <i>пара</i>: при голосах (UA,RU), (UA,INS), (US,RU) экран показывал «Украина 2 · Россия 2», а
 * играли случайную пару из трёх.
 *
 * <p>Колонки — из перемешанного списка фракций: по {@link #PER_COLUMN} в каждой; вариантов меньше шести (слой
 * сузил фракции) — список делится пополам (раньше голосовать было нельзя: голоса молча отбрасывались).
 */
public final class SideVote {
    private SideVote() {}

    /** Вариантов в колонке не больше. */
    public static final int PER_COLUMN = 3;

    /** Колонки голосования из (уже перемешанного) списка фракций; меньше двух фракций — обе пустые. */
    public static Columns columns(List<String> factions) {
        List<String> all = factions == null ? List.of() : factions;
        if (all.size() < 2) return new Columns(List.of(), List.of());
        int first = Math.min(PER_COLUMN, all.size() / 2);
        int second = Math.min(PER_COLUMN, all.size() - first);
        return new Columns(List.copyOf(all.subList(0, first)), List.copyOf(all.subList(first, first + second)));
    }

    /** Две колонки вариантов. */
    public record Columns(List<String> team1, List<String> team2) {
        /** Голосовать есть за что: хотя бы в одной колонке больше одного варианта. */
        public boolean needsVote() {
            return team1.size() > 1 || team2.size() > 1;
        }

        /** Голос допустим: фракция первой колонки за команду 1, второй — за команду 2. */
        public boolean valid(String blue, String red) {
            return blue != null && red != null && team1.contains(blue) && team2.contains(red);
        }

        /**
         * Итог: в каждой колонке — {@link VoteTally#winner} по своим голосам (ничья — случайно среди лидеров,
         * голосов нет — случайный вариант колонки, как раньше «без голосов — случайная пара»). Колонка пуста — null.
         *
         * @param votes голоса [синие, красные]
         */
        public String[] result(Collection<String[]> votes, Random rnd) {
            Random r = rnd == null ? new Random() : rnd;
            List<String> blue = new ArrayList<>(), red = new ArrayList<>();
            if (votes != null) {
                for (String[] v : votes) {
                    if (v == null || v.length < 2) continue;
                    blue.add(v[0]);
                    red.add(v[1]);
                }
            }
            return new String[] {pick(team1, blue, r), pick(team2, red, r)};
        }

        private static String pick(List<String> column, List<String> votes, Random r) {
            if (column.isEmpty()) return null;
            var counts = VoteTally.count(votes, column);
            if (VoteTally.leaders(counts, column).isEmpty()) return column.get(r.nextInt(column.size()));
            return VoteTally.winner(counts, column, r);
        }
    }
}
