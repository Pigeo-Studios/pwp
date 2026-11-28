package com.pigeostudios.sbwchunkload.classifier;

/**
 * Профиль поведения снаряда: как часто обновлять и как далеко смотреть
 * вперёд. Значения — часть внутренней логики, а не пользовательские
 * настройки: они подобраны под скорости снарядов SBW/TaCZ/PointBlank.
 *
 * <p>В конфиге остались только понятные вещи (упреждение, ширина коридора,
 * лимиты). Двенадцать отдельных ключей (bullet, rocket, heavy, ballistic)
 * удалены как лишний шум.</p>
 */
public enum ProjectileProfile {

    /** Быстрые линейные: SBW-пули, тазеры, TaCZ-пули — ~24 блока/тик. */
    FAST_LINEAR(1, 24, 128),

    /** Медленные линейные: ракеты, ПТУРы, НУРС. */
    SLOW_LINEAR(4, 16, 96),

    /** Тяжёлые снаряды автопушек/пушек: быстрые, но крупные. */
    HEAVY(2, 24, 128),

    /** Бомбы/падающее вооружение: медленные, часто с гравитацией. */
    BALLISTIC(3, 16, 64),

    /** Не летит (клейморы, мины и пр.): не трекается. */
    STATIC(Integer.MAX_VALUE, 0, 0);

    private final int refreshInterval;
    private final int minimumLookahead;
    private final int maximumLookahead;

    ProjectileProfile(int refreshInterval, int minimumLookahead, int maximumLookahead) {
        this.refreshInterval = refreshInterval;
        this.minimumLookahead = minimumLookahead;
        this.maximumLookahead = maximumLookahead;
    }

    /** Через сколько тиков обновлять снаряд этого профиля. */
    public int refreshInterval() {
        return refreshInterval;
    }

    /** Минимальное упреждение в блоках. */
    public int minimumLookahead() {
        return minimumLookahead;
    }

    /** Максимальное упреждение в блоках. */
    public int maximumLookahead() {
        return maximumLookahead;
    }
}
