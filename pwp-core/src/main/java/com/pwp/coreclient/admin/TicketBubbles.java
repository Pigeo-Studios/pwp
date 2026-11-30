package com.pwp.coreclient.admin;

import com.pwp.api.moderation.ReportCases;
import com.pwp.coreclient.ui.UIChat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Обращение любого вида → переписка пузырями. {@code staffView}: у админа свои реплики — админские и игрок подписан
 * ником; у игрока свои — его, подписаны «Вы».
 */
@OnlyIn(Dist.CLIENT)
public final class TicketBubbles {
    private TicketBubbles() {}

    /** {@code same} — реплики с равным ключом показываются один раз (ответ на дело уходит в каждую жалобу). */
    private record Timed(long at, String same, UIChat.Bubble bubble) {}

    /** Все жалобы дела одной лентой по времени (админ). */
    public static List<UIChat.Bubble> of(ReportCases.Case c) {
        List<Timed> out = new ArrayList<>();
        for (ReportCases.Ticket t : c.tickets()) add(out, t, true);
        return ordered(out);
    }

    public static List<UIChat.Bubble> of(ReportCases.Ticket t, boolean staffView) {
        List<Timed> out = new ArrayList<>();
        add(out, t, staffView);
        return ordered(out);
    }

    public static List<UIChat.Bubble> of(FeedbackJson.Entry e, boolean staffView) {
        List<Timed> out = new ArrayList<>();
        out.add(player(e.createdAt(), "first:" + e.id(), e.name(), e.text(), staffView));
        for (FeedbackJson.Message m : e.messages()) {
            String id = m.at() + ":" + m.author() + ":" + m.text() + ":" + m.status();
            if (!m.status().isEmpty()) {
                out.add(new Timed(
                        m.at(),
                        "status:" + id,
                        UIChat.Bubble.note(Component.translatable(
                                "pwp_core.chat.status", m.author(), FeedbackJson.status(m.status())))));
            }
            if (m.text().isEmpty()) continue;
            out.add(
                    m.staff()
                            ? staff(m.at(), id, m.author(), m.text(), staffView)
                            : player(m.at(), id, m.author(), m.text(), staffView));
        }
        return ordered(out);
    }

    private static void add(List<Timed> out, ReportCases.Ticket t, boolean staffView) {
        Component first = t.help()
                ? Component.literal(t.details())
                : t.details().isEmpty()
                        ? TicketJson.reason(t.reason())
                        : TicketJson.reason(t.reason()).copy().append(": " + t.details());
        if (t.hits() > 1) first = first.copy().append(" ×" + t.hits());
        out.add(new Timed(
                t.createdAt(),
                "first:" + t.id(),
                new UIChat.Bubble(header(who(t.reporter(), staffView), t.createdAt()), first, !staffView)));
        for (ReportCases.Message m : t.messages()) {
            String id = m.author() + ":" + m.text() + ":" + m.at();
            out.add(
                    m.staff()
                            ? staff(m.at(), "staff:" + id, m.author(), m.text(), staffView)
                            : player(m.at(), t.id() + ":" + id, m.author(), m.text(), staffView));
        }
        if (!t.open()) {
            Component verdict = t.verdict().isEmpty()
                    ? Component.translatable("pwp_core.community.state.closed")
                    : Component.translatable("pwp_core.ticket.verdict." + t.verdict());
            out.add(new Timed(
                    Math.max(t.updatedAt(), t.createdAt()),
                    "closed:" + t.handledBy() + ":" + t.verdict(),
                    UIChat.Bubble.note(Component.translatable("pwp_core.chat.status", t.handledBy(), verdict))));
        }
    }

    private static Component who(String name, boolean staffView) {
        return staffView ? Component.literal(name) : Component.translatable("pwp_core.chat.you");
    }

    private static Component header(Component who, long at) {
        return at <= 0 ? who : who.copy().append(" · ").append(TicketJson.ago(at));
    }

    private static Timed player(long at, String same, String name, String text, boolean staffView) {
        return new Timed(
                at, same, new UIChat.Bubble(header(who(name, staffView), at), Component.literal(text), !staffView));
    }

    private static Timed staff(long at, String same, String name, String text, boolean staffView) {
        return new Timed(
                at, same, new UIChat.Bubble(header(Component.literal(name), at), Component.literal(text), staffView));
    }

    private static List<UIChat.Bubble> ordered(List<Timed> items) {
        items.sort(Comparator.comparingLong(Timed::at)); // устойчивая: равное время — в порядке добавления
        Set<String> seen = new HashSet<>();
        List<UIChat.Bubble> out = new ArrayList<>(items.size());
        for (Timed t : items) if (seen.add(t.same())) out.add(t.bubble());
        return out;
    }
}
