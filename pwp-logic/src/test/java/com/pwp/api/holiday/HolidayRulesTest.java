package com.pwp.api.holiday;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.holiday.HolidayCalendar.Kind;
import com.pwp.api.holiday.HolidayCalendar.Window;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Правила праздничных событий ({@code docs/HOLIDAY_EVENTS_PLAN.md}). */
class HolidayRulesTest {

    private static long msk(int y, int m, int d, int h) {
        return ZonedDateTime.of(y, m, d, h, 0, 0, 0, HolidayCalendar.ZONE)
                .toInstant()
                .toEpochMilli();
    }

    // ===== календарь =====

    @Test
    void easterDatesMatchKnownYears() {
        assertEquals(LocalDate.of(2027, 3, 28), HolidayCalendar.westernEaster(2027));
        assertEquals(LocalDate.of(2026, 4, 5), HolidayCalendar.westernEaster(2026));
        assertEquals(LocalDate.of(2024, 3, 31), HolidayCalendar.westernEaster(2024));
        assertEquals(LocalDate.of(2027, 5, 2), HolidayCalendar.orthodoxEaster(2027));
        assertEquals(LocalDate.of(2026, 4, 12), HolidayCalendar.orthodoxEaster(2026));
        assertEquals(LocalDate.of(2024, 5, 5), HolidayCalendar.orthodoxEaster(2024));
        assertEquals(LocalDate.of(2025, 4, 20), HolidayCalendar.orthodoxEaster(2025));
        assertEquals(LocalDate.of(2025, 4, 20), HolidayCalendar.westernEaster(2025), "в 2025 Пасхи совпали");
    }

    @Test
    void easterHasTwoWindowsWhenFarApartAndOneWhenClose() {
        Window w27 = HolidayCalendar.defaults(Kind.EASTER, 2027);
        assertEquals(2, w27.live().size());
        assertEquals(LocalDate.of(2027, 3, 26), w27.live().get(0).start());
        assertEquals(LocalDate.of(2027, 5, 3), w27.live().get(1).end());
        assertFalse(w27.afterglowUntil().isAfter(LocalDate.of(2027, 5, 7)), "9 мая в окно не попадает");
        Window w25 = HolidayCalendar.defaults(Kind.EASTER, 2025);
        assertEquals(1, w25.live().size(), "совпавшие Пасхи — одно окно");
    }

    @Test
    void newYearWindowCrossesYearAndCoversBothChristmases() {
        Window w = HolidayCalendar.defaults(Kind.NEWYEAR, 2026);
        assertEquals("newyear_2026", w.eventId());
        assertEquals(LocalDate.of(2026, 12, 19), w.start());
        assertEquals(LocalDate.of(2027, 1, 14), w.end());
        assertEquals(SeasonPhase.LIVE, SeasonPhase.at(true, w, msk(2026, 12, 25, 20)));
        assertEquals(SeasonPhase.LIVE, SeasonPhase.at(true, w, msk(2027, 1, 7, 20)));
        assertEquals(
                LocalDate.of(2027, 9, 17),
                HolidayCalendar.defaults(Kind.BIRTHDAY, 2027).start(),
                "ДР 20.09");
    }

    // ===== фазы =====

    @Test
    void phasesFollowDatesAndSwitch() {
        Window w = HolidayCalendar.defaults(Kind.NEWYEAR, 2026);
        assertEquals(SeasonPhase.OFF, SeasonPhase.at(true, w, msk(2026, 12, 3, 12)));
        assertEquals(SeasonPhase.TEASER, SeasonPhase.at(true, w, msk(2026, 12, 12, 0)));
        assertEquals(SeasonPhase.LIVE, SeasonPhase.at(true, w, msk(2026, 12, 19, 0)));
        assertEquals(SeasonPhase.LIVE, SeasonPhase.at(true, w, msk(2027, 1, 14, 23)));
        assertEquals(SeasonPhase.AFTERGLOW, SeasonPhase.at(true, w, msk(2027, 1, 15, 0)));
        assertEquals(SeasonPhase.OFF, SeasonPhase.at(true, w, msk(2027, 1, 22, 0)));
        assertTrue(SeasonPhase.finished(w, msk(2027, 1, 22, 0)));
        assertFalse(SeasonPhase.finished(w, msk(2027, 1, 21, 23)));
        assertEquals(SeasonPhase.OFF, SeasonPhase.at(false, w, msk(2026, 12, 25, 20)), "рубильник сильнее дат");
        assertEquals(6, SeasonPhase.dayIndex(w, msk(2026, 12, 25, 1)));
    }

    @Test
    void easterBreakBetweenWindowsKeepsShopClosed() {
        Window w = HolidayCalendar.defaults(Kind.EASTER, 2027);
        SeasonPhase p = SeasonPhase.at(true, w, msk(2027, 4, 15, 12));
        assertEquals(SeasonPhase.BREAK, p);
        assertFalse(p.earning());
        assertFalse(p.shopOpen());
        assertTrue(p.visible());
        assertTrue(SeasonPhase.AFTERGLOW.marketOpen());
    }

    // ===== валюта =====

    private static EventTokens.Line line(String mode, int sec, int score, boolean won, int revives, int supply) {
        return new EventTokens.Line(mode, sec, score, won, true, revives, 0, 0, supply, 0, 0, 0, 0);
    }

    @Test
    void tokensForTypicalMatchesAreAboutTwenty() {
        EventTokens.Config c = EventTokens.Config.DEFAULT;
        // стрелок 25 мин, 130 очков, победа: 5 + 6 + 0 + 3
        assertEquals(14, EventTokens.forMatch(c, line("aas", 1500, 130, true, 0, 0)));
        // медик: 155 очков, 4 подъёма, поражение: 5 + 7 + 4 + 1
        assertEquals(17, EventTokens.forMatch(c, line("aas", 1500, 155, false, 4, 0)));
        // логист: 135 очков, 3 рейса по 1000, победа: 5 + 6 + 6 + 3
        assertEquals(20, EventTokens.forMatch(c, line("aas", 1500, 135, true, 0, 3000)));
    }

    @Test
    void tokensRespectCapsModesAndAfk() {
        EventTokens.Config c = EventTokens.Config.DEFAULT;
        assertEquals(0, EventTokens.forMatch(c, line("training", 1500, 500, true, 20, 0)), "стрельбище — 0");
        assertEquals(0, EventTokens.forMatch(c, line("aas", 200, 500, true, 20, 0)), "матч < 5 мин — 0");
        assertEquals(30, EventTokens.forMatch(c, line("aas", 3000, 900, true, 30, 9000)), "потолок за матч");
        assertEquals(15, EventTokens.forMatch(c, line("warmup", 3000, 900, true, 30, 9000)), "разминка ×0,5");
        assertEquals(1, EventTokens.forMatch(c, line("aas", 1500, 0, false, 0, 0)), "AFK: без участия, только исход");
        assertEquals(10, EventTokens.forMatch(c, line("aas", 1500, 0, false, 50, 0)) - 1, "дела — не больше 10");
        assertEquals(5, EventTokens.capForDay(c, 70, 20), "дневной потолок 75");
        assertEquals(0, EventTokens.capForDay(c, 80, 20));
        assertEquals(c, new EventTokens.Config(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0).normalized(), "пусто — по умолчанию");
    }

    @Test
    void exchangeIsTieredSoHoardingIsNotDoubleCoins() {
        assertEquals(300, TokenExchange.coins(100), "случайный игрок");
        assertEquals(150, TokenExchange.coins(50), "активный");
        assertEquals(2600, TokenExchange.coins(2000), "копил всё событие: 300×3 + 1700×1");
        assertEquals(0, TokenExchange.coins(-5));
        assertEquals(500, TokenExchange.coins(100, 50, 5, 5));
    }

    // ===== магазин дня =====

    @Test
    void dailyOffersAreStableAndSkipOwned() {
        List<String> pool = List.of("a", "b", "c", "d", "e", "f", "g", "h", "i", "j");
        long seed = DailyOffers.seed("u1", "newyear_2026", 3);
        List<String> one = DailyOffers.pick(pool, Set.of("c"), Map.of(), seed, 4);
        assertEquals(one, DailyOffers.pick(pool, Set.of("c"), Map.of(), seed, 4), "одни входы — одни предложения");
        assertEquals(4, one.size());
        assertFalse(one.contains("c"), "купленное не предлагается");
        assertTrue(DailyOffers.seed("u1", "e", 3) != DailyOffers.seed("u2", "e", 3), "у каждого свои");
        assertEquals(
                2,
                DailyOffers.pick(List.of("a", "b", "c"), Set.of("a"), Map.of(), seed, 4)
                        .size());
    }

    @Test
    void everyItemIsOfferedWithinCeilPoolOverCountVisitsWhateverTheGaps() {
        List<String> pool = List.of("a", "b", "c", "d", "e", "f", "g", "h", "i", "j");
        for (String uuid : List.of("u1", "u2", "u3", "u4")) {
            Map<String, Integer> last = new HashMap<>();
            Set<String> seen = new HashSet<>();
            int[] days = {0, 5, 10}; // заходит раз в 5 дней
            for (int day : days) {
                List<String> offers = DailyOffers.pick(pool, Set.of(), last, DailyOffers.seed(uuid, "ev", day), 4);
                for (String id : offers) last.put(id, day);
                seen.addAll(offers);
            }
            assertEquals(new HashSet<>(pool), seen, "за 3 захода (⌈10/4⌉) — весь пул: " + uuid);
        }
    }

    @Test
    void marketGivesDiscountsInRangeAndSkipsOwned() {
        List<String> pool = List.of("a", "b", "c", "d", "e", "f", "g", "h");
        List<DailyOffers.MarketOffer> m = DailyOffers.market(pool, Set.of("a", "b"), 42, 6);
        assertEquals(6, m.size());
        for (DailyOffers.MarketOffer o : m) {
            assertFalse(o.itemId().equals("a") || o.itemId().equals("b"));
            assertTrue(o.discountPct() >= 20 && o.discountPct() <= 50 && o.discountPct() % 5 == 0, o.toString());
        }
        assertEquals(70, DailyOffers.discounted(140, 50));
        assertEquals(112, DailyOffers.discounted(140, 20));
        assertEquals(1, DailyOffers.discounted(1, 50));
        assertEquals(0, DailyOffers.discounted(0, 50));
    }

    // ===== дорожка и цель =====

    @Test
    void trackFollowsEarnedNotBalance() {
        List<EventTrack.Tier> tiers = List.of(
                new EventTrack.Tier(300, "title_x", 0),
                new EventTrack.Tier(50, "patch_x", 0),
                new EventTrack.Tier(150, null, 20));
        assertEquals(0, EventTrack.reached(tiers, 49));
        assertEquals(2, EventTrack.reached(tiers, 150));
        assertEquals(
                List.of(new EventTrack.Tier(150, null, 20), new EventTrack.Tier(300, "title_x", 0)),
                EventTrack.newlyReached(tiers, 100, 320));
        assertTrue(EventTrack.newlyReached(tiers, 320, 400).isEmpty(), "второй раз не выдаётся");
    }

    @Test
    void communityGoalTiersUnlockAndAnnounceInSteps() {
        List<CommunityGoal.Tier> tiers = List.of(
                new CommunityGoal.Tier(1250, "patch_snowflake", null),
                new CommunityGoal.Tier(2500, "finish_garland", null),
                new CommunityGoal.Tier(5000, "namefx_frost", "vehicleSkin.winter"));
        assertEquals(1, CommunityGoal.reached(tiers, 2000));
        assertFalse(CommunityGoal.unlocked(tiers, 4999, "vehicleSkin.winter"));
        assertTrue(CommunityGoal.unlocked(tiers, 5000, "vehicleSkin.winter"));
        assertEquals(2, CommunityGoal.newlyReached(tiers, 1000, 2600).size());
        assertTrue(CommunityGoal.shouldAnnounce(240, 260, 5000, 5, 11 * 60_000, 10 * 60_000), "прошли 5 %");
        assertFalse(CommunityGoal.shouldAnnounce(240, 260, 5000, 5, 60_000, 10 * 60_000), "слишком часто");
        assertFalse(CommunityGoal.shouldAnnounce(260, 270, 5000, 5, 11 * 60_000, 10 * 60_000), "та же ступень 5 %");
        EventTokens.Line l = new EventTokens.Line("aas", 1500, 100, true, true, 4, 1, 2, 1000, 3, 0, 0, 0);
        assertEquals(4, CommunityGoal.gain(CommunityGoal.Counter.REVIVES, l, 2));
        assertEquals(10, CommunityGoal.gain(CommunityGoal.Counter.SUPPLIES, l, 2));
        assertEquals(4 + 1 + 2 + 2 + 3 + 2, CommunityGoal.gain(CommunityGoal.Counter.DEEDS, l, 2));
    }

    // ===== перемирие =====

    @Test
    void truceDefaultsToKyivMidnightAndLastsThreeMinutes() {
        TruceSchedule.Moment m = TruceSchedule.kyivNewYear(2027, "title_truce_2027");
        long kyivMidnightInMsk = msk(2027, 1, 1, 1); // полночь по Киеву = 01:00 МСК
        assertEquals(kyivMidnightInMsk - 30_000, m.startMs());
        assertTrue(m.activeAt(kyivMidnightInMsk));
        assertFalse(m.activeAt(kyivMidnightInMsk + 151_000));
        assertNull(TruceSchedule.active(List.of(m), kyivMidnightInMsk - 60_000));
        assertNotNull(TruceSchedule.upcoming(List.of(m), kyivMidnightInMsk - 60_000, 60));
        assertNotNull(TruceSchedule.active(List.of(m), kyivMidnightInMsk));
    }

    // ===== задания события =====

    @Test
    void eventQuestsCountOnlyTheirDayAndRewardOnce() {
        LocalDate xmas = LocalDate.of(2026, 12, 25);
        EventQuests.Quest daily = new EventQuests.Quest("ev_xmas", EventQuests.Kind.REVIVES, 5, 0, "patch_star", xmas);
        EventQuests.Quest whole = new EventQuests.Quest("ev_fobs", EventQuests.Kind.FOBS, 2, 50, null, null);
        EventTokens.Line l = new EventTokens.Line("aas", 1500, 100, true, true, 6, 2, 0, 0, 0, 0, 0, 0);
        List<EventQuests.Update> u =
                EventQuests.apply(List.of(daily, whole), Map.of(), new EventQuests.Match(l, 3, 1, 0, xmas.plusDays(1)));
        assertEquals(0, u.get(0).after(), "задание дня — только в свой день");
        assertTrue(u.get(1).justDone());
        u = EventQuests.apply(List.of(daily), Map.of(), new EventQuests.Match(l, 3, 1, 0, xmas));
        assertTrue(u.get(0).justDone());
        u = EventQuests.apply(List.of(daily), Map.of("ev_xmas", 5), new EventQuests.Match(l, 3, 1, 0, xmas));
        assertFalse(u.get(0).justDone(), "второй раз награды нет");
        assertEquals("ev_christmas_star_day", EventQuests.storageId("Christmas-star day"));
        assertTrue(EventQuests.storageId("a_very_long_identifier_for_quest_storage")
                        .length()
                <= 24);
    }
}
