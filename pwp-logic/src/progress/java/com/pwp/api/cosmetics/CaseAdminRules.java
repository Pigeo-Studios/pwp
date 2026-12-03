package com.pwp.api.cosmetics;

import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Админ-форма кейса (карточка «Кейсы» в «Меню PWP» → Админ): одна проверка для экрана, игрового сервера и core.
 * Предметы админ выбирает из каталога списком — id руками не вводит; id нового кейса придумывает {@link #newId}.
 */
public final class CaseAdminRules {
    public static final int MAX_PRICE = 100_000;
    public static final int MAX_NAME = 64;
    public static final int MAX_DESCRIPTION = 300;
    /** Шаг кнопок «−/+» веса предмета внутри ступени. */
    public static final int WEIGHT_STEP = 50;

    private static final Pattern ID = Pattern.compile("[a-z0-9_]{3,64}");

    private CaseAdminRules() {}

    /** Ключ lang ошибки или null (можно сохранить). */
    public static String validate(String caseId, String name, int price, List<CaseOdds.Entry> items) {
        if (caseId == null || !ID.matcher(caseId).matches()) return "pwp_cosmetics.case.error.id";
        if (name == null || name.isBlank() || name.strip().length() > MAX_NAME) return "pwp_cosmetics.case.error.name";
        if (price < 1 || price > MAX_PRICE) return "pwp_cosmetics.case.error.price";
        return CaseOdds.validate(items);
    }

    /** Свободный id нового кейса: {@code case_2}, {@code case_3}, … */
    public static String newId(Collection<String> existing) {
        for (int n = 2; ; n++) {
            String id = "case_" + n;
            if (existing == null || !existing.contains(id)) return id;
        }
    }

    /** Следующая ступень по кругу (кнопка ступени в строке предмета). */
    public static CaseGrade nextGrade(CaseGrade g) {
        CaseGrade[] all = CaseGrade.values();
        return g == null ? all[0] : all[(g.ordinal() + 1) % all.length];
    }

    /** Вес после «−/+»: в пределах 1..{@link CaseOdds#MAX_ITEM_WEIGHT}. */
    public static int stepWeight(int weight, int dir) {
        int w = weight + Integer.signum(dir) * WEIGHT_STEP;
        if (weight == 1 && dir > 0) w = WEIGHT_STEP;
        return Math.max(1, Math.min(CaseOdds.MAX_ITEM_WEIGHT, w));
    }

    /** Сколько процентов цены в среднем возвращает распыление (подсказка админу: кейс — сток Coins, норма ≤ 25 %). */
    public static int salvagePercent(List<CaseOdds.Entry> items, int price) {
        if (price <= 0) return 0;
        return (int) Math.round(CaseOdds.expectedSalvage(items) * 100.0 / price);
    }
}
