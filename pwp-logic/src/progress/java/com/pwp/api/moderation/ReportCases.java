package com.pwp.api.moderation;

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
            List<Message> messages) {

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
            for (Ticket t : tickets) if (!t.claimedBy().isEmpty()) return t.claimedBy();
            return "";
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
