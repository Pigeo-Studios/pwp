package com.pwp.api.net;

import static org.junit.jupiter.api.Assertions.*;

import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class ServerHostsTest {
    private static final String PUBLIC = "play.example.com";
    private static final Supplier<String> DETECTED = () -> "192.168.1.5";
    private static final Supplier<String> NO_LAN = () -> null;

    @Test
    void cleanDropsSchemePathAndPort() {
        assertEquals(PUBLIC, ServerHosts.clean(" play.example.com "));
        assertEquals(PUBLIC, ServerHosts.clean("https://play.example.com/authlib"));
        assertEquals(PUBLIC, ServerHosts.clean("play.example.com:25565"));
        assertEquals("203.0.113.7", ServerHosts.clean("203.0.113.7:25565"));
        assertNull(ServerHosts.clean(null));
        assertNull(ServerHosts.clean("  "));
        assertNull(ServerHosts.clean("мой сервер"));
        assertNull(ServerHosts.clean("host:abc"));
        assertNull(ServerHosts.clean("a\"b"));
    }

    @Test
    void privateRanges() {
        for (String ip : new String[] {"127.0.0.1", "10.1.2.3", "192.168.0.2", "172.16.0.1", "172.31.255.1"}) {
            assertTrue(ServerHosts.isPrivateIp(ip), ip);
        }
        for (String ip : new String[] {"8.8.8.8", "172.15.0.1", "172.32.0.1", "172.x.0.1", "172.", "", "0:0:0:1"}) {
            assertFalse(ServerHosts.isPrivateIp(ip), ip);
        }
        assertFalse(ServerHosts.isPrivateIp(null));
    }

    @Test
    void outsidersGetPublicAddress() {
        assertEquals(PUBLIC, ServerHosts.transferHost("8.8.8.8", PUBLIC, "", DETECTED));
        assertEquals(PUBLIC, ServerHosts.transferHost("8.8.8.8", PUBLIC, "192.168.1.9", DETECTED));
        assertEquals(PUBLIC, ServerHosts.transferHost(null, PUBLIC, "192.168.1.9", DETECTED));
    }

    @Test
    void vpnOverlayPlayersGetPublicAddressNotLan() {
        // Radmin VPN раздаёт адреса 26.x (не частные): игроку из VPN — адрес владельца в VPN из publicHost,
        // даже когда у сервера есть LAN-адрес (tools/radmin/pwp-radmin.ps1)
        assertEquals("26.0.0.1", ServerHosts.transferHost("26.1.2.3", "26.0.0.1", "", DETECTED));
        assertEquals("26.0.0.1", ServerHosts.clean("26.0.0.1"));
    }

    @Test
    void sameMachineGetsLoopback() {
        assertEquals("127.0.0.1", ServerHosts.transferHost("127.0.0.1", PUBLIC, "192.168.1.9", DETECTED));
    }

    @Test
    void lanPlayersPreferConfiguredThenDetectedThenPublic() {
        assertEquals("192.168.1.9", ServerHosts.transferHost("192.168.1.20", PUBLIC, "192.168.1.9", DETECTED));
        assertEquals("192.168.1.5", ServerHosts.transferHost("192.168.1.20", PUBLIC, "", DETECTED));
        assertEquals("192.168.1.5", ServerHosts.transferHost("192.168.1.20", PUBLIC, null, DETECTED));
        assertEquals(PUBLIC, ServerHosts.transferHost("10.0.0.4", PUBLIC, "", NO_LAN));
    }

    @Test
    void detectionRunsOnlyWhenNeeded() {
        Supplier<String> boom = () -> {
            throw new AssertionError("LAN определять незачем");
        };
        ServerHosts.transferHost("8.8.8.8", PUBLIC, "", boom);
        ServerHosts.transferHost("127.0.0.1", PUBLIC, "", boom);
        ServerHosts.transferHost("192.168.1.20", PUBLIC, "192.168.1.9", boom);
    }
}
