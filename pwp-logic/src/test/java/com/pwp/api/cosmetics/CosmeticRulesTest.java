package com.pwp.api.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.cosmetics.CosmeticRules.Earned;
import com.pwp.api.cosmetics.CosmeticRules.Item;
import com.pwp.api.cosmetics.CosmeticRules.Mastery;
import com.pwp.api.cosmetics.CosmeticRules.MatchFacts;
import com.pwp.api.cosmetics.CosmeticRules.MatchLine;
import com.pwp.api.cosmetics.CosmeticRules.Progress;
import com.pwp.api.cosmetics.CosmeticRules.Track;
import com.pwp.api.progress.FounderAward;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Этап 8 беты: титулы, нашивки, мастерство ролей, цены, проверка админ-формы. */
class CosmeticRulesTest {
    private static final Path ASSETS = Path.of("..", "pwp-core", "src", "main", "resources", "assets", "pwp_cosmetics");

    @Test
    void earnedIdsAreUniqueAndNotFounder() {
        Set<String> ids = new HashSet<>();
        for (Earned e : CosmeticRules.EARNED) {
            assertTrue(ids.add(e.skinId()), "дубль " + e.skinId());
            assertTrue(CosmeticRules.validSkinId(e.skinId()), e.skinId());
            assertTrue(e.threshold() > 0);
            if (e.slot().equals(CosmeticRules.PATCH)) {
                assertTrue(CosmeticRules.PATCH_ICONS.contains(e.patchIcon()), "значок " + e.patchIcon());
            } else {
                assertEquals(CosmeticRules.TITLE, e.slot());
                assertEquals("", e.patchIcon());
            }
        }
        assertFalse(ids.contains(FounderAward.ITEM_ID));
        assertTrue(CosmeticRules.reserved(FounderAward.ITEM_ID));
    }

    @Test
    void weaponSlotMatchesWeaponSkin() {
        assertEquals(WeaponSkin.SLOT, CosmeticRules.WEAPON);
        assertEquals(WeaponSkin.DISPLAY_PREFIX, CosmeticRules.DISPLAY_PREFIX);
        for (String id : List.of("cib:ak74", "maxstuff:m320t", "tacz:ak47_gold_display", "AK", "a:", ":b", "x y:z")) {
            assertEquals(WeaponSkin.validId(id), CosmeticRules.validRl(id), id);
        }
    }

    @Test
    void thresholdsGrowWithinTrack() {
        for (Track t : Track.values()) {
            int prev = 0;
            Set<String> seen = new HashSet<>();
            for (Earned e : CosmeticRules.EARNED) {
                if (e.track() != t) continue;
                assertTrue(e.threshold() >= prev, e.skinId());
                if (t.counted())
                    assertTrue(seen.add(e.slot() + e.threshold()), "две награды слота на пороге: " + e.skinId());
                prev = e.threshold();
            }
            assertTrue(prev > 0, "у дорожки " + t + " нет наград");
        }
    }

    @Test
    void trackIdsAreUniqueAndStatKeysKnown() {
        Set<String> ids = new HashSet<>();
        for (Track t : Track.values()) assertTrue(ids.add(t.id), t.id);
        // ключи статистики — имена колонок player_stats, которые core кладёт в Progress.stats
        Set<String> cols = Set.of(
                "kills",
                "assists",
                "captures",
                "vehicle_kills",
                "vehicles_destroyed",
                "air_vehicles_destroyed",
                "healing_done",
                "longest_kill",
                "best_kill_streak",
                "best_win_streak",
                "matches_played",
                "build_ticks",
                "fobs_built",
                "rallies_placed",
                "spawns_on",
                "fob_kills",
                "rally_kills",
                "defends",
                "transports",
                "vehicle_assists");
        for (Track t : Track.values()) if (t.src == CosmeticRules.Src.STAT) assertTrue(cols.contains(t.key), t.key);
    }

    @Test
    void progressValuesByUnits() {
        Progress p = new Progress(
                7,
                new Mastery(30, 12_000, 2),
                Map.of("build_ticks", 18_000L, "kills", 150L, "longest_kill", 176L),
                Map.of("lmg", 20_000L, "hmg", 16_000L, "officer", 90_000L, "medic", 13 * 600L),
                31);
        assertEquals(15, CosmeticRules.value(Track.BUILD, p), "тики лопаты → минуты");
        assertEquals(10, CosmeticRules.value(Track.ROLE_MG, p), "часы двух ролей суммой");
        assertEquals(25, CosmeticRules.value(Track.LEADER_HOURS, p));
        assertEquals((20_000 + 16_000 + 90_000 + 7_800) / 3600, CosmeticRules.value(Track.HOURS, p));
        assertEquals(31, CosmeticRules.value(Track.DAYS, p));
        assertEquals(0, CosmeticRules.value(Track.ARMOR, p), "чего нет — 0");
        assertEquals(0, CosmeticRules.value(Track.FEAT, p));
        List<String> due = CosmeticRules.due(p, Set.of("title_level_5", "patch_medic_1")).stream()
                .map(Earned::skinId)
                .toList();
        assertTrue(
                due.containsAll(List.of(
                        "patch_logi_1",
                        "patch_build_1",
                        "title_lg_digger",
                        "title_mg_gunner",
                        "title_sl_section",
                        "title_cb_tested",
                        "patch_marks_1",
                        "title_sn_long",
                        "patch_days_1",
                        "title_age_oldtimer")),
                due.toString());
        assertFalse(due.contains("title_sn_still_wind"));
        assertFalse(due.contains("patch_medic_1"), "своё не выдаётся второй раз");
        assertTrue(
                due.stream().noneMatch(id -> CosmeticRules.earned(id).track() == Track.FEAT),
                "подвиги — не от счётчиков");
    }

    @Test
    void rolesAtRankCountsRolesNotHours() {
        long rank5 = com.pwp.api.progress.RoleRank.pointsTo(5) * 600L;
        Map<String, Long> six =
                Map.of("a", rank5, "b", rank5, "c", rank5, "d", rank5, "e", rank5, "f", rank5, "g", 60L);
        Progress p = new Progress(1, Mastery.ZERO, Map.of(), six, 0);
        assertEquals(6, CosmeticRules.value(Track.ROLES_5, p));
        assertEquals(0, CosmeticRules.value(Track.ROLES_20, p));
    }

    @Test
    void featsNeedARealMatch() {
        MatchFacts pacifist = new MatchFacts("aas", 40 * 60, 20, false, true, 120, 0, 3, 350, 2, 0, 0, 30 * 60);
        assertEquals(List.of("title_fn_pacifist", "patch_dove"), CosmeticRules.feats(pacifist));
        // боты, мало людей, разминка, короткий матч — подвигов нет
        assertTrue(CosmeticRules.feats(new MatchFacts("aas", 2400, 20, true, true, 120, 0, 3, 350, 2, 0, 0, 1800))
                .isEmpty());
        assertTrue(CosmeticRules.feats(new MatchFacts("aas", 2400, 9, false, true, 120, 0, 3, 350, 2, 0, 0, 1800))
                .isEmpty());
        assertTrue(CosmeticRules.feats(new MatchFacts("warmup", 2400, 20, false, true, 120, 0, 3, 350, 2, 0, 0, 1800))
                .isEmpty());
        assertTrue(CosmeticRules.feats(new MatchFacts("aas", 500, 20, false, false, 0, 0, 0, 0, 15, 4, 12, 0))
                .isEmpty());
        // в коротком (но засчитанном) матче — только то, что не требует 30 минут
        assertEquals(
                List.of("title_med_shift", "title_at_graveyard", "title_fn_minibus"),
                CosmeticRules.feats(new MatchFacts("raas", 900, 12, false, false, 0, 9, 0, 10, 15, 4, 12, 600)));
        assertEquals(
                List.of("title_cb_untouchable", "title_fn_photo_finish"),
                CosmeticRules.feats(new MatchFacts("aas", 1900, 12, false, true, 7, 8, 0, 500, 0, 0, 0, 1800)));
        assertEquals(
                List.of("title_fn_magnet", "title_fn_marathon"),
                CosmeticRules.feats(new MatchFacts("aas", 5500, 12, false, false, 0, 3, 20, 100, 0, 0, 0, 3700)));
        for (String id : CosmeticRules.feats(pacifist))
            assertEquals(Track.FEAT, CosmeticRules.earned(id).track());
        assertEquals(new CosmeticRules.How("feat", 0), CosmeticRules.howToGet("title_fn_magnet", 0));
    }

    @Test
    void dueGivesReachedAndNotOwned() {
        Mastery m = new Mastery(30, 0, 5);
        List<String> due = CosmeticRules.due(10, m, Set.of("title_level_5")).stream()
                .map(Earned::skinId)
                .toList();
        assertEquals(List.of("title_level_10", "patch_medic_1", "patch_lead_1"), due);
        assertTrue(CosmeticRules.due(1, Mastery.ZERO, Set.of()).isEmpty());
        assertTrue(CosmeticRules.due(4, new Mastery(24, 9_999, 4), null).isEmpty(), "порог — включительно, ниже — нет");
    }

    @Test
    void matchLineSkipsTrainingAndCountsLeaderWin() {
        assertEquals(MatchLine.NONE, CosmeticRules.line("training", "BLUE", "BLUE", 5, 1000, true));
        assertEquals(new MatchLine(3, 2000, true), CosmeticRules.line("aas", "BLUE", "blue", 3, 2000, true));
        assertEquals(new MatchLine(3, 0, false), CosmeticRules.line("aas", "BLUE", "RED", 3, -5, true));
        assertEquals(new MatchLine(0, 0, false), CosmeticRules.line("aas", "BLUE", "BLUE", 0, 0, false));
        assertFalse(CosmeticRules.line("aas", "", "", 0, 0, true).squadWin(), "ничья/без команды — не победа");
        Mastery m = Mastery.ZERO.plus(new MatchLine(2, 1000, true)).plus(new MatchLine(1, 0, false));
        assertEquals(new Mastery(3, 1000, 1), m);
    }

    @Test
    void howToGet() {
        assertEquals("founder", CosmeticRules.howToGet(FounderAward.ITEM_ID, 0).kind());
        assertEquals(new CosmeticRules.How("level", 20), CosmeticRules.howToGet("title_level_20", 0));
        assertEquals(new CosmeticRules.How("medic", 100), CosmeticRules.howToGet("patch_medic_2", 0));
        assertEquals("quest", CosmeticRules.howToGet("quest_week_star", 0).kind());
        assertEquals(new CosmeticRules.How("price", 2000), CosmeticRules.howToGet("ak_gold", 2000));
        assertEquals("special", CosmeticRules.howToGet("event_x", 0).kind());
        // заработанный не продаётся, даже если в магазине по ошибке есть цена
        assertEquals("level", CosmeticRules.howToGet("title_level_5", 500).kind());
    }

    @Test
    void pricesByRarity() {
        assertEquals(500, CosmeticRules.defaultPrice("COMMON"));
        assertEquals(2000, CosmeticRules.defaultPrice("rare"));
        assertEquals(2000, CosmeticRules.defaultPrice("UNCOMMON"));
        assertEquals(5000, CosmeticRules.defaultPrice("EPIC"));
        assertEquals(0, CosmeticRules.defaultPrice("LEGENDARY"));
        assertEquals(500, CosmeticRules.defaultPrice(null));
    }

    @Test
    void patchIcon() {
        assertEquals("medic_1", CosmeticRules.patchIcon("patch_medic_1", ""));
        assertEquals("star", CosmeticRules.patchIcon("my_star", "patch:star"));
        assertEquals("", CosmeticRules.patchIcon("my_star", "patch:../../evil"));
        assertEquals("", CosmeticRules.patchIcon("title_x", ""));
    }

    @Test
    void adminValidation() {
        assertNull(CosmeticRules.validate(
                new Item("ak74_tiger", "Тигр", "WEAPON", "RARE", "cib:ak74", "display:pwp:ak74_tiger", 2000)));
        assertNull(CosmeticRules.validate(new Item("title_sniper", "Глаз орла", "TITLE", "EPIC", "", "", 0)));
        assertNull(CosmeticRules.validate(new Item("patch_star", "Звезда", "PATCH", "COMMON", "", "patch:star", 500)));
        assertEquals(err("id"), CosmeticRules.validate(new Item("AK", "x", "TITLE", "COMMON", "", "", 0)));
        assertEquals(
                err("reserved"), CosmeticRules.validate(new Item("title_founder", "x", "TITLE", "COMMON", "", "", 0)));
        assertEquals(
                err("reserved"), CosmeticRules.validate(new Item("title_level_5", "x", "TITLE", "COMMON", "", "", 0)));
        assertEquals(err("name"), CosmeticRules.validate(new Item("title_a", " ", "TITLE", "COMMON", "", "", 0)));
        assertEquals(
                err("title_long"),
                CosmeticRules.validate(new Item("title_a", "x".repeat(25), "TITLE", "COMMON", "", "", 0)));
        assertEquals(err("price"), CosmeticRules.validate(new Item("title_a", "x", "TITLE", "COMMON", "", "", -1)));
        assertEquals(
                err("price"), CosmeticRules.validate(new Item("title_a", "x", "TITLE", "COMMON", "", "", 100_001)));
        assertEquals(
                err("gun"), CosmeticRules.validate(new Item("ak_x", "x", "WEAPON", "COMMON", "ak", "display:a:b", 0)));
        assertEquals(
                err("display"),
                CosmeticRules.validate(new Item("ak_x", "x", "WEAPON", "COMMON", "cib:ak74", "cib:ak74_x", 0)));
        assertEquals(
                err("icon"), CosmeticRules.validate(new Item("p_x", "x", "PATCH", "COMMON", "", "patch:skull", 0)));
        assertEquals(err("slot"), CosmeticRules.validate(new Item("k_x", "x", "KNIFE", "COMMON", "", "", 0)));
    }

    @Test
    void grantTarget() {
        assertEquals(CosmeticRules.TargetKind.UUID, CosmeticRules.target("0f8fad5b-d9cb-469f-a165-70867728950e"));
        assertEquals(CosmeticRules.TargetKind.UUID, CosmeticRules.target("0f8fad5bd9cb469fa16570867728950e"));
        assertEquals(CosmeticRules.TargetKind.NICK, CosmeticRules.target("Pigeo_1"));
        assertEquals(CosmeticRules.TargetKind.BAD, CosmeticRules.target("a b"));
        assertEquals(CosmeticRules.TargetKind.BAD, CosmeticRules.target(null));
    }

    /** Значки нашивок — свои PNG в ассетах; титулы и нашивки — текст во всех трёх языках. */
    @Test
    void assetsAndLangExist() throws IOException {
        for (String icon : CosmeticRules.PATCH_ICONS) {
            Path p = ASSETS.resolve("textures").resolve("patch").resolve(icon + ".png");
            assertTrue(Files.isRegularFile(p), "нет " + p);
        }
        for (String lang : List.of("en_us", "ru_ru", "uk_ua")) {
            JsonObject o = JsonParser.parseString(
                            Files.readString(ASSETS.resolve("lang").resolve(lang + ".json"), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            assertTrue(o.has(CosmeticRules.titleKey(FounderAward.ITEM_ID)), lang + ": founder");
            for (Earned e : CosmeticRules.EARNED) {
                String key = e.slot().equals(CosmeticRules.TITLE)
                        ? CosmeticRules.titleKey(e.skinId())
                        : "pwp_cosmetics.patch." + e.skinId();
                assertTrue(o.has(key), lang + ": " + key);
            }
            for (String kind : List.of("founder", "quest", "price", "special", "tournament_win", "tournament_final"))
                assertTrue(o.has("pwp_cosmetics.how." + kind), lang + ": how." + kind);
            for (Track t : Track.values()) {
                if (t.counted()) assertTrue(o.has("pwp_cosmetics.how." + t.id), lang + ": how." + t.id);
            }
            for (CosmeticRules.Theme th : CosmeticRules.Theme.values())
                assertTrue(o.has("pwp_cosmetics.theme." + th.id), lang + ": theme." + th.id);
            for (Earned e : CosmeticRules.EARNED) {
                if (e.track() == Track.FEAT)
                    assertTrue(o.has("pwp_cosmetics.feat." + e.skinId()), lang + ": feat " + e.skinId());
                if (e.hidden()) assertTrue(o.has("pwp_cosmetics.hint." + e.skinId()), lang + ": hint " + e.skinId());
                if (e.slot().equals(CosmeticRules.TITLE))
                    assertTrue(
                            o.get(CosmeticRules.titleKey(e.skinId()))
                                            .getAsString()
                                            .length()
                                    <= CosmeticRules.MAX_TITLE_LEN,
                            lang + ": длинный титул " + e.skinId());
            }
        }
    }

    /**
     * Цены против дохода (ROADMAP «Решения», этап 8). Coins за матч — {@code reward_config} core по умолчанию: убийство
     * 10, помощь 5, захват 25, подъём 15, победа 50 / поражение 20 (среднее 35), минута 0; профили обычного матча
     * 25 мин — как в {@code XpRulesTest}. Задания недели — +100 Coins каждое (не учтены: не каждый их закрывает).
     */
    @Test
    void matchesPerItemAtDefaultRewards() {
        int rifleman = 6 * 10 + 4 * 5 + 2 * 25 + 35; // 165
        int medic = 2 * 10 + 2 * 5 + 4 * 15 + 2 * 25 + 35; // 175
        int logistician = 1 * 25 + 35; // 60: подвоз и стройка Coins не дают
        assertEquals(165, rifleman);
        assertEquals(175, medic);
        assertEquals(60, logistician);
        assertEquals(4, matches(500, rifleman));
        assertEquals(13, matches(2000, rifleman));
        assertEquals(31, matches(5000, rifleman));
        assertEquals(9, matches(500, logistician));
        assertEquals(34, matches(2000, logistician));
        assertEquals(84, matches(5000, logistician));
    }

    private static int matches(int price, int perMatch) {
        return (price + perMatch - 1) / perMatch;
    }

    private static String err(String k) {
        return "pwp_cosmetics.admin.error." + k;
    }

    @Test
    void earnedLookup() {
        assertNotNull(CosmeticRules.earned("title_lead"));
        assertNull(CosmeticRules.earned("nope"));
    }
}
