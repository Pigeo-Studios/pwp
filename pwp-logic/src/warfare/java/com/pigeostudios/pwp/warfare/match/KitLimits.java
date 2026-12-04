package com.pigeostudios.pwp.warfare.match;

import com.pwp.api.match.GameModes;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Чистые правила доступности роли (кита) — без Forge, покрыты тестами. ЕДИНСТВЕННЫЙ путь проверки:
 * меню деплоя, выбор кита и применение кита при спавне (PendingKit и CurrentKit) вызывают
 * {@link #unavailableReason}; счётчики собирает {@code KitAccess} (pwp-warfare) через
 * {@link #occupancy}/{@link #fireSupportInSquad}.
 *
 * <p>«Занятая» роль: у другого игрока команды она CurrentKit ИЛИ PendingKit. Поэтому лимит
 * никогда не превышается: из двух игроков, ожидающих одну роль с последним местом, её получит
 * не больше одного.
 */
public final class KitLimits {
    /** Сервер не даёт больше 3 ролей категории FIRE_SUPPORT в отряде (меню деплоя + спавн). */
    public static final int MAX_FIRE_SUPPORT_PER_SQUAD = 3;

    public static final String FIRE_SUPPORT = "FIRE_SUPPORT";

    /** Кит «без роли» доступен всегда, лимиты к нему не применяются. */
    public static final String UNASSIGNED = "Unassigned";

    private KitLimits() {}

    /**
     * Лимит стандартной роли (как в Squad v8+): на команду (&lt;0 — без лимита), на отряд (&lt;=0 — без лимита),
     * минимум игроков в отряде, только лидер.
     */
    public record Rule(int perTeam, int perSquad, int minSquad, boolean leaderOnly) {}

    /**
     * Лимиты стандартных ролей PWP по имени кита — единственный источник чисел: шаблоны {@code content/roles}
     * повторяют их (тест {@code KitLimitsTest} сверяет), а сервер берёт отсюда, даже если кит в core правили руками.
     * Свои киты (не из таблицы) живут по своим полям.
     */
    public static final Map<String, Rule> SQUAD_RULES = Map.ofEntries(
            Map.entry("Rifleman", new Rule(-1, -1, 0, false)),
            Map.entry("Medic", new Rule(-1, 2, 0, false)),
            Map.entry("Officer", new Rule(-1, 1, 0, true)),
            Map.entry("Assault", new Rule(6, 1, 0, false)),
            Map.entry("Grenadier", new Rule(-1, 1, 4, false)),
            Map.entry("LMG", new Rule(-1, 1, 4, false)),
            // LAT — от 2 бойцов (Squad: от 4): на бете 4–10 в команде отряды по 2–3, без ПТ техника неуязвима
            Map.entry("LAT", new Rule(-1, 1, 2, false)),
            Map.entry("Sapper", new Rule(-1, 1, 4, false)),
            Map.entry("HMG", new Rule(2, 1, 4, false)),
            Map.entry("HAT", new Rule(2, 1, 6, false)),
            Map.entry("Marksman", new Rule(-1, 1, 6, false)),
            Map.entry("Sniper", new Rule(1, 1, 6, false)),
            Map.entry("Scout", new Rule(4, 1, 0, false)),
            Map.entry("Anti_air", new Rule(2, 1, 4, false)),
            Map.entry("Drone Operator", new Rule(2, 1, 4, false)),
            Map.entry("Mechanic", new Rule(4, 1, 0, false)),
            Map.entry("Mechanic Officer", new Rule(3, 1, 0, true)),
            Map.entry("Pilot", new Rule(3, 1, 0, false)),
            Map.entry("Pilot Officer", new Rule(3, 1, 0, true)));

    /** Лимит роли: из {@link #SQUAD_RULES} для стандартной, иначе — поля самого кита. */
    public static Rule ruleOf(
            String kitName, int maxPerTeam, int maxPerSquad, int minSquadPlayers, boolean leaderOnly) {
        Rule r = kitName == null ? null : SQUAD_RULES.get(kitName);
        if (r == null) return new Rule(maxPerTeam, maxPerSquad, minSquadPlayers, leaderOnly);
        // кит выключен (maxPerTeam = 0) — выключен и у стандартной роли: меню его прячет, сервер не выдаёт
        return maxPerTeam == 0 ? new Rule(0, r.perSquad(), r.minSquad(), r.leaderOnly()) : r;
    }

    /**
     * Минимум игроков в отряде для роли в режиме матча. «Разминка» идёт при 1–5 игроках на сервере — отряд из 4–6
     * там не собрать, и половина ролей была бы закрыта навсегда: требования нет. Лимиты на команду и на отряд,
     * «только лидер» и огневая поддержка остаются.
     */
    public static int minSquadFor(String mode, int minSquad) {
        return GameModes.isWarmup(mode) ? 0 : minSquad;
    }

    /**
     * Входные данные проверки.
     *
     * @param kitName имя кита ({@link #UNASSIGNED} — доступен всегда)
     * @param maxPerTeam лимит на команду (0 — роль выключена, &lt;0 — без лимита)
     * @param maxPerSquad лимит на отряд (&lt;=0 — без лимита)
     * @param minSquadPlayers минимум игроков в отряде (&lt;=0 — не нужно)
     * @param leaderOnly роль только для лидера отряда
     * @param isLeader игрок — лидер отряда
     * @param teamCount сколько ДРУГИХ игроков команды уже заняли роль ({@link #occupancy})
     * @param squadCount сколько ДРУГИХ игроков отряда уже заняли роль
     * @param squadSize размер отряда игрока, -1 — не в отряде
     * @param fireSupportInSquad ролей FIRE_SUPPORT у других участников отряда
     * @param leaderKitRequired лидер отряда берёт только роль лидера (как в Squad: лидер — только кит лидера);
     *     сервер ставит true, если у команды есть роль лидера и включено {@code requireOfficerForSL}
     */
    public record Input(
            String kitName,
            int maxPerTeam,
            int maxPerSquad,
            int minSquadPlayers,
            String category,
            boolean leaderOnly,
            boolean isLeader,
            int teamCount,
            int squadCount,
            int squadSize,
            int fireSupportInSquad,
            boolean leaderKitRequired) {
        /** Без правила «лидер — только кит лидера» (прежняя сигнатура). */
        public Input(
                String kitName,
                int maxPerTeam,
                int maxPerSquad,
                int minSquadPlayers,
                String category,
                boolean leaderOnly,
                boolean isLeader,
                int teamCount,
                int squadCount,
                int squadSize,
                int fireSupportInSquad) {
            this(
                    kitName,
                    maxPerTeam,
                    maxPerSquad,
                    minSquadPlayers,
                    category,
                    leaderOnly,
                    isLeader,
                    teamCount,
                    squadCount,
                    squadSize,
                    fireSupportInSquad,
                    false);
        }
    }

    /** null — роль доступна, иначе причина по-английски (лог, тесты; игроку — {@link #reasonOf} + lang). */
    public static String unavailableReason(Input in) {
        Reason r = reasonOf(in);
        return r == null ? null : r.english();
    }

    /**
     * Причина недоступности с lang-ключом и аргументами — для показа игроку на его языке.
     * Ключи: {@code pwpwarfare.kit.reason.<code>} (en/ru/uk в pwp-warfare).
     */
    public record Reason(String code, int... args) {
        public static final String KEY_PREFIX = "pwpwarfare.kit.reason.";
        /** Разделитель полей в строке для сети/меню: {@code key|arg|arg}. */
        public static final char SEP = '|';

        public String key() {
            return KEY_PREFIX + code;
        }

        public String english() {
            return switch (code) {
                case "leader_only" -> "Squad Leader only";
                case "leader_kit" -> "Squad Leader takes the leader kit";
                case "disabled" -> "Role Disabled";
                case "team_full" -> "Team Full (" + args[0] + "/" + args[1] + ")";
                case "squad_full" -> "Squad Full (" + args[0] + "/" + args[1] + ")";
                case "need_squad" -> "Need " + args[0] + " players in Squad";
                case "fire_support" -> "Max " + args[0] + " Fire Support per Squad";
                default -> code;
            };
        }

        /** Строка {@code key|a|b} — уходит клиенту вместо готового текста. */
        public String encoded() {
            StringBuilder b = new StringBuilder(key());
            for (int a : args) b.append(SEP).append(a);
            return b.toString();
        }

        /** Обратный разбор {@link #encoded()}: [ключ, аргументы...]; не наш формат — null. */
        public static String[] decode(String s) {
            if (s == null || !s.startsWith(KEY_PREFIX)) return null;
            return s.split("\\|", -1);
        }
    }

    /** null — роль доступна, иначе причина (единое правило для меню, выбора и спавна). */
    public static Reason reasonOf(Input in) {
        if (UNASSIGNED.equals(in.kitName())) return null;
        if (in.leaderOnly() && !in.isLeader()) return new Reason("leader_only");
        if (in.leaderKitRequired() && in.isLeader() && !in.leaderOnly()) return new Reason("leader_kit");
        if (in.maxPerTeam() == 0) return new Reason("disabled");
        if (in.maxPerTeam() > 0 && in.teamCount() >= in.maxPerTeam()) {
            return new Reason("team_full", in.teamCount(), in.maxPerTeam());
        }
        if (in.maxPerSquad() > 0 && in.squadCount() >= in.maxPerSquad()) {
            return new Reason("squad_full", in.squadCount(), in.maxPerSquad());
        }
        if (in.minSquadPlayers() > 0 && (in.squadSize() < 0 || in.squadSize() < in.minSquadPlayers())) {
            return new Reason("need_squad", in.minSquadPlayers());
        }
        if (fireSupportCapReached(in.category(), in.fireSupportInSquad())) {
            return new Reason("fire_support", MAX_FIRE_SUPPORT_PER_SQUAD);
        }
        return null;
    }

    /** Предпочтительная роль лидера отряда — обычный «Офицер» (не пилот/механик). */
    public static final String OFFICER = "Officer";

    /**
     * Роль лидера по умолчанию из ролей команды, помеченных «только лидер»: {@link #OFFICER}, если есть, иначе первая
     * по порядку; null — у команды нет роли лидера.
     */
    public static String leaderKit(List<String> leaderOnlyKits) {
        if (leaderOnlyKits == null || leaderOnlyKits.isEmpty()) return null;
        return leaderOnlyKits.contains(OFFICER) ? OFFICER : leaderOnlyKits.get(0);
    }

    /** true — роль FIRE_SUPPORT взять нельзя: в отряде уже максимум таких ролей. */
    public static boolean fireSupportCapReached(String category, int fireSupportInSquad) {
        return FIRE_SUPPORT.equals(category) && fireSupportInSquad >= MAX_FIRE_SUPPORT_PER_SQUAD;
    }

    /**
     * Другой игрок той же команды (сам проверяемый в список не входит).
     *
     * @param currentKit CurrentKit ("" — нет)
     * @param pendingKit PendingKit ("" — нет)
     * @param sameSquad в том же отряде, что и проверяемый (false, если проверяемый без отряда)
     */
    public record Holder(String currentKit, String pendingKit, boolean sameSquad) {
        public Holder {
            currentKit = currentKit != null ? currentKit : "";
            pendingKit = pendingKit != null ? pendingKit : "";
        }

        /** Занимает ли игрок роль: она у него текущая ИЛИ ожидающая. */
        public boolean occupies(String kitName) {
            return currentKit.equals(kitName) || pendingKit.equals(kitName);
        }

        /** Кит, с которым игрок пойдёт в бой: PendingKit, иначе CurrentKit. */
        public String effectiveKit() {
            return !pendingKit.isEmpty() ? pendingKit : currentKit;
        }
    }

    /** Сколько других игроков заняли роль: в команде и в отряде проверяемого. */
    public record Occupancy(int team, int squad) {}

    public static Occupancy occupancy(List<Holder> others, String kitName) {
        int team = 0, squad = 0;
        for (Holder h : others) {
            if (!h.occupies(kitName)) continue;
            team++;
            if (h.sameSquad()) squad++;
        }
        return new Occupancy(team, squad);
    }

    /** Ролей FIRE_SUPPORT у других участников отряда (по киту, с которым они пойдут в бой). */
    public static int fireSupportInSquad(List<Holder> others, Function<String, String> categoryOf) {
        int count = 0;
        for (Holder h : others) {
            if (h.sameSquad() && FIRE_SUPPORT.equals(categoryOf.apply(h.effectiveKit()))) count++;
        }
        return count;
    }
}
