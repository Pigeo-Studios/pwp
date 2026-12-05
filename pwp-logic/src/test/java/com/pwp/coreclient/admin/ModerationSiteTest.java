package com.pwp.coreclient.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pwp.api.net.ServerHosts;
import org.junit.jupiter.api.Test;

class ModerationSiteTest {
    @Test
    void prodIsHttps() {
        assertEquals(
                "https://play.example.com/admin/moderation#find/Pigeo_1",
                ModerationSite.playerUrl("play.example.com", "Pigeo_1"));
        assertEquals("https://play.example.com", ModerationSite.base("play.example.com:25565"));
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
        assertEquals("https://play.example.com/admin/moderation", ModerationSite.playerUrl("play.example.com", "a b"));
        assertEquals("https://play.example.com/admin/moderation", ModerationSite.playerUrl("play.example.com", null));
        // кривой адрес — сайт сервера по умолчанию
        assertEquals("https://" + ServerHosts.DEFAULT_PUBLIC_HOST, ModerationSite.base("evil.com/x?y"));
    }
}
