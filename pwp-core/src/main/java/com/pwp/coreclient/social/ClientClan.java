package com.pwp.coreclient.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.pwp.api.social.ClanJoinPolicy;
import com.pwp.api.social.ClanPermissions;
import com.pwp.api.social.ClanRules;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Клиентский кэш кланов: тип {@code clan} (мой клан, приглашения/заявки, чат) и {@code clanList} (рейтинг/поиск).
 * Сервер шлёт после каждого действия; экран «Клан» опрашивает чат, пока открыт. Превью кладёт фикстуры через {@link
 * #set}/{@link #setList}.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientClan {
    private static final Logger LOG = LoggerFactory.getLogger(ClientClan.class);
    public static final String TYPE = "clan";
    public static final String LIST_TYPE = "clanList";
    public static final String JOURNAL_TYPE = "clanJournal";

    /**
     * Боец клана; {@code recruit} — вступил меньше суток назад ({@code ClanRules.isRecruit}), {@code mutedUntil} —
     * до какого времени закрыт чат клана (видят только те, кто может мутить; иначе 0).
     */
    public record Member(
            String uuid, String name, String role, boolean recruit, long mutedUntil, String status, String map) {
        public Member(String uuid, String name, String role) {
            this(uuid, name, role, false, 0);
        }

        public Member(String uuid, String name, String role, boolean recruit, long mutedUntil) {
            this(uuid, name, role, recruit, mutedUntil, "", "");
        }

        /** Статус от core (LOBBY/MATCH/OFFLINE); пусто — старый core, где статуса нет. */
        public boolean known() {
            return status != null && !status.isEmpty();
        }

        public boolean online() {
            return com.pwp.api.social.WhereNow.online(com.pwp.api.social.WhereNow.parse(status));
        }

        public boolean inMatch() {
            return "MATCH".equals(status);
        }

        public ClanRules.Role roleEnum() {
            return ClanRules.Role.of(role);
        }

        public boolean muted(long now) {
            return mutedUntil > now;
        }
    }

    /**
     * Управление кланом («Соц-3», {@code docs/CLAN_ROLES_PLAN.md}): объявление, политика набора, заморозка
     * модерацией, мой мут и счётчики мест офицеров/заместителей для меню бойца.
     */
    public record Manage(
            String motd,
            String motdBy,
            ClanJoinPolicy.Policy policy,
            int minJoinLevel,
            String frozenReason,
            long mutedUntil,
            int officers,
            int deputies,
            int maxDeputies) {
        public static final Manage NONE = new Manage("", "", ClanJoinPolicy.Policy.REQUEST, 0, "", 0, 0, 0, 1);

        public boolean frozen() {
            return !frozenReason.isEmpty();
        }
    }

    /** Строка журнала клана (вкладка «Журнал», офицер+): событие и когда. */
    public record JournalLine(String kind, String actor, String target, String detail, long at) {}

    /** Приглашение (клан → игрок) или заявка (игрок → клан); {@code message} — «о себе» из заявки. */
    public record Request(
            long id, String kind, String clanTag, String clanName, String name, String by, String message) {
        public Request(long id, String kind, String clanTag, String clanName, String name, String by) {
            this(id, kind, clanTag, clanName, name, by, "");
        }

        public boolean invite() {
            return "invite".equals(kind);
        }
    }

    /** Строка чата; {@code source}: пусто — из игры, {@code ds} — из Discord клана, {@code sys} — событие клана. */
    public record Chat(String name, String text, long at, String source) {
        public Chat(String name, String text, long at) {
            this(name, text, at, "");
        }
    }

    /** Вариант контракта недели ({@code ClanContracts}): вид, цели трёх ступеней, прогресс клана. */
    public record ContractOption(String id, int bronze, int silver, int gold, int progress) {
        /** Взятая ступень: 0 — нет, 1 — бронза, 2 — серебро, 3 — золото. */
        public int tier() {
            if (progress >= gold) return 3;
            if (progress >= silver) return 2;
            if (progress >= bronze) return 1;
            return 0;
        }

        /** Цель следующей ступени (на золоте — золото). */
        public int nextTarget() {
            return switch (tier()) {
                case 0 -> bronze;
                case 1 -> silver;
                default -> gold;
            };
        }
    }

    /**
     * Контракт клана недели: включён ли, варианты, выбранный ({@code chosen} пусто — ещё не выбран), кто выбрал
     * (пусто при выбранном — выбран сам), награды ступеней и активные бойцы недели.
     */
    public record Contract(
            boolean enabled,
            List<ContractOption> options,
            String chosen,
            String chosenBy,
            List<Integer> rewards,
            int active,
            long endsAt) {
        public static final Contract NONE = new Contract(false, List.of(), "", "", List.of(300, 600, 1000), 0, 0);

        public ContractOption chosenOption() {
            for (ContractOption o : options) if (o.id().equals(chosen)) return o;
            return null;
        }
    }

    /** Событие журнала клана (лента «Прогресс»). */
    public record FeedLine(String kind, String actor, String target, String detail) {}

    /** Вызов клан на клан: {@code incoming} — нас вызвали; {@code state} — {@code ChallengeRules.State}. */
    public record ChallengeRow(
            long id, boolean incoming, String other, int otherElo, int teamSize, String state, long tournamentId) {}

    /**
     * «Соц-2»: уровень и опыт клана (пороги {@code ClanLevels}), что открыто уровнем, Elo вызовов, цвет тега, задания
     * недели, лента событий, вызовы и связан ли канал Discord.
     */
    public record Progress(
            boolean levels,
            long xp,
            int level,
            long levelStart,
            long nextLevelAt,
            int elo,
            int tagColor,
            int maxOfficers,
            int colorsUnlocked,
            Contract contract,
            List<FeedLine> feed,
            boolean discord,
            List<ChallengeRow> challenges,
            String tagStyle,
            String emblem,
            int active,
            String league,
            int rating,
            int stars) {
        public static final Progress NONE = new Progress(
                false,
                0,
                1,
                0,
                -1,
                1000,
                0,
                2,
                1,
                Contract.NONE,
                List.of(),
                false,
                List.of(),
                "",
                "",
                0,
                "zveno",
                0,
                0);

        /** Вид тега (core уже отдал разрешённый уровнем; старый core — один цвет {@code tagColor}). */
        public com.pwp.api.social.TagStyle style() {
            return com.pwp.api.social.TagStyle.parse(tagStyle, tagColor);
        }

        /** Герб клана (пусто у старого core — герб по умолчанию). */
        public com.pwp.api.social.ClanEmblem emblemParts() {
            return com.pwp.api.social.ClanEmblem.parse(emblem);
        }

        /** Доля пути к следующему уровню (на последнем — 1). */
        public float toNext() {
            if (nextLevelAt <= levelStart) return 1F;
            return Math.max(0F, Math.min(1F, (float) (xp - levelStart) / (float) (nextLevelAt - levelStart)));
        }
    }

    public record ClanRow(int place, String tag, String name, int members, int points, boolean recruiting) {}

    /** Мой клан; null — не в клане. */
    public record Clan(
            String tag,
            String name,
            String description,
            boolean recruiting,
            int points,
            int memberCount,
            int maxMembers,
            String role,
            List<Member> members,
            List<Request> requests,
            String pendingTag,
            String pendingName,
            long renameCooldownMs,
            Progress progress,
            Manage manage) {
        public Clan(
                String tag,
                String name,
                String description,
                boolean recruiting,
                int points,
                int memberCount,
                int maxMembers,
                String role,
                List<Member> members,
                List<Request> requests,
                String pendingTag,
                String pendingName,
                long renameCooldownMs,
                Progress progress) {
            this(
                    tag,
                    name,
                    description,
                    recruiting,
                    points,
                    memberCount,
                    maxMembers,
                    role,
                    members,
                    requests,
                    pendingTag,
                    pendingName,
                    renameCooldownMs,
                    progress,
                    Manage.NONE);
        }

        public ClanRules.Role roleEnum() {
            return ClanRules.Role.of(role);
        }

        public boolean leader() {
            return roleEnum() == ClanRules.Role.LEADER;
        }

        /** Заместитель или глава. */
        public boolean deputy() {
            ClanRules.Role r = roleEnum();
            return r != null && r.atLeast(ClanRules.Role.DEPUTY);
        }

        /** Офицер и выше. */
        public boolean officer() {
            ClanRules.Role r = roleEnum();
            return r != null && r.atLeast(ClanRules.Role.OFFICER);
        }

        /** Можно ли мне действие клана без цели (пригласить, объявление, настройки…) — та же таблица, что в core. */
        public boolean can(ClanRules.Action action) {
            return ClanPermissions.allowed(action, roleEnum(), null);
        }

        public ClanPermissions.Capacity capacity() {
            int maxOff = progress.maxOfficers() > 0 ? progress.maxOfficers() : Integer.MAX_VALUE;
            return new ClanPermissions.Capacity(manage.officers(), maxOff, manage.deputies(), manage.maxDeputies());
        }

        /** Пункты меню бойца (ПКМ в составе): что можно, что серым и почему. */
        public List<ClanPermissions.MenuItem> menuFor(Member m, String myUuid, long now) {
            return ClanPermissions.menuFor(
                    roleEnum(), m.roleEnum(), m.uuid().equalsIgnoreCase(myUuid), m.recruit(), m.muted(now), capacity());
        }
    }

    public record State(
            boolean loaded,
            boolean error,
            Clan clan,
            List<Request> myRequests,
            List<Chat> chat,
            int level,
            int minLevel,
            long cooldownMs,
            int playDays,
            int minPlayDays,
            long coins,
            long price) {
        /** Клан надо заслужить: уровень, игровые дни, Coins ({@code ClanRules.CreateNeeds}, считает core). */
        public com.pwp.api.social.ClanRules.CreateNeeds needs() {
            return new com.pwp.api.social.ClanRules.CreateNeeds(level, minLevel, playDays, minPlayDays, coins, price);
        }

        public List<Request> invites() {
            List<Request> out = new ArrayList<>();
            for (Request r : myRequests) if (r.invite()) out.add(r);
            return out;
        }
    }

    public static final State EMPTY = new State(false, false, null, List.of(), List.of(), 1, 5, 0, 0, 0, 0, 0);

    private static volatile State state = EMPTY;
    private static volatile List<ClanRow> list = List.of();
    private static volatile List<JournalLine> journal = List.of();
    private static volatile int version;
    private static boolean listening;

    private ClientClan() {}

    public static void init() {
        if (listening) return;
        listening = true;
        ClientDataResponses.listen((type, json) -> {
            if (!TYPE.equals(type) && !LIST_TYPE.equals(type) && !JOURNAL_TYPE.equals(type)) return;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                if (JOURNAL_TYPE.equals(type)) {
                    List<JournalLine> j = parseJournal(o);
                    Minecraft.getInstance().execute(() -> setJournal(j));
                } else if (TYPE.equals(type)) {
                    State s = parse(o);
                    Minecraft.getInstance().execute(() -> set(s));
                } else {
                    List<ClanRow> l = parseList(o);
                    Minecraft.getInstance().execute(() -> setList(l));
                }
            } catch (JsonParseException | IllegalStateException | UnsupportedOperationException e) {
                LOG.warn("Кланы: битый ответ {}", type, e);
            }
        });
    }

    public static State state() {
        return state;
    }

    public static List<ClanRow> list() {
        return list;
    }

    public static int version() {
        return version;
    }

    public static List<JournalLine> journal() {
        return journal;
    }

    public static void setJournal(List<JournalLine> j) {
        journal = List.copyOf(j);
        version++;
    }

    public static void requestJournal() {
        if (Minecraft.getInstance().getConnection() == null) return;
        PacketHandler.INSTANCE.sendToServer(new DataRequest(JOURNAL_TYPE, ""));
    }

    static List<JournalLine> parseJournal(JsonObject o) {
        List<JournalLine> out = new ArrayList<>();
        for (JsonElement e : arr(o, "entries")) {
            JsonObject x = e.getAsJsonObject();
            out.add(new JournalLine(str(x, "kind"), str(x, "actor"), str(x, "target"), str(x, "detail"), lng(x, "at")));
        }
        return out;
    }

    public static void set(State s) {
        state = s;
        version++;
    }

    public static void setList(List<ClanRow> l) {
        list = List.copyOf(l);
        version++;
    }

    /** Выход с сервера: клан, рейтинг и журнал — заново с нового сервера (другой аккаунт не видит чужого). */
    public static void reset() {
        state = EMPTY;
        list = List.of();
        journal = List.of();
        version++;
    }

    public static void request() {
        if (Minecraft.getInstance().getConnection() == null) return;
        PacketHandler.INSTANCE.sendToServer(new DataRequest(TYPE, ""));
    }

    public static void requestList(String query) {
        if (Minecraft.getInstance().getConnection() == null) return;
        JsonObject q = new JsonObject();
        q.addProperty("q", query == null ? "" : query);
        PacketHandler.INSTANCE.sendToServer(new DataRequest(LIST_TYPE, q.toString()));
    }

    private static String nz(String v) {
        return v == null ? "" : v;
    }

    static State parse(JsonObject o) {
        if (o.has("error")) return new State(true, true, null, List.of(), List.of(), 1, 5, 0, 0, 0, 0, 0);
        Clan clan = null;
        if (o.has("clan") && o.get("clan").isJsonObject()) {
            JsonObject c = o.getAsJsonObject("clan");
            List<Member> members = new ArrayList<>();
            for (JsonElement e : arr(c, "members")) {
                JsonObject m = e.getAsJsonObject();
                ClientStatus.read(m); // теги статуса соклановца (волна 3Б, M)
                members.add(new Member(
                        str(m, "uuid"),
                        str(m, "name"),
                        str(m, "role"),
                        bool(m, "recruit"),
                        lng(m, "mutedUntil"),
                        nz(str(m, "status")),
                        nz(str(m, "map"))));
            }
            clan = new Clan(
                    str(c, "tag"),
                    str(c, "name"),
                    str(c, "description"),
                    bool(c, "recruiting"),
                    num(c, "points"),
                    num(c, "memberCount"),
                    Math.max(1, num(c, "maxMembers")),
                    str(c, "role"),
                    members,
                    requests(arr(c, "requests")),
                    str(c, "pendingTag"),
                    str(c, "pendingName"),
                    c.has("renameCooldownMs") ? c.get("renameCooldownMs").getAsLong() : 0,
                    progress(c),
                    manage(c));
        }
        List<Chat> chat = new ArrayList<>();
        for (JsonElement e : arr(o, "chat")) {
            JsonObject m = e.getAsJsonObject();
            chat.add(new Chat(
                    str(m, "name"), str(m, "text"), m.has("at") ? m.get("at").getAsLong() : 0, str(m, "source")));
        }
        return new State(
                true,
                false,
                clan,
                requests(arr(o, "requests")),
                chat,
                Math.max(1, num(o, "level")),
                Math.max(1, num(o, "minLevel")),
                o.has("cooldownMs") ? o.get("cooldownMs").getAsLong() : 0,
                num(o, "playDays"),
                num(o, "minPlayDays"),
                o.has("coins") ? o.get("coins").getAsLong() : 0,
                o.has("price") ? o.get("price").getAsLong() : 0);
    }

    static List<ClanRow> parseList(JsonObject o) {
        List<ClanRow> out = new ArrayList<>();
        for (JsonElement e : arr(o, "data")) {
            JsonObject m = e.getAsJsonObject();
            out.add(new ClanRow(
                    num(m, "place"),
                    str(m, "tag"),
                    str(m, "name"),
                    num(m, "members"),
                    num(m, "points"),
                    bool(m, "recruiting")));
        }
        return out;
    }

    private static Progress progress(JsonObject c) {
        JsonObject q = c.has("contract") && c.get("contract").isJsonObject()
                ? c.getAsJsonObject("contract")
                : new JsonObject();
        List<ContractOption> options = new ArrayList<>();
        for (JsonElement e : arr(q, "options")) {
            JsonObject x = e.getAsJsonObject();
            int b = Math.max(1, num(x, "bronze"));
            int s = Math.max(b, num(x, "silver"));
            options.add(new ContractOption(str(x, "id"), b, s, Math.max(s, num(x, "gold")), num(x, "progress")));
        }
        List<Integer> rewards = new ArrayList<>();
        for (JsonElement e : arr(q, "rewards")) rewards.add(e.getAsInt());
        if (rewards.size() < 3) rewards = List.of(300, 600, 1000);
        Contract contract = new Contract(
                bool(q, "enabled"),
                options,
                str(q, "chosen"),
                str(q, "chosenBy"),
                rewards,
                num(q, "active"),
                lng(q, "endsAt"));
        List<FeedLine> feed = new ArrayList<>();
        for (JsonElement e : arr(c, "feed")) {
            JsonObject x = e.getAsJsonObject();
            feed.add(new FeedLine(str(x, "kind"), str(x, "actor"), str(x, "target"), str(x, "detail")));
        }
        List<ChallengeRow> ch = new ArrayList<>();
        for (JsonElement e : arr(c, "challenges")) {
            JsonObject x = e.getAsJsonObject();
            ch.add(new ChallengeRow(
                    lng(x, "id"),
                    bool(x, "incoming"),
                    str(x, "other"),
                    num(x, "otherElo"),
                    num(x, "teamSize"),
                    str(x, "state"),
                    lng(x, "tournamentId")));
        }
        return new Progress(
                bool(c, "levels"),
                lng(c, "xp"),
                Math.max(1, num(c, "level")),
                lng(c, "levelStart"),
                c.has("nextLevelAt") ? lng(c, "nextLevelAt") : -1,
                c.has("elo") ? num(c, "elo") : 1000,
                num(c, "tagColor"),
                num(c, "maxOfficers"),
                Math.max(1, num(c, "colorsUnlocked")),
                contract,
                feed,
                bool(c, "discord"),
                ch,
                str(c, "tagStyle"),
                str(c, "emblem"),
                num(c, "active"),
                c.has("league") ? str(c, "league") : "zveno",
                num(c, "rating"),
                num(c, "stars"));
    }

    private static Manage manage(JsonObject c) {
        ClanJoinPolicy.Policy policy = ClanJoinPolicy.Policy.byId(c.has("policy") ? num(c, "policy") : -1);
        return new Manage(
                str(c, "motd"),
                str(c, "motdBy"),
                policy != null ? policy : ClanJoinPolicy.of(-1, bool(c, "recruiting")),
                num(c, "minJoinLevel"),
                str(c, "frozenReason"),
                lng(c, "mutedUntil"),
                num(c, "officers"),
                num(c, "deputies"),
                c.has("maxDeputies") ? num(c, "maxDeputies") : 1);
    }

    private static long lng(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsLong() : 0;
    }

    private static List<Request> requests(JsonArray a) {
        List<Request> out = new ArrayList<>();
        for (JsonElement e : a) {
            JsonObject r = e.getAsJsonObject();
            out.add(new Request(
                    r.has("id") ? r.get("id").getAsLong() : 0,
                    str(r, "kind"),
                    str(r, "clanTag"),
                    str(r, "clanName"),
                    str(r, "name"),
                    str(r, "by"),
                    str(r, "message")));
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

    private static int num(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsInt() : 0;
    }

    private static boolean bool(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsBoolean();
    }

    // ───────────────────────────── фикстуры превью ─────────────────────────────

    /** uuid «меня» в превью (глава PIGEO в {@link #fixtureLeader}). */
    public static final String FIXTURE_ME = "00000000-0000-0000-0000-000000000001";

    /** В клане (глава, длинные ники при {@code longNames}), с заявками и чатом. */
    public static State fixtureLeader(boolean longNames) {
        String n = longNames ? "Очень_Длинный_Ник" : "Пилот";
        long muted = System.currentTimeMillis() + 40 * 60_000L;
        List<Member> members = List.of(
                new Member(FIXTURE_ME, "PIGEO", "LEADER", false, 0, "LOBBY", ""),
                new Member("00000000-0000-0000-0000-000000000006", "Kombat", "DEPUTY", false, 0, "MATCH", "fallujah"),
                new Member("00000000-0000-0000-0000-000000000002", n + "1", "OFFICER", false, 0, "LOBBY", ""),
                new Member(
                        "00000000-0000-0000-0000-000000000003",
                        "Medic_Ivan",
                        "MEMBER",
                        false,
                        muted,
                        "MATCH",
                        "fallujah"),
                new Member("00000000-0000-0000-0000-000000000004", n + "2", "MEMBER", false, 0, "OFFLINE", ""),
                new Member("00000000-0000-0000-0000-000000000005", "Sapper", "MEMBER", true, 0, "OFFLINE", ""));
        List<Request> reqs = List.of(
                new Request(
                        11,
                        "apply",
                        "ВДВ",
                        "Голубиные войска",
                        "Rookie42",
                        "Rookie42",
                        "Медик, вечером, есть микрофон"),
                new Request(12, "invite", "ВДВ", "Голубиные войска", "Sniper_Nik", "PIGEO"));
        Clan clan = new Clan(
                "ВДВ",
                longNames ? "Голубиные войска особого н" : "Голубиные войска",
                "Играем вечером, голос обязателен. Тактика, ралли, логистика.",
                true,
                214,
                6,
                50,
                "LEADER",
                members,
                reqs,
                "",
                "",
                0,
                new Progress(
                        true,
                        1240,
                        3,
                        800,
                        1600,
                        1032,
                        2,
                        3,
                        5,
                        new Contract(
                                true,
                                List.of(
                                        new ContractOption("wins_together", 2, 4, 6, 3),
                                        new ContractOption("revives", 20, 40, 60, 47),
                                        new ContractOption("fobs", 3, 6, 9, 2)),
                                // длинные строки — контракт ещё не выбран: видно кнопки «Взять» офицера
                                longNames ? "" : "revives",
                                longNames ? "" : "PIGEO",
                                List.of(300, 600, 1000),
                                4,
                                System.currentTimeMillis() + 3L * 86_400_000),
                        List.of(
                                new FeedLine("contract_tier", "", "", "revives:silver"),
                                new FeedLine("contract_chosen", "PIGEO", "", "revives"),
                                new FeedLine("level_up", "", "", "3"),
                                new FeedLine("challenge_won", "", "RU1", "+16"),
                                new FeedLine("join", "Sapper", "", "")),
                        true,
                        List.of(
                                new ChallengeRow(31, true, "SPN", 1010, 5, "PENDING", 0),
                                new ChallengeRow(32, false, "RU1", 1066, 10, "ACCEPTED", 7)),
                        "SHIMMER:2:4:ANGLE",
                        "shield:wolf:1:2",
                        4,
                        "zveno",
                        18,
                        0),
                new Manage(
                        longNames
                                ? "Тренировка в пятницу в 20:00, голос обязателен, сбор в лобби у таблицы отрядов заранее"
                                : "Тренировка в пятницу в 20:00, голос обязателен",
                        "PIGEO",
                        com.pwp.api.social.ClanJoinPolicy.Policy.REQUEST,
                        5,
                        "",
                        0,
                        1,
                        1,
                        1));
        List<Chat> chat = List.of(
                new Chat("Medic_Ivan", "Кто сегодня в 20:00?", 0),
                new Chat("", "level_up|||3", 0, "sys"),
                new Chat("PIGEO", "Я, собираю отряд на AAS", 0),
                new Chat("Kombat_DS", "Буду через 10 минут", 0, "ds"),
                new Chat(n + "1", "Беру грузовик и ФОБ", 0));
        return new State(true, false, clan, List.of(), chat, 12, 5, 0, 0, 0, 0, 0);
    }

    /** Тот же клан глазами другой роли ({@code OFFICER}, {@code MEMBER}…); {@code frozen} — заморожен модерацией. */
    public static State fixtureAs(String role, boolean frozen) {
        State base = fixtureLeader(false);
        Clan c = base.clan();
        List<Member> members = new ArrayList<>();
        for (Member m : c.members()) {
            // «я» — бывший глава PIGEO получает нужную роль, главой становится заместитель
            if (m.uuid().equals(FIXTURE_ME)) members.add(new Member(m.uuid(), m.name(), role, false, 0));
            else if ("DEPUTY".equals(m.role()) && !"LEADER".equals(role))
                members.add(new Member(m.uuid(), m.name(), "LEADER", false, 0));
            else members.add(m);
        }
        Manage mg = c.manage();
        Manage manage = frozen
                ? new Manage(
                        mg.motd(),
                        mg.motdBy(),
                        mg.policy(),
                        mg.minJoinLevel(),
                        "оскорбительное описание",
                        0,
                        mg.officers(),
                        mg.deputies(),
                        mg.maxDeputies())
                : mg;
        Clan clan = new Clan(
                c.tag(),
                c.name(),
                c.description(),
                c.recruiting(),
                c.points(),
                c.memberCount(),
                c.maxMembers(),
                role,
                members,
                c.requests(),
                c.pendingTag(),
                c.pendingName(),
                c.renameCooldownMs(),
                c.progress(),
                manage);
        return new State(
                true, false, clan, base.myRequests(), base.chat(), base.level(), base.minLevel(), 0, 0, 0, 0, 0);
    }

    /** Журнал клана: обычные события и вмешательство модерации. */
    public static List<JournalLine> fixtureJournal() {
        long now = System.currentTimeMillis();
        long h = 3_600_000L;
        return List.of(
                new JournalLine("mute", "Kombat", "Medic_Ivan", "60", now - h / 2),
                new JournalLine("motd", "PIGEO", "", "Тренировка в пятницу в 20:00, голос обязателен", now - 3 * h),
                new JournalLine("promote_deputy", "PIGEO", "Kombat", "", now - 26 * h),
                new JournalLine("settings", "PIGEO", "", "request 5", now - 27 * h),
                new JournalLine("admin_reset_text", "Модератор", "", "реклама", now - 50 * h),
                new JournalLine("join", "", "Sapper", "", now - 70 * h),
                new JournalLine("leader_auto_transfer", "OldBoss", "PIGEO", "", now - 400 * h));
    }

    /** Без клана: два приглашения и рейтинг. */
    public static State fixtureNoClan() {
        return new State(
                true,
                false,
                null,
                List.of(
                        new Request(21, "invite", "ВДВ", "Голубиные войска", "me", "PIGEO"),
                        new Request(22, "invite", "RU1", "Первый батальон", "me", "Kombat")),
                List.of(),
                6,
                5,
                0,
                4,
                7,
                1250,
                1000);
    }

    public static List<ClanRow> fixtureList() {
        return List.of(
                new ClanRow(1, "ВДВ", "Голубиные войска", 23, 412, true),
                new ClanRow(2, "RU1", "Первый батальон", 41, 388, false),
                new ClanRow(3, "SPN", "Spetsnaz Bros", 12, 120, true),
                new ClanRow(4, "UA", "Сили спротиву", 9, 66, true));
    }
}
