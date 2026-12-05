package com.pwp.api.social;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Турнирная сетка ({@code docs/SOCIAL_PLAN.md} §3): одиночное выбывание (по умолчанию) и двойное (финал без «сброса»).
 * Чистая функция: {@link #build} даёт матчи-«рецепты» (кто откуда приходит), {@link #resolve} по посеву и итогам
 * сыгранных матчей заполняет команды, проходы без соперника (BYE) и статусы. Общая для core (запись, места, очки) и
 * сайта/мода (рисунок сетки приходит из core уже разрешённым).
 *
 * <p>Команда — {@code long id > 0}; {@link #BYE} = 0 — «нет соперника»; {@code null} — ещё неизвестно.
 */
public final class Bracket {
    public static final long BYE = 0L;
    public static final int MAX_TEAMS = 64;

    public enum Format {
        SINGLE,
        DOUBLE;

        public static Format of(String s) {
            return "double".equalsIgnoreCase(s) ? DOUBLE : SINGLE;
        }
    }

    /** Сетка: W — верхняя, L — нижняя, F — гранд-финал (двойное выбывание). */
    public enum Side {
        W,
        L,
        F
    }

    /** Откуда команда в слоте: посев (номер 0..), победитель или проигравший матча с индексом. */
    public record Ref(char kind, int index) {
        public static Ref seed(int i) {
            return new Ref('S', i);
        }

        public static Ref winner(int m) {
            return new Ref('W', m);
        }

        public static Ref loser(int m) {
            return new Ref('L', m);
        }
    }

    /** Матч сетки: индекс, сторона, раунд (с 1), место в раунде (с 0), источники слотов. */
    public record Spec(int index, Side side, int round, int slot, Ref a, Ref b) {}

    public enum Status {
        /** Соперник ещё неизвестен. */
        WAITING,
        /** Обе команды известны — можно играть. */
        READY,
        /** Есть победитель (сыгран или проход без соперника). */
        DONE
    }

    /** Разрешённый матч: команды (null — неизвестно, {@link #BYE} — нет), победитель, проигравший. */
    public record Match(Spec spec, Long a, Long b, Long winner, Long loser, Status status) {
        public boolean playable() {
            return status == Status.READY;
        }

        /** Матч был сыгран (оба — настоящие команды), а не проход без соперника. */
        public boolean real() {
            return a != null && b != null && a != BYE && b != BYE;
        }
    }

    private Bracket() {}

    /** Ближайшая степень двойки ≥ n (минимум 2). */
    public static int size(int teams) {
        int p = 2;
        while (p < teams) p <<= 1;
        return p;
    }

    /**
     * Порядок посева в первом раунде на {@code p} мест: пары (1, p), (2, p-1)… разнесены так, что сильнейшие встречаются
     * позже; посевы ≥ числа команд — BYE, и они достаются верхним посевам.
     */
    static int[] seedOrder(int p) {
        List<Integer> order = new ArrayList<>(List.of(0));
        while (order.size() < p) {
            int n = order.size() * 2;
            List<Integer> next = new ArrayList<>(n);
            for (int s : order) {
                next.add(s);
                next.add(n - 1 - s);
            }
            order = next;
        }
        int[] out = new int[p];
        for (int i = 0; i < p; i++) out[i] = order.get(i);
        return out;
    }

    /** Рецепт сетки на {@code teams} команд. Двойное выбывание при 3+ командах, иначе — одиночное. */
    public static List<Spec> build(Format format, int teams) {
        if (teams < 2) return List.of();
        int p = size(Math.min(teams, MAX_TEAMS));
        int rounds = Integer.numberOfTrailingZeros(p);
        List<Spec> out = new ArrayList<>();
        int[] order = seedOrder(p);
        // верхняя сетка
        List<Integer> prev = new ArrayList<>();
        for (int i = 0; i < p / 2; i++) {
            int idx = out.size();
            out.add(new Spec(idx, Side.W, 1, i, Ref.seed(order[2 * i]), Ref.seed(order[2 * i + 1])));
            prev.add(idx);
        }
        List<List<Integer>> wbRounds = new ArrayList<>();
        wbRounds.add(prev);
        for (int r = 2; r <= rounds; r++) {
            List<Integer> cur = new ArrayList<>();
            for (int i = 0; i < prev.size() / 2; i++) {
                int idx = out.size();
                out.add(new Spec(idx, Side.W, r, i, Ref.winner(prev.get(2 * i)), Ref.winner(prev.get(2 * i + 1))));
                cur.add(idx);
            }
            wbRounds.add(cur);
            prev = cur;
        }
        if (format == Format.SINGLE || p < 4) return out;
        int wbFinal = prev.get(0);
        // нижняя сетка: нечётный раунд — между собой, чётный — против проигравших верхнего раунда
        List<Integer> lb = new ArrayList<>();
        List<Integer> wb1 = wbRounds.get(0);
        int lr = 1;
        for (int i = 0; i < wb1.size() / 2; i++) {
            int idx = out.size();
            out.add(new Spec(idx, Side.L, lr, i, Ref.loser(wb1.get(2 * i)), Ref.loser(wb1.get(2 * i + 1))));
            lb.add(idx);
        }
        for (int wr = 2; wr <= rounds; wr++) {
            // «падение» проигравших верхнего раунда wr — в обратном порядке (меньше повторных встреч)
            List<Integer> drops = new ArrayList<>(wbRounds.get(wr - 1));
            if (wr % 2 == 0) Collections.reverse(drops);
            lr++;
            List<Integer> cur = new ArrayList<>();
            for (int i = 0; i < lb.size(); i++) {
                int idx = out.size();
                out.add(new Spec(idx, Side.L, lr, i, Ref.winner(lb.get(i)), Ref.loser(drops.get(i))));
                cur.add(idx);
            }
            lb = cur;
            if (lb.size() > 1) {
                lr++;
                List<Integer> half = new ArrayList<>();
                for (int i = 0; i < lb.size() / 2; i++) {
                    int idx = out.size();
                    out.add(new Spec(idx, Side.L, lr, i, Ref.winner(lb.get(2 * i)), Ref.winner(lb.get(2 * i + 1))));
                    half.add(idx);
                }
                lb = half;
            }
        }
        int idx = out.size();
        out.add(new Spec(idx, Side.F, 1, 0, Ref.winner(wbFinal), Ref.winner(lb.get(0))));
        return out;
    }

    /**
     * Разрешить сетку.
     *
     * @param seeds команды по посеву (0 — первый посев); меньше мест — остальные BYE
     * @param results индекс матча → победитель (сыгранные); победитель не из пары матча игнорируется
     */
    public static List<Match> resolve(List<Spec> specs, List<Long> seeds, Map<Integer, Long> results) {
        List<Match> out = new ArrayList<>(specs.size());
        for (Spec s : specs) {
            Long a = team(s.a(), seeds, out);
            Long b = team(s.b(), seeds, out);
            Long winner = null;
            Long loser = null;
            Status st;
            if (a == null || b == null) {
                // сторона против ещё неизвестной — ждёт (даже BYE: вторая сторона может оказаться тоже BYE)
                st = Status.WAITING;
            } else if (a == BYE || b == BYE) {
                winner = a == BYE ? b : a;
                loser = BYE;
                st = Status.DONE;
            } else {
                Long w = results == null ? null : results.get(s.index());
                if (w != null && (w.equals(a) || w.equals(b))) {
                    winner = w;
                    loser = w.equals(a) ? b : a;
                    st = Status.DONE;
                } else {
                    st = Status.READY;
                }
            }
            out.add(new Match(s, a, b, winner, loser, st));
        }
        return out;
    }

    private static Long team(Ref r, List<Long> seeds, List<Match> done) {
        if (r.kind() == 'S') {
            if (r.index() >= seeds.size()) return BYE;
            Long t = seeds.get(r.index());
            return t == null || t <= 0 ? BYE : t;
        }
        Match m = done.get(r.index());
        return r.kind() == 'W' ? m.winner() : m.loser();
    }

    /** Чемпион или null, если сетка не доиграна. */
    public static Long champion(List<Match> resolved) {
        if (resolved.isEmpty()) return null;
        Match last = resolved.get(resolved.size() - 1);
        return last.status() == Status.DONE && last.winner() != BYE ? last.winner() : null;
    }

    /**
     * Места доигранной сетки: 1 — чемпион, 2 — финалист, 3 и 4 — полуфиналисты (одиночное: оба проигравших полуфинала
     * — 3; двойное: проигравший финала нижней сетки — 3, полуфинала нижней — 4). Остальные — не в карте (участник).
     */
    public static Map<Long, Integer> places(List<Match> resolved) {
        Map<Long, Integer> out = new LinkedHashMap<>();
        Long champ = champion(resolved);
        if (champ == null) return out;
        Match last = resolved.get(resolved.size() - 1);
        out.put(champ, 1);
        if (last.loser() != null && last.loser() != BYE) out.put(last.loser(), 2);
        boolean dbl = last.spec().side() == Side.F;
        if (!dbl) {
            int finalRound = last.spec().round();
            for (Match m : resolved) {
                if (m.spec().side() == Side.W && m.spec().round() == finalRound - 1 && m.real())
                    out.putIfAbsent(m.loser(), 3);
            }
            return out;
        }
        int lastL = 0;
        for (Match m : resolved)
            if (m.spec().side() == Side.L) lastL = Math.max(lastL, m.spec().round());
        for (Match m : resolved) {
            if (m.spec().side() != Side.L || !m.real()) continue;
            if (m.spec().round() == lastL) out.putIfAbsent(m.loser(), 3);
            else if (m.spec().round() == lastL - 1) out.putIfAbsent(m.loser(), 4);
        }
        return out;
    }
}
