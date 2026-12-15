package com.pwp.api.net;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import org.junit.jupiter.api.Test;

class OfflineLoginTest {
    private static InetSocketAddress at(String ip) {
        return new InetSocketAddress(ip, 50000);
    }

    @Test
    void onlineModeLetsEveryoneIn() {
        assertTrue(OfflineLogin.allowed(true, at("26.10.20.30"), false));
        assertTrue(OfflineLogin.allowed(true, at("203.0.113.7"), false));
    }

    @Test
    void offlineOnlyFromThisComputer() {
        assertTrue(OfflineLogin.allowed(false, at("127.0.0.1"), false));
        assertTrue(OfflineLogin.allowed(false, at("127.5.5.5"), false));
        assertTrue(OfflineLogin.allowed(false, at("::1"), false));
        // Radmin VPN, домашняя сеть, интернет — под чужим ником с op владельца
        assertFalse(OfflineLogin.allowed(false, at("26.10.20.30"), false));
        assertFalse(OfflineLogin.allowed(false, at("192.168.1.5"), false));
        assertFalse(OfflineLogin.allowed(false, at("203.0.113.7"), false));
        assertFalse(OfflineLogin.allowed(false, InetSocketAddress.createUnresolved("evil", 1), false));
    }

    @Test
    void explicitOverride() {
        assertTrue(OfflineLogin.allowed(false, at("192.168.1.5"), true));
    }

    @Test
    void nonSocketConnectionIsLocal() {
        SocketAddress local = new SocketAddress() {};
        assertTrue(OfflineLogin.allowed(false, local, false));
        assertTrue(OfflineLogin.allowed(false, null, false));
    }
}
