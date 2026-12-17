package com.pigeostudios.pwp.warfare.duel;

/**
 * Дуэли 1 на 1 в лобби (комнатки — {@code LobbyRange}, сервер — {@code DuelService}): числа и настройки. Значения — как
 * принято на дуэльных плагинах Rust и Minecraft (исследование — {@code docs/LOBBY_DUELS.md}): вызов живёт 30 с (NDuels),
 * отсчёт перед раундом 3 с (UltimateDuels), серия до 1/2/3 побед (Bo1/Bo3/Bo5), ушёл с сервера посреди дуэли — поражение
 * и минута без новых дуэлей (Duelist), ставок нет, снаряжение — только киты комнаты (свой инвентарь не берётся).
 *
 * <p>Время — тики сервера ({@code GameClock.serverTicks}): лобби = процесс, дуэли в память.
 */
public final class DuelRules {
    private DuelRules() {}

    public static final long SECOND = 20L;
    /** Вызов ждёт ответа столько. */
    public static final long REQUEST_TICKS = 30 * SECOND;
    /** Между любыми двумя вызовами одного игрока (от спама кнопкой). */
    public static final long CHALLENGE_GAP_TICKS = 3 * SECOND;
    /** Тот же адресат после отказа или истёкшего вызова — не раньше чем через столько. */
    public static final long SAME_TARGET_TICKS = 20 * SECOND;
    /** Ушёл с сервера посреди дуэли — столько без новых дуэлей. */
    public static final long QUIT_BLOCK_TICKS = 60 * SECOND;
    /** Отсчёт перед каждым раундом: стоят на местах, урона нет. */
    public static final long COUNTDOWN_TICKS = 3 * SECOND;
    /** Пауза после раунда: итог раунда на экране, урона нет. */
    public static final long ROUND_END_TICKS = 3 * SECOND;
    /** Итог дуэли на экране, потом — в хаб. */
    public static final long RESULT_TICKS = 5 * SECOND;
    /** Реванш тому же сопернику с теми же настройками — кнопка живёт столько после конца. */
    public static final long REMATCH_TICKS = 60 * SECOND;
    /** Ничьих раундов сверх серии, после которых дуэль кончается по счёту. */
    public static final int MAX_DRAWS = 2;
    /** Раунд по времени: разница здоровья меньше этой доли — ничья. */
    public static final double HP_TIE = 0.05;

    /** До скольких побед: Bo1, Bo3, Bo5. */
    public static final int[] WINS = {1, 2, 3};
    /** Время раунда, с. */
    public static final int[] ROUND_SECONDS = {60, 120, 180};

    public static final int DEFAULT_WINS = 2;
    public static final int DEFAULT_ROUND_SECONDS = 120;

    /** Ключи lang отказов. */
    public static final String K = "pwpwarfare.duel.deny.";

    /** Сколько комнат может быть разом: у каждой свой слот-арена ({@code LobbyRange.DUEL_SLOTS}). */
    public static final int MAX_ROOMS = 16;
    /** Длина имени комнаты. */
    public static final int NAME_MAX = 24;

    /**
     * Настройки комнаты — их задаёт тот, кто её создал (хозяин, как на UKN): имя (пусто — «Комната ника»), дизайн арены
     * ({@link DuelDesign}; {@code seed} — зерно «Случайной»), кит стороны A (хозяин) и кит стороны B (соперник) —
     * одинаковые или разные, до скольких побед,
     * сколько секунд раунд, открытая (войти может любой) или только по приглашению.
     */
    public record Settings(
            String name,
            DuelDesign design,
            long seed,
            String factionA,
            String kitA,
            String factionB,
            String kitB,
            int wins,
            int roundSeconds,
            boolean open) {
        public Settings {
            name = cleanName(name);
            design = design == null ? DuelDesign.WAREHOUSE : design;
            factionA = trim(factionA);
            kitA = trim(kitA);
            factionB = trim(factionB);
            kitB = trim(kitB);
        }

        /** Из чисел меню: недопустимые — к ближайшим разрешённым (киты проверяет сервер по своим китам). */
        public static Settings of(
                String name,
                DuelDesign design,
                long seed,
                String factionA,
                String kitA,
                String factionB,
                String kitB,
                int wins,
                int roundSeconds,
                boolean open) {
            return new Settings(
                    name,
                    design,
                    seed,
                    factionA,
                    kitA,
                    factionB,
                    kitB,
                    nearest(WINS, wins),
                    nearest(ROUND_SECONDS, roundSeconds),
                    open);
        }

        /** Одинаковый кит обеим сторонам. */
        public static Settings same(String faction, String kit, int wins, int roundSeconds) {
            return of("", DuelDesign.WAREHOUSE, 0L, faction, kit, faction, kit, wins, roundSeconds, true);
        }

        /** Оба кита заданы. */
        public boolean hasKits() {
            return !factionA.isEmpty() && !kitA.isEmpty() && !factionB.isEmpty() && !kitB.isEmpty();
        }

        /** У сторон одинаковое снаряжение. */
        public boolean sameKits() {
            return factionA.equals(factionB) && kitA.equals(kitB);
        }

        /** Кит стороны {@code side} (0 — A, хозяин; 1 — B, соперник): {фракция, роль}. */
        public String[] kit(int side) {
            return side == 0 ? new String[] {factionA, kitA} : new String[] {factionB, kitB};
        }

        /** Сколько раундов самое большее: серия до {@code wins} побед и {@link #MAX_DRAWS} ничьих сверху. */
        public int maxRounds() {
            return 2 * wins - 1 + MAX_DRAWS;
        }

        public long roundTicks() {
            return roundSeconds * SECOND;
        }
    }

    /** Имя: без управляющих символов и §-кодов, пробелы сжаты, не длиннее {@link #NAME_MAX}. */
    static String cleanName(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\u00a7') {
                i++; // §-код вместе с буквой цвета
                continue;
            }
            if (Character.isISOControl(c) && !Character.isWhitespace(c)) continue;
            if (Character.isWhitespace(c)) {
                if (b.length() > 0 && b.charAt(b.length() - 1) != ' ') b.append(' ');
                continue;
            }
            b.append(c);
        }
        String out = b.toString().trim();
        return out.length() > NAME_MAX ? out.substring(0, NAME_MAX).trim() : out;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    static int nearest(int[] allowed, int v) {
        int best = allowed[0];
        for (int a : allowed) if (Math.abs(a - v) < Math.abs(best - v)) best = a;
        return best;
    }

    /** Секунд до {@code until} (вверх), 0 — уже. */
    public static int secondsLeft(long until, long now) {
        long t = until - now;
        return t <= 0 ? 0 : (int) ((t + SECOND - 1) / SECOND);
    }
}
