package com.pwp.coreclient.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.network.data.PartyData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Клиентский кэш пати (тип {@link PartyData#TYPE}): сервер сам шлёт его при каждом изменении, экран «Пати» и блок
 * на «Главной» лобби только читают. Превью (/pwpui) кладёт сюда фикстуры через {@link #set}.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientParty {
    private static final Logger LOG = LoggerFactory.getLogger(ClientParty.class);

    /** Участник пати. presence — LOBBY/MATCH/OFFLINE. */
    public record Member(String id, String name, String presence, boolean leader, boolean me) {}

    /** Игрок лобби, которого можно позвать. */
    public record Online(String name, boolean inParty) {}

    /** Снимок состояния. party == null — не в пати. */
    public record State(
            boolean lobby,
            String code,
            boolean leader,
            int max,
            int queue,
            List<Member> members,
            String inviteFrom,
            int inviteSeconds,
            int inviteSize,
            List<Online> online,
            boolean lfg) {
        public boolean inParty() {
            return code != null;
        }

        public boolean hasInvite() {
            return inviteFrom != null;
        }
    }

    public static final State EMPTY = new State(false, null, false, 9, 0, List.of(), null, 0, 0, List.of(), false);

    private static volatile State state = EMPTY;
    /** Растёт при каждом новом состоянии — экраны пересобирают виджеты. */
    private static volatile int version;

    private static boolean listening;
    private static long inviteReceivedAt;

    private ClientParty() {}

    public static void init() {
        if (listening) return;
        listening = true;
        // ушли с сервера (лобби → матч и обратно) — пати этого сервера больше не наша: лобби пришлёт свою при входе,
        // матч не шлёт вовсе (иначе в матче оставался канал чата «Пати», которого там нет)
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                (net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut e) ->
                        Minecraft.getInstance().execute(() -> set(EMPTY)));
        ClientDataResponses.listen((type, json) -> {
            if (!PartyData.TYPE.equals(type)) return;
            try {
                State s = parse(JsonParser.parseString(json).getAsJsonObject());
                Minecraft.getInstance().execute(() -> set(s));
            } catch (JsonParseException | IllegalStateException | UnsupportedOperationException e) {
                LOG.warn("Пати: битый ответ", e);
            }
        });
    }

    public static State state() {
        return state;
    }

    public static int version() {
        return version;
    }

    public static void set(State s) {
        if (s.hasInvite() && !state.hasInvite()) inviteReceivedAt = net.minecraft.Util.getMillis();
        state = s;
        version++;
    }

    /** Секунд до конца приглашения сейчас (сервер прислал остаток на момент отправки). */
    public static int inviteSecondsLeft() {
        State s = state;
        if (!s.hasInvite()) return 0;
        long gone = (net.minecraft.Util.getMillis() - inviteReceivedAt) / 1000;
        return (int) Math.max(0, s.inviteSeconds() - gone);
    }

    /** Попросить состояние (вход в лобби, открытие экрана). */
    public static void request() {
        if (Minecraft.getInstance().getConnection() == null) return;
        PacketHandler.INSTANCE.sendToServer(new DataRequest(PartyData.TYPE, ""));
    }

    static State parse(JsonObject o) {
        boolean lobby = bool(o, "lobby");
        String code = null;
        boolean leader = false;
        int max = 9;
        int queue = 0;
        List<Member> members = new ArrayList<>();
        if (o.has("party") && o.get("party").isJsonObject()) {
            JsonObject p = o.getAsJsonObject("party");
            code = str(p, "code");
            leader = bool(p, "leader");
            max = p.has("max") ? p.get("max").getAsInt() : 9;
            queue = p.has("queue") ? p.get("queue").getAsInt() : 0;
            if (p.has("members") && p.get("members").isJsonArray()) {
                for (JsonElement e : p.getAsJsonArray("members")) {
                    JsonObject m = e.getAsJsonObject();
                    members.add(new Member(
                            str(m, "id"), str(m, "name"), str(m, "presence"), bool(m, "leader"), bool(m, "me")));
                }
            }
        }
        String from = null;
        int secs = 0;
        int size = 0;
        if (o.has("invite") && o.get("invite").isJsonObject()) {
            JsonObject i = o.getAsJsonObject("invite");
            from = str(i, "from");
            secs = i.has("seconds") ? i.get("seconds").getAsInt() : 0;
            size = i.has("size") ? i.get("size").getAsInt() : 0;
        }
        List<Online> online = new ArrayList<>();
        if (o.has("online") && o.get("online").isJsonArray()) {
            JsonArray a = o.getAsJsonArray("online");
            for (JsonElement e : a) {
                JsonObject m = e.getAsJsonObject();
                online.add(new Online(str(m, "name"), bool(m, "inParty")));
            }
            online.sort((x, y) -> String.CASE_INSENSITIVE_ORDER.compare(x.name(), y.name()));
        }
        return new State(
                lobby,
                code,
                leader,
                max,
                queue,
                List.copyOf(members),
                from,
                secs,
                size,
                List.copyOf(online),
                bool(o, "lfg"));
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : null;
    }

    private static boolean bool(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsBoolean();
    }

    // ───────────────────────────── фикстуры для /pwpui ─────────────────────────────

    /** Фикстура: лидер пати из 4 (один в матче, один не в сети), приглашений нет, 5 игроков онлайн. */
    public static State fixtureLeader(boolean longNames) {
        String n = longNames ? "Very_Long_Nick_16" : "";
        return new State(
                true,
                "K7QM4X",
                true,
                9,
                0,
                List.of(
                        new Member("1", longNames ? n : "PIGEO", "LOBBY", true, true),
                        new Member("2", longNames ? n + "a" : "Steve", "LOBBY", false, false),
                        new Member("3", longNames ? n + "b" : "Alex_Sniper", "MATCH", false, false),
                        new Member("4", longNames ? n + "c" : "Medic_Kate", "OFFLINE", false, false)),
                null,
                0,
                0,
                List.of(
                        new Online("Bravo_Six", false),
                        new Online("Gunner", true),
                        new Online("Kowalski", false),
                        new Online(longNames ? "Another_Long_Nick" : "Ranger", false),
                        new Online("Tank_Commander", false)),
                false);
    }

    /** Фикстура: не в пати, пришло приглашение. */
    public static State fixtureInvite() {
        return new State(
                true,
                null,
                false,
                9,
                0,
                List.of(),
                "PIGEO",
                42,
                3,
                List.of(new Online("PIGEO", true), new Online("Steve", true), new Online("Ranger", false)),
                false);
    }
}
