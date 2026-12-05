package com.pigeostudios.pwp.warfare.vehicles;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Гайд по технике (docs/VEHICLE_GUIDE.md): что показать новичку о машине — в карточке HUD при посадке и в справочнике
 * «Техника». Текст не пишется на каждую машину: категория пула → {@link Kind вид}, а по виду, месту игрока, киту и
 * режиму — список строк ({@link Line}: ключ lang {@code gui.pwpwarfare.vguide.*} и клавиши к нему). Клиент только
 * переводит ключи и подставляет имена клавиш ({@code KeyNames.of}).
 *
 * <p>Показ: первые {@link #FULL_SHOWS} посадок каждого вида — полная карточка, дальше — свёрнутая (заголовок и «твоё
 * место»). Счётчик хранит клиент.
 */
public final class VehicleGuide {
    private VehicleGuide() {}

    /** Сколько посадок одного вида показывать полную карточку. */
    public static final int FULL_SHOWS = 3;
    /** Сколько секунд висит полная карточка после посадки. */
    public static final int FULL_SECONDS = 14;
    /** Сколько секунд висит свёрнутая. */
    public static final int COMPACT_SECONDS = 5;

    /** Вид машины — то, что новичку важно знать (а не точная категория пула). */
    public enum Kind {
        TRANSPORT,
        SUPPLY,
        LIGHT,
        APC,
        IFV,
        TANK,
        AA,
        HELI_TRANSPORT,
        HELI_ATTACK,
        JET;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public boolean air() {
            return this == HELI_TRANSPORT || this == HELI_ATTACK || this == JET;
        }

        /** Есть оружие у экипажа (места наводчика) — по виду: транспорт, логистика и транспортный вертолёт — без. */
        public boolean armed() {
            return this != TRANSPORT && this != SUPPLY && this != HELI_TRANSPORT;
        }

        /** Колёсная/гусеничная/воздушная группа для личного рекорда трассы (танк не соревнуется с УАЗом). */
        public String raceClass() {
            if (air()) return "air";
            return switch (this) {
                case TANK, IFV, AA -> "tracked";
                default -> "wheeled";
            };
        }
    }

    /** Кто водит: любой боец / Механик (броня) / Пилот (авиация). */
    public enum Crew {
        ANY,
        CREWMAN,
        PILOT
    }

    /** Клавиша, имя которой подставляется в строку (по порядку аргументов {@code %s}). */
    public enum KeyRef {
        /** Меню техники PWP (J). */
        VEHICLE_MENU,
        /** SBW «Сменить место». */
        CHANGE_SEAT,
        /** FCP «Мотор» (удерживать). */
        ENGINE,
        /** Выйти из машины (Shift). */
        DISMOUNT
    }

    /** Строка карточки: ключ lang и клавиши-аргументы. {@code warn} — красная (не тот кит). */
    public record Line(String key, List<KeyRef> keys, boolean warn) {
        static Line of(String suffix, KeyRef... keys) {
            return new Line("gui.pwpwarfare.vguide." + suffix, List.of(keys), false);
        }

        Line asWarn() {
            return new Line(key, keys, true);
        }
    }

    /** Вид по категории пула ({@link VehicleCategory}); пусто/неизвестное — лёгкая машина. */
    public static Kind kindOf(String category) {
        String c = category == null ? "" : category.trim().toUpperCase(Locale.ROOT);
        return switch (c) {
            case "TRANSPORT" -> Kind.TRANSPORT;
            case "SUPPLY" -> Kind.SUPPLY;
            case "APC" -> Kind.APC;
            case "IFV" -> Kind.IFV;
            case "TANK" -> Kind.TANK;
            case "AA" -> Kind.AA;
            case "HELI_TRANSPORT" -> Kind.HELI_TRANSPORT;
            case "HELI_ATTACK" -> Kind.HELI_ATTACK;
            case "CAS_FIGHTER" -> Kind.JET;
            default -> Kind.LIGHT;
        };
    }

    /**
     * Кто водит. Источник правды — {@link CrewRules} по типу маркера машины ({@code legacyType}: TANK, APC,
     * HELICOPTER…); без типа — по виду (броня — Механик, авиация — Пилот), как в справочнике.
     */
    public static Crew crewOf(Kind kind, String legacyType) {
        if (legacyType != null && !legacyType.isBlank()) {
            if (!CrewRules.isSpecialist(legacyType)) return Crew.ANY;
            return CrewRules.hasCorrectKit(legacyType, "Pilot") ? Crew.PILOT : Crew.CREWMAN;
        }
        if (kind.air()) return Crew.PILOT;
        return switch (kind) {
            case APC, IFV, TANK, AA -> Crew.CREWMAN;
            default -> Crew.ANY;
        };
    }

    /**
     * Контекст карточки.
     *
     * @param category категория пула машины
     * @param legacyType тип маркера (для {@link CrewRules}); может быть пустым
     * @param seat место игрока, 0 — водитель; -1 — не в машине (справочник)
     * @param kitOk кит подходит к машине (для водителя)
     * @param training режим «Стрельбище» (быстрый ремонт в меню J)
     */
    public record Context(String category, String legacyType, int seat, boolean kitOk, boolean training) {}

    /** Полная карточка: что это, кто нужен, твоё место, ремонт и БК, если подбили, (стрельбище). */
    public static List<Line> full(Context c) {
        Kind kind = kindOf(c.category());
        Crew crew = crewOf(kind, c.legacyType());
        List<Line> out = new ArrayList<>();
        out.add(what(kind));
        out.add(crewLine(crew, c));
        Line seat = seatLine(kind, c.seat());
        if (seat != null) out.add(seat);
        out.add(repair(kind));
        out.add(Line.of("damage", KeyRef.DISMOUNT));
        if (c.training()) out.add(Line.of("range", KeyRef.VEHICLE_MENU));
        return out;
    }

    /** Свёрнутая карточка: только «твоё место» и — если кит не тот — красная строка, что нужно. */
    public static List<Line> compact(Context c) {
        Kind kind = kindOf(c.category());
        Crew crew = crewOf(kind, c.legacyType());
        List<Line> out = new ArrayList<>();
        Line seat = seatLine(kind, c.seat());
        if (seat != null) out.add(seat);
        if (crew != Crew.ANY && c.seat() == 0 && !c.kitOk()) out.add(crewLine(crew, c));
        return out;
    }

    /** Строки справочника (без места игрока): что это, кто водит, ремонт. */
    public static List<Line> reference(String category, String legacyType) {
        Kind kind = kindOf(category);
        Crew crew = crewOf(kind, legacyType);
        return List.of(what(kind), Line.of("crew." + crew.name().toLowerCase(Locale.ROOT)), repair(kind));
    }

    /** Полная карточка, если вид показан меньше {@link #FULL_SHOWS} раз. */
    public static boolean showFull(int shownBefore) {
        return shownBefore < FULL_SHOWS;
    }

    /** Сколько секунд держать карточку. */
    public static int seconds(boolean full) {
        return full ? FULL_SECONDS : COMPACT_SECONDS;
    }

    /**
     * Строк на странице. Левая колонка HUD вмещает заголовок и 2–3 плашки (остальное стек прячет, проверка на стенде
     * 05.12) — длинная карточка листается страницами.
     */
    public static final int PER_PAGE = 2;
    /** Секунд на страницу. */
    public static final int PAGE_SECONDS = 5;

    /** Сколько секунд держать карточку из {@code lines} строк: каждая страница — не меньше {@link #PAGE_SECONDS}. */
    public static int seconds(boolean full, List<Line> lines) {
        return Math.max(seconds(full), pages(lines) * PAGE_SECONDS);
    }

    /** Страниц у карточки: красные строки висят на каждой, остальные — по {@link #PER_PAGE} минус красные. */
    public static int pages(List<Line> lines) {
        int warn = 0;
        for (Line l : lines) if (l.warn()) warn++;
        int rest = lines.size() - warn;
        int per = Math.max(1, PER_PAGE - warn);
        return Math.max(1, (rest + per - 1) / per);
    }

    /**
     * Строки страницы, которая видна через {@code elapsedTicks} после показа: сначала красные (не листаются), затем
     * очередные обычные; после последней страницы — снова первая.
     */
    public static List<Line> page(List<Line> lines, long elapsedTicks) {
        List<Line> warn = new ArrayList<>();
        List<Line> rest = new ArrayList<>();
        for (Line l : lines) (l.warn() ? warn : rest).add(l);
        int per = Math.max(1, PER_PAGE - warn.size());
        int n = pages(lines);
        int p = (int) (Math.max(0, elapsedTicks) / (PAGE_SECONDS * 20L) % n);
        List<Line> out = new ArrayList<>(warn);
        out.addAll(rest.subList(Math.min(rest.size(), p * per), Math.min(rest.size(), p * per + per)));
        return out;
    }

    static Line what(Kind kind) {
        return Line.of("what." + kind.id());
    }

    static Line crewLine(Crew crew, Context c) {
        String id = crew.name().toLowerCase(Locale.ROOT);
        // водитель без нужного кита — красная строка с выходом: J → «Роли»
        if (crew != Crew.ANY && c.seat() == 0 && !c.kitOk())
            return Line.of("crew." + id + ".missing", KeyRef.VEHICLE_MENU).asWarn();
        return Line.of("crew." + id);
    }

    static Line seatLine(Kind kind, int seat) {
        if (seat < 0) return null;
        if (seat == 0) return Line.of(kind.air() ? "seat.pilot" : "seat.driver", KeyRef.ENGINE, KeyRef.VEHICLE_MENU);
        return Line.of(kind.armed() ? "seat.gunner" : "seat.passenger", KeyRef.CHANGE_SEAT);
    }

    static Line repair(Kind kind) {
        if (kind == Kind.SUPPLY) return Line.of("repair.supply", KeyRef.VEHICLE_MENU);
        if (kind.air()) return Line.of("repair.air");
        return Line.of("repair.ground");
    }
}
