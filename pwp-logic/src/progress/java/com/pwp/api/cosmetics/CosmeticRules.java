package com.pwp.api.cosmetics;

import com.pwp.api.progress.FounderAward;
import com.pwp.api.progress.RoleRank;
import com.pwp.api.progress.StatModes;
import com.pwp.api.progress.WeeklyQuests;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Косметика без продаж за деньги (этап 8 беты): титулы, нашивки, скины стволов — за бету, уровень, мастерство роли,
 * задания и Coins. Правила одни для core (выдача при записи матча и начислении XP, админ-эндпоинты), сервера (Арсенал,
 * админ-экран) и клиента («как получить»): пакет компилируется в pwp-core и core-service ({@code src/progress/java}).
 *
 * <p>Запись выдачи — строка {@code player_cosmetics} (как «Основатель» — {@link FounderAward}): {@code skin_id},
 * {@code slot_type}, {@code rarity}, {@code source}. Заработанные предметы ({@link #EARNED}) не продаются, не
 * передаются и не удаляются; каталог core им не нужен — описание здесь.
 *
 * <p>Что видят другие: титул ({@link #TITLE}) — короткая надпись у ника, нашивка ({@link #PATCH}) — значок 16×16
 * из {@code assets/pwp_cosmetics/textures/patch/<icon>.png} ({@link #PATCH_ICONS}).
 */
public final class CosmeticRules {
    public static final String TITLE = "TITLE";
    public static final String PATCH = "PATCH";
    /** Ключ стажа поддержки (мес.) в {@link Progress#stats()} — дорожка {@link Track#SUPPORT}. */
    public static final String SUPPORT_MONTHS = "support_months";
    /** Скин ствола — то же, что {@code WeaponSkin.SLOT} (класс в {@code src/api}, core его не компилирует). */
    public static final String WEAPON = "WEAPON";

    public static final String DISPLAY_PREFIX = "display:";
    public static final String PATCH_PREFIX = "patch:";
    /** skinId награды задания недели (этап 6): {@code quest_<что угодно>} — «как получить» = «задание». */
    public static final String QUEST_PREFIX = "quest_";

    public static final int MAX_TITLE_LEN = 24;
    public static final int MAX_NAME_LEN = 64;
    public static final int MAX_PRICE = 100_000;

    /** Источники выдачи ({@code player_cosmetics.source}), которые может выбрать админ или правило. */
    public static final String SOURCE_ADMIN = "ADMIN";

    public static final String SOURCE_BETA = FounderAward.SOURCE;
    public static final String SOURCE_EVENT = "EVENT";
    public static final String SOURCE_QUEST = "QUEST";
    public static final String SOURCE_LEVEL = "LEVEL";
    public static final String SOURCE_MASTERY = "MASTERY";
    /** Награда всем за закрытую цель сбора месяца ({@code SupportService}). */
    public static final String SOURCE_SUPPORT = "SUPPORT";

    public static final Set<String> ADMIN_SOURCES = Set.of(SOURCE_ADMIN, SOURCE_BETA, SOURCE_EVENT);

    private static final Pattern SKIN_ID = Pattern.compile("[a-z0-9_]{3,48}");
    /** Как {@code WeaponSkin.validId}: ресурс-локация TaCZ ({@code cib:ak74}). */
    private static final Pattern RL = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    private static final Pattern UUID =
            Pattern.compile("[0-9a-fA-F]{8}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{12}");
    private static final Pattern NICK = Pattern.compile("[A-Za-z0-9_]{3,16}");

    private CosmeticRules() {}

    /** Редкость и цена в Coins по умолчанию (этап 8: обычный 500, редкий 2000, эпический 5000; легендарное — не продаётся). */
    public enum Rarity {
        COMMON(500),
        RARE(2000),
        EPIC(5000),
        LEGENDARY(0);

        public final int defaultPrice;

        Rarity(int defaultPrice) {
            this.defaultPrice = defaultPrice;
        }

        /** Из строки каталога; неизвестное (UNCOMMON и прочие старые) — ближайшее: UNCOMMON → RARE, MYTHIC → LEGENDARY. */
        public static Rarity of(String s) {
            String v = s == null ? "" : s.trim().toUpperCase(Locale.ROOT);
            return switch (v) {
                case "RARE", "UNCOMMON" -> RARE;
                case "EPIC" -> EPIC;
                case "LEGENDARY", "MYTHIC" -> LEGENDARY;
                default -> COMMON;
            };
        }
    }

    /** Тематика заработанного — фильтр «Тема» витрины (lang {@code pwp_cosmetics.theme.<id>}). */
    public enum Theme {
        PROGRESS("progress"),
        MEDIC("medic"),
        LOGISTICS("logistics"),
        LEADER("leader"),
        COMBAT("combat"),
        ARMOR("armor"),
        TEAMPLAY("teamplay"),
        SERVICE("service"),
        RARE("rare"),
        TOURNAMENT("tournament"),
        /** «Поддержка PWP»: стаж поддержки и награда за закрытую цель сбора ({@code docs/SUPPORT.md}). */
        SUPPORT("support");

        public final String id;

        Theme(String id) {
            this.id = id;
        }
    }

    /** Откуда берётся число дорожки. */
    public enum Src {
        LEVEL,
        /** {@code player_mastery}: revives / supplies / squad_wins. */
        MASTERY,
        /** Накопленная статистика {@code player_stats}: ключ — имя колонки. */
        STAT,
        /** Часы живым на ролях ({@code player_role_time}): ключ — роли через запятую, {@code *} — все. */
        ROLE_HOURS,
        /** Сколько ролей с рангом {@code RoleRank} не ниже ключа. */
        ROLES_AT_RANK,
        /** Дни, в которые были матчи. */
        DAYS,
        /** Не от счётчиков: итог турнира. */
        TOURNAMENT,
        /**
         * Стаж «Поддержки PWP» в месяцах: core кладёт его в {@link Progress#stats()} под ключом дорожки (не колонка
         * {@code player_stats}, а {@code player_support.months}).
         */
        SUPPORT,
        /** Не от счётчиков: выдаёт core по событию (закрыта цель сбора месяца — {@code SupportService}). */
        GRANT,
        /** Подвиг за один матч ({@link #feats}); прогресса нет. */
        FEAT
    }

    /**
     * Дорожка заработанного: один счётчик игрока. {@code id} — ключ lang {@code pwp_cosmetics.how.<id>} («как
     * получить», аргумент — порог); {@code div} — делитель сырого значения (тики лопаты → минуты).
     */
    public enum Track {
        LEVEL("level", Theme.PROGRESS, Src.LEVEL, "", 1),
        MEDIC("medic", Theme.MEDIC, Src.MASTERY, "revives", 1),
        LOGISTICS("logistics", Theme.LOGISTICS, Src.MASTERY, "supplies", 1),
        LEADER("leader", Theme.LEADER, Src.MASTERY, "squad_wins", 1),
        /** Турниры: 1 — финал, 2 — победа; выдаёт core по итогам сетки ({@code TournamentRepository}), не матч. */
        TOURNAMENT("tournament", Theme.TOURNAMENT, Src.TOURNAMENT, "", 1),
        HEALING("healing", Theme.MEDIC, Src.STAT, "healing_done", 1),
        ROLE_SAPPER("role_sapper", Theme.TEAMPLAY, Src.ROLE_HOURS, "sapper", 1),
        FOB_KILLS("fob_kills", Theme.TEAMPLAY, Src.STAT, "fob_kills", 1),
        ARMOR("armor", Theme.ARMOR, Src.STAT, "vehicles_destroyed", 1),
        ROLE_HAT("role_hat", Theme.ARMOR, Src.ROLE_HOURS, "hat", 1),
        AIR("air", Theme.ARMOR, Src.STAT, "air_vehicles_destroyed", 1),
        VEHICLE_ASSISTS("vehicle_assists", Theme.ARMOR, Src.STAT, "vehicle_assists", 1),
        ROLE_MG("role_mg", Theme.COMBAT, Src.ROLE_HOURS, "lmg,hmg", 1),
        ROLE_MARKSMAN("role_marksman", Theme.COMBAT, Src.ROLE_HOURS, "marksman", 1),
        ROLE_RECON("role_recon", Theme.COMBAT, Src.ROLE_HOURS, "sniper,scout", 1),
        LONG_SHOT("long_shot", Theme.COMBAT, Src.STAT, "longest_kill", 1),
        LEADER_HOURS("leader_hours", Theme.LEADER, Src.ROLE_HOURS, "officer,mechanic_officer,pilot_officer", 1),
        RALLIES("rallies", Theme.LEADER, Src.STAT, "rallies_placed", 1),
        SPAWNS("spawns", Theme.LEADER, Src.STAT, "spawns_on", 1),
        ROLE_CREW("role_crew", Theme.ARMOR, Src.ROLE_HOURS, "mechanic,mechanic_officer", 1),
        CREW_KILLS("crew_kills", Theme.ARMOR, Src.STAT, "vehicle_kills", 1),
        TRANSPORTS("transports", Theme.LOGISTICS, Src.STAT, "transports", 1),
        ROLE_PILOT("role_pilot", Theme.ARMOR, Src.ROLE_HOURS, "pilot,pilot_officer", 1),
        ROLE_DRONE("role_drone", Theme.COMBAT, Src.ROLE_HOURS, "drone_operator", 1),
        /** Минуты лопатой на достроенном (20 тиков × 60). */
        BUILD("build", Theme.LOGISTICS, Src.STAT, "build_ticks", 1200),
        FOBS("fobs", Theme.LOGISTICS, Src.STAT, "fobs_built", 1),
        DEFENDS("defends", Theme.TEAMPLAY, Src.STAT, "defends", 1),
        CAPTURES("captures", Theme.TEAMPLAY, Src.STAT, "captures", 1),
        ASSISTS("assists", Theme.TEAMPLAY, Src.STAT, "assists", 1),
        RALLY_KILLS("rally_kills", Theme.TEAMPLAY, Src.STAT, "rally_kills", 1),
        KILLS("kills", Theme.COMBAT, Src.STAT, "kills", 1),
        STREAK("streak", Theme.COMBAT, Src.STAT, "best_kill_streak", 1),
        WIN_STREAK("win_streak", Theme.COMBAT, Src.STAT, "best_win_streak", 1),
        MATCHES("matches", Theme.SERVICE, Src.STAT, "matches_played", 1),
        /** Задание новичка «Первый бой» ({@code FirstBattle}); выдаёт core при записи матча. */
        // не от счётчиков (как турнир): выдаёт core при записи матча
        FIRST_BATTLE("first_battle", Theme.SERVICE, Src.TOURNAMENT, "", 1),
        DAYS("days", Theme.SERVICE, Src.DAYS, "", 1),
        HOURS("hours", Theme.SERVICE, Src.ROLE_HOURS, "*", 1),
        ROLES_5("roles_5", Theme.SERVICE, Src.ROLES_AT_RANK, "5", 1),
        ROLES_20("roles_20", Theme.SERVICE, Src.ROLES_AT_RANK, "20", 1),
        /** Стаж поддержки в месяцах ({@link Src#SUPPORT}). */
        SUPPORT("support", Theme.SUPPORT, Src.SUPPORT, SUPPORT_MONTHS, 1),
        /** Сыграл в месяце, когда цель сбора закрыта; выдаёт core ({@code SupportService}). */
        SUPPORT_GOAL("support_goal", Theme.SUPPORT, Src.GRANT, "", 1),
        FEAT("feat", Theme.RARE, Src.FEAT, "", 1);

        public final String id;
        public final Theme theme;
        public final Src src;
        public final String key;
        public final int div;

        Track(String id, Theme theme, Src src, String key, int div) {
            this.id = id;
            this.theme = theme;
            this.src = src;
            this.key = key;
            this.div = div;
        }

        /** У дорожки есть число «сейчас» (полоса прогресса); у турнира и подвигов — нет. */
        public boolean counted() {
            return src != Src.TOURNAMENT && src != Src.FEAT && src != Src.GRANT;
        }
    }

    /**
     * Заработанный предмет: порог по счётчику {@code track}; {@code patchIcon} — у нашивки, у титула пусто;
     * {@code hidden} — в списке «???» с подсказкой, пока не получен.
     */
    public record Earned(
            String skinId, String slot, String rarity, Track track, int threshold, String patchIcon, boolean hidden) {
        public Earned(String skinId, String slot, String rarity, Track track, int threshold, String patchIcon) {
            this(skinId, slot, rarity, track, threshold, patchIcon, false);
        }
    }

    private static Earned title(String id, String rarity, Track t, int n) {
        return new Earned("title_" + id, TITLE, rarity, t, n, "");
    }

    private static Earned patch(String icon, String rarity, Track t, int n) {
        return new Earned("patch_" + icon, PATCH, rarity, t, n, icon);
    }

    private static Earned feat(String skinId, String rarity, boolean hidden) {
        boolean p = skinId.startsWith("patch_");
        return new Earned(
                skinId, p ? PATCH : TITLE, rarity, Track.FEAT, 1, p ? skinId.substring("patch_".length()) : "", hidden);
    }

    /**
     * Все заработанные предметы (контент — {@code docs/COSMETICS_CONTENT_PLAN.md}). Пороги: уровень (кривая N × 1000
     * XP), медик — подъёмы, логист — единицы снабжения в свой ФОБ (полный грузовик 1000), лидер — победы команды, в
     * которой игрок вёл отряд; остальное — накопленная статистика, часы ролей и дни с матчами. Внутри дорожки — по
     * возрастанию порога. Менять skinId нельзя — это ключ записи у игроков.
     */
    public static final List<Earned> EARNED = List.of(
            title("level_5", "COMMON", Track.LEVEL, 5),
            title("level_10", "COMMON", Track.LEVEL, 10),
            title("level_20", "RARE", Track.LEVEL, 20),
            title("level_30", "EPIC", Track.LEVEL, 30),
            title("level_50", "LEGENDARY", Track.LEVEL, 50),
            // медицина
            patch("medic_1", "COMMON", Track.MEDIC, 25),
            title("med_orderly", "COMMON", Track.MEDIC, 50),
            patch("medic_2", "RARE", Track.MEDIC, 100),
            title("medic", "EPIC", Track.MEDIC, 300),
            patch("medic_3", "EPIC", Track.MEDIC, 600),
            title("med_living_water", "LEGENDARY", Track.MEDIC, 1000),
            title("med_field", "RARE", Track.HEALING, 15_000),
            // логистика и стройка
            patch("logi_1", "COMMON", Track.LOGISTICS, 10_000),
            title("lg_supplier", "COMMON", Track.LOGISTICS, 25_000),
            patch("logi_2", "RARE", Track.LOGISTICS, 50_000),
            title("logi", "EPIC", Track.LOGISTICS, 150_000),
            patch("logi_3", "EPIC", Track.LOGISTICS, 300_000),
            title("lg_quartermaster", "LEGENDARY", Track.LOGISTICS, 500_000),
            patch("build_1", "COMMON", Track.BUILD, 15),
            title("lg_digger", "COMMON", Track.BUILD, 15),
            patch("build_2", "RARE", Track.BUILD, 60),
            title("lg_foreman", "RARE", Track.BUILD, 120),
            patch("build_3", "EPIC", Track.BUILD, 300),
            patch("fob_1", "COMMON", Track.FOBS, 5),
            patch("fob_2", "RARE", Track.FOBS, 25),
            patch("fob_3", "EPIC", Track.FOBS, 100),
            title("lg_engineer", "EPIC", Track.FOBS, 100),
            patch("transport_1", "COMMON", Track.TRANSPORTS, 50),
            patch("transport_2", "RARE", Track.TRANSPORTS, 300),
            title("cr_taxi", "RARE", Track.TRANSPORTS, 300),
            // лидерство
            patch("lead_1", "COMMON", Track.LEADER, 5),
            patch("lead_2", "RARE", Track.LEADER, 25),
            title("lead", "EPIC", Track.LEADER, 75),
            patch("lead_3", "EPIC", Track.LEADER, 150),
            title("sl_iron", "LEGENDARY", Track.LEADER, 250),
            title("sl_section", "RARE", Track.LEADER_HOURS, 25),
            title("sl_batya", "EPIC", Track.LEADER_HOURS, 100),
            patch("rally_1", "COMMON", Track.RALLIES, 50),
            title("sl_nomad", "RARE", Track.RALLIES, 250),
            title("sl_rally_point", "RARE", Track.SPAWNS, 500),
            title("tp_lifeline", "EPIC", Track.SPAWNS, 2000),
            // техника, ПТ и ПВО
            patch("at_1", "COMMON", Track.ARMOR, 10),
            title("at_hunter", "RARE", Track.ARMOR, 25),
            patch("at_2", "RARE", Track.ARMOR, 50),
            title("at_opener", "EPIC", Track.ARMOR, 100),
            patch("at_3", "EPIC", Track.ARMOR, 150),
            title("at_heavy", "RARE", Track.ROLE_HAT, 15),
            patch("aa_1", "RARE", Track.AIR, 5),
            title("aa_clear_sky", "EPIC", Track.AIR, 15),
            title("at_beater", "RARE", Track.VEHICLE_ASSISTS, 75),
            title("cr_crew", "COMMON", Track.ROLE_CREW, 10),
            patch("crew_1", "COMMON", Track.CREW_KILLS, 50),
            patch("crew_2", "RARE", Track.CREW_KILLS, 250),
            title("cr_gunner", "RARE", Track.CREW_KILLS, 250),
            patch("crew_3", "EPIC", Track.CREW_KILLS, 1000),
            title("cr_ace", "EPIC", Track.CREW_KILLS, 1000),
            title("pl_pilot", "RARE", Track.ROLE_PILOT, 15),
            title("pl_air_bridge", "EPIC", Track.ROLE_PILOT, 60),
            // бой и роли
            title("sap_sapper", "COMMON", Track.ROLE_SAPPER, 10),
            title("sap_demolition", "RARE", Track.FOB_KILLS, 15),
            title("mg_gunner", "COMMON", Track.ROLE_MG, 10),
            title("sn_marksman", "COMMON", Track.ROLE_MARKSMAN, 10),
            title("sn_shadow", "RARE", Track.ROLE_RECON, 15),
            title("dr_operator", "COMMON", Track.ROLE_DRONE, 10),
            patch("marks_1", "RARE", Track.LONG_SHOT, 150),
            title("sn_long", "RARE", Track.LONG_SHOT, 175),
            title("sn_still_wind", "EPIC", Track.LONG_SHOT, 240),
            title("cb_tested", "COMMON", Track.KILLS, 100),
            title("cb_thousand", "EPIC", Track.KILLS, 1000),
            patch("streak_1", "COMMON", Track.STREAK, 5),
            patch("streak_2", "RARE", Track.STREAK, 10),
            title("cb_unstoppable", "RARE", Track.STREAK, 10),
            title("cb_reaper", "EPIC", Track.STREAK, 20),
            title("cb_win_streak", "RARE", Track.WIN_STREAK, 7),
            // командная игра
            patch("defend_1", "COMMON", Track.DEFENDS, 50),
            title("tp_sentry", "COMMON", Track.DEFENDS, 100),
            patch("defend_2", "RARE", Track.DEFENDS, 200),
            patch("defend_3", "EPIC", Track.DEFENDS, 600),
            title("tp_unbending", "EPIC", Track.DEFENDS, 600),
            patch("capture_1", "COMMON", Track.CAPTURES, 50),
            patch("capture_2", "RARE", Track.CAPTURES, 200),
            title("tp_banner", "RARE", Track.CAPTURES, 200),
            patch("capture_3", "EPIC", Track.CAPTURES, 750),
            title("tp_heights", "EPIC", Track.CAPTURES, 750),
            title("tp_second", "RARE", Track.ASSISTS, 750),
            title("tp_saboteur", "RARE", Track.RALLY_KILLS, 50),
            // стаж и универсальность
            title("age_conscript", "COMMON", Track.MATCHES, 1),
            title("first_battle", "COMMON", Track.FIRST_BATTLE, 1),
            title("age_500_battles", "EPIC", Track.MATCHES, 500),
            title("age_ever_present", "LEGENDARY", Track.MATCHES, 1000),
            patch("days_1", "COMMON", Track.DAYS, 30),
            title("age_oldtimer", "RARE", Track.DAYS, 30),
            patch("days_2", "RARE", Track.DAYS, 100),
            title("age_100_days", "EPIC", Track.DAYS, 100),
            patch("days_3", "EPIC", Track.DAYS, 200),
            patch("hours_1", "RARE", Track.HOURS, 100),
            title("age_100_hours", "RARE", Track.HOURS, 100),
            patch("hours_2", "EPIC", Track.HOURS, 500),
            title("age_500_hours", "EPIC", Track.HOURS, 500),
            title("un_all_rounder", "RARE", Track.ROLES_5, 6),
            patch("allroles", "EPIC", Track.ROLES_5, 10),
            title("un_jack", "LEGENDARY", Track.ROLES_20, 5),
            // подвиги за один матч (выдаёт feats при записи матча)
            feat("title_med_shift", "EPIC", false),
            feat("title_at_graveyard", "EPIC", false),
            feat("title_cb_untouchable", "EPIC", false),
            feat("title_fn_pacifist", "EPIC", true),
            feat("patch_dove", "EPIC", true),
            feat("title_fn_magnet", "RARE", true),
            feat("title_fn_marathon", "RARE", true),
            feat("title_fn_photo_finish", "EPIC", true),
            feat("title_fn_minibus", "RARE", true),
            // турниры
            title("tournament_finalist", "EPIC", Track.TOURNAMENT, 1),
            title("tournament_champion", "LEGENDARY", Track.TOURNAMENT, 2),
            // «Поддержка PWP»: стаж (ступени — SupportRules.STAGES) и награда всем за закрытую цель сбора
            title("support_1", "COMMON", Track.SUPPORT, 1),
            title("support_3", "RARE", Track.SUPPORT, 3),
            title("support_6", "EPIC", Track.SUPPORT, 6),
            title("support_12", "LEGENDARY", Track.SUPPORT, 12),
            title("support_goal", "RARE", Track.SUPPORT_GOAL, 1));

    /** Нашивки, которые есть в ассетах (свои пиксельные PNG 16×16); админ выбирает из них. Новые — в конец. */
    public static final List<String> PATCH_ICONS = List.of(
            "medic_1",
            "medic_2",
            "logi_1",
            "logi_2",
            "lead_1",
            "lead_2",
            "shield",
            "star",
            "flag",
            "beta",
            "ny_tree",
            "ny_snowflake",
            "ny_gift",
            "ny_star",
            "medic_3",
            "logi_3",
            "lead_3",
            "at_1",
            "at_2",
            "at_3",
            "aa_1",
            "build_1",
            "build_2",
            "build_3",
            "fob_1",
            "fob_2",
            "fob_3",
            "rally_1",
            "defend_1",
            "defend_2",
            "defend_3",
            "capture_1",
            "capture_2",
            "capture_3",
            "transport_1",
            "transport_2",
            "crew_1",
            "crew_2",
            "crew_3",
            "marks_1",
            "streak_1",
            "streak_2",
            "days_1",
            "days_2",
            "days_3",
            "hours_1",
            "hours_2",
            "allroles",
            "dove");

    /** Накопленные счётчики мастерства игрока (таблица core {@code player_mastery}). */
    public record Mastery(int revives, int supplies, int squadWins) {
        public static final Mastery ZERO = new Mastery(0, 0, 0);

        public Mastery plus(MatchLine l) {
            return new Mastery(revives + l.revives(), supplies + l.supplies(), squadWins + (l.squadWin() ? 1 : 0));
        }
    }

    /** Вклад одного матча в мастерство. */
    public record MatchLine(int revives, int supplies, boolean squadWin) {
        public static final MatchLine NONE = new MatchLine(0, 0, false);

        public boolean empty() {
            return revives <= 0 && supplies <= 0 && !squadWin;
        }
    }

    /**
     * Строка матча: стрельбище не считается (как задания недели), отрицательное — 0; «победа отряда» — игрок вёл
     * отряд и его команда победила.
     */
    public static MatchLine line(String mode, String team, String winner, int revives, int supplies, boolean leader) {
        if (!WeeklyQuests.counts(mode)) return MatchLine.NONE;
        boolean win = leader && team != null && !team.isBlank() && team.equalsIgnoreCase(winner == null ? "" : winner);
        return new MatchLine(Math.max(0, revives), Math.max(0, supplies), win);
    }

    /**
     * Снимок счётчиков игрока для дорожек: уровень, мастерство, статистика ({@code player_stats}: имя колонки →
     * значение), секунды на ролях ({@code player_role_time}), дни с матчами. Собирает core; чего нет — 0.
     */
    public record Progress(
            int level, Mastery mastery, Map<String, Long> stats, Map<String, Long> roleSeconds, int days) {
        public Progress {
            mastery = mastery == null ? Mastery.ZERO : mastery;
            stats = stats == null ? Map.of() : stats;
            roleSeconds = roleSeconds == null ? Map.of() : roleSeconds;
        }

        public static Progress of(int level, Mastery m) {
            return new Progress(level, m, Map.of(), Map.of(), 0);
        }
    }

    /** Значение счётчика дорожки (совместимость: только уровень и мастерство). */
    public static int value(Track t, int level, Mastery m) {
        return (int) Math.min(Integer.MAX_VALUE, value(t, Progress.of(level, m)));
    }

    /** Значение счётчика дорожки в её единицах (часы, минуты лопаты, штуки). */
    public static long value(Track t, Progress p) {
        if (p == null) return 0;
        long raw =
                switch (t.src) {
                    case LEVEL -> p.level();
                    case MASTERY -> switch (t.key) {
                        case "revives" -> p.mastery().revives();
                        case "supplies" -> p.mastery().supplies();
                        default -> p.mastery().squadWins();
                    };
                    case STAT, SUPPORT -> Math.max(0, p.stats().getOrDefault(t.key, 0L));
                    case ROLE_HOURS -> roleSeconds(t.key, p.roleSeconds()) / 3600;
                    case ROLES_AT_RANK -> rolesAtRank(Integer.parseInt(t.key), p.roleSeconds());
                    case DAYS -> p.days();
                    case TOURNAMENT, FEAT, GRANT -> 0; // не от счётчиков
                };
        return raw / t.div;
    }

    private static long roleSeconds(String roles, Map<String, Long> time) {
        long sum = 0;
        if ("*".equals(roles)) {
            for (Long v : time.values()) sum += v == null ? 0 : Math.max(0, v);
            return sum;
        }
        for (String r : roles.split(",")) sum += Math.max(0, time.getOrDefault(r, 0L));
        return sum;
    }

    private static int rolesAtRank(int rank, Map<String, Long> time) {
        int n = 0;
        for (Long v : time.values()) if (v != null && RoleRank.level(v) >= rank) n++;
        return n;
    }

    /** Что выдать сейчас: порог достигнут, у игрока ещё нет (совместимость: уровень и мастерство). */
    public static List<Earned> due(int level, Mastery m, Set<String> owned) {
        return due(Progress.of(level, m), owned);
    }

    /** Что выдать сейчас по всем дорожкам со счётчиком: порог достигнут, у игрока ещё нет. */
    public static List<Earned> due(Progress p, Set<String> owned) {
        List<Earned> out = new ArrayList<>();
        for (Earned e : EARNED) {
            if (!e.track().counted()) continue;
            if (owned != null && owned.contains(e.skinId())) continue;
            if (value(e.track(), p) >= e.threshold()) out.add(e);
        }
        return out;
    }

    /**
     * Матч глазами одного игрока — для подвигов. {@code ownTickets} — остаток тикетов своей команды на конец,
     * {@code roleSeconds} — сколько он был в бою живым, {@code humans} — людей в матче (без ботов).
     */
    public record MatchFacts(
            String mode,
            int durationSec,
            int humans,
            boolean bots,
            boolean won,
            int ownTickets,
            int kills,
            int deaths,
            int score,
            int revives,
            int vehiclesDestroyed,
            int transports,
            long roleSeconds) {}

    /** Матч идёт в подвиги: режим со статистикой, без ботов, людей от 10, не короче 10 минут. */
    public static boolean featMatch(MatchFacts f) {
        return f != null && StatModes.counts(f.mode()) && !f.bots() && f.humans() >= 10 && f.durationSec() >= 600;
    }

    /** Подвиги этого матча (skinId из {@link #EARNED} с дорожкой {@link Track#FEAT}). */
    public static List<String> feats(MatchFacts f) {
        List<String> out = new ArrayList<>();
        if (!featMatch(f)) return out;
        boolean full = f.durationSec() >= 30 * 60;
        if (f.revives() >= 15) out.add("title_med_shift");
        if (f.vehiclesDestroyed() >= 4) out.add("title_at_graveyard");
        if (full && f.deaths() == 0 && f.kills() >= 8) out.add("title_cb_untouchable");
        if (full && f.won() && f.kills() == 0 && f.score() >= 300) {
            out.add("title_fn_pacifist");
            out.add("patch_dove");
        }
        if (full && f.deaths() >= 20) out.add("title_fn_magnet");
        if (f.durationSec() >= 90 * 60 && f.roleSeconds() >= 60 * 60) out.add("title_fn_marathon");
        if (f.won() && f.ownTickets() > 0 && f.ownTickets() <= 10) out.add("title_fn_photo_finish");
        if (f.transports() >= 12) out.add("title_fn_minibus");
        return out;
    }

    public static Earned earned(String skinId) {
        for (Earned e : EARNED) if (e.skinId().equals(skinId)) return e;
        return null;
    }

    /** Заработанный или «Основатель»: не продаётся, админ не перезаписывает его каталогом. */
    public static boolean reserved(String skinId) {
        return FounderAward.ITEM_ID.equals(skinId) || earned(skinId) != null;
    }

    /**
     * «Как получить» для экрана: {@code kind} — ключ {@code pwp_cosmetics.how.<kind>}, {@code n} — порог/цена.
     * founder — за бету; id дорожки ({@link Track#id}) — её порог; feat — подвиг за матч; quest — задание; price — за Coins; special —
     * только выдача (событие, админ).
     */
    public record How(String kind, int n) {}

    public static How howToGet(String skinId, int priceCoins) {
        if (FounderAward.ITEM_ID.equals(skinId)) return new How("founder", 0);
        Earned e = earned(skinId);
        if (e != null && e.track() == Track.TOURNAMENT)
            return new How(e.threshold() >= 2 ? "tournament_win" : "tournament_final", 0);
        if (e != null && e.track() == Track.FEAT) return new How("feat", 0);
        if (e != null && e.track() == Track.SUPPORT_GOAL) return new How("support_goal", 0);
        if (e != null) return new How(e.track().id, e.threshold());
        if (skinId != null && skinId.startsWith(QUEST_PREFIX)) return new How("quest", 0);
        if (priceCoins > 0) return new How("price", priceCoins);
        return new How("special", 0);
    }

    /** Ключ lang текста титула; клиент показывает его с запасным именем из каталога. */
    public static String titleKey(String skinId) {
        return "pwp_cosmetics.title_text." + skinId;
    }

    /** Значок нашивки: у заработанной — свой, иначе из {@code modelPath = patch:<icon>}; неизвестный — пусто. */
    public static String patchIcon(String skinId, String modelPath) {
        Earned e = earned(skinId);
        if (e != null && !e.patchIcon().isEmpty()) return e.patchIcon();
        if (modelPath != null && modelPath.startsWith(PATCH_PREFIX)) {
            String icon = modelPath.substring(PATCH_PREFIX.length()).trim();
            if (PATCH_ICONS.contains(icon)) return icon;
        }
        return "";
    }

    /** Предмет каталога от админа (Меню PWP → «Косметика»). */
    public record Item(
            String skinId,
            String name,
            String slot,
            String rarity,
            String weaponTag,
            String modelPath,
            int priceCoins) {}

    /** Ошибка (ключ lang {@code pwp_cosmetics.admin.error.*}) или null — можно сохранять. */
    public static String validate(Item it) {
        if (it == null || it.skinId() == null || !SKIN_ID.matcher(it.skinId()).matches()) return err("id");
        if (reserved(it.skinId())) return err("reserved");
        String name = it.name() == null ? "" : it.name().trim();
        if (name.isEmpty() || name.length() > MAX_NAME_LEN) return err("name");
        if (it.priceCoins() < 0 || it.priceCoins() > MAX_PRICE) return err("price");
        String slot = it.slot() == null ? "" : it.slot();
        String mp = it.modelPath() == null ? "" : it.modelPath().trim();
        switch (slot) {
            case WEAPON -> {
                if (!validRl(it.weaponTag())) return err("gun");
                if (!mp.startsWith(DISPLAY_PREFIX) || !validRl(mp.substring(DISPLAY_PREFIX.length())))
                    return err("display");
            }
            case TITLE -> {
                if (name.length() > MAX_TITLE_LEN) return err("title_long");
            }
            case PATCH -> {
                if (!mp.startsWith(PATCH_PREFIX) || !PATCH_ICONS.contains(mp.substring(PATCH_PREFIX.length())))
                    return err("icon");
            }
            default -> {
                return err("slot");
            }
        }
        return null;
    }

    /** Цена по умолчанию для редкости (админ может поставить свою или 0 — «не продаётся»). */
    public static int defaultPrice(String rarity) {
        return Rarity.of(rarity).defaultPrice;
    }

    public static boolean validRl(String id) {
        return id != null && id.length() <= 96 && RL.matcher(id).matches();
    }

    public static boolean validSkinId(String id) {
        return id != null && SKIN_ID.matcher(id).matches();
    }

    /** Цель выдачи от админа: uuid (с дефисами или без) или ник Minecraft. */
    public enum TargetKind {
        UUID,
        NICK,
        BAD
    }

    public static TargetKind target(String s) {
        if (s == null) return TargetKind.BAD;
        String v = s.trim();
        if (UUID.matcher(v).matches()) return TargetKind.UUID;
        if (NICK.matcher(v).matches()) return TargetKind.NICK;
        return TargetKind.BAD;
    }

    private static String err(String k) {
        return "pwp_cosmetics.admin.error." + k;
    }
}
