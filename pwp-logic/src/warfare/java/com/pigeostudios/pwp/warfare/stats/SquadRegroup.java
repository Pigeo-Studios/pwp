package com.pigeostudios.pwp.warfare.stats;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * «Играть вместе дальше»: кнопка «Позвать отряд в пати» на экране итогов. Пати живёт в core и действия с ней
 * принимает только лобби, поэтому клиент запоминает бойцов своего отряда и, попав в лобби, шлёт обычные приглашения
 * пати (тот же пакет, что из экрана «Пати»). Право решает сервер по правилам пати (лидер, полная пати, блок, приватность,
 * «не в сети»); получатель видит обычное приглашение. Здесь — кого звать и когда слать.
 *
 * <p>Сроки: в лобби — не сразу ({@link #LOBBY_DELAY_MS}: core узнаёт, кто у лобби, опросом раз в 2 с), потом по одному
 * с шагом {@link #STEP_MS} (антиспам действий пати на сервере — 400 мс на действие, чаще пакет молча отбрасывается);
 * не попал в лобби за {@link #EXPIRE_MS} — намерение забывается.
 */
public final class SquadRegroup {
    private SquadRegroup() {}

    /** Отряд до 9 бойцов, сам — не в счёт. */
    public static final int MAX_INVITES = 8;
    /** От входа в лобби до первого приглашения. */
    public static final long LOBBY_DELAY_MS = 4_000;
    /** Между приглашениями. */
    public static final long STEP_MS = 700;
    /** Намерение живёт столько от нажатия. */
    public static final long EXPIRE_MS = 10 * 60_000L;

    /** Ник Minecraft: латиница, цифры, «_», до 16 (иначе сервер отбросит пакет приглашения). */
    public static boolean validNick(String n) {
        if (n == null || n.isEmpty() || n.length() > 16) return false;
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
            if (!ok) return false;
        }
        return true;
    }

    /** Кого звать: бойцы отряда без себя, без повторов (регистр не важен), только допустимые ники, не больше лимита. */
    public static List<String> targets(Collection<String> members, String me) {
        List<String> out = new ArrayList<>();
        if (members == null) return out;
        Set<String> seen = new HashSet<>();
        if (me != null) seen.add(me.toLowerCase(Locale.ROOT));
        for (String m : members) {
            if (!validNick(m) || !seen.add(m.toLowerCase(Locale.ROOT))) continue;
            out.add(m);
            if (out.size() >= MAX_INVITES) break;
        }
        return out;
    }

    /** Намерение «позвать отряд»: очередь ников и сроки. Время — мс клиента. */
    public static final class Plan {
        private final List<String> queue;
        private final long armedAt;
        private long nextAt = -1;

        public Plan(List<String> targets, long now) {
            this.queue = new ArrayList<>(targets == null ? List.of() : targets);
            this.armedAt = now;
        }

        /** Уже в лобби (первые приглашения назначены). */
        public boolean started() {
            return nextAt >= 0;
        }

        public boolean expired(long now) {
            return !started() && now - armedAt > EXPIRE_MS;
        }

        public boolean done() {
            return queue.isEmpty();
        }

        public List<String> pending() {
            return List.copyOf(queue);
        }

        /**
         * Попали в лобби (один раз). {@code canInvite} — не в пати или её лидер: иначе сервер откажет всем, и хватит
         * одного приглашения, чтобы игрок увидел причину. {@code partyNames} — кто уже в пати: их не зовём.
         */
        public void onLobby(long now, boolean canInvite, Collection<String> partyNames) {
            if (started()) return;
            if (partyNames != null) {
                Set<String> in = new HashSet<>();
                for (String n : partyNames) if (n != null) in.add(n.toLowerCase(Locale.ROOT));
                queue.removeIf(n -> in.contains(n.toLowerCase(Locale.ROOT)));
            }
            if (!canInvite && queue.size() > 1) queue.subList(1, queue.size()).clear();
            nextAt = now + LOBBY_DELAY_MS;
        }

        /** Ник, которого звать сейчас, или null (рано, не в лобби, очередь пуста). */
        public String next(long now) {
            if (!started() || queue.isEmpty() || now < nextAt) return null;
            nextAt = now + STEP_MS;
            return queue.remove(0);
        }
    }
}
