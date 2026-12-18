package com.pigeostudios.pwp.warfare.match;

import com.pwp.api.match.GameModes;
import java.util.Collection;
import java.util.Locale;

/**
 * Правила малых режимов («Плацдарм», «Стычка», «Разминка» — {@link GameModes#isSmall}) и ФОБа без логистики.
 *
 * <ul>
 *   <li>Малый режим: дистанции большой карты (150 блоков от точек для ралли) не помещаются на участок с точками в
 *       250 блоках, малый онлайн не ждёт 5 минут — ралли, ФОБы и ожидание короче.
 *   <li>ФОБ: как в Squad, радио ставят у своего грузовика снабжения, новый ФОБ — с нуля. Если у команды в этом
 *       матче логистики нет совсем (ни одной площадки с машиной {@link #SUPPLY_CATEGORY}: «Разминка», дивизия без
 *       снабжения, пул не загрузился) — радио ставится без грузовика и ФОБ сразу с запасом одного грузовика.
 *       Привязано к факту «нет логистики», а не к режиму (30.11.2026: техника есть во всех режимах; в «Разминке» —
 *       лёгкая, без снабжения).
 * </ul>
 *
 * Отступления от Squad ради малого онлайна — ROADMAP «Решения» (30.11.2026).
 */
public final class SmallModeRules {
    /** Ожидание старта в малых режимах не дольше, секунд (малый онлайн не ждёт 5 минут). */
    public static final int SMALL_WAITING_SECONDS = 90;
    /** Ралли не ближе к точке захвата, блоков (на большой карте — {@code minRallyPointDistance}, 150). */
    public static final int SMALL_RALLY_POINT_DISTANCE = 50;
    /** ФОБы одной команды не ближе друг к другу, блоков (на большой карте — {@code minHubDistance}, 150). */
    public static final int SMALL_HUB_DISTANCE = 100;
    /** Запас нового ФОБа без логистики — один грузовик (стройка и патроны), раз уж привезти некому. */
    public static final int NO_LOGISTICS_FOB_SUPPLY = 500;
    /** Категория пула логистической машины ({@code category} в content/…/vehicles.toml). */
    public static final String SUPPLY_CATEGORY = "SUPPLY";

    private SmallModeRules() {}

    /** Ожидание старта матча: в малом режиме — не дольше {@link #SMALL_WAITING_SECONDS}. */
    public static int waitingSeconds(String modeId, int configured) {
        return waitingSeconds(modeId, configured, SMALL_WAITING_SECONDS);
    }

    /**
     * Время предстарта по размеру слоя, как в Squad ({@code PrepTimeStandard} / {@code PrepTimeSmallScale}): обычный
     * слой — {@code standard}, малый ({@link GameModes#isSmall}) — {@code smallScale}, но не дольше обычного (админ
     * укоротил ожидание для проверки — малый не ждёт дольше). Отрицательное — 0.
     */
    public static int waitingSeconds(String modeId, int standard, int smallScale) {
        int s = Math.max(0, standard);
        return GameModes.isSmall(modeId) ? Math.min(s, Math.max(0, smallScale)) : s;
    }

    /**
     * Есть ли у команды логистика в этом матче: среди категорий её площадок с машиной есть {@link #SUPPLY_CATEGORY}
     * (регистр и пробелы не важны; null-элементы пропускаются).
     */
    public static boolean teamHasLogistics(Collection<String> padCategories) {
        if (padCategories == null) return false;
        for (String c : padCategories) {
            if (c != null && SUPPLY_CATEGORY.equals(c.trim().toUpperCase(Locale.ROOT))) return true;
        }
        return false;
    }

    /** Нужен ли свой грузовик рядом для радио ФОБа: правило включено и у команды есть логистика (как в Squad). */
    public static boolean fobNeedsLogistics(boolean configured, boolean teamHasLogistics) {
        return configured && teamHasLogistics;
    }

    /** Стартовый запас нового ФОБа (каждого пула): без логистики — {@link #NO_LOGISTICS_FOB_SUPPLY}, иначе 0. */
    public static int fobStartSupply(boolean teamHasLogistics) {
        return teamHasLogistics ? 0 : NO_LOGISTICS_FOB_SUPPLY;
    }

    /** Минимум от ралли до точки захвата. */
    public static int minRallyPointDistance(String modeId, int configured) {
        return GameModes.isSmall(modeId) ? Math.min(configured, SMALL_RALLY_POINT_DISTANCE) : configured;
    }

    /** Минимум между ФОБами одной команды. */
    public static int minHubDistance(String modeId, int configured) {
        return GameModes.isSmall(modeId) ? Math.min(configured, SMALL_HUB_DISTANCE) : configured;
    }
}
