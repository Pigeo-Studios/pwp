package com.pigeostudios.pwp.warfare.bots;

/** Что делают болванчики, пока не убиты и не в нокауте (общее для всех). */
public enum BotBehavior {
    /** Стоят на месте. */
    STAY,
    /** Бродят вокруг места, где их застало это поведение. */
    WANDER,
    /** Идут захватывать доступную точку своей команды (в бою). */
    CAPTURE,
    /** Идут за админом, выбравшим поведение. */
    FOLLOW;

    /** Id для сети, команды и lang. */
    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    /** null — неизвестный id. */
    public static BotBehavior byId(String id) {
        for (BotBehavior b : values()) {
            if (b.id().equals(id)) return b;
        }
        return null;
    }
}
