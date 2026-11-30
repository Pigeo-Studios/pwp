package com.pwp.api.feedback;

/**
 * Что происходит с «Багом или идеей» — видно игроку («Мои сообщения») и админу. Общее для core и модов. Колонка
 * {@code player_feedback.status} — VARCHAR(8): коды не длиннее.
 */
public enum FeedbackStatus {
    /** Пришло, ещё не разбирали. */
    OPEN("open"),
    WORK("work"),
    PLANNED("planned"),
    DONE("done"),
    DECLINED("declined"),
    /** Закрыто молча (старая кнопка «Закрыть»): игрока не уведомляет. */
    CLOSED("closed");

    private final String code;

    FeedbackStatus(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** Разбор закончен: из «Открытых» уходит. */
    public boolean finished() {
        return this == DONE || this == DECLINED || this == CLOSED;
    }

    /** Ставит админ кнопкой; об этих статусах игрок узнаёт. */
    public boolean settable() {
        return this == WORK || this == PLANNED || this == DONE || this == DECLINED;
    }

    public static FeedbackStatus parse(String code) {
        for (FeedbackStatus s : values()) if (s.code.equals(code)) return s;
        return null;
    }
}
