package com.pwp.coreclient.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ModerationSiteTest {
    @Test
    void prodIsHttps() {
        assertEquals(
                "https://pigeo.asuscomm.com/admin/moderation#find/Pigeo_1",
                ModerationSite.playerUrl("pigeo.asuscomm.com", "Pigeo_1"));
        assertEquals("https://pigeo.asuscomm.com", ModerationSite.base("pigeo.asuscomm.com:25565"));
    }

    @Test
    void standIsLoopbackCore() {
        assertEquals("http://127.0.0.1:8080", ModerationSite.base("127.0.0.1"));
        assertEquals("http://127.0.0.1:8080", ModerationSite.base("localhost:25565"));
        assertEquals("http://127.0.0.1:8080", ModerationSite.base(""));
        assertEquals("http://127.0.0.1:8080", ModerationSite.base(null));
    }

    @Test
    void badInputNeverBreaksUrl() {
        assertEquals(
                "https://pigeo.asuscomm.com/admin/moderation", ModerationSite.playerUrl("pigeo.asuscomm.com", "a b"));
        assertEquals(
                "https://pigeo.asuscomm.com/admin/moderation", ModerationSite.playerUrl("pigeo.asuscomm.com", null));
        assertEquals("https://pigeo.asuscomm.com", ModerationSite.base("evil.com/x?y"));
    }
}
