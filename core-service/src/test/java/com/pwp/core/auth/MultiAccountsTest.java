package com.pwp.core.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.security.MultiAccount;
import com.pwp.api.security.MultiAccount.Decision;
import com.pwp.api.security.MultiAccount.Where;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Шаг D: служба мультиаккаунтов — сигналы из базы → правило → отказ / пометка / обращение (без базы, на шве). */
class MultiAccountsTest {
    static final class Mem implements MultiAccounts.Store {
        final Map<String, List<String>> devices = new HashMap<>();
        final Map<String, List<String>> ips = new HashMap<>();
        final Set<String> bannedAccounts = new HashSet<>();
        final Set<String> bannedDevices = new HashSet<>();
        final Set<String> exemptions = new HashSet<>();
        final List<String> flags = new ArrayList<>();
        final List<String> reports = new ArrayList<>();
        int ipLookups;
        boolean broken;

        @Override
        public List<String> onDevice(String hwid) {
            if (broken) throw new IllegalStateException("db down");
            return devices.getOrDefault(hwid, List.of());
        }

        @Override
        public List<String> onIp(String ip, String ipGroup) {
            ipLookups++;
            return ips.getOrDefault(ip, List.of());
        }

        @Override
        public Set<String> banned(Collection<String> uuids) {
            Set<String> out = new HashSet<>();
            for (String u : uuids) if (bannedAccounts.contains(u)) out.add(u);
            return out;
        }

        @Override
        public boolean hwidBanned(String hwid) {
            return bannedDevices.contains(hwid);
        }

        @Override
        public boolean exempt(String uuid, String hwid) {
            return exemptions.contains(uuid + "|" + hwid);
        }

        @Override
        public void flag(String uuid, String ip, String note) {
            flags.add(uuid + ": " + note);
        }

        @Override
        public void report(String uuid, String nickname, String note, String server) {
            reports.add(nickname + ": " + note);
        }
    }

    private Mem mem;
    private MultiAccounts.Store saved;

    @BeforeEach
    void setUp() {
        saved = MultiAccounts.store;
        mem = new Mem();
        MultiAccounts.store = mem;
        MultiAccounts.resetJoins();
    }

    @AfterEach
    void tearDown() {
        MultiAccounts.store = saved;
        MultiAccounts.resetJoins();
    }

    @Test
    void secondAccountOnDeviceIsRefusedWithoutNamingTheOther() {
        mem.devices.put("pc1", List.of("aaa"));
        Decision d = MultiAccounts.check(Where.GAME_LOGIN, "bbb", "Second", "pc1", "1.2.3.4");
        assertTrue(d.denied());
        assertEquals(MultiAccount.DEVICE, d.reason());
        assertTrue(mem.reports.isEmpty(), "второй аккаунт без бана — без обращения");
        assertEquals(1, mem.flags.size(), "отказ виден модератору в журнале игрока");
        String text = MultiAccounts.playerText(d.reason());
        assertTrue(text.contains("Один игрок — один аккаунт"), text);
        assertFalse(text.contains("aaa"));
        // свой аккаунт на своём устройстве — пускаем без пометок
        mem.flags.clear();
        assertEquals(MultiAccount.Verdict.ALLOW, MultiAccounts.check(Where.GAME_LOGIN, "aaa", "First", "pc1", "").verdict());
        assertTrue(mem.flags.isEmpty());
    }

    @Test
    void staffExemptionLetsTheSecondAccountIn() {
        mem.devices.put("pc1", List.of("aaa"));
        mem.exemptions.add("bbb|pc1");
        Decision d = MultiAccounts.check(Where.GAME_LOGIN, "bbb", "Second", "pc1", "");
        assertFalse(d.denied());
        assertTrue(d.note().contains("исключение"), d.note());
    }

    @Test
    void bannedLinkRefusesRegistrationAndReports() {
        mem.devices.put("pc1", List.of("evil"));
        mem.bannedAccounts.add("evil");
        Decision d = MultiAccounts.check(Where.REGISTER, null, "NewNick", "pc1", "5.6.7.8");
        assertTrue(d.denied());
        assertEquals(MultiAccount.BANNED_LINK, d.reason());
        assertEquals(1, mem.reports.size());
        assertTrue(mem.reports.get(0).startsWith("NewNick"));
        // забаненное устройство — то же
        mem.devices.clear();
        mem.bannedDevices.add("pc2");
        assertTrue(MultiAccounts.check(Where.GAME_LOGIN, "ccc", "C", "pc2", "").denied());
    }

    @Test
    void serverJoinOnlyFlagsAndChecksOncePerAddress() {
        mem.ips.put("9.9.9.9", List.of("evil"));
        mem.bannedAccounts.add("evil");
        MultiAccounts.serverJoin("ddd", "D", "9.9.9.9");
        MultiAccounts.serverJoin("ddd", "D", "9.9.9.9"); // следующий опрос ban-check через 20 с
        assertEquals(1, mem.ipLookups, "повторный опрос той же пары не ходит в базу");
        assertEquals(1, mem.reports.size(), "связь с баном по адресу — обращение");
        assertEquals(1, mem.flags.size());
    }

    @Test
    void sharedAddressIsOnlyAFlag() {
        mem.ips.put("7.7.7.7", List.of("x1", "x2"));
        Decision d = MultiAccounts.check(Where.GAME_LOGIN, "me", "Me", "", "7.7.7.7");
        assertEquals(MultiAccount.Verdict.FLAG, d.verdict());
        assertTrue(mem.reports.isEmpty());
    }

    @Test
    void brokenDatabaseDoesNotLockEveryoneOut() {
        mem.broken = true;
        assertEquals(MultiAccount.Verdict.ALLOW, MultiAccounts.check(Where.GAME_LOGIN, "a", "A", "pc", "1.1.1.1").verdict());
    }
}
