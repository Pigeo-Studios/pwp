package com.pwp.api.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Снимок книги пати в JSON и обратно — один формат для core (база, ответ серверам) и зеркала лобби (волна 3Б).
 * Разбор терпит мусор: неизвестное место — «не в сети», битая запись пропускается.
 */
public final class PartyJson {
    private PartyJson() {}

    public static JsonObject write(PartyBook.Snapshot s) {
        JsonObject o = new JsonObject();
        o.addProperty("revision", s.revision());
        o.addProperty("nextId", s.nextId());
        o.addProperty("now", s.now());
        o.addProperty("max", s.maxSize());
        JsonArray ps = new JsonArray();
        for (PartyBook.PartyData p : s.parties()) {
            JsonObject po = new JsonObject();
            po.addProperty("id", p.id());
            po.addProperty("code", p.code());
            po.addProperty("leader", p.leader());
            JsonArray ms = new JsonArray();
            for (PartyBook.MemberData m : p.members()) {
                JsonObject mo = new JsonObject();
                mo.addProperty("id", m.id());
                mo.addProperty("name", m.name());
                mo.addProperty("presence", m.presence().name());
                mo.addProperty("offlineSince", m.offlineSince());
                ms.add(mo);
            }
            po.add("members", ms);
            ps.add(po);
        }
        o.add("parties", ps);
        JsonArray is = new JsonArray();
        for (PartyBook.InviteData i : s.invites()) {
            JsonObject io = new JsonObject();
            io.addProperty("to", i.to());
            io.addProperty("partyId", i.partyId());
            io.addProperty("from", i.inviterName());
            io.addProperty("expiresAt", i.expiresAt());
            is.add(io);
        }
        o.add("invites", is);
        return o;
    }

    /** null — не снимок. */
    public static PartyBook.Snapshot read(JsonObject o) {
        if (o == null || !o.has("parties") || !o.get("parties").isJsonArray()) return null;
        List<PartyBook.PartyData> ps = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("parties")) {
            if (!e.isJsonObject()) continue;
            JsonObject p = e.getAsJsonObject();
            List<PartyBook.MemberData> ms = new ArrayList<>();
            if (p.has("members") && p.get("members").isJsonArray()) {
                for (JsonElement me : p.getAsJsonArray("members")) {
                    if (!me.isJsonObject()) continue;
                    JsonObject m = me.getAsJsonObject();
                    ms.add(new PartyBook.MemberData(
                            str(m, "id"), str(m, "name"), presence(str(m, "presence")), num(m, "offlineSince")));
                }
            }
            ps.add(new PartyBook.PartyData((int) num(p, "id"), str(p, "code"), str(p, "leader"), ms));
        }
        List<PartyBook.InviteData> is = new ArrayList<>();
        if (o.has("invites") && o.get("invites").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("invites")) {
                if (!e.isJsonObject()) continue;
                JsonObject i = e.getAsJsonObject();
                is.add(new PartyBook.InviteData(
                        str(i, "to"), (int) num(i, "partyId"), str(i, "from"), num(i, "expiresAt")));
            }
        }
        return new PartyBook.Snapshot(
                (int) num(o, "revision"), (int) num(o, "nextId"), num(o, "now"), (int) num(o, "max"), ps, is);
    }

    static PartyBook.Presence presence(String s) {
        try {
            return PartyBook.Presence.valueOf(s.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return PartyBook.Presence.OFFLINE;
        }
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static long num(JsonObject o, String k) {
        JsonElement e = o.get(k);
        try {
            return e != null && e.isJsonPrimitive() ? e.getAsLong() : 0;
        } catch (NumberFormatException ex) {
            return 0;
        }
    }
}
