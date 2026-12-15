package com.pwp.core.holiday;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.api.cosmetics.GunFinish;
import com.pwp.api.holiday.EventTokens;
import com.pwp.api.holiday.HolidayCalendar;
import com.pwp.api.holiday.SeasonPhase;
import com.pwp.core.auth.AccessPolicy;
import com.pwp.core.model.MatchPlayer;
import com.pwp.core.model.MatchResult;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Праздничные события в core без БД: заготовка Нового года, разбор и проверка настроек, счётчики матча, доступ. */
class HolidayServiceTest {
    static long msk(int y, int m, int d, int h) {
        return ZonedDateTime.of(y, m, d, h, 0, 0, 0, HolidayCalendar.ZONE).toInstant().toEpochMilli();
    }

    static HolidayRepository.EventRow row(HolidayConfig c, boolean enabled) {
        HolidayRepository.EventRow r = new HolidayRepository.EventRow();
        r.eventId = HolidayDefaults.NY;
        r.kind = "newyear";
        r.enabled = enabled;
        r.config = HolidayService.GSON.toJson(c);
        r.rev = 1;
        return r;
    }

    @Test
    void newYearPresetIsValidAndRoundTrips() {
        HolidayConfig c = HolidayDefaults.newYear2026();
        assertNull(HolidayService.validate(HolidayDefaults.NY, "newyear", c));
        HolidayService.Event e = HolidayService.parse(row(c, true));
        assertNotNull(e);
        assertEquals(SeasonPhase.TEASER, e.phase(msk(2026, 12, 14, 12)));
        assertEquals(SeasonPhase.LIVE, e.phase(msk(2026, 12, 31, 23)));
        assertEquals(SeasonPhase.AFTERGLOW, e.phase(msk(2027, 1, 18, 12)));
        assertEquals(SeasonPhase.OFF, e.phase(msk(2027, 2, 1, 12)));
        // выключенное событие не видно
        assertEquals(SeasonPhase.OFF, HolidayService.parse(row(c, false)).phase(msk(2026, 12, 31, 23)));
    }

    @Test
    void presetItemsAreValidIdsAndShopCoversTrackAndQuests() {
        Set<String> ids = new HashSet<>();
        for (HolidayDefaults.Item it : HolidayDefaults.newYearItems()) {
            assertTrue(CosmeticRules.validSkinId(it.skinId()), it.skinId());
            assertTrue(ids.add(it.skinId()), "дубль " + it.skinId());
        }
        HolidayConfig c = HolidayDefaults.newYear2026();
        for (HolidayConfig.ShopItem s : c.shop.items) assertTrue(ids.contains(s.skinId), s.skinId);
        for (HolidayConfig.TrackTier t : c.track) if (t.skinId != null) assertTrue(ids.contains(t.skinId), t.skinId);
        for (HolidayConfig.QuestDef q : c.quests) {
            if (q.rewardSkinId != null) assertTrue(ids.contains(q.rewardSkinId), q.rewardSkinId);
        }
        for (HolidayConfig.GoalTier t : c.goal.tiers) if (t.skinId != null) assertTrue(ids.contains(t.skinId), t.skinId);
        assertTrue(ids.contains(c.moments.get(0).rewardSkinId));
        assertEquals(12, c.advent.cells.size());
        for (HolidayConfig.AdventCell a : c.advent.cells) if (a.skinId != null) assertTrue(ids.contains(a.skinId), a.skinId);
        assertNotNull(HolidayService.advent(c));
        // перемирие — полночь по Киеву: 01:00 МСК минус 30 с
        assertEquals(msk(2027, 1, 1, 1) - 30_000, HolidayService.momentStart(c.moments.get(0)));
    }

    @Test
    void eventFinishesAreNotInWeaponCase() {
        int n = 0;
        for (GunFinish f : GunFinish.values()) if (f.event()) n++;
        assertEquals(4, n);
    }

    @Test
    void validateRejectsBrokenConfigs() {
        HolidayConfig c = HolidayDefaults.newYear2026();
        assertEquals("bad event id", HolidayService.validate("Bad Id", "newyear", c));
        assertEquals("bad kind", HolidayService.validate("ny_x", "xmas", c));
        HolidayConfig dates = HolidayDefaults.newYear2026();
        dates.live.get(0).start = "2026-13-01";
        assertEquals("bad dates", HolidayService.validate("ny_x", "newyear", dates));
        HolidayConfig overlap = HolidayDefaults.newYear2026();
        overlap.live.add(new HolidayConfig.Span("2027-01-01", "2027-01-20"));
        assertEquals("bad dates", HolidayService.validate("ny_x", "newyear", overlap));
        HolidayConfig shop = HolidayDefaults.newYear2026();
        shop.shop.items.add(new HolidayConfig.ShopItem("../evil", 10));
        assertEquals("bad shop item", HolidayService.validate("ny_x", "newyear", shop));
        HolidayConfig quest = HolidayDefaults.newYear2026();
        quest.quests.add(new HolidayConfig.QuestDef("ev_x", "dance", 1, 1, null, null));
        assertEquals("bad quest", HolidayService.validate("ny_x", "newyear", quest));
        HolidayConfig advent = HolidayDefaults.newYear2026();
        advent.advent.start = "20 декабря";
        assertEquals("bad advent", HolidayService.validate("ny_x", "newyear", advent));
        HolidayConfig moment = HolidayDefaults.newYear2026();
        moment.moments.get(0).at = "полночь";
        assertEquals("bad moment", HolidayService.validate("ny_x", "newyear", moment));
    }

    @Test
    void lineFromMatchKnowsWinAndUnfinished() {
        MatchResult m = new MatchResult();
        m.mode = "aas";
        m.durationSeconds = 1800;
        m.winner = "BLUE";
        MatchPlayer p = new MatchPlayer();
        p.team = "blue";
        p.score = 120;
        p.revives = 4;
        p.suppliesDelivered = 900;
        EventTokens.Line l = HolidayService.line(m, p);
        assertTrue(l.won());
        assertTrue(l.finished());
        assertEquals(4, l.revives());
        m.winner = "NONE";
        assertFalse(HolidayService.line(m, p).finished());
        assertFalse(HolidayService.line(m, p).won());
    }

    @Test
    void moneyEndpointsAreServerOnly() {
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/events/buy"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/events/moment"));
        assertFalse(AccessPolicy.serverOnly("GET", "/api/v1/events/player/abc"));
    }

    @Test
    void isoDatesUseMoscowOffset() {
        assertEquals("2026-12-19T00:00+03:00", HolidayService.iso(java.time.LocalDate.of(2026, 12, 19), false));
        assertEquals("2027-01-14T23:59:59+03:00", HolidayService.iso(java.time.LocalDate.of(2027, 1, 14), true));
    }

    @Test
    void launcherSeasonKeepsLauncherFormat() {
        HolidayService.Event e = HolidayService.parse(row(HolidayDefaults.newYear2026(), true));
        long now = msk(2026, 12, 31, 20);
        java.util.Map<String, Object> a = LauncherSeason.active(e, now, null);
        // лаунчер сравнивает start/end строками с местной датой yyyy-MM-dd
        assertEquals("2026-12-12", a.get("start")); // с тизера: оформление за неделю до начала
        assertEquals("2027-01-21", a.get("end"));
        assertEquals("#9fd8ff", a.get("accent"));
        assertEquals("snow", a.get("particles"));
        assertEquals("bells", a.get("sound"));
        assertEquals("", a.get("background")); // ключ набора картинок — не ссылка, лаунчер берёт обычный фон
        assertTrue(((java.util.Map<?, ?>) a.get("title")).containsKey("ru"));
        assertTrue(LauncherSeason.json(a).getBytes(java.nio.charset.StandardCharsets.UTF_8).length < 4096);
        assertTrue(LauncherSeason.shown(SeasonPhase.AFTERGLOW));
        assertTrue(LauncherSeason.shown(SeasonPhase.TEASER));
    }

    @Test
    void launcherValuesAreCleaned() {
        assertEquals("https://cdn.example/x.webp", LauncherSeason.safeUrl(" https://cdn.example/x.webp "));
        assertEquals("/season/newyear.webp", LauncherSeason.safeUrl("/season/newyear.webp"));
        assertEquals("", LauncherSeason.safeUrl("//evil.example/x"));
        assertEquals("", LauncherSeason.safeUrl("file:///c:/x"));
        assertEquals("leaves", LauncherSeason.particles("embers"));
        assertEquals("none", LauncherSeason.particles("lava"));
        assertEquals("spooky", LauncherSeason.sound("howl", "halloween"));
        assertEquals("radio", LauncherSeason.sound(null, "easter"));
        String j = LauncherSeason.json(java.util.Map.of("active", "x"));
        assertEquals(LauncherSeason.etag(j), LauncherSeason.etag(j));
        assertTrue(LauncherSeason.etag(j).matches("\"[0-9a-f]{16}\""));
    }

    @Test
    void teamPlayCountersFeedTokens() {
        MatchResult m = new MatchResult();
        m.mode = "aas";
        m.durationSeconds = 1800;
        m.winner = "RED";
        MatchPlayer p = new MatchPlayer();
        p.team = "BLUE";
        p.fobsBuilt = 1;
        p.ralliesPlaced = 2;
        p.defends = 1;
        p.transports = 1;
        p.vehicleAssists = 1;
        p.spawnsOn = 6;
        EventTokens.Line l = HolidayService.line(m, p);
        assertEquals(1 + 2 + 1 + 1 + 1 + 2, EventTokens.deeds(EventTokens.Config.DEFAULT, l));
    }

    @Test
    void oldDefaultGreetingIsReplacedOwnIsKept() {
        HolidayConfig c = HolidayDefaults.newYear2026();
        assertNull(HolidayDefaults.refreshGreeting(HolidayService.GSON.toJson(c)));

        c.greeting.put("ru", HolidayDefaults.OLD_NY_GREETING);
        String fresh = HolidayDefaults.refreshGreeting(HolidayService.GSON.toJson(c));
        assertNotNull(fresh);
        assertNull(HolidayDefaults.refreshGreeting(fresh));

        c.greeting.put("ru", "Своё приветствие");
        assertNull(HolidayDefaults.refreshGreeting(HolidayService.GSON.toJson(c)));
    }
}
