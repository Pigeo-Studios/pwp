package com.pwp.api.cosmetics;

import com.pwp.api.progress.FounderAward;
import com.pwp.api.progress.WeeklyQuests;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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

    /** Откуда заработанный предмет. */
    public enum Track {
        LEVEL("level"),
        MEDIC("medic"),
        LOGISTICS("logistics"),
        LEADER("leader"),
        /** Турниры: 1 — финал, 2 — победа; выдаёт core по итогам сетки ({@code TournamentRepository}), не матч. */
        TOURNAMENT("tournament");

        public final String id;

        Track(String id) {
            this.id = id;
        }
    }

    /** Заработанный предмет: порог по счётчику {@code track}; {@code patchIcon} — у нашивки, у титула пусто. */
    public record Earned(String skinId, String slot, String rarity, Track track, int threshold, String patchIcon) {}

    /**
     * Все заработанные предметы. Пороги: уровень (кривая N × 1000 XP), медик — подъёмы (накопительно), логист/водитель
     * — единицы снабжения, довезённые в свой ФОБ (полный грузовик 1000), лидер — победы команды, в которой игрок вёл
     * отряд. Менять skinId нельзя — это ключ записи у игроков.
     */
    public static final List<Earned> EARNED = List.of(
            new Earned("title_level_5", TITLE, "COMMON", Track.LEVEL, 5, ""),
            new Earned("title_level_10", TITLE, "COMMON", Track.LEVEL, 10, ""),
            new Earned("title_level_20", TITLE, "RARE", Track.LEVEL, 20, ""),
            new Earned("title_level_30", TITLE, "EPIC", Track.LEVEL, 30, ""),
            new Earned("title_level_50", TITLE, "LEGENDARY", Track.LEVEL, 50, ""),
            new Earned("patch_medic_1", PATCH, "COMMON", Track.MEDIC, 25, "medic_1"),
            new Earned("patch_medic_2", PATCH, "RARE", Track.MEDIC, 100, "medic_2"),
            new Earned("title_medic", TITLE, "EPIC", Track.MEDIC, 300, ""),
            new Earned("patch_logi_1", PATCH, "COMMON", Track.LOGISTICS, 10_000, "logi_1"),
            new Earned("patch_logi_2", PATCH, "RARE", Track.LOGISTICS, 50_000, "logi_2"),
            new Earned("title_logi", TITLE, "EPIC", Track.LOGISTICS, 150_000, ""),
            new Earned("patch_lead_1", PATCH, "COMMON", Track.LEADER, 5, "lead_1"),
            new Earned("patch_lead_2", PATCH, "RARE", Track.LEADER, 25, "lead_2"),
            new Earned("title_lead", TITLE, "EPIC", Track.LEADER, 75, ""),
            new Earned("title_tournament_finalist", TITLE, "EPIC", Track.TOURNAMENT, 1, ""),
            new Earned("title_tournament_champion", TITLE, "LEGENDARY", Track.TOURNAMENT, 2, ""));

    /** Нашивки, которые есть в ассетах (свои пиксельные PNG 16×16); админ выбирает из них. */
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
            "ny_star");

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

    /** Значение счётчика дорожки. */
    public static int value(Track t, int level, Mastery m) {
        Mastery mm = m == null ? Mastery.ZERO : m;
        return switch (t) {
            case LEVEL -> level;
            case MEDIC -> mm.revives();
            case LOGISTICS -> mm.supplies();
            case LEADER -> mm.squadWins();
            case TOURNAMENT -> 0; // не от матчей: выдаёт итог турнира
        };
    }

    /** Что выдать сейчас: порог достигнут, у игрока ещё нет. */
    public static List<Earned> due(int level, Mastery m, Set<String> owned) {
        List<Earned> out = new ArrayList<>();
        for (Earned e : EARNED) {
            if (owned != null && owned.contains(e.skinId())) continue;
            if (value(e.track(), level, m) >= e.threshold()) out.add(e);
        }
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
     * founder — за бету; level/medic/logistics/leader — порог дорожки; quest — задание; price — за Coins; special —
     * только выдача (событие, админ).
     */
    public record How(String kind, int n) {}

    public static How howToGet(String skinId, int priceCoins) {
        if (FounderAward.ITEM_ID.equals(skinId)) return new How("founder", 0);
        Earned e = earned(skinId);
        if (e != null && e.track() == Track.TOURNAMENT)
            return new How(e.threshold() >= 2 ? "tournament_win" : "tournament_final", 0);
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
