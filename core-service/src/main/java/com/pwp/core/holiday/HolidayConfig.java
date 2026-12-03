package com.pwp.core.holiday;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Настройки праздничного события — колонка {@code holiday_events.config} (JSON, {@code docs/HOLIDAY_EVENTS_PLAN.md}
 * §4.1). Всё настраивается в пульте без выкладки модов (решение владельца): даты, валюта и потолки, магазин дня,
 * дорожка, цель, задания, моменты (перемирие), курс обмена, флаги боя, тексты. Пустое поле — значение по умолчанию.
 * POJO для Gson: имена полей = ключи JSON (менять нельзя — записи в БД).
 */
public final class HolidayConfig {
    /** Тексты по языкам: {@code {"ru": "...", "uk": "...", "en": "..."}}. */
    public Map<String, String> title = new LinkedHashMap<>();
    public Map<String, String> greeting = new LinkedHashMap<>();

    /** Даты МСК {@code yyyy-MM-dd}: анонс, окна «идёт» (у Пасхи два), «после» до (включительно). */
    public String teaser;
    public List<Span> live = new ArrayList<>();
    public String afterglowUntil;

    public Theme theme = new Theme();
    public Currency currency = new Currency();
    public Tokens tokens = new Tokens();
    public Shop shop = new Shop();
    public List<TrackTier> track = new ArrayList<>();
    public Goal goal = new Goal();
    public List<QuestDef> quests = new ArrayList<>();
    public List<MomentDef> moments = new ArrayList<>();
    public Exchange exchange = new Exchange();
    /** «12 дней фронта»: null — нет календаря. */
    public Advent advent;
    /** Флаги боя для серверов: {@code mapVariants}, {@code env}, {@code giftDrops}, {@code lobbySnowballs}… */
    public JsonObject flags = new JsonObject();
    /** id новости о событии (лента {@code news}), 0 — нет. */
    public long newsId;

    public static final class Span {
        public String start;
        public String end;

        public Span() {}

        public Span(String start, String end) {
            this.start = start;
            this.end = end;
        }
    }

    public static final class Theme {
        public String accent = "#9fd8ff";
        /** Ключ набора картинок лаунчера/сайта/меню ({@code newyear}, {@code halloween}…), не адрес. */
        public String background = "";
        /** {@code snow} / {@code embers} / {@code petals} / {@code confetti} / {@code none}. */
        public String particles = "none";
        public String sound = "";
    }

    public static final class Currency {
        public String id = "token";
        public Map<String, String> name = new LinkedHashMap<>();
    }

    /** Поля {@code EventTokens.Config}; 0 — по умолчанию. */
    public static final class Tokens {
        public int participation;
        public int minParticipationSeconds;
        public int minScore;
        public int pointsPerToken;
        public int deedCap;
        public int supplyUnitsPerDeed;
        public int win;
        public int loss;
        public int perMatchCap;
        public int perDayCap;
        public double warmupFactor;
    }

    public static final class Shop {
        /** Предложений в день (как в Valorant — 4). */
        public int offers = 4;
        public int marketCount = 6;
        public List<ShopItem> items = new ArrayList<>();
    }

    /** Вещь пула магазина: id из каталога косметики и цена в валюте события. */
    public static final class ShopItem {
        public String skinId;
        public int price;

        public ShopItem() {}

        public ShopItem(String skinId, int price) {
            this.skinId = skinId;
            this.price = price;
        }
    }

    public static final class TrackTier {
        public int threshold;
        public String skinId;
        public int tokens;

        public TrackTier() {}

        public TrackTier(int threshold, String skinId, int tokens) {
            this.threshold = threshold;
            this.skinId = skinId;
            this.tokens = tokens;
        }
    }

    public static final class Goal {
        /** {@code revives} / {@code fobs} / {@code supplies} / {@code captures} / {@code deeds}; пусто — цели нет. */
        public String counter = "";
        public long target;
        public Map<String, String> title = new LinkedHashMap<>();
        public List<GoalTier> tiers = new ArrayList<>();
    }

    public static final class GoalTier {
        public long threshold;
        public String skinId;
        /** Флаг вида для всех, например {@code vehicleSkin.winter}. */
        public String unlock;

        public GoalTier() {}

        public GoalTier(long threshold, String skinId, String unlock) {
            this.threshold = threshold;
            this.skinId = skinId;
            this.unlock = unlock;
        }
    }

    public static final class QuestDef {
        public String id;
        public String kind;
        public int target;
        public int rewardTokens;
        public String rewardSkinId;
        /** День МСК {@code yyyy-MM-dd} для задания дня; пусто — всё событие. */
        public String day;

        public QuestDef() {}

        public QuestDef(String id, String kind, int target, int rewardTokens, String rewardSkinId, String day) {
            this.id = id;
            this.kind = kind;
            this.target = target;
            this.rewardTokens = rewardTokens;
            this.rewardSkinId = rewardSkinId;
            this.day = day;
        }
    }

    public static final class MomentDef {
        public String id;
        /** Начало, ISO-8601 со смещением ({@code 2027-01-01T00:59:30+03:00}). */
        public String at;
        public int seconds = 180;
        public String rewardSkinId;
        public Map<String, String> title = new LinkedHashMap<>();
        public boolean enabled = true;
    }

    /** «12 дней фронта»: первый день (МСК), длина матча, ячеек в день; ячейки — валюта и/или вещь. */
    public static final class Advent {
        public String start;
        public int minMatchSeconds;
        public int perDay;
        public List<AdventCell> cells = new ArrayList<>();
        public Map<String, String> title = new LinkedHashMap<>();
    }

    public static final class AdventCell {
        public int tokens;
        public String skinId;

        public AdventCell() {}

        public AdventCell(int tokens, String skinId) {
            this.tokens = tokens;
            this.skinId = skinId;
        }
    }

    public static final class Exchange {
        public int firstAmount = 300;
        public int firstRate = 3;
        public int restRate = 1;
    }
}
