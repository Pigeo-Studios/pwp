package com.pwp.coreclient.admin;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.feedback.FeedbackContact;
import com.pwp.api.feedback.FeedbackStatus;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Разбор багов и идей из ответа сервера и общие подписи экранов игрока и админа. */
@OnlyIn(Dist.CLIENT)
public final class FeedbackJson {
    private FeedbackJson() {}

    /** Реплика; {@code status} не пуст — этой репликой админ сменил статус. */
    public record Message(String author, boolean staff, String text, String status, long at) {}

    public record Entry(
            long id,
            String kind,
            String name,
            String text,
            String status,
            String contact,
            List<Message> messages,
            long createdAt,
            long updatedAt,
            String server,
            String map,
            String mode,
            String pos,
            String versions) {
        /** Незаконченный: можно дописать. */
        public boolean open() {
            FeedbackStatus s = FeedbackStatus.parse(status);
            return s != null && !s.finished();
        }

        /** Последнее слово за игроком (или ещё никто не отвечал). */
        public boolean awaitingReply() {
            return messages.isEmpty() || !messages.get(messages.size() - 1).staff();
        }
    }

    /** {@code {items: [...]}} от core; порядок сохраняется (новые сверху). */
    public static List<Entry> items(JsonObject o) {
        List<Entry> out = new ArrayList<>();
        if (o == null || !o.has("items") || !o.get("items").isJsonArray()) return out;
        for (JsonElement e : o.getAsJsonArray("items")) {
            JsonObject f = e.getAsJsonObject();
            List<Message> messages = new ArrayList<>();
            if (f.has("messages") && f.get("messages").isJsonArray()) {
                for (JsonElement me : f.getAsJsonArray("messages")) {
                    JsonObject m = me.getAsJsonObject();
                    messages.add(new Message(
                            TicketJson.str(m, "author"),
                            m.has("staff") && m.get("staff").getAsBoolean(),
                            TicketJson.str(m, "text"),
                            TicketJson.str(m, "status"),
                            TicketJson.num(m, "at")));
                }
            }
            out.add(new Entry(
                    TicketJson.num(f, "id"),
                    TicketJson.str(f, "kind"),
                    TicketJson.str(f, "name"),
                    TicketJson.str(f, "text"),
                    TicketJson.str(f, "status"),
                    TicketJson.str(f, "contact"),
                    messages,
                    TicketJson.num(f, "createdAt"),
                    TicketJson.num(f, "updatedAt"),
                    TicketJson.str(f, "server"),
                    TicketJson.str(f, "map"),
                    TicketJson.str(f, "mode"),
                    TicketJson.str(f, "pos"),
                    TicketJson.str(f, "versions")));
        }
        return out;
    }

    /** «Баг #5» / «Идея #6». */
    public static Component title(Entry e) {
        return Component.translatable("pwp_core.feedback.item." + e.kind(), "#" + e.id());
    }

    public static Component status(String code) {
        return Component.translatableWithFallback("pwp_core.feedback.status." + code, code);
    }

    /** «Telegram: ник» или null, если связи нет. */
    public static Component contact(String packed) {
        String type = FeedbackContact.type(packed);
        return type.isEmpty()
                ? null
                : Component.translatable("pwp_core.feedback.contact." + type, FeedbackContact.nick(packed));
    }
}
