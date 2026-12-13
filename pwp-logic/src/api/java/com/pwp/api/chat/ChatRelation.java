package com.pwp.api.chat;

/**
 * Кем отправитель строки чата приходится читателю — цвет ника ({@code TeamColors}). Сторону знает любой в матче
 * (табло врага шлёт ники, ники над головой — по командам), поэтому «свой/враг» читателю можно; роль, отряд и нашивку
 * врага — нельзя (их режет {@link com.pwp.api.social.Avatar#choose}).
 */
public enum ChatRelation {
    /** Вне матча (лобби, клан с другого сервера, ЛС, наблюдатель). */
    NONE,
    FRIENDLY,
    SQUAD,
    ENEMY;

    /** {@code null}/пустая команда — вне матча. */
    public static ChatRelation of(String senderTeam, String readerTeam, boolean sameSquad) {
        if (blank(senderTeam) || blank(readerTeam)) return NONE;
        if (!senderTeam.equalsIgnoreCase(readerTeam)) return ENEMY;
        return sameSquad ? SQUAD : FRIENDLY;
    }

    public static ChatRelation byId(int ordinal) {
        ChatRelation[] all = values();
        return ordinal >= 0 && ordinal < all.length ? all[ordinal] : NONE;
    }

    /** В матче (есть стороны) — для правила аватарки. */
    public boolean inMatch() {
        return this != NONE;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank() || "NEUTRAL".equals(s);
    }
}
