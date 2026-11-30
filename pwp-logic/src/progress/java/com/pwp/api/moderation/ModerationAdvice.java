package com.pwp.api.moderation;

import java.util.List;
import java.util.Locale;

/**
 * Подсказка модератору «что обычно делают»: лестница по причине и прошлым наказаниям за 30 дней. Только совет —
 * решает человек.
 */
public final class ModerationAdvice {
    private ModerationAdvice() {}

    public static final long WINDOW_MS = 30L * 86_400_000L;

    public enum Step {
        OBSERVE,
        WARN,
        MUTE,
        KICK,
        BAN_1D,
        BAN_7D,
        BAN_30D;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** Прошлое наказание: тип из истории core (KICK, WARN, MUTE, BAN, TEAMKILL, AFK…) и когда. */
    public record Past(String type, long at) {}

    /** Сколько наказаний от людей за 30 дней: автоматические счётчики (тимкилл, AFK, разбан) не в счёт. */
    public static int recent(List<Past> history, long now) {
        int n = 0;
        for (Past p : history) {
            String t = p.type().toUpperCase(Locale.ROOT);
            boolean counted = t.equals("WARN") || t.equals("KICK") || t.equals("MUTE") || t.equals("BAN");
            if (counted && now - p.at() <= WINDOW_MS) n++;
        }
        return n;
    }

    public static int bans(List<Past> history) {
        return (int)
                history.stream().filter(p -> p.type().equalsIgnoreCase("BAN")).count();
    }

    public static Step suggest(String reason, List<Past> history, long now) {
        int n = recent(history, now);
        int bans = bans(history);
        String r = reason == null ? "" : reason;
        // читы наказываются только после своих глаз: сначала наблюдение
        if (r.equals("cheat")) return Step.OBSERVE;
        if (bans >= 2) return Step.BAN_30D;
        Step[] ladder =
                switch (r) {
                    case "toxic", "spam" -> new Step[] {Step.WARN, Step.MUTE, Step.BAN_1D, Step.BAN_7D};
                    case "afk" -> new Step[] {Step.WARN, Step.KICK};
                    default -> new Step[] {Step.WARN, Step.KICK, Step.BAN_1D, Step.BAN_7D};
                };
        return ladder[Math.min(n, ladder.length - 1)];
    }
}
