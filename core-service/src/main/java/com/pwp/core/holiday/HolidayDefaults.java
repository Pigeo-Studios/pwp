package com.pwp.core.holiday;

import com.google.gson.JsonObject;
import com.pwp.api.cosmetics.GunFinish;
import com.pwp.api.holiday.HolidayCalendar;
import com.pwp.api.holiday.TruceSchedule;
import com.pwp.core.db.DatabaseManager;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Заготовки событий и их вещи в каталоге косметики ({@code docs/HOLIDAY_EVENTS_PLAN.md} §5.1). При старте core
 * создаёт <b>выключенную</b> запись события и недостающие вещи ({@code INSERT IGNORE}: правки владельца в пульте не
 * перетираются). Включает событие владелец (пульт / {@code /api/v1/admin/events}).
 */
public final class HolidayDefaults {
    private static final Logger LOG = LoggerFactory.getLogger(HolidayDefaults.class);

    private HolidayDefaults() {}

    /** Вещь каталога события: id, имя (рус.), слот, редкость/ступень, modelPath. */
    record Item(String skinId, String name, String slot, String rarity, String modelPath) {}

    static final String NY = "newyear_2026";

    static final Item TITLE_FRONT = new Item("title_ny_front_2026", "Зимний фронт 26/27", "TITLE", "LEGENDARY", "");
    static final Item TITLE_TRUCE = new Item("title_ny_truce_2027", "Встретил 2027 в бою", "TITLE", "LEGENDARY", "");
    static final Item TITLE_FROST = new Item("title_ny_ded_moroz", "Дед Мороз", "TITLE", "EPIC", "");
    static final Item PATCH_TREE = new Item("patch_ny_tree", "Нашивка «Ёлка»", "PATCH", "RARE", "patch:ny_tree");
    static final Item PATCH_SNOW = new Item("patch_ny_snowflake", "Нашивка «Снежинка»", "PATCH", "RARE", "patch:ny_snowflake");
    static final Item PATCH_GIFT = new Item("patch_ny_gift", "Нашивка «Подарок»", "PATCH", "RARE", "patch:ny_gift");
    static final Item PATCH_STAR = new Item("patch_ny_star", "Нашивка «Рождественская звезда»", "PATCH", "EPIC", "patch:ny_star");

    /** Вещи Нового года 2026/27 (отделки — праздничные {@link GunFinish}, не из оружейного кейса). */
    static List<Item> newYearItems() {
        List<Item> items = new java.util.ArrayList<>(List.of(
                TITLE_FRONT, TITLE_TRUCE, TITLE_FROST, PATCH_TREE, PATCH_SNOW, PATCH_GIFT, PATCH_STAR));
        for (GunFinish f : GunFinish.values()) {
            if (f.event()) {
                items.add(new Item(f.skinId(), (f.animated ? "★ " : "") + "Отделка «" + f.nameRu + "»", GunFinish.SLOT,
                        f.grade.name(), f.modelPath()));
            }
        }
        return items;
    }

    /** Прежнее приветствие по умолчанию — по нему узнаём запись, которую владелец не правил. */
    static final String OLD_NY_GREETING =
            "С наступающим, бойцы! Снег, перемирие в полночь и «Снежинки» за командную игру.";

    private static Map<String, String> newYearGreeting() {
        return texts("«Снежинки» за матчи и новогодние награды.",
                "«Сніжинки» за матчі та новорічні нагороди.",
                "Snowflakes for matches and New Year rewards.");
    }

    /**
     * Уже созданная запись с прежним приветствием по умолчанию получает новое; своё приветствие владельца не трогаем.
     *
     * @return новые настройки или {@code null}, если менять нечего
     */
    static String refreshGreeting(String json) {
        HolidayConfig c = HolidayService.GSON.fromJson(json, HolidayConfig.class);
        if (c == null || c.greeting == null || !OLD_NY_GREETING.equals(c.greeting.get("ru"))) return null;
        c.greeting = newYearGreeting();
        return HolidayService.GSON.toJson(c);
    }

    /** Настройки Нового года 2026/27 по плану (§5.1): даты, валюта «Снежинки», магазин, дорожка, цель, перемирие. */
    static HolidayConfig newYear2026() {
        HolidayCalendar.Window w = HolidayCalendar.defaults(HolidayCalendar.Kind.NEWYEAR, 2026);
        HolidayConfig c = new HolidayConfig();
        c.title = texts("Зимний фронт", "Зимовий фронт", "Winter Front");
        c.greeting = newYearGreeting();
        c.teaser = w.teaser().toString();
        for (HolidayCalendar.Span s : w.live()) c.live.add(new HolidayConfig.Span(s.start().toString(), s.end().toString()));
        c.afterglowUntil = w.afterglowUntil().toString();
        c.theme.accent = "#9fd8ff";
        c.theme.background = "newyear";
        c.theme.particles = "snow";
        c.theme.sound = "bells";
        c.currency.id = "snowflake";
        c.currency.name = texts("Снежинки", "Сніжинки", "Snowflakes");
        c.shop.offers = 4;
        c.shop.marketCount = 6;
        c.shop.items.add(new HolidayConfig.ShopItem(PATCH_TREE.skinId(), 50));
        c.shop.items.add(new HolidayConfig.ShopItem(PATCH_GIFT.skinId(), 50));
        c.shop.items.add(new HolidayConfig.ShopItem(PATCH_SNOW.skinId(), 60));
        c.shop.items.add(new HolidayConfig.ShopItem(TITLE_FROST.skinId(), 150));
        for (GunFinish f : GunFinish.values()) {
            if (f.event()) c.shop.items.add(new HolidayConfig.ShopItem(f.skinId(), f.animated ? 180 : 120));
        }
        c.track.add(new HolidayConfig.TrackTier(40, PATCH_TREE.skinId(), 0));
        c.track.add(new HolidayConfig.TrackTier(100, null, 20));
        c.track.add(new HolidayConfig.TrackTier(180, "finish_ny_frost", 0));
        c.track.add(new HolidayConfig.TrackTier(280, null, 30));
        c.track.add(new HolidayConfig.TrackTier(400, TITLE_FRONT.skinId(), 0));
        c.goal.counter = "revives";
        c.goal.target = 5000;
        c.goal.title = texts("5 000 поднятых раненых", "5 000 піднятих поранених", "5,000 wounded revived");
        c.goal.tiers.add(new HolidayConfig.GoalTier(1250, PATCH_SNOW.skinId(), null));
        c.goal.tiers.add(new HolidayConfig.GoalTier(2500, "finish_ny_garland", null));
        c.goal.tiers.add(new HolidayConfig.GoalTier(5000, null, "vehicleSkin.winter"));
        c.quests.add(new HolidayConfig.QuestDef("ev_ny_matches", "matches", 3, 30, null, null));
        c.quests.add(new HolidayConfig.QuestDef("ev_ny_revives", "revives", 15, 40, null, null));
        c.quests.add(new HolidayConfig.QuestDef("ev_ny_ded_moroz", "supplies", 5000, 0, TITLE_FROST.skinId(), null));
        c.quests.add(new HolidayConfig.QuestDef("ev_ny_xmas25", "revives", 5, 0, PATCH_STAR.skinId(), "2026-12-25"));
        c.quests.add(new HolidayConfig.QuestDef("ev_ny_xmas07", "revives", 5, 0, PATCH_STAR.skinId(), "2027-01-07"));
        c.quests.add(new HolidayConfig.QuestDef("ev_ny_oldny", "matches", 3, 50, null, "2027-01-13"));
        // «12 дней фронта» 20–31.12: валюта 10–30, «Ёлка», «Иней», на 12-й — титул года (§5.1)
        c.advent = new HolidayConfig.Advent();
        c.advent.start = "2026-12-20";
        c.advent.title = texts("12 дней фронта", "12 днів фронту", "12 Days of the Front");
        int[] tokens = {10, 15, 0, 20, 15, 0, 20, 25, 20, 25, 30, 0};
        for (int i = 0; i < tokens.length; i++) {
            String skin = i == 2 ? PATCH_TREE.skinId() : i == 5 ? "finish_ny_frost" : i == 11 ? TITLE_FRONT.skinId() : null;
            c.advent.cells.add(new HolidayConfig.AdventCell(tokens[i], skin));
        }
        TruceSchedule.Moment m = TruceSchedule.kyivNewYear(2027, TITLE_TRUCE.skinId());
        HolidayConfig.MomentDef md = new HolidayConfig.MomentDef();
        md.id = m.id();
        md.at = OffsetDateTime.ofInstant(Instant.ofEpochMilli(m.startMs()), ZoneOffset.ofHours(3)).toString();
        md.seconds = m.seconds();
        md.rewardSkinId = m.rewardSkinId();
        md.title = texts("Новогоднее перемирие", "Новорічне перемир'я", "New Year truce");
        c.moments.add(md);
        JsonObject flags = new JsonObject();
        JsonObject variants = new JsonObject();
        variants.addProperty("takmachka", "takmachka_winter");
        flags.add("mapVariants", variants);
        flags.addProperty("lobbySnowballs", true);
        flags.addProperty("giftDrops", true);
        c.flags = flags;
        return c;
    }

    /** Заготовки при старте core: вещи каталога и выключенная запись Нового года. */
    public static void seed(long now) {
        try (Connection conn = DatabaseManager.getConnection()) {
            int n = 0;
            for (Item it : newYearItems()) n += insertItem(conn, it);
            if (n > 0) LOG.info("Праздники: в каталог добавлено вещей — {}", n);
        } catch (Exception e) {
            LOG.warn("Праздники: вещи каталога не добавлены: {}", e.getMessage());
        }
        try {
            if (HolidayRepository.insertIfAbsent(NY, HolidayCalendar.Kind.NEWYEAR.id(),
                    HolidayService.GSON.toJson(newYear2026()), now)) {
                LOG.info("Праздники: заготовка {} создана (выключена — включает владелец в пульте)", NY);
            } else {
                for (HolidayRepository.EventRow r : HolidayRepository.all()) {
                    String fresh = NY.equals(r.eventId) ? refreshGreeting(r.config) : null;
                    if (fresh != null) HolidayRepository.upsert(r.eventId, r.kind, r.enabled, fresh, now);
                }
            }
        } catch (Exception e) {
            LOG.warn("Праздники: заготовка {} не создана: {}", NY, e.getMessage());
        }
    }

    private static int insertItem(Connection c, Item it) throws java.sql.SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT IGNORE INTO skin_definitions (skin_id, name, description, slot_type, weapon_tag, rarity, "
                        + "model_path, price, enabled) VALUES (?, ?, ?, ?, 'any', ?, ?, 0, TRUE)")) {
            ps.setString(1, it.skinId());
            ps.setString(2, it.name());
            ps.setString(3, "Праздничное событие «Зимний фронт 26/27»");
            ps.setString(4, it.slot());
            ps.setString(5, it.rarity());
            ps.setString(6, it.modelPath());
            return ps.executeUpdate();
        }
    }

    static Map<String, String> texts(String ru, String uk, String en) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("ru", ru);
        m.put("uk", uk);
        m.put("en", en);
        return m;
    }
}
