package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.match.ScoreRules.Category;
import org.junit.jupiter.api.Test;

/** Баланс «честного вклада» (этап 4): одна формула очков, XP из неё, сравнимый итог у стрелка, медика и логиста. */
class XpRulesTest {
    @Test
    void pointsPerCategoryLikeSquad() {
        assertEquals(10, ScoreRules.points(Category.KILL, 1));
        assertEquals(5, ScoreRules.points(Category.ASSIST, 1));
        assertEquals(15, ScoreRules.points(Category.REVIVE, 1));
        assertEquals(25, ScoreRules.points(Category.CAPTURE, 1));
        assertEquals(30, ScoreRules.points(Category.VEHICLE, 1));
        assertEquals(-20, ScoreRules.points(Category.TEAMKILL, 1));
        // дробное копится, не округляется вверх
        assertEquals(0, ScoreRules.points(Category.SUPPLY, 99));
        assertEquals(20, ScoreRules.points(Category.SUPPLY, 1000));
        assertEquals(0, ScoreRules.points(Category.HEAL, 9.9));
        assertEquals(1, ScoreRules.points(Category.HEAL, 10.0));
        double five = 0;
        for (int i = 0; i < 5; i++) five += 2.0F;
        assertEquals(1, ScoreRules.points(Category.HEAL, five), "5 шагов аптечки по 2 HP — ровно 10");
        assertEquals(0, ScoreRules.points(Category.BUILD, 99));
        assertEquals(2, ScoreRules.points(Category.BUILD, 200));
        assertEquals(0, ScoreRules.points(Category.KILL, -3), "отрицательный счётчик — ноль");
    }

    @Test
    void scoreIsSumOfCategories() {
        var c = new ScoreRules.Counters(2, 3, 1, 1, 1, 500, 25, 250, 0);
        int sum = 0;
        for (Category cat : Category.values()) sum += ScoreRules.points(cat, c.get(cat));
        assertEquals(sum, ScoreRules.score(c));
        assertEquals(20 + 15 + 15 + 25 + 30 + 10 + 2 + 2, ScoreRules.score(c));
    }

    @Test
    void matchXpFromScoreMinutesAndOutcome() {
        assertEquals(50, XpRules.matchXp(0, 0, false));
        assertEquals(100 + 25 * 4 + 100 * 5, XpRules.matchXp(100, 25, true));
        assertEquals(XpRules.matchXp(0, 60, true), XpRules.matchXp(0, 600, true), "минуты — до потолка");
        assertEquals(XpRules.matchXp(0, 10, false), XpRules.matchXp(-50, 10, false), "минус очков не отнимает XP");
        assertEquals(75, XpRules.eventXp(ScoreRules.REVIVE));
        assertEquals(0, XpRules.eventXp(ScoreRules.TEAMKILL));
        assertEquals(70, XpRules.fallbackCoins(40, true));
        assertEquals(20, XpRules.fallbackCoins(-5, false));
    }

    /** Обычный матч 25 мин: стрелок, медик и логист выходят на сравнимый XP (разница не больше 25%). */
    @Test
    void rolesComparableInTypicalMatch() {
        // стрелок: 6 убийств, 4 помощи, 2 захвата
        var rifle = new ScoreRules.Counters(6, 4, 0, 2, 0, 0, 0, 0, 0);
        // медик: 2 убийства, 2 помощи, 4 подъёма, 150 HP союзникам, 2 захвата
        var medic = new ScoreRules.Counters(2, 2, 4, 2, 0, 0, 150, 0, 0);
        // логист: 1 убийство, 1 помощь, 3 полных рейса (3000), 3 мин работы лопатой, 1 захват
        var logi = new ScoreRules.Counters(1, 1, 0, 1, 0, 3000, 0, 3 * 60 * 20, 0);
        long r = XpRules.matchXp(ScoreRules.score(rifle), 25, true);
        long m = XpRules.matchXp(ScoreRules.score(medic), 25, true);
        long l = XpRules.matchXp(ScoreRules.score(logi), 25, true);
        long max = Math.max(r, Math.max(m, l));
        long min = Math.min(r, Math.min(m, l));
        assertTrue(max <= min * 1.25, "XP стрелка/медика/логиста: " + r + "/" + m + "/" + l);
        // уровень core (N × 1000 XP): на первых уровнях — примерно уровень за матч, как было
        assertTrue(min >= 600 && max <= 1200, "XP за матч: " + r + "/" + m + "/" + l);
    }

    @Test
    void feedShowsOnlyGrowth() {
        var f = new XpRules.Feed();
        assertEquals(10, f.take(Category.KILL, 1));
        assertEquals(0, f.take(Category.KILL, 1), "то же самое второй раз не показываем");
        assertEquals(20, f.take(Category.KILL, 3));
        // лечение копится: 9 HP — ничего, 12 — +1
        assertEquals(0, f.take(Category.HEAL, 9));
        assertEquals(1, f.take(Category.HEAL, 12));
        // стройка снята (разобрал свою) и набрана снова — второй плашки нет
        assertEquals(3, f.take(Category.BUILD, 300));
        assertEquals(0, f.take(Category.BUILD, 0));
        assertEquals(0, f.take(Category.BUILD, 300));
        assertEquals(1, f.take(Category.BUILD, 400));
        assertEquals(0, f.take(Category.TEAMKILL, 2), "тимкилл плашки не даёт");
    }

    @Test
    void healOnlyWoundedAlliesByRealHp() {
        assertEquals(4.0, HealCredit.credited(false, true, 10, 14));
        assertEquals(0.0, HealCredit.credited(true, true, 10, 14), "себя — не в зачёт");
        assertEquals(0.0, HealCredit.credited(false, false, 10, 14), "врага — не в зачёт");
        assertEquals(0.0, HealCredit.credited(false, true, 20, 20), "здорового — 0");
        assertEquals(1.0, HealCredit.credited(false, true, 19, 20), "аптечка +2 на 19 HP — засчитан 1");
    }

    @Test
    void longestRoleWins() {
        var t = new RoleTime();
        assertEquals("rifleman", t.longest("rifleman"), "нет данных — роль при входе");
        t.add("rifleman", 60);
        t.add("medic", 300);
        t.add("rifleman", 100);
        t.add("", 1000);
        t.add(null, 1000);
        assertEquals("medic", t.longest("x"));
        t.add("rifleman", 140);
        assertEquals("rifleman", t.longest("x"), "300 против 300 — раньше набранная");
        assertEquals(300, t.secondsOn("rifleman"));
    }
}
