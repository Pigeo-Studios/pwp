package com.pigeostudios.pwp.warfare.match;

/**
 * Кто что видит из состояния матча (как в Squad): чужие ФОБы/хабы, маркеры, техника, отряды
 * и запросы арты врагу НЕ отправляются. Клиент и раньше скрывал их в UI, но получал — читу
 * хватало прочитать пакет. Решает сервер, по этому правилу; клиентские фильтры остаются как есть.
 *
 * <p>Зритель описывается ключом: {@link #ALL} (наблюдатель — креатив/спектатор), {@code "BLUE"},
 * {@code "RED"} или {@link #NONE} (без команды — видит только нейтральное).
 */
public final class TeamVisibility {
    public static final String ALL = "ALL";
    public static final String NONE = "NONE";

    private TeamVisibility() {}

    /** Ключ зрителя по имени scoreboard-команды ("Blue"/"Red", регистр любой) и признаку наблюдателя. */
    public static String viewerKey(String teamName, boolean observer) {
        if (observer) return ALL;
        String t = normalize(teamName);
        return t == null ? NONE : t;
    }

    /**
     * Ключ зрителя с учётом прав (этап 12): видеть ВСЁ может только наблюдатель-модератор (MODERATOR+ в
     * спектаторе/креативе). Игрок в спектаторе по другой причине (наказан за тимкилл, ждёт) — видит только
     * свою команду: иначе он «наблюдатель со всей картой» и диктует позиции врагов своим в войс.
     */
    public static String viewerKey(String teamName, boolean observerMode, boolean staff) {
        return viewerKey(teamName, observerMode && staff);
    }

    /** Видна ли зрителю вещь, принадлежащая команде {@code ownerTeam}. Нейтральное/без команды — видно всем. */
    public static boolean visible(String ownerTeam, String viewerKey) {
        if (ALL.equals(viewerKey)) return true;
        String owner = normalize(ownerTeam);
        if (owner == null) return true;
        return owner.equals(viewerKey);
    }

    /** Значение «тикеты зрителю не видны» в пакете состояния матча: настоящие тикеты таким не бывают. */
    public static final int HIDDEN_TICKETS = Integer.MIN_VALUE;

    /** Тикеты команды {@code ownerTeam} для зрителя: свои и наблюдателю — как есть, чужие — {@link #HIDDEN_TICKETS}. */
    public static int tickets(String ownerTeam, int tickets, String viewerKey) {
        return visible(ownerTeam, viewerKey) ? tickets : HIDDEN_TICKETS;
    }

    /**
     * Значение команды {@code ownerTeam} в общем пакете состояния матча (ралли есть/заблокировано, убыль тикетов,
     * отряд командира, голосование за командира): своим и наблюдателю — {@code value}, врагу — {@code hidden} (то же,
     * что клиент видит, когда у команды этого нет: {@code false}, {@code -1}, пустая строка/карта).
     */
    public static <T> T teamValue(String ownerTeam, T value, T hidden, String viewerKey) {
        return visible(ownerTeam, viewerKey) ? value : hidden;
    }

    /**
     * Здоровье игрока команды {@code ownerTeam} в метаданных сущности для зрителя: своим и наблюдателю — как есть,
     * врагу — полное ({@code max}). Ванильный трекинг шлёт HP каждого игрока всем вокруг, и чит рисует «полоски HP»
     * врагов (в Squad врагу здоровье не видно). Смерть ({@code hp <= 0}) не прячется: её и так видно глазом.
     */
    public static float health(String ownerTeam, float hp, float max, String viewerKey) {
        if (hp <= 0F || visible(ownerTeam, viewerKey)) return hp;
        return max > 0F ? max : hp;
    }

    /** Надпись тикетов на клиенте: скрытые — прочерк, безлимит («Разминка», «Стрельбище») — «∞», а не «9999». */
    public static String ticketsText(int tickets) {
        if (tickets == HIDDEN_TICKETS) return "—";
        if (tickets >= com.pwp.api.match.GameModes.UNLIMITED_TICKETS) return "∞";
        return Integer.toString(tickets);
    }

    /** "BLUE"/"RED" или null для пустого, "NEUTRAL", "NONE" и прочего. */
    public static String normalize(String team) {
        if (team == null) return null;
        if (team.equalsIgnoreCase("BLUE")) return "BLUE";
        if (team.equalsIgnoreCase("RED")) return "RED";
        return null;
    }
}
