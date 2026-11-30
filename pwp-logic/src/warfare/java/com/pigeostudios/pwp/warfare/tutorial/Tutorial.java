package com.pigeostudios.pwp.warfare.tutorial;

/**
 * Обучение новичка (этап 5 ROADMAP, дополнено на этапе 5 беты): шаги первого матча — команда → отряд → роль → деплой →
 * захват точки, затем короткие пояснения боя: медик и нок, метки лидера, ралли, снабжение (ФОБ, патроны, стройка).
 * Прогресс только вперёд: выполненный шаг не возвращается (вышел из отряда — обучение не начинается заново).
 * Состояние берётся из клиента снимком {@link Snapshot}; показ, клавиши и хранение «пройдено» — у вызывающего
 * ({@code client/TutorialClient}).
 *
 * <p>Шаги-пояснения ({@link Step#info()}) засчитываются, когда подсказку показали {@link #INFO_SECONDS} секунд в бою
 * или игрок сам сделал то, о чём она (упал/поднял — медик, увидел метку — метки).
 */
public final class Tutorial {

    public enum Step {
        TEAM,
        SQUAD,
        ROLE,
        DEPLOY,
        CAPTURE,
        MEDIC,
        MARKS,
        RALLY,
        SUPPLY,
        DONE;

        /** Номер шага 1..{@link #TOTAL}; у DONE — TOTAL. */
        public int number() {
            return Math.min(ordinal() + 1, TOTAL);
        }

        /** Ключ текста подсказки шага: {@code gui.pwpwarfare.tutorial.<шаг>}. */
        public String langKey() {
            return "gui.pwpwarfare.tutorial." + name().toLowerCase(java.util.Locale.ROOT);
        }

        /** Шаг-пояснение: засчитывается временем показа (или своим событием), а не действием. */
        public boolean info() {
            return this == MEDIC || this == MARKS || this == RALLY || this == SUPPLY;
        }
    }

    public static final int TOTAL = 9;

    /** Сколько секунд показывать шаг-пояснение в бою, прежде чем перейти к следующему. */
    public static final int INFO_SECONDS = 15;

    /**
     * Снимок клиента. {@code battle} — бой идёт (после GO); {@code outsideMain} — живой и вне своего мейна;
     * {@code onPoint} — стоит в зоне точки захвата; {@code secondsOnStep} — сколько секунд показан текущий шаг;
     * {@code medicEvent} — игрок был в ноке или поднимал/лечил; {@code sawMarker} — у отряда есть метка лидера.
     */
    public record Snapshot(
            boolean hasTeam,
            boolean inSquad,
            boolean hasKit,
            boolean battle,
            boolean outsideMain,
            boolean onPoint,
            int secondsOnStep,
            boolean medicEvent,
            boolean sawMarker) {
        /** Без полей шагов-пояснений (прежняя сигнатура). */
        public Snapshot(
                boolean hasTeam,
                boolean inSquad,
                boolean hasKit,
                boolean battle,
                boolean outsideMain,
                boolean onPoint) {
            this(hasTeam, inSquad, hasKit, battle, outsideMain, onPoint, 0, false, false);
        }
    }

    private Step step;

    public Tutorial() {
        this(Step.TEAM);
    }

    public Tutorial(Step start) {
        this.step = start == null ? Step.TEAM : start;
    }

    public Step step() {
        return step;
    }

    public boolean done() {
        return step == Step.DONE;
    }

    /**
     * Продвинуть по снимку (сразу через несколько шагов, если уже выполнены). Шаг-пояснение не проскакивает следом
     * за предыдущим в том же снимке: время показа считается с нуля. Возвращает текущий шаг.
     */
    public Step update(Snapshot s) {
        boolean advanced = false;
        while (step != Step.DONE) {
            if (step.info() && advanced) break; // новое пояснение — показать хотя бы один раз
            if (!satisfied(step, s)) break;
            step = Step.values()[step.ordinal() + 1];
            advanced = true;
        }
        return step;
    }

    /** Пропустить обучение целиком. */
    public void skip() {
        step = Step.DONE;
    }

    static boolean satisfied(Step st, Snapshot s) {
        boolean shown = s.battle() && s.secondsOnStep() >= INFO_SECONDS;
        return switch (st) {
            case TEAM -> s.hasTeam();
            case SQUAD -> s.inSquad();
            case ROLE -> s.hasKit();
                // вышел из мейна или уже стоит на точке (деплой на ралли/ФОБ у точки — тоже деплой)
            case DEPLOY -> s.battle() && (s.outsideMain() || s.onPoint());
            case CAPTURE -> s.battle() && s.onPoint();
            case MEDIC -> shown || s.medicEvent();
            case MARKS -> shown || (s.battle() && s.sawMarker() && s.secondsOnStep() >= 3);
            case RALLY, SUPPLY -> shown;
            case DONE -> true;
        };
    }
}
