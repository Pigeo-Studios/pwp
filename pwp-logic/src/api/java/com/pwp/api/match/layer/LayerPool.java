package com.pwp.api.match.layer;

import com.pwp.api.match.GameModes;
import com.pwp.api.match.Seeding;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

/**
 * Какие слои лобби выносит на голосование (и какой берёт ротация без голосования).
 *
 * <ol>
 *   <li>Пул: админ включил слой (пустой пул — все слои карт); слой события ({@link Layer#event}) — только пока событие
 *       идёт.
 *   <li>Разминка: онлайн 1–5 ({@link Seeding#warmupTier}) и есть слой разминки — только он, голосования нет.
 *   <li>В голосовании нет «Стычки» и «Разминки» ({@link GameModes#inVote}); слой в рамках онлайна ({@link
 *       Layer#fitsOnline}); «Плацдарм» — при онлайне не больше {@link GameModes#MICRO_MAX_PLAYERS}; сидинг — только
 *       малые слои. Фильтр, после которого не осталось ничего, не применяется (лучше бой, чем никакого).
 *   <li>Без повторов: последние {@code noRepeat} сыгранных слоёв не предлагаются; карта последних {@link
 *       #MAP_NO_REPEAT} раундов (любой её слой) — тоже, как в Squad 10.3, если вариантов хватает (не хватает — запрет
 *       ослабляется по одному раунду); тот же «карта + режим», что в прошлый раз, — с весом в 4 раза меньше. Фракции
 *       без повторов — {@link FactionRotation}.
 *   <li>Разнообразие: до {@code options} вариантов случайно по весу; уже выбранный режим — вес /6, та же пара «карта +
 *       режим» — /12. Идёт событие и у него есть слой — он первым вариантом.
 * </ol>
 */
public final class LayerPool {
    /** Вариантов в голосовании по умолчанию (Squad-серверы обычно дают 3). */
    public static final int DEFAULT_OPTIONS = 3;

    public static final int MAX_OPTIONS = 4;
    /** Сколько последних слоёв не предлагать снова. */
    public static final int DEFAULT_NO_REPEAT = 2;
    /** Сколько раундов карта не повторяется (Squad 10.3). */
    public static final int MAP_NO_REPEAT = 2;

    /** Сколько последних слоёв помнит лобби. */
    public static final int HISTORY = 10;

    private LayerPool() {}

    /**
     * Вход выбора.
     *
     * @param layers все слои карт голосования
     * @param pool id слоёв, включённых админом; пусто — все
     * @param online онлайн лобби (люди + занявшие места боты)
     * @param seedingBelow порог сидинга ({@code community.seedingBelow}); 0 — сидинг выключен
     * @param events идущие события ({@code halloween}…)
     * @param recent последние сыгранные слои, новый первым
     * @param noRepeat сколько последних не предлагать
     * @param options сколько вариантов
     */
    public record Request(
            List<Layer> layers,
            Collection<String> pool,
            int online,
            int seedingBelow,
            Collection<String> events,
            List<String> recent,
            int noRepeat,
            int options) {
        public Request {
            layers = layers == null ? List.of() : List.copyOf(layers);
            pool = pool == null ? Set.of() : Set.copyOf(pool);
            events = events == null ? Set.of() : Set.copyOf(events);
            recent = recent == null ? List.of() : List.copyOf(recent);
            noRepeat = Math.max(0, Math.min(noRepeat, HISTORY));
            options = Math.max(1, Math.min(options, MAX_OPTIONS));
        }
    }

    /** Варианты голосования (1 — голосовать не за что; пусто — слоёв нет вовсе). */
    public static List<Layer> candidates(Request r, Random rnd) {
        List<Layer> base = inPool(r);
        if (base.isEmpty()) return List.of();
        if (Seeding.warmupTier(r.online(), r.seedingBelow())) {
            List<Layer> warm = filter(base, Layer::warmup);
            if (!warm.isEmpty()) return List.of(pick(avoidRecent(warm, r.recent(), 1), r, List.of(), rnd));
        }
        List<Layer> vote = votable(base, r);
        if (vote.isEmpty()) return List.of();
        List<Layer> fresh = avoidRecentMaps(avoidRecent(vote, r.recent(), r.noRepeat()), r, r.options());
        List<Layer> out = new ArrayList<>();
        for (Layer l : fresh) {
            if (l.event() != null && out.isEmpty()) out.add(l); // слой события — первым
        }
        List<Layer> left = new ArrayList<>(fresh);
        left.removeAll(out);
        while (out.size() < r.options() && !left.isEmpty()) {
            Layer l = pick(left, r, out, rnd);
            out.add(l);
            left.remove(l);
        }
        return List.copyOf(out);
    }

    /** Ротация без голосования: следующий слой (первый вариант). null — слоёв нет. */
    public static Layer next(Request r, Random rnd) {
        List<Layer> c = candidates(r, rnd);
        return c.isEmpty() ? null : c.get(0);
    }

    /** Слои, которые сейчас могли бы попасть в голосование (без случайности) — для админки. */
    public static List<Layer> eligible(Request r) {
        List<Layer> base = inPool(r);
        if (Seeding.warmupTier(r.online(), r.seedingBelow())) {
            List<Layer> warm = filter(base, Layer::warmup);
            if (!warm.isEmpty()) return warm;
        }
        return votable(base, r);
    }

    /**
     * Победитель голосования: больше всего голосов; ничья — раньше предложенный; голосов нет — первый вариант.
     * null — вариантов нет.
     */
    public static String winner(Map<String, Integer> counts, List<String> offered) {
        String best = null;
        int bestVotes = 0;
        for (String id : offered) {
            int v = counts.getOrDefault(id, 0);
            if (v > bestVotes) {
                best = id;
                bestVotes = v;
            }
        }
        if (best != null) return best;
        return offered.isEmpty() ? null : offered.get(0);
    }

    /** История: новый слой первым, без повторов подряд в списке, не длиннее {@link #HISTORY}. */
    public static List<String> remember(List<String> recent, String played) {
        List<String> out = new ArrayList<>();
        if (played != null && !played.isBlank()) out.add(played);
        if (recent != null) {
            for (String s : recent) {
                if (out.size() >= HISTORY) break;
                if (s != null && !s.equals(played)) out.add(s);
            }
        }
        return List.copyOf(out);
    }

    /**
     * Пул после переключения слоя админом. Пустой пул значит «все слои», поэтому первое выключение перечисляет
     * остальные; включены снова все — пул опять пустой (новые слои карт попадут в него сами).
     */
    public static List<String> togglePool(Collection<String> pool, List<Layer> all, String id) {
        List<String> out = new ArrayList<>();
        if (pool == null || pool.isEmpty()) {
            for (Layer l : all) if (!l.id().equals(id)) out.add(l.id());
            return List.copyOf(out);
        }
        out.addAll(pool);
        if (!out.remove(id)) out.add(id);
        boolean everything = all.stream().allMatch(l -> out.contains(l.id()));
        return everything ? List.of() : List.copyOf(out);
    }

    /** Слой в пуле (пустой пул — все). */
    public static boolean inPool(Collection<String> pool, String id) {
        return pool == null || pool.isEmpty() || pool.contains(id);
    }

    /** Слой по id среди всех. */
    public static Layer find(Collection<Layer> layers, String id) {
        if (id == null || layers == null) return null;
        for (Layer l : layers) if (l.id().equalsIgnoreCase(id.trim())) return l;
        return null;
    }

    // ---------- шаги ----------

    private static List<Layer> inPool(Request r) {
        List<Layer> out = new ArrayList<>();
        for (Layer l : r.layers()) {
            if (l.event() != null && !r.events().contains(l.event())) continue;
            if (!r.pool().isEmpty() && !r.pool().contains(l.id())) continue;
            out.add(l);
        }
        return out;
    }

    private static List<Layer> votable(List<Layer> base, Request r) {
        List<Layer> vote = filter(base, l -> GameModes.inVote(l.mode()));
        vote = soft(vote, l -> l.fitsOnline(r.online()));
        if (r.online() > GameModes.MICRO_MAX_PLAYERS) vote = soft(vote, l -> !GameModes.isMicro(l.mode()));
        if (Seeding.active(r.online(), r.seedingBelow())) vote = soft(vote, Layer::small);
        return vote;
    }

    private static List<Layer> avoidRecent(List<Layer> in, List<String> recent, int n) {
        for (int k = Math.min(n, recent.size()); k > 0; k--) {
            List<String> skip = recent.subList(0, k);
            List<Layer> out = filter(in, l -> !skip.contains(l.id()));
            if (!out.isEmpty()) return out;
        }
        return in;
    }

    /**
     * Без карт последних {@link #MAP_NO_REPEAT} раундов, пока остаётся не меньше {@code want} слоёв (или хоть один,
     * если и так меньше); иначе запрет ослабляется по одному раунду. Слой истории, которого больше нет, раунд
     * занимает, но карты не запрещает.
     */
    static List<Layer> avoidRecentMaps(List<Layer> in, Request r, int want) {
        int need = Math.max(1, Math.min(want, in.size()));
        for (int k = Math.min(MAP_NO_REPEAT, r.recent().size()); k > 0; k--) {
            Set<String> maps = new java.util.HashSet<>();
            for (String id : r.recent().subList(0, k)) {
                Layer l = find(r.layers(), id);
                if (l != null) maps.add(l.map());
            }
            List<Layer> out = filter(in, l -> !maps.contains(l.map()));
            if (out.size() >= need) return out;
        }
        return in;
    }

    private static Layer pick(List<Layer> from, Request r, List<Layer> chosen, Random rnd) {
        Layer last = r.recent().isEmpty() ? null : find(r.layers(), r.recent().get(0));
        double[] w = new double[from.size()];
        double sum = 0;
        for (int i = 0; i < from.size(); i++) {
            Layer l = from.get(i);
            double x = l.weight();
            if (last != null && sameBattle(l, last)) x /= 4;
            for (Layer c : chosen) {
                if (sameBattle(l, c)) x /= 12;
                else if (Objects.equals(l.mode(), c.mode())) x /= 6;
            }
            w[i] = x;
            sum += x;
        }
        double roll = rnd.nextDouble() * sum;
        for (int i = 0; i < w.length; i++) {
            roll -= w[i];
            if (roll < 0) return from.get(i);
        }
        return from.get(from.size() - 1);
    }

    /** Та же карта и режим (другое время/погода — почти тот же бой). */
    static boolean sameBattle(Layer a, Layer b) {
        return a.map().equals(b.map()) && a.mode().equals(b.mode());
    }

    private static List<Layer> filter(List<Layer> in, java.util.function.Predicate<Layer> p) {
        List<Layer> out = new ArrayList<>();
        for (Layer l : in) if (p.test(l)) out.add(l);
        return out;
    }

    /** Фильтр, который не оставляет пустоты: ничего не прошло — список как был. */
    private static List<Layer> soft(List<Layer> in, java.util.function.Predicate<Layer> p) {
        List<Layer> out = filter(in, p);
        return out.isEmpty() ? in : out;
    }
}
