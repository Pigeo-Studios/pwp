package com.pigeostudios.pwp.warfare.match;

/**
 * Одна строка «что сейчас делать» и одно главное действие меню деплоя K для живого игрока (этап 5 беты). Раньше живой
 * видел неактивную кнопку «ЖИВ» и подсказку «деплой доступен после гибели», даже без отряда и без оружия.
 *
 * <p>Порядок как в Squad: команда → отряд → роль → снаряжение в главной базе → бой.
 */
public final class DeployGuide {
    private DeployGuide() {}

    /** Шаг живого игрока; ключ строки — {@code gui.pwpwarfare.deploy.guide.<имя в нижнем регистре>}. */
    public enum Step {
        /** Нет команды — выбрать команду. */
        TEAM,
        /** Нет отряда — главная кнопка «В отряд» (быстрое вступление). */
        SQUAD,
        /** Роль не выбрана или недоступна — выбрать роль в списке. */
        ROLE,
        /** Без снаряжения в главной базе — главная кнопка «Взять снаряжение». */
        TAKE_KIT,
        /** Без снаряжения вне главной базы — вернуться в главную базу. */
        GO_MAIN,
        /** Снаряжён, идёт ожидание старта — ждать. */
        WAIT_START,
        /** Снаряжён, бой идёт — закрыть меню и воевать. */
        FIGHT
    }

    /** Действие главной кнопки для шага. */
    public enum Action {
        NONE,
        QUICK_JOIN,
        TAKE_KIT,
        CLOSE
    }

    /**
     * @param hasTeam игрок в команде
     * @param inSquad игрок в отряде
     * @param roleOk роль выбрана и доступна (или уже есть своя)
     * @param equipped снаряжение уже на игроке
     * @param inMain игрок в главной базе своей команды
     * @param staging идёт ожидание старта
     */
    public static Step next(
            boolean hasTeam, boolean inSquad, boolean roleOk, boolean equipped, boolean inMain, boolean staging) {
        if (!hasTeam) return Step.TEAM;
        if (equipped) return staging ? Step.WAIT_START : Step.FIGHT;
        if (!inSquad) return Step.SQUAD;
        if (!roleOk) return Step.ROLE;
        return inMain ? Step.TAKE_KIT : Step.GO_MAIN;
    }

    /** Главная кнопка шага. */
    public static Action action(Step step) {
        return switch (step) {
            case SQUAD -> Action.QUICK_JOIN;
            case TAKE_KIT -> Action.TAKE_KIT;
            case WAIT_START, FIGHT -> Action.CLOSE;
            default -> Action.NONE;
        };
    }
}
