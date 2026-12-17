package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pwp.core.CoreApplication;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Публичные ссылки сайта: только эти поля и только http(s)-ссылки. */
class PublicSiteTest {
    private static final Set<String> KEYS = Set.of(
            "launcherUrl", "discordUrl", "telegramUrl", "botUrl", "supportUrl", "schedule");

    @Test
    void onlyPublicFields() {
        Map<String, Object> m = PublicController.siteInfo(new CoreApplication.SiteConfig());
        assertEquals(KEYS, m.keySet(), "ничего, кроме ссылок и расписания");
        assertEquals("https://t.me/PROJECTWARFAREPIGEO", m.get("telegramUrl"));
        assertEquals("", m.get("botUrl"), "бота вписывает владелец");
        assertEquals("", m.get("supportUrl"), "сервис сбора вписывает владелец (docs/SUPPORT.md)");
        assertEquals(KEYS, PublicController.siteInfo(null).keySet(), "без секции site — значения по умолчанию");
    }

    @Test
    void nonWebLinksAreDropped() {
        CoreApplication.SiteConfig s = new CoreApplication.SiteConfig();
        s.discordUrl = "javascript:alert(1)";
        s.telegramUrl = "  https://t.me/pwp_news  ";
        s.botUrl = "https://t.me/bot\" onclick=x";
        s.launcherUrl = null;
        s.schedule = "  Каждый вечер 19:00–23:00 МСК  ";
        Map<String, Object> m = PublicController.siteInfo(s);
        assertEquals("", m.get("discordUrl"));
        assertEquals("https://t.me/pwp_news", m.get("telegramUrl"));
        assertEquals("", m.get("botUrl"));
        assertEquals("", m.get("launcherUrl"));
        assertEquals("Каждый вечер 19:00–23:00 МСК", m.get("schedule"));
    }
}
