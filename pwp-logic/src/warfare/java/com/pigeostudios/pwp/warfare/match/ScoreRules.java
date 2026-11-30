package com.pigeostudios.pwp.warfare.match;

/**
 * Очки за вклад в победу команды (этапы 15 и 4 ROADMAP), как «счёт» в табло Squad: не только убийства, а всё, что
 * помогает команде — оживления, захваты, уничтоженная техника, подвоз, лечение, стройка. Тимкилл отнимает очки.
 *
 * <p>ЕДИНСТВЕННАЯ формула очков: табло (Tab), экран итогов, «+XP» и XP за матч ({@link XpRules}) считаются отсюда, по
 * счётчикам матча. Своих чисел очков в трекере и на экранах нет.
 */
public final class ScoreRules {
    public static final int KILL = 10;
    public static final int ASSIST = 5;
    public static final int REVIVE = 15;
    public static final int CAPTURE = 25;
    public static final int VEHICLE_DESTROYED = 30;

    /** За каждые {@link #SUPPLY_UNIT} единиц снабжения, выгруженных в свой ФОБ (полный грузовик 1000 = 20). */
    public static final int SUPPLY = 2;

    public static final int SUPPLY_UNIT = 100;

    /** За каждые {@link #HEAL_UNIT} HP, реально восстановленных раненым союзникам (полоска здоровья — 20 HP). */
    public static final int HEAL = 1;

    public static final int HEAL_UNIT = 10;

    /** За каждые {@link #BUILD_UNIT_TICKS} тиков работы лопатой на постройке, которую достроили (5 с = 1). */
    public static final int BUILD = 1;

    public static final int BUILD_UNIT_TICKS = 100;

    public static final int TEAMKILL = -20;

    // командная игра (фича 1 AAS; когда засчитывать — TeamPlay)
    public static final int FOB_BUILT = 20;
    public static final int RALLY_PLACED = 5;
    public static final int SPAWN_ON = 2;
    public static final int FOB_KILL = 30;
    public static final int RALLY_KILL = 10;
    /** За каждые {@link TeamPlay#DEFEND_SECONDS} секунд защиты своей точки под угрозой. */
    public static final int DEFEND = 5;
    /** За пассажира, высаженного не ближе {@link TeamPlay#TRANSPORT_MIN_BLOCKS} от посадки. */
    public static final int TRANSPORT = 3;
    /** Помощь в уничтожении машины: 40 % от {@link #VEHICLE_DESTROYED}. */
    public static final int VEHICLE_ASSIST = 12;

    private ScoreRules() {}

    /** Вид вклада: свой счётчик, своя строка «+XP · …» ({@link #reasonKey}). */
    public enum Category {
        KILL,
        ASSIST,
        REVIVE,
        CAPTURE,
        VEHICLE,
        SUPPLY,
        HEAL,
        BUILD,
        TEAMKILL,
        FOB_BUILT,
        RALLY_PLACED,
        SPAWN_ON,
        FOB_KILL,
        RALLY_KILL,
        DEFEND,
        TRANSPORT,
        VEHICLE_ASSIST;

        /** Ключ lang причины во всплывающем «+XP». */
        public String reasonKey() {
            return "pwpwarfare.xp.reason." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /**
     * Очки одной категории по накопленному за матч счётчику: штуки (убийства, подъёмы, захваты, техника, тимкиллы),
     * единицы снабжения, HP лечения или тики стройки. Дробные единицы не округляются вверх — копятся до следующей.
     */
    public static int points(Category c, double counter) {
        double n = Math.max(0, counter);
        return switch (c) {
            case KILL -> (int) n * KILL;
            case ASSIST -> (int) n * ASSIST;
            case REVIVE -> (int) n * REVIVE;
            case CAPTURE -> (int) n * CAPTURE;
            case VEHICLE -> (int) n * VEHICLE_DESTROYED;
            case SUPPLY -> (int) (n / SUPPLY_UNIT) * SUPPLY;
            case HEAL -> (int) Math.floor(n / HEAL_UNIT + 1e-9) * HEAL;
            case BUILD -> (int) (n / BUILD_UNIT_TICKS) * BUILD;
            case TEAMKILL -> (int) n * TEAMKILL;
            case FOB_BUILT -> (int) n * FOB_BUILT;
            case RALLY_PLACED -> (int) n * RALLY_PLACED;
            case SPAWN_ON -> (int) n * SPAWN_ON;
            case FOB_KILL -> (int) n * FOB_KILL;
            case RALLY_KILL -> (int) n * RALLY_KILL;
            case DEFEND -> (int) n * DEFEND;
            case TRANSPORT -> (int) n * TRANSPORT;
            case VEHICLE_ASSIST -> (int) n * VEHICLE_ASSIST;
        };
    }

    /** Счётчики командной игры (штуки): ФОБы, ралли, спавны на твоём, разрушенное вражеское, защита, подвоз людей. */
    public record TeamCounts(
            int fobsBuilt,
            int ralliesPlaced,
            int spawnsOn,
            int fobKills,
            int rallyKills,
            int defends,
            int transports,
            int vehicleAssists) {
        public static final TeamCounts NONE = new TeamCounts(0, 0, 0, 0, 0, 0, 0, 0);
    }

    /**
     * Счётчики игрока за матч. {@code kills} — убийства врагов, в том числе техникой; {@code supplies} — засчитанный
     * подвоз (без перекладывания между ФОБами), {@code healing} — HP раненым союзникам, {@code buildTicks} — работа
     * лопатой на достроенных постройках (разобрал свою — снимается).
     */
    public record Counters(
            int kills,
            int assists,
            int revives,
            int captures,
            int vehiclesDestroyed,
            int supplies,
            double healing,
            int buildTicks,
            int teamKills,
            TeamCounts team) {
        public Counters {
            team = team == null ? TeamCounts.NONE : team;
        }

        /** Без командной игры (старые вызовы и тесты). */
        public Counters(
                int kills,
                int assists,
                int revives,
                int captures,
                int vehiclesDestroyed,
                int supplies,
                double healing,
                int buildTicks,
                int teamKills) {
            this(kills, assists, revives, captures, vehiclesDestroyed, supplies, healing, buildTicks, teamKills, null);
        }

        public double get(Category c) {
            return switch (c) {
                case KILL -> kills;
                case ASSIST -> assists;
                case REVIVE -> revives;
                case CAPTURE -> captures;
                case VEHICLE -> vehiclesDestroyed;
                case SUPPLY -> supplies;
                case HEAL -> healing;
                case BUILD -> buildTicks;
                case TEAMKILL -> teamKills;
                case FOB_BUILT -> team.fobsBuilt();
                case RALLY_PLACED -> team.ralliesPlaced();
                case SPAWN_ON -> team.spawnsOn();
                case FOB_KILL -> team.fobKills();
                case RALLY_KILL -> team.rallyKills();
                case DEFEND -> team.defends();
                case TRANSPORT -> team.transports();
                case VEHICLE_ASSIST -> team.vehicleAssists();
            };
        }
    }

    /** Очки игрока (табло, итоги, база XP за матч); тимкиллы не уводят счёт в минус. */
    public static int score(Counters c) {
        int s = 0;
        for (Category cat : Category.values()) s += points(cat, c.get(cat));
        return Math.max(0, s);
    }
}
