package com.pwp.api.social;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Клановый контракт недели ({@code docs/QUESTS_CLANS_SEASONS_PLAN.md} §4.4, §7.2): вместо трёх заданий — один
 * контракт из трёх вариантов, его выбирает офицер. У контракта три ступени (бронза, серебро, золото), цель растёт с
 * числом <b>активных</b> бойцов ({@link ClanActivity}), награда — опыт клана по ступеням ({@link #reward}). Неделя — как у
 * заданий игрока (понедельник МСК).
 *
 * <p><b>Ничего не теряется:</b> пока контракт не выбран, прогресс копится по всем трём вариантам. Первый вариант,
 * дошедший до бронзы без выбора, становится контрактом сам ({@link #autoChoice}). Выбран вариант с прогрессом — его
 * уже взятые ступени оплачиваются сразу. Прогресс начисляет core при записи матча; стрельбище и разминка не в зачёт.
 *
 * <p>Только командные дела: побед и матчей вместе, подъёмы, захваты, ФОБы, защита, логистика. Убийств нет — задания
 * не должны тянуть от цели матча (план §6).
 */
public final class ClanContracts {
    private ClanContracts() {}

    /** Сколько вариантов предлагается на неделю. */
    public static final int OPTIONS = 3;

    /** Вид контракта; ключ lang {@code pwp_core.clan.contract.<id>} ({@code %s} — цель). */
    public enum Kind {
        /** Победы, где в одной команде было ≥ 2 бойца клана (одна на матч). */
        WINS_TOGETHER(2),
        /** Матчи, где в одном отряде было ≥ 2 бойца клана (один на матч). */
        SQUAD_MATCHES(4),
        REVIVES(20),
        CAPTURES(8),
        FOBS(3),
        DEFENDS(15),
        /** Очки логистики (подвоз и стройка, {@code ScoreRules}). */
        LOGISTICS(100);

        /** Цель бронзы на каждые 5 активных бойцов. */
        public final int bronzePerFive;

        Kind(int bronzePerFive) {
            this.bronzePerFive = bronzePerFive;
        }

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public String langKey() {
            return "pwp_core.clan.contract." + id();
        }

        public static Kind byId(String id) {
            for (Kind k : values()) if (k.id().equalsIgnoreCase(id == null ? "" : id.trim())) return k;
            return null;
        }
    }

    /** Ступень контракта. Порядок — навсегда (номер хранится в БД как «оплачено до»). */
    public enum Tier {
        NONE,
        BRONZE,
        SILVER,
        GOLD;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Tier of(int ordinal) {
            Tier[] all = values();
            return all[Math.max(0, Math.min(all.length - 1, ordinal))];
        }
    }

    /** Множитель цели ступени к бронзе: 1, 2, 3. */
    private static final int[] TIER_MULT = {0, 1, 2, 3};

    /** Опыт клану за ступень, всего до неё: бронза 300, серебро 600, золото 1000 (план §7.2). */
    private static final int[] REWARD_TOTAL = {0, 300, 600, 1000};

    /** Вариант контракта: вид и цели трёх ступеней. */
    public record Contract(Kind kind, int bronze, int silver, int gold) {
        public String id() {
            return kind.id();
        }

        /** Цель ступени. */
        public int target(Tier t) {
            return switch (t) {
                case NONE -> 0;
                case BRONZE -> bronze;
                case SILVER -> silver;
                case GOLD -> gold;
            };
        }

        /** Взятая ступень при этом прогрессе. */
        public Tier tier(int progress) {
            if (progress >= gold) return Tier.GOLD;
            if (progress >= silver) return Tier.SILVER;
            if (progress >= bronze) return Tier.BRONZE;
            return Tier.NONE;
        }

        /** Следующая ступень после взятой (на золоте — золото). */
        public Tier next(int progress) {
            return Tier.of(Math.min(Tier.GOLD.ordinal(), tier(progress).ordinal() + 1));
        }
    }

    /** Вклад бойца клана за матч (только засчитанные режимы). */
    public record Line(int revives, int captures, int fobs, int defends, int logistics) {}

    /**
     * Что клан сделал за матч: {@code wonTogether} — победа с ≥ 2 бойцами в одной команде, {@code squadTogether} — ≥ 2
     * в одном отряде, {@code lines} — вклад каждого бойца клана в этом матче.
     */
    public record ClanMatch(boolean wonTogether, boolean squadTogether, List<Line> lines) {}

    /** Изменение варианта за матч: прогресс до/после и взятая ступень до/после. */
    public record Update(Contract contract, int before, int after) {
        public Tier was() {
            return contract.tier(before);
        }

        public Tier now() {
            return contract.tier(after);
        }

        public boolean tierUp() {
            return now().ordinal() > was().ordinal();
        }
    }

    static final LocalDate EPOCH_MONDAY = LocalDate.of(2026, 1, 5);

    /** Множитель цели по активным бойцам: 1 на 0–5, 2 на 6–10, … (не больше 6). */
    public static int scale(int active) {
        return Math.max(1, Math.min(6, (Math.max(1, active) + 4) / 5));
    }

    /** Вариант контракта вида {@code k} для клана с {@code active} активными бойцами. */
    public static Contract contract(Kind k, int active) {
        int b = k.bronzePerFive * scale(active);
        return new Contract(k, b * TIER_MULT[1], b * TIER_MULT[2], b * TIER_MULT[3]);
    }

    /**
     * Три варианта недели: сдвиг по номеру недели и id клана — у разных кланов разные наборы, у клана они меняются
     * каждую неделю. Один и тот же результат у core и мода.
     */
    public static List<Contract> options(LocalDate weekStart, long clanId, int active) {
        List<Kind> all = new ArrayList<>(List.of(Kind.values()));
        long w = ChronoUnit.WEEKS.between(EPOCH_MONDAY, weekStart);
        // java.util.Random детерминирован по спецификации: один и тот же набор у core и мода
        java.util.Random rnd = new java.util.Random(w * 1_000_003L + clanId);
        java.util.Collections.shuffle(all, rnd);
        List<Contract> out = new ArrayList<>(OPTIONS);
        for (int i = 0; i < OPTIONS; i++) out.add(contract(all.get(i), active));
        return out;
    }

    /** Прирост вида за матч клана. */
    public static int gain(Kind k, ClanMatch m) {
        if (k == Kind.WINS_TOGETHER) return m.wonTogether() ? 1 : 0;
        if (k == Kind.SQUAD_MATCHES) return m.squadTogether() ? 1 : 0;
        int v = 0;
        for (Line l : m.lines()) {
            v += Math.max(
                    0,
                    switch (k) {
                        case REVIVES -> l.revives();
                        case CAPTURES -> l.captures();
                        case FOBS -> l.fobs();
                        case DEFENDS -> l.defends();
                        case LOGISTICS -> l.logistics();
                        default -> 0;
                    });
        }
        return v;
    }

    /** Применить матч ко всем вариантам: прогресс не выше золота. */
    public static List<Update> apply(List<Contract> options, Map<String, Integer> progress, ClanMatch m) {
        List<Update> out = new ArrayList<>(options.size());
        for (Contract c : options) {
            int before = Math.max(0, Math.min(c.gold(), progress.getOrDefault(c.id(), 0)));
            int after = Math.min(c.gold(), before + gain(c.kind(), m));
            out.add(new Update(c, before, after));
        }
        return out;
    }

    /**
     * Вариант, который становится контрактом без выбора офицера: первый по порядку вариантов, дошедший до бронзы.
     * null — ни один не дошёл (выбирать ещё можно).
     */
    public static Contract autoChoice(List<Contract> options, Map<String, Integer> progress) {
        for (Contract c : options) if (c.tier(progress.getOrDefault(c.id(), 0)) != Tier.NONE) return c;
        return null;
    }

    /** Опыт клану за переход со ступени {@code from} на {@code to} (0, если не выше). */
    public static int reward(Tier from, Tier to) {
        int r = REWARD_TOTAL[to.ordinal()] - REWARD_TOTAL[from.ordinal()];
        return Math.max(0, r);
    }

    /** Опыт клану за всю ступень (всего до неё). */
    public static int rewardTotal(Tier t) {
        return REWARD_TOTAL[t.ordinal()];
    }

    /**
     * Выбрать контракт: право ({@link ClanRules.Action#CONTRACT}), неделя ещё без контракта, вид — из вариантов недели.
     * Код отказа (ключ lang {@code pwp_core.clan.deny.<код>}) или null.
     */
    public static String chooseDeny(ClanRules.Role actor, boolean alreadyChosen, Kind kind, List<Contract> options) {
        String d = ClanPermissions.deny(ClanRules.Action.CONTRACT, actor, null);
        if (d != null) return d;
        if (alreadyChosen) return "contract_chosen";
        if (kind == null) return "bad_contract";
        for (Contract c : options) if (c.kind() == kind) return null;
        return "bad_contract";
    }
}
