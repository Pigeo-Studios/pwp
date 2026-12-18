package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.social.Privacy;
import com.pwp.core.auth.AccessPolicy;
import com.pwp.core.db.PrivacyRepository;
import com.pwp.core.model.Player;
import com.pwp.core.model.PlayerProfile;
import com.pwp.core.model.PlayerStats;
import com.pwp.core.social.Presence;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Приватность в core без БД: маска профиля, состав клана, «в сети», доступ к маршрутам настроек. */
class PrivacyCoreTest {
    static final String OWNER = "bbbbbbbb-0000-0000-0000-00000000000a";
    static final String FRIEND = "bbbbbbbb-0000-0000-0000-00000000000b";
    static final String STRANGER = "bbbbbbbb-0000-0000-0000-00000000000c";

    final Map<String, Privacy.Settings> settings = new HashMap<>();

    @BeforeEach
    void stub() {
        PrivacyRepository.source = new PrivacyRepository.Source() {
            @Override
            public Privacy.Settings settings(String uuid) {
                return settings.getOrDefault(uuid, Privacy.DEFAULT);
            }

            @Override
            public Privacy.Relation relation(String viewer, String owner) {
                return viewer.equals(FRIEND) && owner.equals(OWNER) ? Privacy.Relation.FRIEND : Privacy.Relation.STRANGER;
            }
        };
    }

    @AfterEach
    void restore() {
        PrivacyRepository.source = PrivacyRepository.DB;
        Presence.appClose(OWNER, Presence.App.SITE);
    }

    @Test
    void repositoryChecksAudienceByRelation() {
        settings.put(OWNER, Privacy.DEFAULT.with(Privacy.Field.CLAN_INVITES, Privacy.Audience.CIRCLE));
        assertNull(PrivacyRepository.deny(FRIEND, OWNER, Privacy.Field.CLAN_INVITES));
        assertEquals(Privacy.DENY, PrivacyRepository.deny(STRANGER, OWNER, Privacy.Field.CLAN_INVITES));
        assertNull(PrivacyRepository.deny(OWNER, OWNER, Privacy.Field.CLAN_INVITES)); // сам себе — всегда
        assertNull(PrivacyRepository.deny(STRANGER, OWNER, Privacy.Field.PARTY_INVITES)); // по умолчанию «все»
        assertEquals(Privacy.Relation.STRANGER, PrivacyRepository.relation("", OWNER)); // без входа — чужой
    }

    @Test
    void siteProfileHidesDetailsButNotLevelOrRank() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("nickname", "Owner");
        m.put("level", 5);
        m.put("rankKd", 3);
        m.put("kills", 10);
        m.put("lastMatches", List.of());
        m.put("firstJoin", "2026-12-01");
        Privacy.Settings s = Privacy.DEFAULT.with(Privacy.Field.PROFILE, Privacy.Audience.NOBODY);
        Map<String, Object> self = new LinkedHashMap<>(m);
        PublicController.hideDetails(self, s, Privacy.Relation.SELF);
        assertEquals(m, self);
        PublicController.hideDetails(m, s, Privacy.Relation.FRIEND);
        assertEquals(true, m.get("hidden"));
        assertEquals("NOBODY", m.get("hiddenFor"));
        assertEquals(5, m.get("level"));
        assertEquals(3, m.get("rankKd")); // место в топе видно всем: от топов не скрыться
        for (String k : Privacy.PROFILE_DETAILS) assertFalse(m.containsKey(k), k);
    }

    @Test
    void closedOnlineHidesLastJoin() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("nickname", "Owner");
        m.put("lastJoin", "2026-12-18");
        Privacy.Settings s = Privacy.DEFAULT.with(Privacy.Field.ONLINE, Privacy.Audience.NOBODY);
        Map<String, Object> self = new LinkedHashMap<>(m);
        PublicController.hideDetails(self, s, Privacy.Relation.SELF);
        assertEquals("2026-12-18", self.get("lastJoin"));
        PublicController.hideDetails(m, s, Privacy.Relation.STRANGER);
        assertFalse(m.containsKey("lastJoin"));
        assertFalse(m.containsKey("hidden")); // профиль открыт — подробности на месте
    }

    @Test
    void gameAndLauncherProfileHidden() {
        settings.put(OWNER, Privacy.DEFAULT.with(Privacy.Field.PROFILE, Privacy.Audience.CIRCLE));
        PlayerProfile full = new PlayerProfile();
        full.player = new Player();
        full.player.uuid = OWNER;
        full.player.nickname = "Owner";
        full.player.firstJoin = "2026-12-01";
        full.stats = new PlayerStats();
        full.level = 4;
        full.roleTime = Map.of("medic", 100L);
        PlayerProfile toFriend = PlayerController.publicView(full, FRIEND);
        assertNotNull(toFriend.stats);
        assertNull(toFriend.hidden);
        PlayerProfile toStranger = PlayerController.publicView(full, STRANGER);
        assertNull(toStranger.stats);
        assertNull(toStranger.roleTime);
        assertNull(toStranger.player.firstJoin);
        assertEquals(Boolean.TRUE, toStranger.hidden);
        assertEquals(4, toStranger.level);
        assertNotNull(full.stats); // полный профиль не тронут
    }

    @Test
    void clanRosterHiddenFromOutsiders() throws Exception {
        Map<String, Object> open = new LinkedHashMap<>(Map.of("rosterPrivacy", "ALL", "roster", List.of(), "history", List.of()));
        ClanController.hideRoster(open, 1L, "");
        assertTrue(open.containsKey("roster"));
        Map<String, Object> closed = new LinkedHashMap<>(Map.of("rosterPrivacy", "CIRCLE", "roster", List.of(), "history", List.of(), "memberCount", 3));
        ClanController.hideRoster(closed, 1L, "");
        assertFalse(closed.containsKey("roster"));
        assertFalse(closed.containsKey("history"));
        assertEquals(true, closed.get("rosterHidden"));
        assertEquals(3, closed.get("memberCount"));
    }

    @Test
    void onlineHiddenByPrivacy() {
        long now = System.currentTimeMillis();
        Presence.appOpen(OWNER, Presence.App.SITE);
        Map<String, Object> m = new HashMap<>();
        Presence.put(m, OWNER, Privacy.Relation.STRANGER, now);
        assertEquals("ONLINE", m.get("status")); // по умолчанию чужим — «в сети»
        settings.put(OWNER, Privacy.DEFAULT.with(Privacy.Field.ONLINE, Privacy.Audience.CIRCLE));
        Presence.put(m, OWNER, Privacy.Relation.STRANGER, now);
        assertEquals("OFFLINE", m.get("status"));
        Presence.put(m, OWNER, Privacy.Relation.FRIEND, now);
        assertEquals("SITE", m.get("status"));
        settings.put(OWNER, Privacy.DEFAULT.with(Privacy.Field.ONLINE, Privacy.Audience.NOBODY));
        Presence.put(m, OWNER, Privacy.Relation.FRIEND, now);
        assertEquals("OFFLINE", m.get("status"));
        Presence.put(m, OWNER, Privacy.Relation.SELF, now);
        assertEquals("SITE", m.get("status"));
    }

    @Test
    void settingsRoutesAccess() {
        // игра пишет настройки только по ключу сервера; сессия лаунчера — только свои, через /launcher/social
        assertNotNull(AccessPolicy.denyReason("POST", "/api/v1/social/privacy", "{\"uuid\":\"" + OWNER + "\"}", OWNER));
        assertNotNull(AccessPolicy.denyReason("GET", "/api/v1/social/privacy/" + OWNER, null, OWNER));
        assertNull(AccessPolicy.denyReason("GET", "/api/v1/launcher/social/privacy", null, OWNER));
        assertNull(AccessPolicy.denyReason("POST", "/api/v1/launcher/social/privacy", "{\"key\":\"profile\",\"value\":\"ALL\"}", OWNER));
    }

    @Test
    void viewListsOptionsPerField() {
        Map<String, Object> v = PrivacyController.view(OWNER);
        @SuppressWarnings("unchecked")
        Map<String, List<String>> options = (Map<String, List<String>>) v.get("options");
        assertEquals(List.of("CIRCLE", "NOBODY"), options.get("messages"));
        assertEquals(List.of("ALL", "CIRCLE", "NOBODY"), options.get("profile"));
    }
}
