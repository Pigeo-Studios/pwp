package com.pwp.coreclient.gui.screens.tabs;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pwp.coreclient.PlayerData;
import com.pwp.coreclient.gui.screens.PWPLobbyScreen;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.hub.HubBento;
import com.pwp.coreclient.hub.HubCovers;
import com.pwp.coreclient.hub.HubTile;
import com.pwp.coreclient.hub.PwpHub;
import com.pwp.coreclient.lobby.LobbyHome;
import com.pwp.coreclient.network.ClientResponseCache;
import com.pwp.coreclient.network.LobbyStatePacket;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIMath;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * «Главная» лобби — плитки как в «Меню PWP» (решение владельца 09.12, docs/ui-mocks/lobby.md, вариант A): те же
 * {@link HubTile} и {@link HubBento}, та же иерархия — большая плитка «Сейчас» и плитки поменьше вокруг.
 *
 * <ul>
 *   <li>«Сейчас» ({@link LobbyHome}): этап крупно («Выбор карты · 0:45», «Матч идёт»), ход «Игроки › Карта › Режим ›
 *       Стороны › Бой», картинка карты фоном и значок режима, одна строка подробностей; главное действие —
 *       кнопкой в углу («Голосовать» / «В бой»), нажать нечего — строка «чего ждём» вместо подробностей;
 *   <li>«Стрельбище», «Задания», «Пати» — карточки «Меню PWP» (их обложки и живые строки, открываются так же);
 *   <li>«Профиль» и «Лидеры» — свои плитки, ведут в разделы лобби; «Меню PWP» — плитка в конце.
 * </ul>
 *
 * Данные — только LobbyStatePacket и ответы DataRequest; в превью ({@code /pwpui}) — фикстуры.
 */
public class HomeTabRenderer implements LobbyTabView {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(HomeTabRenderer.class);
    private static final int TILE_MIN_W = 104;
    private static final int MAX_COLS = 4;

    /** Пороги сбора игроков с сервера (тип {@code lobbySeeding}); -1 — ещё не пришли. */
    private static volatile int seedingBelow = -1;

    private static volatile int warmupBelow = 6;
    /** Разминку / «Плацдарм» объявила выбранная карта (до выбора — любая карта голосования); тип {@code lobbySeeding}. */
    private static volatile boolean warmupDeclared = true;

    private static volatile boolean microDeclared = true;
    private static boolean seedingListening;
    private long seedingAskedAt;
    private static final long SEEDING_REFRESH_MS = 5000L;

    private final Consumer<LobbyTab> goTo;
    private final Runnable openHub;
    private LobbyBackend backend = LobbyBackend.NETWORK;
    private boolean preview;
    private Function<String, JsonObject> profileSource = uuid -> {
        PlayerData.CachedProfile cp = PlayerData.get(java.util.UUID.fromString(uuid));
        return cp != null ? cp.data : null;
    };
    private Supplier<JsonObject> leaderSource = () -> ClientResponseCache.leaderboardData;
    private Supplier<String> myUuid = () -> {
        var p = Minecraft.getInstance().player;
        return p != null ? p.getStringUUID() : null;
    };

    private LobbyStatePacket state;
    private JsonObject profile;
    private String[] topLeader;
    private boolean requested;

    private final UILayer layer = new UILayer();
    private final List<HubTile> tiles = new ArrayList<>();
    private final UIButton action = new UIButton(Component.empty(), this::onAction);
    private Rect area = Rect.of(0, 0, 0, 0);
    private Rect heroR = area;
    private long shownAt = Util.getMillis();
    /** Что было видно при раскладке — сменилось (пати, стрельбище) — плитки пересобираются. */
    private String shownKey = "";

    public HomeTabRenderer(Consumer<LobbyTab> goTo, Runnable openHub) {
        this.goTo = goTo;
        this.openHub = openHub;
        action.style(UIButton.Style.ACCENT);
        if (!seedingListening) {
            seedingListening = true;
            com.pwp.coreclient.network.data.ClientDataResponses.listen((type, json) -> {
                if (!"lobbySeeding".equals(type)) return;
                try {
                    JsonObject o = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
                    if (o.has("seedingBelow"))
                        seedingBelow = o.get("seedingBelow").getAsInt();
                    if (o.has("warmupBelow")) warmupBelow = o.get("warmupBelow").getAsInt();
                    // старый сервер полей не шлёт — как раньше (разминка и «Плацдарм» есть)
                    warmupDeclared = !o.has("warmup") || o.get("warmup").getAsBoolean();
                    microDeclared = !o.has("micro") || o.get("micro").getAsBoolean();
                } catch (RuntimeException e) {
                    LOG.warn("lobbySeeding: не разобран ответ", e);
                }
            });
        }
    }

    public void setBackend(LobbyBackend backend) {
        this.backend = backend;
        this.preview = backend == LobbyBackend.PREVIEW;
    }

    /** Тест-стенд: профиль, лидеры и свой uuid — из фикстур. */
    public void setPreviewSources(
            Function<String, JsonObject> profile, Supplier<JsonObject> leaders, Supplier<String> uuid) {
        this.profileSource = profile;
        this.leaderSource = leaders;
        this.myUuid = uuid;
    }

    public void applyState(LobbyStatePacket pkt) {
        state = pkt;
        updateAction();
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable("pwp_core.lobby.home." + key, args);
    }

    // ================================================================ раскладка

    @Override
    public void layout(Rect area) {
        this.area = area;
        layer.clear();
        tiles.clear();
        shownKey = visibleKey();
        List<PwpHub.Entry> es = new ArrayList<>();
        List<PwpHub.Tile> styles = new ArrayList<>();
        List<HubBento.Size> sizes = new ArrayList<>();
        List<Runnable> clicks = new ArrayList<>();

        es.add(local("now", UIIcon.PLAY));
        styles.add(new PwpHub.Tile().title(this::heroTitle).live(this::heroLive).cover(this::nowCover));
        sizes.add(HubBento.Size.HERO);
        clicks.add(this::onAction);

        PwpHub.Entry range = hubEntry("lobby_range");
        if (range != null) addHub(es, styles, sizes, clicks, range, HubBento.Size.WIDE);
        PwpHub.Entry duels = hubEntry("duels");
        if (duels != null) addHub(es, styles, sizes, clicks, duels, HubBento.Size.SMALL);
        PwpHub.Entry quests = hubEntry("quests");
        if (quests != null) addHub(es, styles, sizes, clicks, quests, HubBento.Size.SMALL);
        PwpHub.Entry party = hubEntry("party");
        if (party != null) addHub(es, styles, sizes, clicks, party, HubBento.Size.SMALL);

        es.add(local("profile", UIIcon.PROFILE));
        styles.add(
                new PwpHub.Tile().live(this::profileLive).cover(HubCovers.bigNumber(this::levelText, UIIcon.PROFILE)));
        sizes.add(HubBento.Size.SMALL);
        clicks.add(() -> goTo.accept(LobbyTab.PROFIL));

        es.add(local("leaders", UIIcon.STAR));
        styles.add(new PwpHub.Tile().live(this::leadersLive));
        sizes.add(HubBento.Size.SMALL);
        clicks.add(() -> goTo.accept(LobbyTab.LIDERY));

        es.add(local("hub", UIIcon.SETTINGS));
        styles.add(new PwpHub.Tile());
        sizes.add(HubBento.Size.SMALL);
        clicks.add(openHub);

        int gap = Spacing.SM;
        int cols = Math.max(2, Math.min(MAX_COLS, (area.w() + gap) / (TILE_MIN_W + gap)));
        int cellW = (area.w() - (cols - 1) * gap) / cols;
        List<HubBento.Cell> cells = HubBento.pack(sizes, cols);
        int rows = Math.max(1, HubBento.rows(cells));
        // плитки делят высоту поровну, но не выше и не ниже, чем в «Меню PWP»
        int cellH = Math.max(46, Math.min(84, (area.h() - (rows - 1) * gap) / rows));
        for (int i = 0; i < es.size(); i++) {
            HubBento.Cell c = cells.get(i);
            Rect r = Rect.of(
                    area.x() + c.col() * (cellW + gap),
                    area.y() + c.row() * (cellH + gap),
                    c.w() * cellW + (c.w() - 1) * gap,
                    c.h() * cellH + (c.h() - 1) * gap);
            if (r.bottom() > area.bottom()) continue;
            HubTile t = new HubTile(es.get(i), styles.get(i), i == 0, clicks.get(i));
            t.setAppearance(0F, 0, 0);
            layer.add(t).setBounds(r);
            tiles.add(t);
            if (i == 0) heroR = r;
        }
        // главное действие — в правом верхнем углу «Сейчас» (там у плиток «Меню PWP» клавиша); рисуется поверх плиток
        updateAction();
        shownAt = Util.getMillis();
    }

    private static PwpHub.Entry local(String id, UIIcon icon) {
        return new PwpHub.Entry(
                PwpHub.Section.PLAY,
                "lobby_" + id,
                0,
                "pwp_core.lobby.tile." + id + ".title",
                "pwp_core.lobby.tile." + id + ".desc",
                icon,
                s -> null,
                () -> true,
                () -> null);
    }

    /** Карточка «Меню PWP» по id: видимая (в превью — любая зарегистрированная). */
    private PwpHub.Entry hubEntry(String id) {
        for (PwpHub.Section s : PwpHub.Section.values()) {
            for (PwpHub.Entry e : preview ? PwpHub.all(s) : PwpHub.visible(s)) if (e.id().equals(id)) return e;
        }
        return null;
    }

    private void addHub(
            List<PwpHub.Entry> es,
            List<PwpHub.Tile> styles,
            List<HubBento.Size> sizes,
            List<Runnable> clicks,
            PwpHub.Entry e,
            HubBento.Size size) {
        es.add(e);
        styles.add(PwpHub.tile(e.id()));
        sizes.add(size);
        clicks.add(() -> openEntry(e));
    }

    private void openEntry(PwpHub.Entry e) {
        if (preview) {
            LOG.info("[PWPUI] лобби: плитка {} (превью — не открываю)", e.id());
            return;
        }
        Screen parent = Minecraft.getInstance().screen;
        try {
            Screen next = e.open().apply(parent);
            if (next != null) Minecraft.getInstance().setScreen(next);
        } catch (RuntimeException ex) {
            LOG.warn("Лобби: плитка {} не открылась", e.id(), ex);
        }
    }

    /** Подпись набора видимых карточек: появилась пати или стрельбище — раскладка заново. */
    private String visibleKey() {
        StringBuilder b = new StringBuilder();
        for (String id : new String[] {"lobby_range", "duels", "quests", "party"})
            b.append(hubEntry(id) != null ? '1' : '0');
        return b.toString();
    }

    @Override
    public void onShow() {
        shownAt = Util.getMillis();
        requestSideData();
    }

    /** Профиль и лидеры — один раз за показ (ответы кэшируются на клиенте). */
    private void requestSideData() {
        backend.requestProfile();
        backend.requestLeaderboard("score", 1);
        requested = true;
    }

    public void tick() {
        if (!requested) requestSideData();
        long now = System.currentTimeMillis();
        if (now - seedingAskedAt > SEEDING_REFRESH_MS) {
            seedingAskedAt = now;
            backend.requestData("lobbySeeding");
        }
        String uuid = myUuid.get();
        if (uuid != null) {
            JsonObject p = profileSource.apply(uuid);
            if (p != null) profile = p;
        }
        JsonObject lb = leaderSource.get();
        if (lb != null && lb.has("players")) readLeaders(lb.getAsJsonArray("players"));
        if (area.w() > 0 && !shownKey.equals(visibleKey())) layout(area);
    }

    private void readLeaders(JsonArray arr) {
        String[] best = null;
        int bestScore = Integer.MIN_VALUE;
        for (int i = 0; i < arr.size(); i++) {
            if (!arr.get(i).isJsonObject()) continue;
            JsonObject o = arr.get(i).getAsJsonObject();
            JsonObject p = o.has("player") ? o.getAsJsonObject("player") : o;
            JsonObject s = o.has("stats") ? o.getAsJsonObject("stats") : o;
            // та же формула очков, что во вкладке «Лидеры»
            int score = i(s, "kills") * 100
                    + i(s, "vehicleKills") * 150
                    + i(s, "captures") * 200
                    + i(s, "revives") * 75
                    + i(s, "healingDone");
            if (score > bestScore) {
                bestScore = score;
                best = new String[] {p.has("nickname") ? p.get("nickname").getAsString() : "—", String.valueOf(score)};
            }
        }
        topLeader = best;
    }

    private static int i(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : 0;
    }

    // ================================================================ действие

    private LobbyHome.View view() {
        if (state == null) return LobbyHome.of(LobbyHome.PHASE_IDLE, 0, false, 0, 0, false);
        boolean voted =
                switch (state.phase) {
                    case LobbyStatePacket.PHASE_MAP_VOTE -> state.myMapVote >= 0;
                    case LobbyStatePacket.PHASE_MODE_VOTE -> state.myModeVote >= 0;
                    case LobbyStatePacket.PHASE_FACTION_VOTE -> state.myFaction1 >= 0 || state.myFaction2 >= 0;
                    default -> false;
                };
        return LobbyHome.of(
                state.phase,
                state.prepState,
                voted,
                state.onlinePlayers,
                state.minPlayers,
                state.matchCanJoin && state.matchServerId >= 0);
    }

    private void updateAction() {
        LobbyHome.View v = view();
        boolean shown = v.action() != LobbyHome.Action.NONE && heroR.w() > 0;
        action.setVisible(shown);
        action.setEnabled(shown);
        if (!shown) return;
        Component label =
                switch (v.action()) {
                    case VOTE -> v.hero() == LobbyHome.Hero.VOTED
                            ? Component.translatable("pwp_core.lobby.tile.btn.change")
                            : Component.translatable("pwp_core.lobby.tile.btn.vote");
                    default -> Component.translatable("pwp_core.lobby.tile.btn.join");
                };
        action.label(label);
        action.icon(v.action() == LobbyHome.Action.VOTE ? UIIcon.CHECK : UIIcon.PLAY);
        action.tooltip(new com.pwp.coreclient.ui.UITooltip.Content(
                label,
                List.of(Component.translatable(
                        v.action() == LobbyHome.Action.VOTE
                                ? "pwp_ui.lobby.home.tip.vote"
                                : "pwp_ui.lobby.home.tip.join"))));
        Font font = PWPTheme.Fonts.display();
        int pad = Spacing.MD;
        int bh = Math.min(Spacing.BUTTON_HEIGHT, font.lineHeight + 2 * Spacing.XS + 4);
        int bw = Math.min(heroR.w() / 2, font.width(label) + Spacing.ICON_SIZE + 4 * Spacing.SM);
        action.setBounds(Rect.of(heroR.right() - pad - bw, heroR.y() + pad - Spacing.XS, bw, bh));
    }

    /** Нажать нечего — почему (вместо подробностей); null — есть кнопка. */
    private Component waitReason(LobbyHome.View v) {
        if (v.action() != LobbyHome.Action.NONE || state == null) return null;
        return switch (v.hero()) {
            case WAITING_PLAYERS -> tr("btn.wait_players", Math.max(0, state.minPlayers - state.onlinePlayers));
            case READY -> state.canStartNewMatch ? tr("btn.ready") : tr("btn.blocked");
            case STARTING -> tr("btn.starting", state.prepPercent);
            case MATCH_CLOSED -> tr("btn.full");
            case FAILED -> tr("btn.failed");
            default -> null;
        };
    }

    private void onAction() {
        LobbyHome.View v = view();
        if (v.action() == LobbyHome.Action.VOTE) goTo.accept(LobbyTab.GOLOSOVANIE);
        else if (v.action() == LobbyHome.Action.JOIN && state != null) backend.joinMatch(state.matchServerId);
        else if (state != null && state.matchCount > 0) goTo.accept(LobbyTab.MATCHI);
    }

    // ================================================================ «Сейчас»

    private Component heroTitle() {
        LobbyHome.View v = view();
        if (state == null) return tr("title.idle");
        return switch (v.hero()) {
            case VOTE_NOW, VOTED -> tr(
                    "title.vote_" + v.step().name().toLowerCase(), LobbyText.clock(state.remainingSeconds));
            default -> tr("title." + v.hero().name().toLowerCase());
        };
    }

    /** Одна строка под заголовком: чего ждём или главное о голосовании/матче; плюс «нужно ещё N для …». */
    private Component heroLive() {
        if (state == null) return tr("connecting");
        LobbyHome.View v = view();
        Component reason = waitReason(v);
        Component main =
                switch (v.hero()) {
                    case VOTE_NOW, VOTED -> {
                        Component t = Component.translatable(
                                "pwp_core.lobby.vote.turnout", state.totalVotes, state.onlinePlayers);
                        yield state.leadingName != null && !state.leadingName.isBlank()
                                ? Component.translatable(
                                        "pwp_core.lobby.tile.now.vote", t, leadingLabel(state.leadingName))
                                : t;
                    }
                    case STARTING, JOIN, MATCH_CLOSED -> {
                        String map = state.matchMapDisplay != null ? state.matchMapDisplay : "—";
                        yield v.hero() == LobbyHome.Hero.STARTING
                                ? Component.translatable(
                                        "pwp_core.lobby.tile.now.starting",
                                        map,
                                        state.matchPlayers,
                                        state.matchMaxPlayers)
                                : Component.translatable(
                                        "pwp_core.lobby.tile.now.match",
                                        map,
                                        state.matchBlueTickets,
                                        state.matchRedTickets,
                                        state.matchPlayers,
                                        state.matchMaxPlayers);
                    }
                    default -> reason != null ? reason : tr("ready_hint");
                };
        if (reason != null && v.hero() != LobbyHome.Hero.WAITING_PLAYERS && v.hero() != LobbyHome.Hero.READY) {
            main = Component.translatable("pwp_core.lobby.tile.now.join", main, reason);
        }
        LobbyHome.Goal goal = LobbyHome.goal(
                state.onlinePlayers, state.minPlayers, seedingBelow, warmupBelow, warmupDeclared, microDeclared);
        boolean goalShown = goal.kind() == LobbyHome.GoalKind.MICRO
                || goal.kind() == LobbyHome.GoalKind.FULL
                || goal.kind() == LobbyHome.GoalKind.WARMUP;
        if (goalShown && v.hero() != LobbyHome.Hero.JOIN && v.hero() != LobbyHome.Hero.MATCH_CLOSED) {
            Component g = tr("goal." + goal.kind().name().toLowerCase(java.util.Locale.ROOT), goal.need());
            main = Component.translatable("pwp_core.lobby.tile.now.join", main, g);
        }
        return main;
    }

    /** Обложка «Сейчас»: картинка карты фоном, значок режима справа, ход шагов и полоса сбора/подготовки сверху. */
    private void nowCover(GuiGraphics g, Rect r, float hover, float a, float px, float py) {
        Font font = PWPTheme.Fonts.display();
        if (state != null) {
            ResourceLocation img = mapImage();
            if (img != null) {
                // кадр по ширине плитки, середина картинки; лёгкий сдвиг за мышью
                int virt = 256;
                int vh = Math.max(1, Math.round(virt * r.h() / (float) Math.max(1, r.w())));
                int v0 = Math.max(0, (virt - vh) / 2 + Math.round(py * 4F));
                com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1F, 1F, 1F, a);
                g.blit(img, r.x(), r.y(), r.w(), r.h(), 0, v0, virt, Math.min(virt, vh), virt, virt);
                com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
                UIDraw.rect(g, r, UIDraw.fade(0x99141311, a));
            }
            // значок режима — водяным знаком справа, как силуэты на плитках «Меню PWP»: крупный заголовок над ним
            // читается, а не упирается в него
            String mode = modeId();
            int icon = Math.min(64, r.h() / 2);
            if (mode != null && !mode.isBlank() && icon >= 16) {
                int ix = r.right() - Spacing.MD - icon + Math.round(px * 3F);
                int iy = r.bottom() - Spacing.MD - icon + Math.round(py * 2F);
                UIDraw.image(
                        g,
                        com.pwp.coreclient.gui.ModeIcons.of(mode, icon),
                        Rect.of(ix, iy, icon, icon),
                        UIDraw.fade(0x55FFFFFF, a));
            }
        }
        int pad = Spacing.MD;
        // шаги — под строкой «Сейчас» и кнопкой действия в углу (кнопка выше строки текста)
        int btnH = Math.min(Spacing.BUTTON_HEIGHT, font.lineHeight + 2 * Spacing.XS + 4);
        int y = r.y() + pad - Spacing.XS + btnH + Spacing.SM;
        y = renderSteps(g, font, Rect.of(r.x() + pad, y, r.w() - 2 * pad, font.lineHeight), y, view().step(), a);
        float bar = barProgress();
        if (bar >= 0) {
            int bw = Math.min(r.w() - 2 * pad, 180);
            Rect track = Rect.of(r.x() + pad, y + Spacing.XS, bw, 3);
            UIDraw.rect(g, track, UIDraw.fade(0x40FFFFFF, a));
            UIDraw.rect(g, Rect.of(track.x(), track.y(), Math.round(bw * bar), 3), UIDraw.fade(Colors.ACCENT, a));
        }
    }

    /** Полоса сбора игроков или подготовки сервера 0..1; -1 — не показывать. */
    private float barProgress() {
        if (state == null) return -1F;
        LobbyHome.View v = view();
        if (v.hero() == LobbyHome.Hero.WAITING_PLAYERS)
            return LobbyHome.playersProgress(state.onlinePlayers, state.minPlayers);
        if (state.prepState == LobbyStatePacket.PREP_PREPARING || state.prepState == LobbyStatePacket.PREP_FINISHING)
            return state.prepPercent / 100F;
        return -1F;
    }

    /** Картинка карты этапа: идущий матч, мой голос или лидер голосования, итог голосования. */
    private ResourceLocation mapImage() {
        boolean match = state.phase == LobbyStatePacket.PHASE_MATCH_STARTING
                || state.phase == LobbyStatePacket.PHASE_MATCH_PLAYING;
        if (match) return PWPLobbyScreen.getTexture("preview", state.matchWorldPath, "match_");
        int idx = state.phase == LobbyStatePacket.PHASE_MAP_VOTE
                ? (state.myMapVote >= 0 ? state.myMapVote : argmax(state.voteCounts))
                : indexOf(state.mapNames, state.resultMap);
        return idx >= 0 ? PWPLobbyScreen.getTexture("preview", at(state.worldPaths, idx), "map_") : null;
    }

    private String modeId() {
        boolean match = state.phase == LobbyStatePacket.PHASE_MATCH_STARTING
                || state.phase == LobbyStatePacket.PHASE_MATCH_PLAYING;
        if (match) return state.matchModeDisplay;
        if (state.phase == LobbyStatePacket.PHASE_MODE_VOTE) {
            return at(state.modeNames, state.myModeVote >= 0 ? state.myModeVote : argmax(state.modeVoteCounts));
        }
        return state.resultMode;
    }

    /** Индекс максимума (первый при равенстве); пусто — -1. */
    private static int argmax(int[] a) {
        int best = -1;
        if (a == null) return best;
        for (int i = 0; i < a.length; i++) if (best < 0 || a[i] > a[best]) best = i;
        return best;
    }

    private static int indexOf(String[] a, String v) {
        if (a == null || v == null) return -1;
        for (int i = 0; i < a.length; i++) if (v.equalsIgnoreCase(a[i])) return i;
        return -1;
    }

    private static String at(String[] a, int i) {
        return a != null && i >= 0 && i < a.length ? a[i] : null;
    }

    /** Ход до боя: пройденные — светлые, текущий — акцент с подчёркиванием, будущие — серые. Возвращает низ. */
    private int renderSteps(GuiGraphics g, Font font, Rect in, int y, LobbyHome.Step current, float fade) {
        LobbyHome.Step[] steps = LobbyHome.Step.values();
        Component sep = Component.literal(" › ");
        int total = 0;
        for (int i = 0; i < steps.length; i++) {
            total += font.width(stepName(steps[i])) + (i > 0 ? font.width(sep) : 0);
        }
        if (total > in.w()) {
            // узко — только «Шаг N из 5 · Имя»
            Component c = tr("step_of", current.ordinal() + 1, steps.length, stepName(current));
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, c, in.w()),
                    in.x(),
                    y,
                    UIDraw.fade(PWPTheme.Text.ACCENT, fade),
                    true);
            return y + font.lineHeight;
        }
        int x = in.x();
        for (int i = 0; i < steps.length; i++) {
            if (i > 0) {
                UIDraw.text(g, font, sep, x, y, UIDraw.fade(PWPTheme.Text.CAPTION, fade), true);
                x += font.width(sep);
            }
            boolean now = i == current.ordinal();
            int c = i < current.ordinal() ? PWPTheme.Text.BODY : now ? Colors.TEXT_ACCENT : PWPTheme.Text.CAPTION;
            Component name = stepName(steps[i]);
            UIDraw.text(g, font, name, x, y, UIDraw.fade(c, fade), true);
            if (now) {
                UIDraw.accentBarH(g, x, y + font.lineHeight, font.width(name), 2, UIDraw.fade(Colors.ACCENT, fade));
            }
            x += font.width(name);
        }
        return y + font.lineHeight + 2;
    }

    private static Component stepName(LobbyHome.Step s) {
        return tr("step." + s.name().toLowerCase());
    }

    // ================================================================ профиль и лидеры

    private Component profileLive() {
        if (profile == null) return null;
        JsonObject st = profile.has("stats") ? profile.getAsJsonObject("stats") : profile;
        int kills = i(st, "kills"), deaths = i(st, "deaths"), played = i(st, "matchesPlayed"), wins = i(st, "wins");
        return tr(
                "profile.short",
                i(profile, "level"),
                String.format("%.2f", LobbyHome.kd(kills, deaths)),
                LobbyHome.winrate(wins, played));
    }

    private String levelText() {
        return profile == null ? null : String.valueOf(i(profile, "level"));
    }

    /** Лидер голосования: режим — подписью режима, карта и фракции — как пришли. */
    private Component leadingLabel(String raw) {
        if (state.phase == LobbyStatePacket.PHASE_MODE_VOTE) return Component.literal(VoteTabRenderer.modeLabel(raw));
        // сервер шлёт id слоя — игроку имя карты (раньше на «Главной» было «лидирует takmachka_raas»)
        String map = VoteTabRenderer.leadingMapName(state);
        return Component.literal(map != null ? map : raw);
    }

    private Component leadersLive() {
        if (topLeader == null) return null;
        return Component.translatable("pwp_core.lobby.tile.leaders.live", topLeader[0], topLeader[1]);
    }

    // ================================================================ рисование и ввод

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        updateAction();
        var win = Minecraft.getInstance().getWindow();
        float px = Math.max(
                -1F, Math.min(1F, (mx - win.getGuiScaledWidth() / 2F) / Math.max(1F, win.getGuiScaledWidth() / 2F)));
        float py = Math.max(
                -1F, Math.min(1F, (my - win.getGuiScaledHeight() / 2F) / Math.max(1F, win.getGuiScaledHeight() / 2F)));
        long t = Util.getMillis() - shownAt;
        for (int i = 0; i < tiles.size(); i++) {
            HubTile tile = tiles.get(i);
            float p = UIMath.stagger(t, i, 0, PWPTheme.Animations.STAGGER_FAST, PWPTheme.Animations.ENTER);
            tile.setAppearance(p, 0, Math.round((1F - p) * PWPTheme.Animations.ENTER_SLIDE));
            tile.parallax(px, py);
        }
        layer.render(g, mx, my, pt, win.getGuiScaledWidth(), win.getGuiScaledHeight());
        if (action.isVisible()) {
            // тост «Началось голосование» не закрывает кнопку «Голосовать»
            com.pwp.coreclient.ui.UIToast.avoid(action.bounds());
            action.setAppearance(tiles.isEmpty() ? 1F : tiles.get(0).opacity(), 0, 0);
            action.render(g, mx, my, pt);
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        // кнопка в углу «Сейчас» — раньше плитки под ней
        if (action.isVisible() && action.mouseClicked(mx, my, button)) return true;
        return layer.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        action.mouseReleased(mx, my, button);
        return layer.mouseReleased(mx, my, button);
    }
}
