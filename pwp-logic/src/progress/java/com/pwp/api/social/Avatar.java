package com.pwp.api.social;

/**
 * Аватарка игрока — одно правило для чата, строки игрока ({@code UIPlayerRow}), табло, профиля, сайта и лаунчера
 * (волна 3, решение 6 docs/LAUNCH_PROGRAM.md): надетая нашивка; нет нашивки — значок роли в цвете стороны; нет роли
 * (лобби, сайт, лаунчер) — нейтральный значок. Картинки своей не грузим — это модерация.
 *
 * <p>Видимость в бою — как у {@code CosmeticLooks}: нашивку и роль видит только своя команда (табло), поэтому у врага
 * в бою — нейтральный значок. Вне боя (лобби, сайт, лаунчер) нашивка публична, как в профиле.
 */
public record Avatar(Kind kind, String id) {
    public enum Kind {
        PATCH,
        ROLE,
        NEUTRAL
    }

    public static final Avatar NEUTRAL = new Avatar(Kind.NEUTRAL, "");

    /**
     * @param patch значок надетой нашивки (id PNG, {@code CosmeticRules.patchIcon}) или пусто
     * @param role роль кита в бою или пусто (лобби, сайт)
     * @param inMatch строка из боя (есть стороны)
     * @param enemy зритель в бою на другой стороне
     */
    public static Avatar choose(String patch, String role, boolean inMatch, boolean enemy) {
        if (inMatch && enemy) return NEUTRAL;
        if (patch != null && !patch.isBlank()) return new Avatar(Kind.PATCH, patch.trim());
        // роль — ключ как у рангов ролей («Rifleman (x)» → rifleman_x): им же назван значок кита
        String key = inMatch ? com.pwp.api.progress.RoleRank.roleKey(role) : "";
        if (!key.isEmpty() && !"none".equals(key)) return new Avatar(Kind.ROLE, key);
        return NEUTRAL;
    }

    /** В пакет и JSON: {@code p:<нашивка>}, {@code r:<роль>}, пусто — нейтральный. */
    public String encode() {
        return switch (kind) {
            case PATCH -> "p:" + id;
            case ROLE -> "r:" + id;
            case NEUTRAL -> "";
        };
    }

    public static Avatar parse(String s) {
        if (s == null || s.length() < 3 || s.charAt(1) != ':') return NEUTRAL;
        String id = s.substring(2);
        if (!id.matches("[A-Za-z0-9_-]{1,64}")) return NEUTRAL; // клиенту не доверяем: только имя значка
        return switch (s.charAt(0)) {
            case 'p' -> new Avatar(Kind.PATCH, id);
            case 'r' -> new Avatar(Kind.ROLE, id);
            default -> NEUTRAL;
        };
    }
}
