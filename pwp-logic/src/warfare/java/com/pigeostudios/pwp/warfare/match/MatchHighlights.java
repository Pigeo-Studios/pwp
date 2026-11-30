package com.pigeostudios.pwp.warfare.match;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.ToIntFunction;

/**
 * «Лучшие по ролям» на экране итогов (этап 5 беты): стрелок — больше всех убийств, медик — подъёмов, логист — очков
 * подвоза и стройки ({@link ScoreRules}), лидер — лидер отряда с наибольшим счётом отряда (сначала победившая
 * команда). Нулевой вклад наградой не считается: нет подъёмов — нет «лучшего медика». Считает сервер матча, клиент
 * только показывает.
 */
public final class MatchHighlights {
    private MatchHighlights() {}

    public enum Award {
        SHOOTER,
        MEDIC,
        LOGISTICS,
        LEADER;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * Игрок в итогах. {@code ledSquad} — отряд, которым игрок командовал последним (0 — не лидер); {@code squad} —
     * отряд, в котором закончил матч (0 — без отряда).
     */
    public record Line(
            String uuid,
            String name,
            String team,
            int kills,
            int revives,
            int logisticsPoints,
            int score,
            int squad,
            int ledSquad) {}

    /** Награда: кто и за какое число (убийства, подъёмы, очки логистики, очки отряда). */
    public record Pick(Award award, String uuid, String name, String team, int value) {}

    /** Очки логистики по счётчикам матча: подвоз + стройка. */
    public static int logisticsPoints(int supplies, int buildTicks) {
        return ScoreRules.points(ScoreRules.Category.SUPPLY, supplies)
                + ScoreRules.points(ScoreRules.Category.BUILD, buildTicks);
    }

    public static List<Pick> pick(List<Line> lines, String winner) {
        List<Pick> out = new ArrayList<>(4);
        best(lines, Award.SHOOTER, Line::kills, out);
        best(lines, Award.MEDIC, Line::revives, out);
        best(lines, Award.LOGISTICS, Line::logisticsPoints, out);
        leader(lines, winner, out);
        return out;
    }

    private static final Comparator<Line> TIE = Comparator.comparingInt(Line::score)
            .reversed()
            .thenComparing(l -> l.name() == null ? "" : l.name(), String.CASE_INSENSITIVE_ORDER);

    private static void best(List<Line> lines, Award a, ToIntFunction<Line> value, List<Pick> out) {
        Line top = null;
        for (Line l : lines) {
            int v = value.applyAsInt(l);
            if (v <= 0) continue;
            if (top == null) {
                top = l;
                continue;
            }
            int tv = value.applyAsInt(top);
            if (v > tv || (v == tv && TIE.compare(l, top) < 0)) top = l;
        }
        if (top != null) out.add(new Pick(a, top.uuid(), top.name(), top.team(), value.applyAsInt(top)));
    }

    private static void leader(List<Line> lines, String winner, List<Pick> out) {
        Map<String, Integer> squadScore = new HashMap<>();
        for (Line l : lines) {
            if (l.squad() > 0) squadScore.merge(key(l.team(), l.squad()), l.score(), Integer::sum);
        }
        Line top = null;
        int topScore = 0;
        boolean topWon = false;
        for (Line l : lines) {
            if (l.ledSquad() <= 0) continue;
            int s = squadScore.getOrDefault(key(l.team(), l.ledSquad()), 0);
            boolean won = winner != null && winner.equalsIgnoreCase(l.team());
            boolean better = top == null
                    || (won && !topWon)
                    || (won == topWon && (s > topScore || (s == topScore && TIE.compare(l, top) < 0)));
            if (better) {
                top = l;
                topScore = s;
                topWon = won;
            }
        }
        if (top != null) out.add(new Pick(Award.LEADER, top.uuid(), top.name(), top.team(), topScore));
    }

    private static String key(String team, int squad) {
        return (team == null ? "" : team.toUpperCase(Locale.ROOT)) + "#" + squad;
    }
}
