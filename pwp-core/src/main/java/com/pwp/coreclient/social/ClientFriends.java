package com.pwp.coreclient.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Клиентский кэш друзей ({@code docs/SOCIAL_PLAN.md} §6.2): тип {@code friends} (друзья со статусом, заявки, блок-лист,
 * недавние соратники) и {@code friendChat} (переписка с выбранным другом). Сервер шлёт после действий и новых ЛС;
 * экран «Друзья» опрашивает, пока открыт. Превью кладёт фикстуры через {@link #set}/{@link #setChat}.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientFriends {
    private static final Logger LOG = LoggerFactory.getLogger(ClientFriends.class);
    public static final String TYPE = "friends";
    public static final String CHAT_TYPE = "friendChat";

    /** Друг: статус {@code LOBBY|MATCH|OFFLINE}; в матче — карта и режим. */
    public record Friend(String uuid, String name, String status, String map, String mode, long lastJoin) {
        public boolean online() {
            return !"OFFLINE".equals(status);
        }

        public boolean inMatch() {
            return "MATCH".equals(status);
        }
    }

    /** Игрок в списке (заявка, блок, недавний соратник): {@code ally} — был в одной команде. */
    public record Person(String uuid, String name, long at, boolean ally) {}

    public record Message(String from, String fromName, String text, long at) {}

    public record State(
            boolean loaded,
            boolean error,
            List<Friend> friends,
            List<Person> incoming,
            List<Person> outgoing,
            List<Person> blocked,
            List<Person> recent,
            int maxFriends,
            boolean dm,
            boolean canJoin) {
        public boolean isFriend(String uuid) {
            for (Friend f : friends) if (f.uuid().equalsIgnoreCase(uuid)) return true;
            return false;
        }

        public int onlineCount() {
            int n = 0;
            for (Friend f : friends) if (f.online()) n++;
            return n;
        }
    }

    public record Chat(String other, List<Message> messages) {}

    public static final State EMPTY =
            new State(false, false, List.of(), List.of(), List.of(), List.of(), List.of(), 100, true, false);

    private static volatile State state = EMPTY;
    private static volatile Chat chat = new Chat("", List.of());
    private static volatile int version;
    private static boolean listening;

    private ClientFriends() {}

    public static void init() {
        if (listening) return;
        listening = true;
        ClientDataResponses.listen((type, json) -> {
            if (!TYPE.equals(type) && !CHAT_TYPE.equals(type)) return;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                if (TYPE.equals(type)) {
                    State s = parse(o);
                    Minecraft.getInstance().execute(() -> set(s));
                } else {
                    Chat c = parseChat(o);
                    Minecraft.getInstance().execute(() -> setChat(c));
                }
            } catch (JsonParseException | IllegalStateException | UnsupportedOperationException e) {
                LOG.warn("Друзья: битый ответ {}", type, e);
            }
        });
    }

    public static State state() {
        return state;
    }

    public static Chat chat() {
        return chat;
    }

    public static int version() {
        return version;
    }

    public static void set(State s) {
        state = s;
        version++;
    }

    public static void setChat(Chat c) {
        chat = c;
        version++;
    }

    /** Выход с сервера: друзья и переписка — заново с нового сервера (другой аккаунт не видит чужого). */
    public static void reset() {
        state = EMPTY;
        chat = new Chat("", List.of());
        version++;
    }

    public static void request() {
        if (Minecraft.getInstance().getConnection() == null) return;
        PacketHandler.INSTANCE.sendToServer(new DataRequest(TYPE, ""));
    }

    public static void requestChat(String other) {
        if (Minecraft.getInstance().getConnection() == null || other == null || other.isEmpty()) return;
        JsonObject q = new JsonObject();
        q.addProperty("other", other);
        PacketHandler.INSTANCE.sendToServer(new DataRequest(CHAT_TYPE, q.toString()));
    }

    static State parse(JsonObject o) {
        if (o.has("error"))
            return new State(true, true, List.of(), List.of(), List.of(), List.of(), List.of(), 100, true, false);
        List<Friend> friends = new ArrayList<>();
        for (JsonElement e : arr(o, "friends")) {
            JsonObject f = e.getAsJsonObject();
            ClientStatus.read(f); // теги статуса: «Ищу пати», пати, режим (волна 3Б, M)
            friends.add(new Friend(
                    str(f, "uuid").toLowerCase(Locale.ROOT),
                    str(f, "name"),
                    str(f, "status").isEmpty() ? "OFFLINE" : str(f, "status"),
                    str(f, "map"),
                    str(f, "mode"),
                    lng(f, "lastJoin")));
        }
        // в сети — выше, затем по нику
        friends.sort((a, b) ->
                a.online() != b.online() ? (a.online() ? -1 : 1) : a.name().compareToIgnoreCase(b.name()));
        return new State(
                true,
                false,
                friends,
                people(arr(o, "incoming")),
                people(arr(o, "outgoing")),
                people(arr(o, "blocked")),
                people(arr(o, "recent")),
                o.has("maxFriends") ? o.get("maxFriends").getAsInt() : 100,
                !o.has("dm") || o.get("dm").getAsBoolean(),
                o.has("canJoin") && o.get("canJoin").getAsBoolean());
    }

    static Chat parseChat(JsonObject o) {
        List<Message> out = new ArrayList<>();
        for (JsonElement e : arr(o, "messages")) {
            JsonObject m = e.getAsJsonObject();
            out.add(new Message(
                    str(m, "from").toLowerCase(Locale.ROOT), str(m, "fromName"), str(m, "text"), lng(m, "at")));
        }
        return new Chat(str(o, "other").toLowerCase(Locale.ROOT), out);
    }

    private static List<Person> people(JsonArray a) {
        List<Person> out = new ArrayList<>();
        for (JsonElement e : a) {
            JsonObject p = e.getAsJsonObject();
            out.add(new Person(
                    str(p, "uuid").toLowerCase(Locale.ROOT),
                    str(p, "name"),
                    lng(p, "at"),
                    p.has("ally") && p.get("ally").getAsBoolean()));
        }
        return out;
    }

    private static JsonArray arr(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray();
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static long lng(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsLong() : 0;
    }

    // ───────────────────────────── фикстуры превью ─────────────────────────────

    public static State fixture(boolean longNames) {
        String n = longNames ? "Очень_Длинный_Ник" : "Пилот";
        List<Friend> friends = List.of(
                new Friend("00000000-0000-0000-0000-000000000002", "Medic_Ivan", "MATCH", "fallujah", "aas", 0),
                new Friend("00000000-0000-0000-0000-000000000003", n, "LOBBY", "", "", 0),
                new Friend("00000000-0000-0000-0000-000000000004", "Sapper", "OFFLINE", "", "", 1_700_000_000_000L),
                new Friend("00000000-0000-0000-0000-000000000005", "Kombat", "OFFLINE", "", "", 0));
        return new State(
                true,
                false,
                friends,
                List.of(new Person("00000000-0000-0000-0000-000000000011", "Rookie42", 0, false)),
                List.of(new Person("00000000-0000-0000-0000-000000000012", "Sniper_Nik", 0, false)),
                List.of(new Person("00000000-0000-0000-0000-000000000013", "Toxic_Guy", 0, false)),
                List.of(
                        new Person("00000000-0000-0000-0000-000000000021", "Tanker_Ura", 0, true),
                        new Person("00000000-0000-0000-0000-000000000022", "Enemy_Pro", 0, false)),
                100,
                true,
                true);
    }

    public static Chat fixtureChat() {
        return new Chat(
                "00000000-0000-0000-0000-000000000002",
                List.of(
                        new Message(
                                "00000000-0000-0000-0000-000000000002",
                                "Medic_Ivan",
                                "Заходи на Фаллуджу, у нас место в отряде",
                                0),
                        new Message("me", "PIGEO", "Иду, через минуту", 0)));
    }
}
