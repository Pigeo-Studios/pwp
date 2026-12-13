package com.pwp.api.security;

/**
 * Перебор пароля и кодов — одно правило для всех проверок (вход лаунчера и сайта, смена пароля, привязка Telegram,
 * восстановление по коду, код 2FA). Два счёта:
 * <ul>
 *   <li><b>пара «аккаунт + адрес»</b> — жёсткая пауза: после {@link #FREE_FAILS} неудач подряд пауза растёт вдвое до
 *       {@link #MAX_PAUSE_MS}; так чужой со своего адреса упирается в паузу, а хозяина с другого адреса это не трогает;
 *   <li><b>аккаунт целиком</b> — мягкий порог против перебора с многих адресов: после {@link #ACCOUNT_FREE_FAILS}
 *       неудач пауза (до {@link #ACCOUNT_MAX_PAUSE_MS}) только для адресов, с которых хозяин ещё не входил
 *       ({@code trusted_ips}); с доверенного адреса пароль проверяется всегда — запереть хозяина нельзя.
 * </ul>
 * Попытка засчитывается <b>до</b> проверки пароля ({@link #begin}) и снимается при удаче ({@link #undo}) — пачка
 * одновременных запросов не проходит мимо счёта. Давняя неудача забывается через {@link #FORGET_MS}. Core держит
 * состояние в памяти; правило — здесь. Адреса IPv6 считаются по сети /64 ({@link #ipGroup}).
 */
public final class LoginLockout {
    private LoginLockout() {}

    /** Неудач подряд без паузы: опечатки не наказываем. */
    public static final int FREE_FAILS = 5;
    /** Первая пауза. */
    public static final long FIRST_PAUSE_MS = 30_000L;
    /** Потолок паузы. */
    public static final long MAX_PAUSE_MS = 15 * 60_000L;
    /** Через столько после последней неудачи счёт обнуляется. */
    public static final long FORGET_MS = 60 * 60_000L;
    /** Неудач по аккаунту со всех адресов до мягкой паузы для недоверенных адресов. */
    public static final int ACCOUNT_FREE_FAILS = 20;
    /** Потолок мягкой паузы аккаунта. */
    public static final long ACCOUNT_MAX_PAUSE_MS = 5 * 60_000L;
    /** Неверных вводов одного кода 2FA, после которых код гаснет (лаунчер и сайт — один счёт). */
    public static final int TWOFA_MAX_WRONG = 5;

    /** Счёт неудач подряд и время последней. */
    public record State(int fails, long lastFailAt) {
        public static final State NONE = new State(0, 0);

        /** С учётом забывания: давняя неудача — как не было. */
        public State fresh(long now) {
            return fails > 0 && now - lastFailAt >= FORGET_MS ? NONE : this;
        }
    }

    /** Пауза после {@code fails} неудач подряд (0 — можно сразу). */
    public static long pauseMs(int fails) {
        if (fails < FREE_FAILS) return 0;
        int step = Math.min(fails - FREE_FAILS, 10);
        return Math.min(MAX_PAUSE_MS, FIRST_PAUSE_MS << step);
    }

    /** Сколько ещё ждать до следующей попытки (0 — можно). */
    public static long waitMs(State s, long now) {
        State f = s == null ? State.NONE : s.fresh(now);
        long until = f.lastFailAt + pauseMs(f.fails);
        return f.fails == 0 ? 0 : Math.max(0, until - now);
    }

    /** Мягкая пауза аккаунта после {@code fails} неудач со всех адресов (0 — можно). */
    public static long accountPauseMs(int fails) {
        if (fails < ACCOUNT_FREE_FAILS) return 0;
        int step = Math.min(fails - ACCOUNT_FREE_FAILS, 10);
        return Math.min(ACCOUNT_MAX_PAUSE_MS, FIRST_PAUSE_MS << step);
    }

    /**
     * Сколько ждать перед попыткой: пауза пары «аккаунт + адрес» и — только для недоверенного адреса — мягкая пауза
     * аккаунта.
     */
    public static long waitMs(State pair, State account, boolean trustedIp, long now) {
        long p = waitMs(pair, now);
        if (trustedIp) return p;
        State a = account == null ? State.NONE : account.fresh(now);
        long aw = a.fails == 0 ? 0 : Math.max(0, a.lastFailAt + accountPauseMs(a.fails) - now);
        return Math.max(p, aw);
    }

    /** Итог {@link #begin}: ждать {@code waitMs} (попытка не засчитана) или проверять — с новыми счётами. */
    public record Attempt(long waitMs, State pair, State account) {
        public boolean allowed() {
            return waitMs <= 0;
        }
    }

    /**
     * Начать попытку: пауза идёт — отказ без счёта; иначе попытка сразу засчитана как неудача (снимается
     * {@link #undo} при верном пароле). Вызывать атомарно для пары и аккаунта.
     */
    public static Attempt begin(State pair, State account, boolean trustedIp, long now) {
        long wait = waitMs(pair, account, trustedIp, now);
        if (wait > 0) return new Attempt(wait, pair, account);
        return new Attempt(0, fail(pair, now), fail(account, now));
    }

    /** Снять засчитанную заранее попытку (пароль оказался верным): счёт −1, время прежней неудачи не трогаем. */
    public static State undo(State s) {
        if (s == null || s.fails <= 1) return State.NONE;
        return new State(s.fails - 1, s.lastFailAt);
    }

    /**
     * Ключ адреса для счётов и лимитов: IPv4 — как есть, IPv6 — сеть /64 (у одного абонента их миллиарды).
     * Без DNS: разбирается только запись адреса; непонятное — как есть, обрезанное до 64 знаков.
     */
    public static String ipGroup(String ip) {
        if (ip == null) return "";
        String s = ip.trim();
        if (s.startsWith("[") && s.endsWith("]")) s = s.substring(1, s.length() - 1);
        int pct = s.indexOf('%');
        if (pct >= 0) s = s.substring(0, pct);
        if (s.indexOf(':') < 0) return s.length() > 64 ? s.substring(0, 64) : s;
        String[] groups = expandV6(s.toLowerCase(java.util.Locale.ROOT));
        if (groups == null) return s.length() > 64 ? s.substring(0, 64) : s;
        if (groups[0].equals("0")
                && groups[1].equals("0")
                && groups[2].equals("0")
                && groups[3].equals("0")
                && groups[4].equals("0")
                && groups[5].equals("ffff")) {
            return s.substring(s.lastIndexOf(':') + 1); // ::ffff:1.2.3.4 — это IPv4
        }
        return groups[0] + ":" + groups[1] + ":" + groups[2] + ":" + groups[3] + "::/64";
    }

    /** Восемь групп без ведущих нулей или null, если это не адрес IPv6. */
    private static String[] expandV6(String s) {
        if (s.length() > 45 || !s.matches("[0-9a-f:.]+")) return null;
        String head = s, tail = "";
        int dbl = s.indexOf("::");
        if (dbl >= 0) {
            if (s.indexOf("::", dbl + 1) >= 0) return null;
            head = s.substring(0, dbl);
            tail = s.substring(dbl + 2);
        }
        java.util.List<String> h = parts(head), t = parts(tail);
        if (h == null || t == null) return null;
        int v4 = 0;
        java.util.List<String> all = new java.util.ArrayList<>(h);
        String last = t.isEmpty() ? (h.isEmpty() ? "" : h.get(h.size() - 1)) : t.get(t.size() - 1);
        if (last.contains(".")) v4 = 1; // хвост a.b.c.d занимает две группы
        int missing = 8 - h.size() - t.size() - v4;
        if (dbl < 0 && missing != 0) return null;
        if (dbl >= 0 && missing < 1) return null;
        for (int i = 0; i < (dbl >= 0 ? missing : 0); i++) all.add("0");
        all.addAll(t);
        String[] out = new String[8];
        for (int i = 0; i < 8 && i < all.size(); i++) {
            String g = all.get(i);
            if (g.contains(".")) {
                out[i] = "v4";
                if (i + 1 < 8) out[i + 1] = "v4";
                break;
            }
            if (g.isEmpty() || g.length() > 4) return null;
            out[i] = Integer.toHexString(Integer.parseInt(g, 16));
        }
        for (String g : out) if (g == null) return null;
        return out;
    }

    private static java.util.List<String> parts(String s) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (s.isEmpty()) return out;
        for (String p : s.split(":", -1)) {
            if (p.isEmpty()) return null;
            out.add(p);
        }
        return out;
    }

    /** Неудача: счёт +1 (давний счёт — с нуля). */
    public static State fail(State s, long now) {
        State f = s == null ? State.NONE : s.fresh(now);
        return new State(f.fails + 1, now);
    }

    /** Секунды для ответа «попробуйте через N с» (вверх, не меньше 1). */
    public static long waitSeconds(long waitMs) {
        return Math.max(1, (waitMs + 999) / 1000);
    }
}
