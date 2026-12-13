package com.pwp.api.moderation;

import com.pwp.api.security.AccessLevel;
import java.util.Locale;

/**
 * Кто ведёт обращение: «Взять в работу», «Отпустить» и «Передать выше». Одни правила для core (применяет их
 * всерьёз — видит всех) и модов (подписи кнопок). Сайт и F6 идут одним путём core: {@code /api/v1/admin/reports/claim}
 * и {@code .../escalate}.
 *
 * <p>Метка в {@code claimed_by}: пусто — никто, ник — взял он, {@code escalated:<кто передал>} — ждёт старшего
 * уровня {@code escalated_to}. Чужое взятое молча не перехватывается: только явным «Перехватить» ({@code force}),
 * и это пишется в аудит. Переданное выше берёт лишь тот, чей уровень не ниже {@code escalated_to}.
 */
public final class TicketClaim {
    private TicketClaim() {}

    /** Префикс метки «передано старшему»: {@code escalated:<кто передал>}. */
    public static final String ESCALATED = "escalated:";
    /** Длина причины передачи. */
    public static final int REASON_MAX = 200;

    public enum Result {
        /** Можно. */
        OK,
        /** Уже так: ничего не меняем, это не ошибка. */
        ALREADY,
        /** Взял другой — только явным перехватом. */
        TAKEN,
        /** Передано уровню выше исполнителя. */
        HIGHER,
        /** Отпустить можно только своё. */
        NOT_YOURS,
        /** Выше передавать некому (владелец). */
        TOP,
        /** Передать выше — только с причиной. */
        REASON;

        /** Код ответа core: {@code ticket_taken} и т. п. (сайт и F6 переводят по нему). */
        public String code() {
            return "ticket_" + name().toLowerCase(Locale.ROOT);
        }

        public boolean changes() {
            return this == OK;
        }
    }

    /**
     * Что сейчас у обращения.
     *
     * @param claimedBy метка {@code claimed_by}
     * @param escalatedTo кому передано (null — никому; у старых меток без уровня — модератору)
     */
    public record State(String claimedBy, AccessLevel escalatedTo) {
        public State {
            claimedBy = claimedBy == null ? "" : claimedBy;
        }

        public boolean free() {
            return claimedBy.isEmpty();
        }

        public boolean escalated() {
            return claimedBy.startsWith(ESCALATED);
        }

        /** Уровень, которому ждёт обращение (для метки без уровня — модератор, как было до уровней). */
        public AccessLevel waitsFor() {
            if (!escalated()) return null;
            return escalatedTo == null || !escalatedTo.isStaff() ? AccessLevel.MODERATOR : escalatedTo;
        }

        public boolean heldBy(String name) {
            return !free() && !escalated() && claimedBy.equalsIgnoreCase(name == null ? "" : name);
        }
    }

    public static boolean escalated(String claimedBy) {
        return claimedBy != null && claimedBy.startsWith(ESCALATED);
    }

    /** Кто передал выше (пусто — не передано). */
    public static String escalatedBy(String claimedBy) {
        return escalated(claimedBy) ? claimedBy.substring(ESCALATED.length()) : "";
    }

    /** «Взять в работу». {@code force} — явный перехват чужого (кнопка «Перехватить»). */
    public static Result take(State s, String actor, AccessLevel level, boolean force) {
        if (s.free()) return Result.OK;
        if (s.escalated()) return level != null && level.atLeast(s.waitsFor()) ? Result.OK : Result.HIGHER;
        if (s.heldBy(actor)) return Result.ALREADY;
        return force ? Result.OK : Result.TAKEN;
    }

    /** «Отпустить»: своё — всегда; чужое и переданное выше — только явно. */
    public static Result release(State s, String actor, boolean force) {
        if (s.free()) return Result.ALREADY;
        if (s.heldBy(actor)) return Result.OK;
        return force ? Result.OK : Result.NOT_YOURS;
    }

    /** Кому уходит дело от исполнителя уровня {@code level}: на ступень выше; null — выше некому. */
    public static AccessLevel target(AccessLevel level) {
        if (level == null || !level.isStaff()) return AccessLevel.MODERATOR;
        return switch (level) {
            case HELPER -> AccessLevel.MODERATOR;
            case MODERATOR -> AccessLevel.ADMIN;
            case ADMIN -> AccessLevel.OWNER;
            default -> null;
        };
    }

    /** «Передать выше» с причиной: от свободного, своего или уже переданного (выше прежнего); чужое — только явно. */
    public static Result escalate(State s, String actor, AccessLevel level, String reason, boolean force) {
        AccessLevel to = target(level);
        if (to == null) return Result.TOP;
        if (reason == null || reason.isBlank()) return Result.REASON;
        if (s.escalated()) return s.waitsFor().atLeast(to) ? Result.ALREADY : Result.OK;
        if (s.free() || s.heldBy(actor)) return Result.OK;
        return force ? Result.OK : Result.TAKEN;
    }
}
