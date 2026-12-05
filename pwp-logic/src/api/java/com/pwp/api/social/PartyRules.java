package com.pwp.api.social;

import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;

/**
 * Пати на матч-сервере ({@code docs/SOCIAL_PLAN.md} §1.5–1.6): в какую команду звать участника и в какой отряд его
 * вести. Баланс команд не трогается ({@code TeamBalance}, правила 7.1: «стак» в обход баланса нельзя) — участник
 * только ждёт места в команде пати.
 */
public final class PartyRules {
    public static final String BLUE = "Blue";
    public static final String RED = "Red";

    private PartyRules() {}

    private static String norm(String team) {
        if (BLUE.equalsIgnoreCase(team)) return BLUE;
        if (RED.equalsIgnoreCase(team)) return RED;
        return null;
    }

    /**
     * Команда пати: команда лидера; лидер без команды — команда большинства участников (поровну — синяя, как
     * {@code TeamBalance.smaller}); ни у кого нет — null.
     *
     * @param leaderTeam команда лидера (пусто/NEUTRAL — нет)
     * @param memberTeams команды остальных участников на этом сервере
     */
    public static String partyTeam(String leaderTeam, List<String> memberTeams) {
        String lead = norm(leaderTeam);
        if (lead != null) return lead;
        int blue = 0, red = 0;
        if (memberTeams != null) {
            for (String t : memberTeams) {
                String n = norm(t);
                if (BLUE.equals(n)) blue++;
                else if (RED.equals(n)) red++;
            }
        }
        if (blue == 0 && red == 0) return null;
        return red > blue ? RED : BLUE;
    }

    /**
     * В какой отряд вести участника без отряда: отряд лидера пати, если он есть и не полон; иначе отряд, где больше
     * всего участников пати (поровну — меньший id); иначе -1 (сам выберет).
     *
     * @param leaderSquad отряд лидера пати в команде участника (-1 — нет)
     * @param partySquads отряд → сколько в нём участников пати (только команда участника)
     * @param full полон ли отряд
     */
    public static int squadToFollow(int leaderSquad, Map<Integer, Integer> partySquads, IntPredicate full) {
        if (leaderSquad >= 0 && !full.test(leaderSquad)) return leaderSquad;
        int best = -1;
        int bestCount = 0;
        if (partySquads != null) {
            for (Map.Entry<Integer, Integer> e : partySquads.entrySet()) {
                int id = e.getKey();
                int n = e.getValue() == null ? 0 : e.getValue();
                if (id < 0 || n <= 0 || full.test(id)) continue;
                if (n > bestCount || (n == bestCount && id < best)) {
                    best = id;
                    bestCount = n;
                }
            }
        }
        return best;
    }

    /**
     * Ждать ли места в команде пати: участник просил именно команду пати, а она переполнена (вход без команды,
     * {@code TeamBalance.Verdict.FULL}). Смена из другой команды ({@code UNBALANCED}) ожидание не включает — в бою
     * менять команду можно только по обычным правилам.
     */
    public static boolean shouldWait(String requestedTeam, String partyTeam, boolean verdictFull) {
        String r = norm(requestedTeam);
        return verdictFull && r != null && r.equals(norm(partyTeam));
    }
}
