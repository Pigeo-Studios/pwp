package com.pwp.core.social;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.social.PartyBook;
import com.pwp.api.social.PartyJson;
import com.pwp.api.social.SocialConfig;
import com.pwp.core.db.SocialConfigStore;
import com.pwp.core.events.EventHub;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Пати в core (волна 3Б, шаг H): одна книга {@link PartyBook} на всех — игра, лаунчер, сайт. Лобби держит зеркало из
 * {@code POST /api/v1/party/state} и шлёт действия {@code POST /api/v1/party/action}; кабинет и лаунчер — через
 * {@code /me/party/*} и {@code /launcher/party/*}. Правила — те же {@code PartyBook} (pwp-logic), второго слоя нет.
 *
 * <p>Время книги — тики {@code millis / 50}. Где участник — {@link #where}: игра (heartbeat {@link Presence}), лобби
 * сам называет своих (болванчики под тест-флагом), лаунчер или сайт — «в сети вне игры» ({@code APP}). Книга
 * сохраняется в {@code party_state} при каждом изменении — перезапуск core пати не роняет.
 */
public final class PartyHub {
    private static final Logger LOG = LoggerFactory.getLogger(PartyHub.class);

    /** Кого лобби назвало «у меня» (болванчики под флагом и игроки) — свежее этого считается. */
    static final long REPORT_MS = 15_000;

    /** Хранилище снимка (шов для тестов). */
    public interface Store {
        String load() throws Exception;

        void save(String json, long now) throws Exception;
    }

    /** Кого зовут: uuid и ник из базы; null — не найден. */
    public interface Lookup {
        String[] byName(String name) throws Exception;
    }

    /** Блок друзей в любую сторону (шов для тестов). */
    public interface Blocks {
        boolean blockedEither(String a, String b) throws Exception;
    }

    public static volatile Store store;
    public static volatile Lookup lookup = name -> null;
    public static volatile Blocks blocks = (a, b) -> false;

    /** Приватность цели приглашения: код отказа ({@code privacy}) или null (шов для тестов). */
    public interface Gate {
        String inviteDeny(String actor, String target) throws Exception;
    }

    public static volatile Gate gate = (a, b) -> null;

    private static final PartyBook BOOK = new PartyBook();
    private static final Map<String, Long> REPORTED = new ConcurrentHashMap<>();
    /**
     * «Ищу пати» (волна 3Б, M): кто включил. В памяти — перезапуск core снимает флаг; сам снимается, когда человек
     * вошёл в пати или вышел из сети ({@code StatusLine.keepLfg}).
     */
    private static final Set<String> LFG = ConcurrentHashMap.newKeySet();
    private static int savedRevision = -1;

    private PartyHub() {}

    static long ticks(long millis) {
        return millis / 50;
    }

    /** Загрузить сохранённую книгу и тикать раз в секунду. */
    public static void start() {
        load();
        Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread t = new Thread(r, "party-hub");
                    t.setDaemon(true);
                    return t;
                })
                .scheduleAtFixedRate(PartyHub::tickSafe, 1, 1, TimeUnit.SECONDS);
    }

    static synchronized void load() {
        Store s = store;
        if (s == null) return;
        try {
            String json = s.load();
            if (json == null || json.isBlank()) return;
            PartyBook.Snapshot snap = PartyJson.read(JsonParser.parseString(json).getAsJsonObject());
            if (snap != null) BOOK.load(snap, ticks(System.currentTimeMillis()));
            savedRevision = BOOK.revision();
        } catch (Exception e) {
            LOG.warn("Пати: сохранённая книга не прочитана — начинаем с пустой", e);
        }
    }

    private static void tickSafe() {
        try {
            tick(System.currentTimeMillis());
        } catch (RuntimeException e) {
            LOG.warn("Пати: тик не прошёл", e);
        }
    }

    /** Раз в секунду: лимиты админа, где участники, истёкшие приглашения и пропавшие, сохранение. */
    static synchronized void tick(long nowMs) {
        SocialConfig c = SocialConfigStore.get();
        BOOK.limits(
                c.get(SocialConfig.PARTY_MAX),
                c.get(SocialConfig.PARTY_INVITE_SEC) * 20L,
                c.get(SocialConfig.PARTY_OFFLINE_MIN) * 1200L);
        long now = ticks(nowMs);
        Set<String> before = new LinkedHashSet<>();
        for (PartyBook.Party p : BOOK.parties()) {
            for (PartyBook.Member m : p.members()) {
                before.add(m.id);
                BOOK.presence(m.id, where(m.id, nowMs), now);
            }
        }
        int rev = BOOK.revision();
        List<String> removed = BOOK.tick(now);
        if (BOOK.revision() != rev) notifyChanged(before);
        for (String id : removed) LOG.info("Пати: {} выбыл — давно не в сети", id);
        dropStaleLfg(nowMs);
        save(nowMs);
    }

    /** «Ищу пати» держится, пока человек в сети и не в пати; снятый — событие ему (лаунчер и сайт перечитают). */
    private static void dropStaleLfg(long nowMs) {
        for (String u : List.copyOf(LFG)) {
            if (lfgHolds(u, nowMs)) continue;
            LFG.remove(u);
            notifyChanged(List.of(u));
        }
    }

    private static boolean lfgHolds(String u, long nowMs) {
        boolean online = where(u, nowMs) != PartyBook.Presence.OFFLINE;
        return com.pwp.api.social.StatusLine.keepLfg(
                true,
                online ? com.pwp.api.social.WhereNow.Status.ONLINE : com.pwp.api.social.WhereNow.Status.OFFLINE,
                BOOK.partyOf(u) != null);
    }

    /** Включён ли «Ищу пати» (и держится ли сейчас). */
    public static boolean lfg(String uuid, long nowMs) {
        String u = norm(uuid);
        return LFG.contains(u) && lfgHolds(u, nowMs);
    }

    /** Размер пати человека и предел: {@code {size, max}}; не в пати — null. */
    public static synchronized int[] partySize(String uuid) {
        PartyBook.Party p = BOOK.partyOf(norm(uuid));
        return p == null ? null : new int[] {p.size(), BOOK.maxSize()};
    }

    /** Код пати человека («» — не в пати): из него лаунчер делает непрозрачный id пати для Discord. */
    public static synchronized String partyCode(String uuid) {
        PartyBook.Party p = BOOK.partyOf(norm(uuid));
        return p == null || p.code == null ? "" : p.code;
    }

    private static void save(long nowMs) {
        Store s = store;
        if (s == null || BOOK.revision() == savedRevision) return;
        try {
            s.save(PartyJson.write(BOOK.snapshot(ticks(nowMs))).toString(), nowMs);
            savedRevision = BOOK.revision();
        } catch (Exception e) {
            LOG.warn("Пати: книга не сохранена (повтор на следующем тике)", e);
        }
    }

    /** Где человек для книги пати: игра → лобби/матч, лобби назвало сам → лобби, лаунчер/сайт → «в сети». */
    public static PartyBook.Presence where(String uuid, long nowMs) {
        String u = norm(uuid);
        Presence.Where w = Presence.of(u, nowMs);
        if (w != null) return w.lobby() ? PartyBook.Presence.LOBBY : PartyBook.Presence.MATCH;
        Long r = REPORTED.get(u);
        if (r != null && nowMs - r < REPORT_MS) return PartyBook.Presence.LOBBY;
        if (Presence.app(u, nowMs) != null) return PartyBook.Presence.APP;
        return PartyBook.Presence.OFFLINE;
    }

    // ───────────────────────────── серверам ─────────────────────────────

    /**
     * Опрос лобби: {@code present} — кто у лобби на месте (болванчики под тест-флагом тоже), {@code since} — ревизия
     * его зеркала. Та же ревизия — только {@code revision}, иначе весь снимок.
     */
    public static synchronized JsonObject state(Collection<String> present, int since, long nowMs) {
        for (String u : present) REPORTED.put(norm(u), nowMs);
        REPORTED.values().removeIf(t -> nowMs - t > REPORT_MS * 4);
        JsonObject o;
        if (since == BOOK.revision()) {
            o = new JsonObject();
            o.addProperty("revision", since);
        } else o = PartyJson.write(BOOK.snapshot(ticks(nowMs)));
        // «Ищу пати» ревизию книги не двигает — список идёт в каждом ответе (зеркало лобби показывает его своим)
        com.google.gson.JsonArray lfg = new com.google.gson.JsonArray();
        for (String u : LFG) if (lfgHolds(u, nowMs)) lfg.add(u);
        o.add("lfg", lfg);
        return o;
    }

    // ───────────────────────────── действия ─────────────────────────────

    /** Итог действия: {@code deny} — ключ lang отказа ({@code pwp_core.party.deny.<код>}), иначе null. */
    public record Result(String deny, String targetName) {
        public boolean ok() {
            return deny == null;
        }

        /** Код без префикса — для сайта и лаунчера. */
        public String code() {
            return deny == null ? null : deny.startsWith(PartyBook.DENY) ? deny.substring(PartyBook.DENY.length()) : deny;
        }
    }

    /**
     * Действие человека над пати. {@code fromServer} — пришло от игрового сервера (ему верим uuid цели и флаг
     * болванчика); из кабинета и лаунчера цель — только ник из базы.
     */
    public static synchronized Result act(
            String actor, String actorName, String action, JsonObject body, boolean fromServer, long nowMs)
            throws Exception {
        actor = norm(actor);
        long now = ticks(nowMs);
        tick(nowMs); // где все — свежее, лимиты — текущие
        Set<String> touched = new LinkedHashSet<>(members(actor));
        BOOK.rename(actor, actorName);
        String deny;
        String targetName = null;
        switch (action == null ? "" : action) {
            case "create" -> deny = BOOK.create(actor, actorName);
            case "invite" -> {
                String[] t = target(body, fromServer);
                if (t == null) {
                    deny = PartyBook.DENY + "offline";
                    break;
                }
                targetName = t[1];
                if (blocks.blockedEither(actor, t[0])) {
                    deny = PartyBook.DENY + "blocked";
                    break;
                }
                String closed = fromServer && bool(body, "bot") ? null : gate.inviteDeny(actor, t[0]);
                if (closed != null) {
                    deny = PartyBook.DENY + closed;
                    break;
                }
                boolean bot = fromServer && bool(body, "bot");
                deny = BOOK.invite(actor, actorName, t[0], where(t[0], nowMs) != PartyBook.Presence.OFFLINE, bot, now);
                if (deny == null) {
                    SocialEvents.direct("party_invite", actor, actorName, t[0], nowMs);
                    EventHub.INSTANCE.publishTo(t[0], "party", Map.of("kind", "invite", "from", actorName));
                }
            }
            case "answer" -> {
                PartyBook.Invite inv = BOOK.inviteOf(actor, now);
                if (inv != null) touched.addAll(memberIds(inv.partyId()));
                if (bool(body, "accept")) deny = BOOK.accept(actor, actorName, now);
                else {
                    BOOK.decline(actor);
                    deny = null;
                }
            }
            case "join" -> {
                deny = BOOK.joinByCode(actor, actorName, str(body, "code"));
            }
            case "leave" -> deny = BOOK.leave(actor);
            case "kick" -> deny = BOOK.kick(actor, norm(str(body, "target")));
            case "promote" -> deny = BOOK.promote(actor, norm(str(body, "target")));
            case "code" -> deny = BOOK.newCode(actor);
            case "disband" -> deny = BOOK.disband(actor);
            case "lfg" -> {
                // «Ищу пати» — свой выбор; в пати не нужен, вне сети не держится
                if (!bool(body, "on")) {
                    LFG.remove(actor);
                    deny = null;
                } else if (BOOK.partyOf(actor) != null) deny = PartyBook.DENY + "already_in_party";
                else {
                    LFG.add(actor); // не в сети — тик снимет флаг сам
                    deny = null;
                }
            }
            default -> deny = PartyBook.DENY + "unknown";
        }
        if (BOOK.partyOf(actor) != null) LFG.remove(actor); // вошёл в пати — флаг снят
        if (deny == null) {
            BOOK.presence(actor, where(actor, nowMs), now);
            touched.addAll(members(actor));
            touched.add(actor);
            notifyChanged(touched);
            save(nowMs);
        }
        return new Result(deny, targetName);
    }

    /** Вид пати человека для кабинета и лаунчера (тот же, что видит игра). */
    public static synchronized Map<String, Object> view(String uuid, long nowMs) {
        String me = norm(uuid);
        long now = ticks(nowMs);
        Map<String, Object> out = new LinkedHashMap<>();
        PartyBook.Party p = BOOK.partyOf(me);
        if (p != null) {
            Map<String, Object> po = new LinkedHashMap<>();
            po.put("code", p.code);
            po.put("leader", me.equals(p.leader));
            po.put("max", BOOK.maxSize());
            List<Map<String, Object>> ms = new ArrayList<>();
            for (PartyBook.Member m : p.members()) {
                Map<String, Object> mo = new LinkedHashMap<>();
                mo.put("uuid", m.id);
                mo.put("name", m.name);
                mo.put("presence", m.presence.name());
                mo.put("leader", m.id.equals(p.leader));
                mo.put("me", m.id.equals(me));
                ms.add(mo);
            }
            po.put("members", ms);
            out.put("party", po);
        }
        PartyBook.Invite inv = BOOK.inviteOf(me, now);
        if (inv != null) {
            PartyBook.Party ip = BOOK.party(inv.partyId());
            out.put("invite", Map.of(
                    "from", inv.inviterName(), "seconds", inv.secondsLeft(now), "size", ip == null ? 0 : ip.size()));
        }
        out.put("lfg", lfg(me, nowMs));
        return out;
    }

    // ───────────────────────────── внутреннее ─────────────────────────────

    /** Всем затронутым — событие «пати поменялась» (лаунчер и сайт перечитают вид). */
    private static void notifyChanged(Collection<String> ids) {
        for (String id : ids) {
            if (id.length() == 36) EventHub.INSTANCE.publishTo(id, "party", Map.of("kind", "changed"));
        }
    }

    private static List<String> members(String id) {
        PartyBook.Party p = BOOK.partyOf(id);
        return p == null ? List.of() : p.memberIds();
    }

    private static List<String> memberIds(int partyId) {
        PartyBook.Party p = BOOK.party(partyId);
        return p == null ? List.of() : p.memberIds();
    }

    /** uuid и ник цели: от сервера — как прислал (болванчик в базе не живёт), иначе — по нику из базы. */
    private static String[] target(JsonObject body, boolean fromServer) throws Exception {
        String uuid = norm(str(body, "target"));
        String name = str(body, "name");
        if (fromServer && uuid.length() == 36) return new String[] {uuid, name.isEmpty() ? "?" : name};
        if (name.isEmpty()) return null;
        String[] t = lookup.byName(name);
        return t == null ? null : new String[] {norm(t[0]), t[1]};
    }

    /** Только для тестов. */
    static synchronized void reset() {
        BOOK.load(new PartyBook.Snapshot(0, 1, 0, PartyBook.MAX_SIZE, List.of(), List.of()), 0);
        REPORTED.clear();
        LFG.clear();
        savedRevision = -1;
    }

    private static String norm(String u) {
        return u == null ? "" : u.trim().toLowerCase(Locale.ROOT);
    }

    private static String str(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    private static boolean bool(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsBoolean();
    }
}
