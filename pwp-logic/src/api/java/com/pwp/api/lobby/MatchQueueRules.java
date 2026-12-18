package com.pwp.api.lobby;

/**
 * Правила очереди в полный матч поверх {@link JoinQueue}: почему запись снята (игрок узнаёт причину, а не теряет
 * очередь молча) и что значит «Выйти из очереди» для одиночки и для пати. Lang-ключи — {@code pwp_lobby.msg.*}.
 */
public final class MatchQueueRules {

    private MatchQueueRules() {}

    /** Почему очередь в матч снята. Ключ сообщения получает имя матча аргументом (лишний аргумент lang не мешает). */
    public enum Drop {
        /** Матч закончился штатно. */
        ENDED("pwp_lobby.msg.queue_drop.ended"),
        /** Матч остановлен (персонал, конец матча) — дальше он уже не пускает. */
        STOPPING("pwp_lobby.msg.queue_drop.stopping"),
        /** Матч-сервер упал. */
        CRASHED("pwp_lobby.msg.queue_drop.crashed"),
        /** Матча больше нет, причина неизвестна. */
        GONE("pwp_lobby.msg.queue_match_gone"),
        /** Ждал дольше предела. */
        EXPIRED("pwp_lobby.msg.queue_expired");

        private final String key;

        Drop(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }
    }

    /**
     * Причина сноса очереди, замеченная тиком очередей: матча нет — {@link Drop#GONE}, идёт — null (очередь живёт),
     * останавливается — {@link Drop#STOPPING}, в другой фазе (ещё не идёт) — {@link Drop#GONE}.
     */
    public static Drop onTick(boolean exists, boolean playing, boolean ending) {
        if (!exists) return Drop.GONE;
        if (playing) return null;
        return ending ? Drop.STOPPING : Drop.GONE;
    }

    /** Матч-сервер умер сам: штатный выход (код 0) — матч закончился, иначе — сбой. */
    public static Drop serverDied(boolean stoppedNormally) {
        return stoppedNormally ? Drop.ENDED : Drop.CRASHED;
    }

    /** Итог «Выйти из очереди». */
    public enum Leave {
        /** Своя запись снята. */
        SOLO,
        /** Лидер снял запись всей пати. */
        PARTY,
        /** Пати стоит одной записью, а просит не лидер — снять её может только лидер. */
        NOT_LEADER,
        /** Ни игрока, ни его пати в очереди нет. */
        NOT_QUEUED
    }

    /**
     * Что делать по «Выйти из очереди»: своя запись важнее (после «По одному» у участника пати она своя); запись пати
     * снимает только лидер — участник иначе сорвал бы ожидание всем.
     */
    public static Leave leave(boolean soloQueued, boolean partyQueued, boolean partyLeader) {
        if (soloQueued) return Leave.SOLO;
        if (partyQueued) return partyLeader ? Leave.PARTY : Leave.NOT_LEADER;
        return Leave.NOT_QUEUED;
    }

    /**
     * «Играть» от участника пати (не лидера), чья пати уже стоит в очереди матча: отдельной записью не ставить — он
     * и так учтён в записи пати (раньше вставал второй раз и занимал два места). true — ответить позицией пати.
     */
    public static boolean joinCoveredByParty(boolean partyQueued, boolean partyLeader, boolean soloQueued) {
        return partyQueued && !partyLeader && !soloQueued;
    }
}
