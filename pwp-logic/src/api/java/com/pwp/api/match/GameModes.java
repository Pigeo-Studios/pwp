package com.pwp.api.match;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * Единый реестр игровых режимов (этап 7 ROADMAP): лобби (голосование), матч (правила захвата, техника), админка.
 * Новый режим — запись здесь, а не новые ветки {@code "invasion".equals(...)} по коду. Различия режимов — данные
 * {@link Mode}; особые правила Invasion (блокировка точек, бонус атакующим) остаются в матче.
 *
 * <ul>
 *   <li>{@code aas} — Advance and Secure: точки по цепочке приоритетов;
 *   <li>{@code invasion} — защитник держит все точки, атакующий берёт по цепочке;
 *   <li>{@code skirmish} — «Стычка»: малый режим, любая точка в любом порядке. В голосовании лобби не
 *       предлагается (30.11.2026: малый онлайн играет «Плацдарм»), режим остаётся для админки и старых карт.
 *   <li>{@code raas} — Random AAS: как AAS, но цепочка точек каждый матч новая (по одной точке из каждого «слоя»
 *       между мейнами, см. {@code RaasChain}); одна карта — разные бои.
 *   <li>{@code micro} — «Плацдарм» (id прежний — {@code micro}, его хранят map_config и БД): до
 *       {@link #MICRO_MAX_PLAYERS} игроков (5 на 5 … 10 на 10), любые точки, четверть тикетов, техника — площадки
 *       своего участка; карта объявляет {@code modes.micro} и может задать свой малый набор точек ({@code pattern}).
 *   <li>{@code warmup} — «Разминка» при 1–5 игроках ({@link Seeding#WARMUP_BELOW}): одна точка, без тикетов,
 *       быстрый респаун, без AFK-кика, немного лёгкой техники (площадки участка {@code modes.warmup}). В голосовании нет — её выбирает сидинг, если карта объявила
 *       {@code modes.warmup}; с {@link Seeding#WARMUP_BELOW} игроков матч кончается и лобби запускает обычный.
 *   <li>{@code training} — «Стрельбище»: тренировка без счёта — тикеты не тратятся, лимиты ролей сняты, быстрый
 *       респаун. Только если карта объявила {@code modes.training}.
 * </ul>
 *
 * <p>Техника есть во всех режимах; в «Разминке» — пара лёгких машин на команду (площадки её участка, решение
 * владельца 30.11.2026). «Малый» режим ({@link
 * Mode#small}) — про размер боя (короткое ожидание, ближе ралли и ФОБы, меньше тикетов, лёгкая дивизия), а не про
 * технику; ФОБ без грузовика — только если у команды нет логистики ({@code SmallModeRules.fobNeedsLogistics}).
 */
public final class GameModes {

    /** Порядок захвата точек. */
    public enum Order {
        /** Цепочка AAS: точку с приоритетом N можно брать, только владея точкой N−1 своей нумерации. */
        CHAIN,
        /** Invasion: цепочка для атакующего, защитник нейтральные не берёт. */
        DEFEND,
        /** Любая точка в любой момент. */
        FREE
    }

    /**
     * Режим. {@code displayName}/{@code description} — подписи лобби (рус.; клиент берёт перевод
     * {@code pwp_core.mode.<id>}); {@code vehicles} — площадки техники выставляются; {@code optIn} — предлагать в
     * голосовании, только если карта объявила режим; {@code small} — малый бой (короткое ожидание, ближе ралли/ФОБы,
     * меньше тикетов, лёгкая дивизия, в сидинге).
     */
    public record Mode(
            String id,
            String displayName,
            String description,
            Order order,
            boolean vehicles,
            boolean optIn,
            boolean small) {}

    public static final Mode AAS = new Mode(
            "aas",
            "Advance and Secure",
            "Захватывайте точки по очереди. Команда без точек теряет тикеты.",
            Order.CHAIN,
            true,
            false,
            false);
    public static final Mode INVASION = new Mode(
            "invasion",
            "INVASION",
            "Одни держат все точки, другие штурмуют их по очереди. Взятая точка остаётся за штурмующими.",
            Order.DEFEND,
            true,
            false,
            false);
    public static final Mode SKIRMISH = new Mode(
            "skirmish",
            "СТЫЧКА",
            "Малый бой: любые точки в любом порядке. Держите больше точек — враг теряет тикеты.",
            Order.FREE,
            true,
            true,
            true);

    public static final Mode RAAS = new Mode(
            "raas",
            "RAAS",
            "Захватывайте точки по очереди; порядок точек каждый матч новый.",
            Order.CHAIN,
            true,
            false,
            false);
    public static final Mode TRAINING = new Mode(
            "training",
            "СТРЕЛЬБИЩЕ",
            "Тренировка: любые роли и техника без лимитов, тикеты не тратятся, быстрый респаун.",
            Order.FREE,
            true,
            true,
            false);

    /** «Плацдарм» — id {@code micro} не меняется (map_config {@code modes.micro}, БД, лобби). */
    public static final Mode MICRO = new Mode(
            "micro",
            "ПЛАЦДАРМ",
            "Малый бой за 4 точки: держите больше точек — враг теряет тикеты.",
            Order.FREE,
            true,
            true,
            true);

    public static final Mode WARMUP = new Mode(
            "warmup",
            "РАЗМИНКА",
            "Пока игроков мало: одна точка, тикеты не тратятся, быстрый респаун. С 6 игроков — настоящий бой.",
            Order.FREE,
            true,
            true,
            true);

    private static final List<Mode> ALL = List.of(AAS, INVASION, SKIRMISH, RAAS, TRAINING, MICRO, WARMUP);

    /** Режимы, которые лобби не выносит на голосование: «Стычка» (заменена «Плацдармом»), «Разминку» выбирает сидинг. */
    private static final List<Mode> NOT_VOTED = List.of(SKIRMISH, WARMUP);

    /** Режим выносится на голосование (слои с «Стычкой»/«Разминкой» — только сидинг или админ). */
    public static boolean inVote(String id) {
        Mode m = byId(id);
        return m != null && !NOT_VOTED.contains(m);
    }

    /** Лимит игроков матча «Плацдарм» (обе команды вместе). */
    public static final int MICRO_MAX_PLAYERS = 20;

    /** «Плацдарм» (id {@code micro}): малый матч с лимитом игроков. */
    public static boolean isMicro(String id) {
        return MICRO.id().equalsIgnoreCase(id == null ? "" : id.trim());
    }

    /** Лимит игроков матча: у «Плацдарма» — не больше {@link #MICRO_MAX_PLAYERS}, остальные — как в карте. */
    public static int playerCap(String modeId, int mapMaxPlayers) {
        if (!isMicro(modeId)) return mapMaxPlayers;
        return mapMaxPlayers <= 0 ? MICRO_MAX_PLAYERS : Math.min(mapMaxPlayers, MICRO_MAX_PLAYERS);
    }

    /** Тренировка: без счёта и лимитов ролей. */
    public static boolean isTraining(String id) {
        return TRAINING.id().equalsIgnoreCase(id == null ? "" : id.trim());
    }

    /** RAAS: цепочка точек случайная на матч. */
    public static boolean isRaas(String id) {
        return RAAS.id().equalsIgnoreCase(id == null ? "" : id.trim());
    }

    /** Респаун в тренировке, секунд. */
    public static final int TRAINING_RESPAWN_SECONDS = 3;

    /** Разминка: одна точка, без тикетов и AFK-кика. */
    public static boolean isWarmup(String id) {
        return WARMUP.id().equalsIgnoreCase(id == null ? "" : id.trim());
    }

    /** Респаун в разминке, секунд. */
    public static final int WARMUP_RESPAWN_SECONDS = 5;

    /** Тикеты в режимах без счёта (стрельбище, разминка) — не кончаются. */
    public static final int UNLIMITED_TICKETS = 9999;

    /** Режим без счёта: тикеты не тратятся, бой не кончается по тикетам (стрельбище, разминка). */
    public static boolean isUnscored(String id) {
        return isTraining(id) || isWarmup(id);
    }

    /**
     * Малый режим («Плацдарм», «Стычка», «Разминка»): короткое ожидание, ближе ралли и ФОБы, меньше тикетов, лёгкая
     * дивизия. Технику не отключает — это {@link Mode#vehicles()}.
     */
    public static boolean isSmall(String id) {
        return orAas(id).small();
    }

    /** Площадки техники выставляются (все режимы; где их нет — режим без площадок в своей раскладке). */
    public static boolean hasVehicles(String id) {
        return orAas(id).vehicles();
    }

    /**
     * Имя значка режима — файлы {@code pwp_core_client:textures/gui/modes/<имя>_32.png} и {@code _64.png}
     * ({@code tools/generate_mode_icons.py}); неизвестный режим — значок AAS.
     */
    public static String icon(String idOrName) {
        Mode m = byIdOrName(idOrName);
        return (m == null ? AAS : m).id();
    }

    private GameModes() {}

    public static List<Mode> all() {
        return ALL;
    }

    /** Режим по id (регистр не важен); неизвестный — null. */
    public static Mode byId(String id) {
        if (id == null) return null;
        String k = id.trim().toLowerCase(Locale.ROOT);
        for (Mode m : ALL) if (m.id().equals(k)) return m;
        return null;
    }

    /**
     * Режим по id или по английскому имени ({@code "Advance and Secure"}, «INVASION») — так подпись режима приходит из
     * лобби/match_status; неизвестный — null. Клиент по id берёт перевод {@code pwp_core.mode.<id>}.
     */
    public static Mode byIdOrName(String s) {
        Mode m = byId(s);
        if (m != null || s == null) return m;
        String k = s.trim();
        for (Mode x : ALL) if (x.displayName().equalsIgnoreCase(k)) return x;
        return null;
    }

    /** Карта объявила режим в {@code map_config.modes} (регистр не важен). */
    public static boolean declared(Collection<String> mapModes, Mode mode) {
        if (mapModes == null || mode == null) return false;
        for (String s : mapModes) if (mode.id().equalsIgnoreCase(s)) return true;
        return false;
    }

    /** Режим по id; неизвестный/пустой — AAS (как прежнее поведение по умолчанию). */
    public static Mode orAas(String id) {
        Mode m = byId(id);
        return m == null ? AAS : m;
    }

    /** Минимум тикетов малого режима. */
    public static final int SMALL_MODE_MIN_TICKETS = 100;

    /**
     * Тикеты режима по умолчанию из тикетов карты (этап 7b): у малого режима бой короче — «Стычка» половина тикетов
     * карты, «Плацдарм» четверть (не меньше {@link #SMALL_MODE_MIN_TICKETS}); AAS/Invasion — как в карте.
     */
    public static int ticketsFor(String modeId, int mapTickets) {
        Mode m = orAas(modeId);
        if (!m.small()) return mapTickets;
        if (m == MICRO) return Math.max(SMALL_MODE_MIN_TICKETS, mapTickets / 4);
        return Math.max(SMALL_MODE_MIN_TICKETS, mapTickets / 2);
    }

    /**
     * Режимы голосования для карты: все не-optIn + optIn, объявленные картой ({@code map_config.modes}); «Стычки» и
     * «Разминки» в голосовании нет ({@link #NOT_VOTED}).
     */
    public static List<Mode> votable(Collection<String> mapModes) {
        List<Mode> out = new ArrayList<>();
        for (Mode m : ALL) {
            if (NOT_VOTED.contains(m)) continue;
            if (!m.optIn()) {
                out.add(m);
                continue;
            }
            if (mapModes == null) continue;
            for (String s : mapModes) {
                if (m.id().equalsIgnoreCase(s)) {
                    out.add(m);
                    break;
                }
            }
        }
        return out;
    }

    /** Состояние точки для правила захвата. */
    public record PointState(int bluePriority, int redPriority, String owner, boolean invLocked) {
        int priority(String team) {
            return "BLUE".equals(team) ? bluePriority : redPriority;
        }
    }

    /**
     * Может ли {@code team} захватывать {@code target} (прежняя логика GameLogicEvents.canCapture для AAS/Invasion
     * + порядок FREE). {@code defender} — защитник Invasion.
     */
    public static boolean canCapture(
            Mode mode, PointState target, String team, Collection<PointState> all, String defender) {
        if (mode.order() == Order.FREE) return true;
        if (mode.order() == Order.DEFEND) {
            // взятую атакующим точку прежний владелец не отбивает; нейтральные защитник не берёт
            if (target.invLocked() && !team.equals(target.owner())) return false;
            if ("NEUTRAL".equals(target.owner()) && team.equals(defender)) return false;
        }
        int current = target.priority(team);
        if (current <= 1) return true;
        int required = current - 1;
        for (PointState p : all) {
            if (p.priority(team) == required && team.equals(p.owner())) return true;
        }
        return false;
    }
}
