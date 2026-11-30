package com.pigeostudios.pwp.warfare.stats;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Сцена «Твой вклад» на экране итогов: категории очков матча вылетают по одной от самой слабой к самой сильной
 * (ритм ускоряется, тон посадки растёт), перед главной — пауза, главная садится крупно с ударом, затем итог
 * докручивается до финала и карточки улетают в блок «Мой вклад». Здесь — только расписание (мс от начала сцены) и
 * правила, рисует и озвучивает клиент ({@code VictoryScreen}).
 */
public final class ContributionReel {
    private ContributionReel() {}

    /** Больше карточек не показываем: остаются самые весомые (порядок — по возрастанию). */
    public static final int MAX_CARDS = 8;

    /** Шаг между стартами первых карточек; дальше короче в {@link #ACCEL} раз до {@link #MIN_GAP_MS}. */
    public static final long BASE_GAP_MS = 430;

    public static final long MIN_GAP_MS = 190;
    public static final double ACCEL = 0.84;
    /** Полёт обычной карточки до места. */
    public static final long FLY_MS = 320;
    /** «Барабанная дробь» перед главной карточкой и её полёт (дольше и с ударом). */
    public static final long TOP_PAUSE_MS = 380;

    public static final long TOP_FLY_MS = 460;
    /** От посадки главной до начала счётчика итога. */
    public static final long TOTAL_DELAY_MS = 260;

    public static final long TOTAL_MIN_MS = 650;
    public static final long TOTAL_MAX_MS = 1500;
    /** Итог стоит на экране перед улётом в блок. */
    public static final long HOLD_MS = 900;
    /** Улёт в блок «Мой вклад»: длительность и сдвиг между карточками. */
    public static final long OUT_MS = 560;

    public static final long OUT_STAGGER_MS = 45;
    /** Тон посадки: от первой карточки к предпоследней (у главной свой звук). */
    public static final float PITCH_LOW = 0.80F;

    public static final float PITCH_HIGH = 1.45F;

    /** Категория очков матча. */
    public record Item(String id, long count, long points) {}

    /** Карточка: место по возрастанию (0 — самая слабая), главная ли, старт и посадка. */
    public record Card(Item item, int rank, boolean top, long startMs, long landMs, float pitch) {}

    /**
     * Расписание. {@code total} — итог очков (может отличаться от суммы карточек: не все категории показаны).
     * {@code totalStartMs..totalEndMs} — докрутка итога, {@code outStartMs..endMs} — улёт карточек в блок.
     */
    public record Plan(List<Card> cards, long total, long totalStartMs, long totalEndMs, long outStartMs, long endMs) {
        public boolean isEmpty() {
            return cards.isEmpty();
        }

        /** Начало улёта карточки {@code i} (сдвиг по порядку снизу вверх: главная улетает последней). */
        public long outStartOf(int i) {
            return outStartMs + (long) i * OUT_STAGGER_MS;
        }
    }

    /** Пустая сцена: показывать нечего (наблюдатель, нет очков). */
    public static final Plan EMPTY = new Plan(List.of(), 0, 0, 0, 0, 0);

    /**
     * Порядок карточек: нулевые категории не показываем; самые весомые {@link #MAX_CARDS}; по возрастанию очков
     * (отрицательные — первыми), при равенстве — по id, чтобы порядок не прыгал.
     */
    public static List<Item> order(List<Item> items) {
        List<Item> shown = new ArrayList<>();
        for (Item i : items) if (i != null && i.points() != 0) shown.add(i);
        Comparator<Item> asc = Comparator.comparingLong(Item::points).thenComparing(Item::id);
        shown.sort(asc.reversed());
        if (shown.size() > MAX_CARDS) shown = new ArrayList<>(shown.subList(0, MAX_CARDS));
        shown.sort(asc);
        return shown;
    }

    public static Plan plan(List<Item> items, long total) {
        List<Item> shown = order(items);
        if (shown.isEmpty()) return EMPTY;
        List<Card> cards = new ArrayList<>();
        int n = shown.size();
        long t = 0;
        double gap = BASE_GAP_MS;
        for (int i = 0; i < n; i++) {
            boolean top = i == n - 1 && shown.get(i).points() > 0;
            if (top && i > 0) t += TOP_PAUSE_MS;
            long fly = top ? TOP_FLY_MS : FLY_MS;
            float pitch = n <= 2 ? PITCH_LOW : PITCH_LOW + (PITCH_HIGH - PITCH_LOW) * i / (float) (n - 2);
            cards.add(new Card(shown.get(i), i, top, t, t + fly, Math.min(PITCH_HIGH, pitch)));
            t += Math.round(gap);
            gap = Math.max(MIN_GAP_MS, gap * ACCEL);
        }
        long lastLand = cards.get(n - 1).landMs();
        long totalStart = lastLand + TOTAL_DELAY_MS;
        long totalEnd = totalStart + countDuration(total);
        long outStart = totalEnd + HOLD_MS;
        long end = outStart + (long) (n - 1) * OUT_STAGGER_MS + OUT_MS;
        return new Plan(List.copyOf(cards), total, totalStart, totalEnd, outStart, end);
    }

    /** Чем больше итог, тем дольше крутится счётчик (в пределах {@link #TOTAL_MIN_MS}..{@link #TOTAL_MAX_MS}). */
    public static long countDuration(long total) {
        long a = Math.abs(total);
        long ms = TOTAL_MIN_MS + Math.round(Math.log10(1 + a) * 300);
        return Math.max(TOTAL_MIN_MS, Math.min(TOTAL_MAX_MS, ms));
    }

    /** Значение счётчика в момент {@code t}: от 0 до {@code target}, быстро в начале и мягко к концу. */
    public static long countAt(long target, long t, long start, long end) {
        if (t <= start) return 0;
        if (t >= end || end <= start) return target;
        double k = (t - start) / (double) (end - start);
        double e = 1 - Math.pow(1 - k, 3);
        return Math.round(target * e);
    }
}
