package com.pwp.coreclient.admin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.moderation.ReportCases;
import com.pwp.api.moderation.TicketRules;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Разбор обращений из ответа сервера и общие подписи экранов модератора и игрока. */
@OnlyIn(Dist.CLIENT)
public final class TicketJson {
    private TicketJson() {}

    public static List<ReportCases.Ticket> tickets(JsonObject o) {
        List<ReportCases.Ticket> out = new ArrayList<>();
        if (!o.has("tickets") || !o.get("tickets").isJsonArray()) return out;
        for (JsonElement e : o.getAsJsonArray("tickets")) {
            JsonObject t = e.getAsJsonObject();
            List<ReportCases.Message> messages = new ArrayList<>();
            if (t.has("messages") && t.get("messages").isJsonArray()) {
                for (JsonElement me : t.getAsJsonArray("messages")) {
                    JsonObject m = me.getAsJsonObject();
                    messages.add(new ReportCases.Message(
                            str(m, "author"),
                            m.has("staff") && m.get("staff").getAsBoolean(),
                            str(m, "text"),
                            num(m, "at")));
                }
            }
            String kind = str(t, "kind").isEmpty() ? TicketRules.REPORT : str(t, "kind");
            String status = str(t, "status").isEmpty() ? "open" : str(t, "status");
            out.add(new ReportCases.Ticket(
                    num(t, "id"),
                    kind,
                    str(t, "server"),
                    str(t, "reporterUuid"),
                    str(t, "reporter"),
                    str(t, "targetUuid"),
                    str(t, "target"),
                    str(t, "reason"),
                    str(t, "details"),
                    (int) Math.max(1, num(t, "hits")),
                    num(t, "createdAt"),
                    num(t, "updatedAt"),
                    status,
                    str(t, "claimedBy"),
                    str(t, "verdict"),
                    str(t, "handledBy"),
                    messages,
                    num(t, "claimedAt"),
                    str(t, "escalatedTo"),
                    str(t, "escalateReason")));
        }
        return out;
    }

    public static Component reason(String code) {
        return Component.translatableWithFallback("pwp_core.report.reason." + code, code);
    }

    /** «только что» / «5 мин» / «3 ч» / «2 д». */
    public static Component ago(long at) {
        long min = at <= 0 ? 0 : Math.max(0, (System.currentTimeMillis() - at) / 60_000L);
        if (min < 1) return Component.translatable("pwp_core.ticket.ago.now");
        if (min < 60) return Component.translatable("pwp_core.ticket.ago.min", min);
        if (min < 24 * 60) return Component.translatable("pwp_core.ticket.ago.hour", min / 60);
        return Component.translatable("pwp_core.ticket.ago.day", min / (24 * 60));
    }

    /** «только что» / «5 мин назад»: когда что-то случилось. */
    public static Component agoBack(long at) {
        long min = at <= 0 ? 0 : Math.max(0, (System.currentTimeMillis() - at) / 60_000L);
        return min < 1 ? ago(at) : Component.translatable("pwp_core.ticket.ago.back", ago(at));
    }

    static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    static long num(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsLong() : 0L;
    }

    static List<String> strings(JsonObject o, String k) {
        List<String> out = new ArrayList<>();
        if (o.has(k) && o.get(k).isJsonArray()) {
            JsonArray a = o.getAsJsonArray(k);
            for (JsonElement e : a) out.add(e.getAsString());
        }
        return out;
    }
}
