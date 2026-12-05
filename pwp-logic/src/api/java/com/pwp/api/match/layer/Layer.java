package com.pwp.api.match.layer;

import com.pwp.api.match.GameModes;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Слой карты, как в Squad ({@code Takmachka_RAAS_v1}, {@code Takmachka_AAS_Night}): один выбор голосования лобби =
 * карта + режим + раскладка точек + стороны + время суток и погода + рамки онлайна. Описание — массив
 * {@code layers} в {@code maps/<карта>/map_config.json} (разбор и слои «по умолчанию» для старых карт —
 * {@link Layers}); выбор вариантов голосования, ротация и сидинг — {@link LayerPool}; небо матча — {@link LayerSky}.
 *
 * <p>Имя слоя игроку собирается из частей ({@code Takmachka · AAS · Ночь, туман}) — свой ключ lang не нужен; id —
 * для админки, истории и логов.
 *
 * @param id уникальный на все карты, {@code [a-z0-9_]{1,48}}, принято {@code <карта>_<режим>[_вариант]}
 * @param map имя карты ({@code map_config.name})
 * @param mode id режима {@link GameModes}
 * @param pattern имя паттерна точек ({@code capturePointPatterns[].name}); null — как выберет режим ({@code
 *     ModePatterns})
 * @param factions фракции голосования за стороны; ровно две — стороны закреплены (синие, красные), голосования нет;
 *     пусто — {@code availableFactions} карты
 * @param time время суток
 * @param cycle время идёт медленно ({@link LayerSky#SLOW_CYCLE_DIVISOR}), иначе стоит весь матч (как в Squad)
 * @param weather погода
 * @param fog дальность видимости в блоках; 0 — по погоде ({@link LayerSky#fogDistance})
 * @param nvg у кого ПНВ (ночью)
 * @param minPlayers слой предлагается с этого онлайна лобби (0 — без нижней рамки)
 * @param maxPlayers и до этого онлайна (0 — без верхней рамки)
 * @param weight вес случайного выбора в голосование (по умолчанию {@link #DEFAULT_WEIGHT})
 * @param event слой только на время события (например {@code halloween} — ночная карта на Хеллоуин); null — всегда
 */
public record Layer(
        String id,
        String map,
        String mode,
        String pattern,
        List<String> factions,
        LayerTime time,
        boolean cycle,
        LayerWeather weather,
        int fog,
        Nvg nvg,
        int minPlayers,
        int maxPlayers,
        int weight,
        String event) {

    public static final Pattern ID = Pattern.compile("[a-z0-9_]{1,48}");
    public static final int DEFAULT_WEIGHT = 10;
    public static final int MAX_WEIGHT = 1000;
    /** Ближе туман не бывает: дальше ствола не видно — не бой. */
    public static final int MIN_FOG = 32;

    public static final int MAX_FOG = 512;

    /** У кого ПНВ ночью (Squad: у современных армий — у многих ролей, у ополчения — ни у кого). */
    public enum Nvg {
        /** Ни у кого. */
        NONE,
        /** Лидеры: командир, лидеры отрядов и звеньев. */
        LEADERS,
        /** У всех. */
        ALL;

        public static Nvg parse(String s, Nvg def) {
            if (s == null || s.isBlank()) return def;
            try {
                return valueOf(s.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public Layer {
        factions = factions == null ? List.of() : List.copyOf(factions);
        if (time == null) time = LayerTime.DAY;
        if (weather == null) weather = LayerWeather.CLEAR;
        if (nvg == null) nvg = defaultNvg(time);
        if (weight <= 0) weight = DEFAULT_WEIGHT;
        if (event != null && event.isBlank()) event = null;
        if (pattern != null && pattern.isBlank()) pattern = null;
    }

    /** Слой «по умолчанию»: день, ясно, без рамок. */
    public static Layer basic(String id, String map, String mode) {
        return new Layer(
                id, map, mode, null, List.of(), LayerTime.DAY, false, LayerWeather.CLEAR, 0, null, 0, 0, 0, null);
    }

    /** ПНВ по умолчанию: ночью — у всех (слой может сузить), иначе не нужен. */
    public static Nvg defaultNvg(LayerTime time) {
        return time == LayerTime.NIGHT ? Nvg.ALL : Nvg.NONE;
    }

    public GameModes.Mode gameMode() {
        return GameModes.orAas(mode);
    }

    /** Малый бой (сидинг): «Плацдарм», «Стычка», «Разминка». */
    public boolean small() {
        return GameModes.isSmall(mode);
    }

    public boolean warmup() {
        return GameModes.isWarmup(mode);
    }

    /** Стороны закреплены слоем: голосования за стороны нет. */
    public boolean fixedSides() {
        return factions.size() == 2;
    }

    /** Онлайн лобби в рамках слоя. */
    public boolean fitsOnline(int online) {
        if (minPlayers > 0 && online < minPlayers) return false;
        return maxPlayers <= 0 || online <= maxPlayers;
    }

    /** Нужен ли ПНВ кому-то на этом слое (ночь и ПНВ не выключен). */
    public boolean nvgAvailable() {
        return time.dark() && nvg != Nvg.NONE;
    }

    /**
     * Фонари на стволах ({@link NightLights}): ночью — у всех, и на закате с медленным временем (за матч дойдёт до
     * ночи). Днём кит фонаря не получает — ни луча, ни ИК-лазера.
     */
    public boolean flashlights() {
        return time.dark() || (time == LayerTime.DUSK && cycle);
    }

    /** Дальность тумана с учётом погоды (0 — тумана нет). */
    public int fogDistance() {
        return LayerSky.fogDistance(weather, fog);
    }

    /** Есть ли у слоя «особые условия» (не день и ясно) — для подписи и значка. */
    public boolean special() {
        return time != LayerTime.DAY || weather != LayerWeather.CLEAR || fog > 0;
    }
}
