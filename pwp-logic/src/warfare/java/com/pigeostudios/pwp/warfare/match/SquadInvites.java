package com.pigeostudios.pwp.warfare.match;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Приглашение в отряд (этап 10 беты): друг попадает в отряд друга, даже закрытый. Лидер приглашает игрока своей
 * команды из списка «Команды», приглашённый видит запрос в меню K («Вступить / Отклонить»); приглашение живёт
 * {@link #TTL_TICKS} (60 с). Решает сервер ({@code SquadInviteService}), клиент только показывает.
 *
 * <p>У игрока не больше одного приглашения: новое заменяет старое (последний позвавший). Принятое, отклонённое и
 * истёкшее снимается. Распущенный отряд, смена команды и полный отряд проверяются при ответе.
 */
public final class SquadInvites {
    /** Время жизни приглашения — 60 с в тиках сервера. */
    public static final long TTL_TICKS = 60L * 20L;

    private static final String K = "pwpwarfare.msg.squad.invite.";

    private SquadInvites() {}

    /** Приглашение: в какой отряд, кто позвал, до какого тика сервера. */
    public record Invite(int squadId, String inviter, long expiresAt) {
        public boolean expired(long now) {
            return now >= expiresAt;
        }

        /** Секунд до конца (вверх), 0 — истекло. */
        public int secondsLeft(long now) {
            long t = expiresAt - now;
            return t <= 0 ? 0 : (int) ((t + 19) / 20);
        }
    }

    /**
     * Причина отказа пригласить (ключ lang) или null.
     *
     * @param inviterIsLeader зовущий — лидер своего отряда
     * @param targetOnline приглашаемый на сервере
     * @param targetIsSelf позвал сам себя
     * @param sameTeam приглашаемый в той же команде
     * @param targetInThisSquad уже в этом отряде
     * @param members участников в отряде сейчас
     * @param alreadyInvited уже есть живое приглашение этого игрока в этот отряд
     */
    public static String inviteDeny(
            boolean inviterIsLeader,
            boolean targetOnline,
            boolean targetIsSelf,
            boolean sameTeam,
            boolean targetInThisSquad,
            int members,
            boolean alreadyInvited) {
        if (!inviterIsLeader) return K + "not_leader";
        if (!targetOnline) return K + "offline";
        if (targetIsSelf) return K + "self";
        if (!sameTeam) return K + "other_team";
        if (targetInThisSquad) return K + "already_member";
        if (members >= SquadPick.MAX_MEMBERS) return "pwpwarfare.msg.squad.full";
        if (alreadyInvited) return K + "already_sent";
        return null;
    }

    /**
     * Причина отказа вступить по приглашению (ключ lang) или null. Замок отряда приглашению не мешает.
     *
     * @param invite приглашение игрока в этот отряд (null — нет)
     * @param now тик сервера
     * @param squadExists отряд ещё есть
     * @param sameTeam отряд команды игрока
     * @param members участников в отряде сейчас
     */
    public static String acceptDeny(Invite invite, long now, boolean squadExists, boolean sameTeam, int members) {
        if (invite == null || invite.expired(now)) return K + "expired";
        if (!squadExists) return K + "squad_gone";
        if (!sameTeam) return K + "other_team_squad";
        if (members >= SquadPick.MAX_MEMBERS) return "pwpwarfare.msg.squad.full";
        return null;
    }

    /** Книга приглашений сервера: приглашаемый (ник) → приглашение. Только в памяти (матч = процесс). */
    public static final class Book {
        private final Map<String, Invite> byTarget = new HashMap<>();

        /** Позвать (заменяет прежнее приглашение игрока). */
        public Invite put(String target, int squadId, String inviter, long now) {
            Invite inv = new Invite(squadId, inviter, now + TTL_TICKS);
            byTarget.put(target, inv);
            return inv;
        }

        /** Живое приглашение игрока в отряд (истёкшее снимается). */
        public Invite get(String target, int squadId, long now) {
            Invite inv = byTarget.get(target);
            if (inv == null || inv.squadId() != squadId) return null;
            if (inv.expired(now)) {
                byTarget.remove(target);
                return null;
            }
            return inv;
        }

        /** Снять приглашение игрока в этот отряд (ответил); вернуть, каким оно было (null — не было). */
        public Invite take(String target, int squadId) {
            Invite inv = byTarget.get(target);
            if (inv == null || inv.squadId() != squadId) return null;
            byTarget.remove(target);
            return inv;
        }

        /** Отряд распущен — его приглашения больше не действуют. */
        public void removeSquad(int squadId) {
            byTarget.values().removeIf(i -> i.squadId() == squadId);
        }

        /** Снять истёкшие (раз в секунду из тика сервера — чтобы книга не росла). */
        public int expire(long now) {
            int n = 0;
            for (Iterator<Invite> it = byTarget.values().iterator(); it.hasNext(); ) {
                if (it.next().expired(now)) {
                    it.remove();
                    n++;
                }
            }
            return n;
        }

        public void clear() {
            byTarget.clear();
        }

        public int size() {
            return byTarget.size();
        }
    }
}
