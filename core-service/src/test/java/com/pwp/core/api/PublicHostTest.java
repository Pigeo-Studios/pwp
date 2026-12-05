package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.Gson;
import com.pwp.api.net.ServerHosts;
import com.pwp.core.CoreApplication;
import org.junit.jupiter.api.Test;

/** Адрес сервера для скинов — из config.json → server.publicHost. */
class PublicHostTest {

    @Test
    void oldConfigKeepsDefaultAddress() {
        var config = new Gson().fromJson("{\"server\":{\"port\":8080}}", CoreApplication.Config.class);
        assertEquals(ServerHosts.DEFAULT_PUBLIC_HOST, config.server.publicHost);
    }

    @Test
    void configuredAddressIsUsed() {
        var config = new Gson().fromJson("{\"server\":{\"publicHost\":\"https://play.example.com/\"}}",
                CoreApplication.Config.class);
        String host = AuthLibController.publicHost(config.server.publicHost);
        assertEquals("play.example.com", host);
        assertEquals("https://play.example.com/authlib/textures/steve.png", AuthLibController.skinUrl(host));
    }

    @Test
    void emptyOrBrokenFallsBack() {
        assertEquals(ServerHosts.DEFAULT_PUBLIC_HOST, AuthLibController.publicHost(null));
        assertEquals(ServerHosts.DEFAULT_PUBLIC_HOST, AuthLibController.publicHost(""));
        assertEquals(ServerHosts.DEFAULT_PUBLIC_HOST, AuthLibController.publicHost("a\"b"));
    }
}
