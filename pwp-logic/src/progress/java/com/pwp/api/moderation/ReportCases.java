package com.pwp.api.moderation;

import com.pwp.api.security.AccessLevel;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Очередь модератора: жалобы на одного игрока — одно «дело», сколько бы людей их ни прислало; каждая просьба о
 * помощи — своё дело. Сверху — то, что нельзя откладывать.
 */
public final class ReportCases {
    private ReportCases() {}

    public record Message(String author, boolean staff, String text, long at) {}

    public record Ticket(
            long id,
            String kind,
            String server,
            String reporterUuid,
            String reporter,
            String targetUuid,
            String target,
            String reason,
            String details,
            int hits,
            long createdAt,
            long updatedAt,
            String status,
            String claimedBy,
            String verdict,
            String handledBy,
            List<Message> messages,
            long claimedAt,
            String escalatedTo,
            String escalateReason) {

        public Ticket {
            claimedBy = claimedBy == null ? "" : claimedBy;
            escalatedTo = escalatedTo == null ? "" : escalatedTo;
            escalateReason = escalateReason == null ? "" : escalateReason;
        }

        /** Без «кто ведёт» (свои обращения игрока, обращения этого сервера без core). */
        public Ticket(
                long id,
                String kind,
                String server,
                String reporterUuid,
                String reporter,
                String targetUuid,
                String target,
                String reason,
                String details,
                int hits,
                long createdAt,
                long updatedAt,
                String status,
                String claimedBy,
                String verdict,
                String handledBy,
                List<Message> messages) {
            this(
                    id,
                    kind,
                    server,
                    reporterUuid,
                    reporter,
                    targetUuid,
                    target,
                    reason,
                    details,
                    hits,
                    createdAt,
                    updatedAt,
                    status,
                    claimedBy,
                    verdict,
                    handledBy,
                    messages,
                    0L,
                    "",
                    "");
        }

        public boolean help() {
            return TicketRules.HELP.equals(kind);
        }

        public boolean open() {
            return !"closed".equals(status);
        }

        /** Ждёт ответа: последнее слово за игроком (или админ ещё не писал). */
        public boolean awaitingReply() {
            return messages.isEmpty() || !messages.get(messages.size() - 1).staff();
        }
    }

    /**
     * Дело. {@code subject} — на кого жалуются (у помощи — кто просит); {@code tickets} — новые сверху.
     */
    public record Case(String key, boolean help, String subjectUuid, String subject, List<Ticket> tickets) {

        public List<Long> ids() {
            return tickets.stream().map(Ticket::id).toList();
        }

        /** Разных авторов: сто жалоб от одного — всё равно один голос. */
        public int reporters() {
            Set<String> set = new LinkedHashSet<>();
            for (Ticket t : tickets) set.add(t.reporterUuid().isEmpty() ? t.reporter() : t.reporterUuid());
            return set.size();
        }

        /** Причина → сколько разных авторов её назвали; самая частая первой. */
        public Map<String, Integer> reasons() {
            Map<String, Set<String>> by = new LinkedHashMap<>();
            for (Ticket t : tickets) {
                by.computeIfAbsent(t.reason(), r -> new LinkedHashSet<>()).add(t.reporter());
            }
            List<Map.Entry<String, Set<String>>> sorted = new ArrayList<>(by.entrySet());
            sorted.sort(Comparator.<Map.Entry<String, Set<String>>>comparingInt(
                            e -> -e.getValue().size())
                    .thenComparingInt(e -> -weight(e.getKey())));
            Map<String, Integer> out = new LinkedHashMap<>();
            for (var e : sorted) out.put(e.getKey(), e.getValue().size());
            return out;
        }

        public String topReason() {
            return reasons().keySet().stream().findFirst().orElse("rules");
        }

        public String claimedBy() {
            Ticket t = holder();
            return t == null ? "" : t.claimedBy();
        }

        /** Обращение дела, которое кто-то ведёт (или передал выше); null — никто. */
        private Ticket holder() {
            for (Ticket t : tickets) if (!t.claimedBy().isEmpty()) return t;
            return null;
        }

        /** Когда взято или передано выше (0 — неизвестно). */
        public long claimedAt() {
            Ticket t = holder();
            return t == null ? 0L : t.claimedAt();
        }

        /** Причина последней передачи выше: сначала у того, что ведут, иначе у любого обращения дела. */
        public String escalateReason() {
            Ticket t = holder();
            if (t != null && !t.escalateReason().isEmpty()) return t.escalateReason();
            for (Ticket x : tickets) if (!x.escalateReason().isEmpty()) return x.escalateReason();
            return "";
        }

        /** Кто ведёт дело — в виде правил {@link TicketClaim}. */
        public TicketClaim.State claimState() {
            Ticket t = holder();
            if (t == null) return new TicketClaim.State("", null);
            AccessLevel to = t.escalatedTo().isBlank() ? null : AccessLevel.parse(t.escalatedTo());
            return new TicketClaim.State(t.claimedBy(), to);
        }

        public long firstAt() {
            return tickets.stream().mapToLong(Ticket::createdAt).min().orElse(0L);
        }

        public long lastAt() {
            return tickets.stream()
                    .mapToLong(t -> Math.max(t.createdAt(), t.updatedAt()))
                    .max()
                    .orElse(0L);
        }

        public String server() {
            return tickets.isEmpty() ? "" : tickets.get(0).server();
        }

        public boolean open() {
            return tickets.stream().anyMatch(Ticket::open);
        }

        public boolean awaitingReply() {
            return help && tickets.stream().anyMatch(t -> t.open() && t.awaitingReply());
        }

        /** Срочность: помощь без ответа выше любых жалоб, дальше — тяжесть причины на число разных авторов. */
        public int score() {
            if (help) return awaitingReply() ? 1000 : 0;
            Map<String, Integer> worst = new LinkedHashMap<>();
            for (Ticket t : tickets) worst.merge(t.reporter(), weight(t.reason()), Math::max);
            int sum = 0;
            for (int w : worst.values()) sum += w;
            return sum;
        }
    }

    /** Кнопка «кто ведёт» у дела: взять, отпустить, перехватить чужое или ждать старшего уровня. */
    public enum Take {
        TAKE,
        RELEASE,
        TAKE_OVER,
        WAITS
    }

    /**
     * Что можно сделать с делом в строке «кто ведёт» (F6, как кнопки сайта).
     *
     * @param take кнопка взятия
     * @param escalateTo кому уйдёт «Передать выше»; null — кнопки нет (нет права, выше некому, уже ждёт не ниже)
     * @param escalateForce передать можно только явным перехватом: дело ведёт другой
     */
    public record Controls(Take take, AccessLevel escalateTo, boolean escalateForce) {}

    /**
     * Правила {@link TicketClaim} для исполнителя {@code me} уровня {@code level}; {@code mayEscalate} — есть право
     * {@code tickets.escalate}. Сервер всё равно проверяет сам — это только видимость кнопок.
     */
    public static Controls controls(Case c, String me, AccessLevel level, boolean mayEscalate) {
        TicketClaim.State s = c.claimState();
        Take take =
                switch (TicketClaim.take(s, me, level, false)) {
                    case ALREADY -> Take.RELEASE;
                    case HIGHER -> Take.WAITS;
                    case TAKEN -> Take.TAKE_OVER;
                    default -> Take.TAKE;
                };
        AccessLevel to = null;
        boolean force = false;
        if (mayEscalate && level != null && level.isStaff() && TicketClaim.target(level) != null) {
            TicketClaim.Result r = TicketClaim.escalate(s, me, level, "?", false);
            if (r == TicketClaim.Result.OK || r == TicketClaim.Result.TAKEN) {
                to = TicketClaim.target(level);
                force = r == TicketClaim.Result.TAKEN;
            }
        }
        return new Controls(take, to, force);
    }

    /** Готовые ответы жалобе: «смотрю», итоги разбора, «нужны доказательства/подробности», «передано», «это баг». */
    private static final List<Integer> REPORT_REPLIES = List.of(1, 2, 3, 6, 4, 5, 7, 8);

    /** Просьбе о помощи — без «меры приняты», «нарушения не нашли» и «нужны доказательства»; есть «готово». */
    private static final List<Integer> HELP_REPLIES = List.of(1, 9, 4, 5, 7, 8);

    /**
     * Номера готовых ответов F6 «Обращения» для дела (ключ lang {@code pwp_core.ticket.template.<n>}, порядок — как в
     * выпадашке). Ответ вставляется в поле и уходит игроку текстом на языке модератора.
     */
    public static List<Integer> replyTemplates(boolean help) {
        return help ? HELP_REPLIES : REPORT_REPLIES;
    }

    public static int weight(String reason) {
        return switch (reason == null ? "" : reason) {
            case "cheat" -> 5;
            case "grief", "teamkill" -> 3;
            case "toxic" -> 2;
            default -> 1;
        };
    }

    public static List<Case> group(List<Ticket> tickets) {
        List<Ticket> sorted = new ArrayList<>(tickets);
        sorted.sort(Comparator.comparingLong(Ticket::id).reversed());
        Map<String, List<Ticket>> by = new LinkedHashMap<>();
        for (Ticket t : sorted) {
            String key = t.help()
                    ? "help:" + t.id() + ":" + t.reporter()
                    : "on:" + (t.targetUuid().isEmpty() ? t.target().toLowerCase(Locale.ROOT) : t.targetUuid()) + ":"
                            + t.status();
            by.computeIfAbsent(key, k -> new ArrayList<>()).add(t);
        }
        List<Case> out = new ArrayList<>();
        for (var e : by.entrySet()) {
            Ticket first = e.getValue().get(0);
            boolean help = first.help();
            out.add(new Case(
                    e.getKey(),
                    help,
                    help ? first.reporterUuid() : first.targetUuid(),
                    help ? first.reporter() : first.target(),
                    List.copyOf(e.getValue())));
        }
        out.sort(Comparator.<Case>comparingInt(c -> -c.score()).thenComparingLong(Case::firstAt));
        return out;
    }
}
