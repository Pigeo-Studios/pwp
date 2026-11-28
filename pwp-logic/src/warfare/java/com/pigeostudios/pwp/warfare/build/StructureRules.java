package com.pigeostudios.pwp.warfare.build;

/**
 * Условия стройки (этап 17c, как в Squad). Сервер собирает факты, правило решает; ответ — ключ lang причины
 * отказа или null. Материалы проверяет прежний код (ФОБ/ящик в радиусе); здесь — то, чего раньше не было.
 */
public final class StructureRules {
    public static final String ENEMY_MAIN = "pwpwarfare.msg.build.enemy_main";
    public static final String FOB_LIMIT = "pwpwarfare.msg.build.fob_limit";
    public static final String UNKNOWN = "pwpwarfare.msg.build.unknown";

    /**
     * @param inEnemyMain точка стройки внутри мейна чужой команды
     * @param sameNearFob сколько таких построек уже стоит у этого ФОБа (каркасы и готовые)
     * @param creative креатив (админ-стройка) — лимиты не действуют
     */
    public record Facts(boolean inEnemyMain, int sameNearFob, boolean creative) {}

    private StructureRules() {}

    public static String check(Structure s, Facts f) {
        if (s == null) return UNKNOWN;
        if (f.creative()) return null;
        if (f.inEnemyMain()) return ENEMY_MAIN;
        if (s.perFob > 0 && f.sameNearFob() >= s.perFob) return FOB_LIMIT;
        return null;
    }
}
