package com.pigeostudios.pwp.warfare.bots;

/** Стреляют ли болванчики. */
public enum BotFire {
    OFF,
    /** По врагам, которых видят. */
    ENEMY,
    /** Вверх, никого не задевая: проверить звук, подавление, расход патронов, запрет огня. */
    AIR;

    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    /** null — неизвестный id. */
    public static BotFire byId(String id) {
        for (BotFire f : values()) {
            if (f.id().equals(id)) return f;
        }
        return null;
    }
}
