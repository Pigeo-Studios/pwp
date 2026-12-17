package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SitePagesTest {
    private static SitePages.LeaderRow row(String nick, String team, String winner, int kills, int deaths, int score) {
        return new SitePages.LeaderRow(nick, team, winner, kills, deaths, 1, 0, score);
    }

    @Test
    void leadersSumByNickAndRankByMetric() {
        var rows = List.of(
                row("Ivan", "BLUE", "BLUE", 10, 2, 300),
                row("Ivan", "BLUE", "RED", 5, 5, 100),
                row("Petr", "RED", "RED", 20, 1, 200),
                row("", "RED", "RED", 99, 0, 999)); // без ника не попадает
        var byScore = SitePages.leaders(rows, "score", 10);
        assertEquals(2, byScore.size());
        assertEquals("Ivan", byScore.get(0).get("nickname"));
        assertEquals(400L, byScore.get(0).get("score"));
        assertEquals(2L, byScore.get(0).get("matches"));
        assertEquals(1L, byScore.get(0).get("wins"));
        assertEquals(2L, byScore.get(0).get("revives"));
        assertEquals(1, byScore.get(0).get("place"));
        var byKills = SitePages.leaders(rows, "kills", 1);
        assertEquals(1, byKills.size());
        assertEquals("Petr", byKills.get(0).get("nickname"));
        // неизвестный показатель — по очкам
        assertEquals("Ivan", SitePages.leaders(rows, "drop table", 10).get(0).get("nickname"));
        // uuid в ответе нет
        assertFalse(byScore.get(0).containsKey("uuid"));
    }

    @Test
    void kdNeedsMinimumMatches() {
        var rows = new java.util.ArrayList<SitePages.LeaderRow>();
        rows.add(row("Lucky", "BLUE", "BLUE", 9, 0, 10)); // один бой — в K/D не попадает
        for (int i = 0; i < SitePages.KD_MIN_MATCHES; i++) rows.add(row("Steady", "RED", "RED", 3, 1, 10));
        var kd = SitePages.leaders(rows, "kd", 10);
        assertEquals(1, kd.size());
        assertEquals("Steady", kd.get(0).get("nickname"));
        assertEquals(3.0, kd.get(0).get("kd"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void matchTeamsSplitsSidesAndPicksMvp() {
        var m = SitePages.matchTeams(List.of(
                new SitePages.MatchPlayerRow("A", "blue", "medic", 1, 2, 5, 0, 50),
                new SitePages.MatchPlayerRow("B", "RED", "rifleman", 4, 1, 0, 1, 120),
                new SitePages.MatchPlayerRow("C", "BLUE", "sl", 2, 2, 0, 2, 80),
                new SitePages.MatchPlayerRow("D", "", "", 0, 0, 0, 0, 0)));
        Map<String, List<Map<String, Object>>> teams = (Map<String, List<Map<String, Object>>>) m.get("teams");
        assertEquals(List.of("C", "A"), teams.get("BLUE").stream().map(p -> p.get("nickname")).toList());
        assertEquals("B", teams.get("RED").get(0).get("nickname"));
        assertEquals(1, teams.get("other").size());
        assertEquals("B", m.get("mvp"));
        // пустой матч — без mvp
        assertNull(SitePages.matchTeams(List.of()).get("mvp"));
    }

    @Test
    void guideHeadingsTitleAndSearch() {
        String text = "━━━━\n⚡ ***__КРАТКИЙ ЭКСКУРС__***\n━━━━\n\n>>> 1. ***Команда*** — экран выбора откроется сам.\n"
                + "🚀 ***__ПЕРВЫЙ МАТЧ__***\nТикеты — `-2` за смерть.";
        assertEquals(List.of("КРАТКИЙ ЭКСКУРС", "ПЕРВЫЙ МАТЧ"), SitePages.guideHeadings(text));
        assertEquals("Краткий экскурс", SitePages.guideTitle("001_quick_start", text));
        assertEquals("001_x", SitePages.guideTitle("001_x", "без заголовков"));
        assertEquals("Добро пожаловать в PWP!", SitePages.sentenceCase("ДОБРО ПОЖАЛОВАТЬ В PWP!"));
        assertEquals("Командир (КМД / ЦМД / CMD)", SitePages.sentenceCase("КОМАНДИР (КМД / ЦМД / CMD)"));
        assertEquals("ДРГ (диверсионно-разведывательная группа)",
                SitePages.sentenceCase("ДРГ (ДИВЕРСИОННО-РАЗВЕДЫВАТЕЛЬНАЯ ГРУППА)"));
        String plain = SitePages.plain(text);
        assertFalse(plain.contains("***"));
        assertFalse(plain.contains(">>>"));
        assertTrue(SitePages.snippet(plain, "тикеты", 20).contains("Тикеты"));
        assertNull(SitePages.snippet(plain, "вертолёт", 20));
        assertNull(SitePages.snippet(plain, " ", 20));
    }

    @Test
    void guideIdsAreStrict() {
        assertTrue(SitePages.guideId("001_quick_start"));
        assertFalse(SitePages.guideId("../config"));
        assertFalse(SitePages.guideId("001_quick_start.md"));
        assertFalse(SitePages.guideId(null));
        assertEquals("start", SitePages.guideGroup("000_welcome"));
        assertEquals("guides", SitePages.guideGroup("101_squad_leader"));
    }

    @Test
    void guideListFiltersByQuery() {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("000_welcome", "📖 ***__ДОБРО ПОЖАЛОВАТЬ__***\nPWP — это Squad в Майнкрафте.");
        all.put("106_slang", "📖 ***__СЛОВАРЬ СЛЕНГА__***\nАзимут — направление по компасу.");
        assertEquals(2, SiteController.guideList(all, null).size());
        var found = SiteController.guideList(all, "азимут");
        assertEquals(1, found.size());
        assertEquals("106_slang", found.get(0).get("id"));
        assertTrue(String.valueOf(found.get(0).get("snippet")).contains("Азимут"));
    }

    @Test
    void shareHtmlEscapesEverything() {
        String html = SitePages.shareHtml("https://pwp.example", "/p/X", "/#player/X", "<script>\"x\"", "a & b");
        assertFalse(html.contains("<script>"));
        assertTrue(html.contains("&lt;script&gt;&quot;x&quot;"));
        assertTrue(html.contains("a &amp; b"));
        assertTrue(html.contains("og:url\" content=\"https://pwp.example/p/X\""));
        assertTrue(html.contains("url=https://pwp.example/#player/X"));
        assertTrue(html.contains("og:image\" content=\"https://pwp.example/img/hero.webp\""));
    }

    @Test
    void robotsHidesModerationAndApi() {
        String r = SitePages.robots("https://pwp.example");
        assertTrue(r.contains("Disallow: /admin/"));
        assertTrue(r.contains("Disallow: /api/"));
        assertTrue(r.contains("Sitemap: https://pwp.example/sitemap.xml"));
        assertTrue(SitePages.sitemap("https://pwp.example").contains("<loc>https://pwp.example/</loc>"));
    }

    @Test
    void baseUsesConfigThenSafeHost() {
        assertEquals("https://pwp.example", SitePages.base("https://pwp.example/", "http", "evil"));
        assertEquals("http://127.0.0.1:8080", SitePages.base("", "http", "127.0.0.1:8080"));
        assertEquals("https://localhost", SitePages.base("javascript:alert(1)", "https", "a\"b<c>"));
    }
}
