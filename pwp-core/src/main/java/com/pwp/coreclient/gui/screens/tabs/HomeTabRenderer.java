package com.pwp.coreclient.gui.screens.tabs;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pwp.coreclient.PlayerData;
import com.pwp.coreclient.gui.screens.PWPLobbyScreen;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Animations;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.lobby.HomeSideLayout;
import com.pwp.coreclient.lobby.LobbyHome;
import com.pwp.coreclient.network.ClientResponseCache;
import com.pwp.coreclient.network.LobbyStatePacket;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIMath;
import com.pwp.coreclient.ui.UIProgressBar;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Вкладка «Главная» лобби — что происходит сейчас и одно главное действие:
 *
 * <ul>
 *   <li>слева крупно — «Сейчас» ({@link LobbyHome}): полоса шагов «Игроки › Карта › Режим › Стороны › Бой», заголовок
 *       этапа, подробности (сбор игроков с полосой, таймер и явка голосования, карта/стороны/тикеты матча) и один
 *       главный шаг крупно: кнопка «ГОЛОСОВАТЬ» / «В БОЙ» или, если нажать нечего, плашка с причиной («Нужно ещё
 *       игроков: 3», «Сервер готовится · 40%»); под героем — остальные матчи (вкладка «Игра» карточками);
 *   <li>справа — мой профиль коротко (уровень, K/D, победы, матчи), задания недели, топ-5 лидеров и «Меню PWP»
 *       ({@link HomeSideLayout}); мало высоты (GUI 4) — профиль сжимается до строки-сводки, задания до «ещё N»,
 *       а лидеры остаются хотя бы первой строкой, а не пропадают молча.
 * </ul>
 *
 * Раньше первой была вкладка «Игра»: во время сбора и голосования — пустое «Нет активных матчей», а что делать дальше,
 * было видно только мелкой строкой в подвале. Данные — только LobbyStatePacket и ответы DataRequest.
 */
public class HomeTabRenderer implements LobbyTabView {
    /** Ширина, с которой колонки идут рядом; уже — правая колонка скрыта (подробности — на своих вкладках). */
    private static final int TWO_COLUMNS_MIN_W = 340;

    private static final int TOP_LEADERS = 5;

    /** Профиль целиком: заголовок, ник и четыре строки. */
    private static final int PROFILE_PREF_H = 86;

    /** С такой высоты героя главная кнопка — высокая, с подписью x2. */
    private static final int MAIN_TALL_HERO_H = 120;

    private static final int MAIN_MIN_W = 120;

    /**
     * Точка встраивания карточки в правую колонку «Главной» — между профилем и лидерами (этапы 6–7: «Задания недели и
     * уровень»). null — места не занимает. Звать только с клиентского потока.
     */
    public interface SideSlot {
        /** Высота карточки при ширине колонки {@code w}; 0 — не показывать. */
        int height(int w);

        /**
         * Наименьшая высота, при которой карточка ещё полезна (сжатый вид: начало и «ещё N»); меньше — колонка её
         * скрывает ({@link HomeSideLayout}). По умолчанию сжатия нет.
         */
        default int minHeight(int w) {
            return height(w);
        }

        void render(GuiGraphics g, Rect r, int mx, int my, float fade);

        default boolean mouseClicked(double mx, double my, int button) {
            return false;
        }
    }

    public static SideSlot sideSlot;

    /** Пороги сбора игроков с сервера (тип {@code lobbySeeding}); -1 — ещё не пришли. */
    private static volatile int seedingBelow = -1;

    private static volatile int warmupBelow = 6;
    /** Разминку / «Плацдарм» объявила выбранная карта (до выбора — любая карта голосования); тип {@code lobbySeeding}. */
    private static volatile boolean warmupDeclared = true;

    private static volatile boolean microDeclared = true;
    private static boolean seedingListening;
    private long seedingAskedAt;
    private static final long SEEDING_REFRESH_MS = 5000L;

    private final PlayTabRenderer matches;
    private final Consumer<LobbyTab> goTo;
    private final Runnable openHub;
    private LobbyBackend backend = LobbyBackend.NETWORK;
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
    private final List<String[]> leaders = new ArrayList<>();
    private boolean requested;

    private final UILayer layer = new UILayer();
    private final UIButton action = new BigButton(this::onAction);
    private final UIButton profileBtn;
    private final UIButton leadersBtn;
    private final UIButton hubBtn;
    private final UIProgressBar bar = new UIProgressBar(0, 0, 0, 0);

    private Rect area = Rect.of(0, 0, 0, 0);
    private Rect hero = area, list = area, side = area, profileR = area, leadersR = area, slotR = area;
    /** Место главного шага: кнопка («ГОЛОСОВАТЬ» / «В БОЙ») или плашка «чего ждём», если нажать нечего. */
    private Rect mainR = area;

    private long shownAt = System.currentTimeMillis();

    public HomeTabRenderer(PlayTabRenderer matches, Consumer<LobbyTab> goTo, Runnable openHub) {
        this.matches = matches;
        this.goTo = goTo;
        this.openHub = openHub;
        profileBtn = new UIButton(tr("profile.more"), () -> goTo.accept(LobbyTab.PROFIL)).style(UIButton.Style.GHOST);
        leadersBtn = new UIButton(tr("leaders.more"), () -> goTo.accept(LobbyTab.LIDERY)).style(UIButton.Style.GHOST);
        hubBtn = new UIButton(tr("hub"), openHub).icon(UIIcon.SETTINGS).style(UIButton.Style.DARK);
        action.style(UIButton.Style.ACCENT);
        bar.color(Colors.ACCENT);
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
                    org.slf4j.LoggerFactory.getLogger(HomeTabRenderer.class).warn("lobbySeeding: не разобран ответ", e);
                }
            });
        }
    }

    public void setBackend(LobbyBackend backend) {
        this.backend = backend;
    }

    /** Тест-стенд: профиль, лидеры и свой uuid — из фикстур. */
    public void setPreviewSources(
            Function<String, JsonObject> profile, Supplier<JsonObject> leaders, Supplier<String> uuid) {
        this.profileSource = profile;
        this.leaderSource = leaders;
        this.myUuid = uuid;
    }

    public void applyState(LobbyStatePacket pkt) {
        boolean othersBefore = state != null && state.matchCount > 0;
        state = pkt;
        // список матчей появился/исчез — герой меняет высоту
        if (othersBefore != (pkt.matchCount > 0) && area.w() > 0) layout(area);
        else updateAction();
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable("pwp_core.lobby.home." + key, args);
    }

    // ================================================================ раскладка

    @Override
    public void layout(Rect area) {
        this.area = area;
        layer.clear();
        int gap = Spacing.SM;
        boolean two = area.w() >= TWO_COLUMNS_MIN_W;
        int sideW = two ? Math.max(130, Math.round(area.w() * 0.32F)) : 0;
        Rect left = two ? area.withWidth(area.w() - sideW - gap) : area;
        side = two ? Rect.of(left.right() + gap, area.y(), sideW, area.h()) : Rect.of(0, 0, 0, 0);
        boolean others = state != null && state.matchCount > 0;
        int heroH = others ? Math.max(96, Math.round(left.h() * 0.58F)) : left.h();
        hero = left.withHeight(Math.min(left.h(), heroH));
        list = Rect.of(left.x(), hero.bottom() + gap, left.w(), Math.max(0, left.bottom() - hero.bottom() - gap));
        if (list.h() >= 48) matches.layout(list);

        Font font = PWPTheme.Fonts.display();
        int btnH = Math.min(Spacing.BUTTON_HEIGHT, font.lineHeight + 2 * Spacing.XS + 2);
        int pad = Spacing.SM;
        // главный шаг — крупно: высокая кнопка с подписью x2 и шириной почти в половину героя (раньше «ИГРАТЬ»
        // мелкой серой кнопкой в углу); низкий герой (GUI 4 со списком матчей) — обычная высота
        int mainH = hero.h() >= MAIN_TALL_HERO_H
                ? Math.max(Spacing.BUTTON_HEIGHT, 2 * font.lineHeight + 2 * Spacing.XS)
                : btnH;
        int aw = Math.min(hero.w() - 2 * pad, Math.max(MAIN_MIN_W, Math.round((hero.w() - 2 * pad) * 0.48F)));
        mainR = Rect.of(hero.right() - pad - aw, hero.bottom() - pad - mainH, aw, mainH);
        action.setBounds(mainR);
        layer.add(action);
        bar.setBounds(Rect.of(hero.x() + pad, mainR.y() - Spacing.XS - 4, hero.w() - 2 * pad, 4));
        layer.add(bar);

        if (two) {
            Rect hub = Rect.of(side.x(), side.bottom() - btnH, side.w(), btnH);
            hubBtn.setBounds(hub);
            layer.add(hubBtn);
            // профиль, задания и лидеры делят место над кнопкой без перекрытий
            int lh = font.lineHeight;
            int cardPad = 2 * (Spacing.SM - 2);
            int profileMin = cardPad + 2 * (lh + Spacing.XXS) + 2 * (lh + 1);
            int leadersMin = cardPad + lh + Spacing.XS + 3 * (lh + 1);
            int slotPref = sideSlot != null ? Math.max(0, sideSlot.height(side.w())) : 0;
            int slotMin = slotPref > 0 ? Math.max(1, sideSlot.minHeight(side.w())) : 0;
            HomeSideLayout.Parts parts = HomeSideLayout.split(
                    side.h(), gap, btnH, PROFILE_PREF_H, profileMin, slotPref, slotMin, leadersMin);
            if (parts.leadersH() == 0) {
                // GUI 4: «Лидеры» не пропадают молча — профиль сжимается до строки-сводки, задания — до «ещё N»,
                // лидерам остаётся хотя бы заголовок и первая строка
                int profileShort = cardPad + 2 * (lh + Spacing.XXS) + (lh + 1);
                int leadersShort = cardPad + lh + Spacing.XS + (lh + 1);
                int avail = side.h() - btnH - gap;
                int slotCap = slotPref > 0 ? avail - profileShort - 2 * gap - leadersShort : 0;
                if (slotPref == 0 || slotCap >= slotMin) {
                    parts = HomeSideLayout.split(
                            side.h(),
                            gap,
                            btnH,
                            profileShort,
                            profileShort,
                            slotPref > 0 ? Math.min(slotPref, slotCap) : 0,
                            slotMin,
                            leadersShort);
                }
            }
            // ник отдельной строкой во всю ширину (раньше «Anquin…» рядом с «Профиль ›» при GUI 3–4)
            profileR = Rect.of(side.x(), side.y(), side.w(), parts.profileH());
            slotR = Rect.of(side.x(), side.y() + parts.slotY(), side.w(), parts.slotH());
            leadersR = Rect.of(side.x(), side.y() + parts.leadersY(), side.w(), parts.leadersH());
            int linkW = Math.max(font.width(profileBtn.label()), font.width(leadersBtn.label()))
                    + 2 * Spacing.LG; // запас под поля кнопки — «Профиль ›» резался
            int linkH = font.lineHeight + Spacing.XXS * 2;
            profileBtn.setBounds(
                    Rect.of(profileR.right() - linkW - Spacing.XXS, profileR.y() + Spacing.XXS, linkW, linkH));
            leadersBtn.setBounds(
                    Rect.of(leadersR.right() - linkW - Spacing.XXS, leadersR.y() + Spacing.XXS, linkW, linkH));
            layer.add(profileBtn);
            if (leadersR.h() > 0) layer.add(leadersBtn);
        }
        updateAction();
    }

    @Override
    public void onShow() {
        shownAt = System.currentTimeMillis();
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
    }

    private void readLeaders(JsonArray arr) {
        List<String[]> rows = new ArrayList<>();
        for (int i = 0; i < arr.size() && rows.size() < 100; i++) {
            if (!arr.get(i).isJsonObject()) continue;
            JsonObject o = arr.get(i).getAsJsonObject();
            JsonObject p = o.has("player") ? o.getAsJsonObject("player") : o;
            JsonObject s = o.has("stats") ? o.getAsJsonObject("stats") : o;
            int score = i(s, "kills") * 100
                    + i(s, "vehicleKills") * 150
                    + i(s, "captures") * 200
                    + i(s, "revives") * 75
                    + i(s, "healingDone");
            rows.add(new String[] {p.has("nickname") ? p.get("nickname").getAsString() : "—", String.valueOf(score)});
        }
        // та же формула очков, что во вкладке «Лидеры»
        rows.sort((a, b) -> Integer.compare(Integer.parseInt(b[1]), Integer.parseInt(a[1])));
        leaders.clear();
        leaders.addAll(rows.subList(0, Math.min(TOP_LEADERS, rows.size())));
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
        // один главный шаг: «ГОЛОСОВАТЬ» / «В БОЙ» — кнопкой; нажать нечего — плашка с причиной (waitReason)
        // на том же месте (раньше — неактивная «ИГРАТЬ» без объяснения)
        action.setVisible(v.action() != LobbyHome.Action.NONE);
        action.setEnabled(v.action() != LobbyHome.Action.NONE);
        action.label(
                switch (v.action()) {
                    case VOTE -> v.hero() == LobbyHome.Hero.VOTED ? tr("change_vote") : tr("vote");
                    default -> tr("join");
                });
        action.icon(v.action() == LobbyHome.Action.VOTE ? UIIcon.CHECK : UIIcon.PLAY);
        boolean players = v.hero() == LobbyHome.Hero.WAITING_PLAYERS;
        boolean prep = state != null
                && (state.prepState == LobbyStatePacket.PREP_PREPARING
                        || state.prepState == LobbyStatePacket.PREP_FINISHING);
        bar.setVisible(players || prep);
        if (players) bar.progress(LobbyHome.playersProgress(state.onlinePlayers, state.minPlayers), true);
        else if (prep) bar.progress(state.prepPercent / 100F, true);
    }

    /** Плашка вместо кнопки: чего ждём и почему нажать нечего; null — плашки нет (есть кнопка). */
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

    private static UIIcon waitIcon(LobbyHome.View v) {
        return switch (v.hero()) {
            case FAILED, MATCH_CLOSED -> UIIcon.WARNING;
            case STARTING -> UIIcon.SERVER;
            default -> UIIcon.INFO;
        };
    }

    /** Плашка «чего ждём»: стекло, рамка, значок и причина светлым текстом (читается, в отличие от серой кнопки). */
    private void renderWaitPlate(GuiGraphics g, Font font, Component reason, UIIcon icon, float fade) {
        Rect r = mainR;
        if (r.w() <= 0 || r.h() <= 0) return;
        UIDraw.rect(g, r, UIDraw.fade(Styles.Control.BG, fade));
        UIDraw.outline(g, r, UIDraw.fade(Styles.Control.BORDER, fade));
        Rect in = r.inset(Spacing.SM, 0);
        int is = Spacing.ICON_SIZE;
        boolean showIcon = in.h() >= is && in.w() > 4 * is;
        int iconBlock = showIcon ? is + Spacing.SM : 0;
        int maxLines = in.h() >= 2 * font.lineHeight + 4 ? 2 : 1;
        var lines = UIDraw.wrap(font, reason, Math.max(1, in.w() - iconBlock), maxLines);
        int textW = 0;
        for (var l : lines) textW = Math.max(textW, font.width(l));
        int x = in.x() + Math.max(0, (in.w() - iconBlock - textW) / 2);
        if (showIcon) {
            UIDraw.icon(g, icon, x, in.y() + (in.h() - is) / 2, is, UIDraw.fade(PWPTheme.Text.CAPTION, fade));
        }
        int blockH = UIDraw.linesHeight(font, lines.size());
        UIDraw.lines(
                g,
                font,
                lines,
                Rect.of(x + iconBlock, in.y() + (in.h() - blockH) / 2 + 1, textW, blockH),
                false,
                UIDraw.fade(PWPTheme.Text.BODY, fade),
                false);
    }

    private void onAction() {
        LobbyHome.View v = view();
        if (v.action() == LobbyHome.Action.VOTE) goTo.accept(LobbyTab.GOLOSOVANIE);
        else if (v.action() == LobbyHome.Action.JOIN && state != null) backend.joinMatch(state.matchServerId);
    }

    // ================================================================ рисование

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        Font font = PWPTheme.Fonts.display();
        float fade = UIMath.stagger(System.currentTimeMillis() - shownAt, 0, 0, 0, Animations.ENTER);
        updateAction();
        renderHero(g, font, fade);
        if (list.h() >= 48 && state != null && state.matchCount > 0) matches.render(g, mx, my, pt);
        if (side.w() > 0) {
            renderProfile(g, font, fade);
            if (sideSlot != null && slotR.h() > 0) sideSlot.render(g, slotR, mx, my, fade);
            renderLeaders(g, font, fade);
        }
        var win = Minecraft.getInstance().getWindow();
        layer.render(g, mx, my, pt, win.getGuiScaledWidth(), win.getGuiScaledHeight());
    }

    private void renderHero(GuiGraphics g, Font font, float fade) {
        UIDraw.glass(g, hero, fade, false);
        LobbyHome.View v = view();
        int pad = Spacing.SM;
        Rect in = hero.inset(pad);
        int y = in.y();
        y = renderSteps(g, font, in, y, v.step(), fade) + Spacing.XS;

        // заголовок этапа: крупно, если влезает
        Component title = heroTitle(v);
        int scale = in.w() >= font.width(title) * 2 && hero.h() >= 110 ? 2 : 1;
        int titleColor = v.hero() == LobbyHome.Hero.FAILED ? PWPTheme.Text.DANGER : PWPTheme.Text.ACCENT;
        UIDraw.textScaled(
                g,
                font,
                UIDraw.ellipsize(font, title, in.w() / scale),
                in.x(),
                y,
                scale,
                UIDraw.fade(titleColor, fade),
                true);
        y += font.lineHeight * scale + Spacing.XS;

        // картинка карты слева от подробностей (матч)
        int tx = in.x();
        boolean match = state != null
                && (state.phase == LobbyStatePacket.PHASE_MATCH_STARTING
                        || state.phase == LobbyStatePacket.PHASE_MATCH_PLAYING);
        Component reason = waitReason(v);
        boolean mainShown = action.isVisible() || reason != null;
        int detailsBottom = mainShown || bar.isVisible() ? Math.min(mainR.y(), bar.y()) - Spacing.XS : in.bottom();
        if (match) {
            ResourceLocation img = PWPLobbyScreen.getTexture("preview", state.matchWorldPath, "match_");
            int side = Math.min(detailsBottom - y, in.w() / 3);
            if (img != null && side >= 24) {
                UIDraw.image(g, img, Rect.of(in.x(), y, side, side), UIDraw.fade(0xFFFFFFFF, fade));
                UIDraw.outline(g, Rect.of(in.x(), y, side, side), UIDraw.fade(Colors.ACCENT_DIM, fade));
                tx += side + Spacing.SM;
            }
        }
        int ly = y;
        for (Component line : heroLines(v)) {
            // строки с переносом (раньше резались троеточием при GUI 3–4)
            for (var part : UIDraw.wrap(font, line, in.right() - tx, 2)) {
                if (ly + font.lineHeight > detailsBottom) break;
                g.drawString(font, part, tx, ly, UIDraw.fade(PWPTheme.Text.BODY, fade), false);
                ly += font.lineHeight + PWPTheme.Text.LINE_GAP;
            }
        }
        // свободное место героя — карта и режим (раньше пустая панель): картинка карты, имя, режим и его описание
        if (!match)
            renderPreview(g, font, Rect.of(in.x(), ly + Spacing.XS, in.w(), detailsBottom - ly - Spacing.XS), fade);
        if (reason != null) renderWaitPlate(g, font, reason, waitIcon(v), fade);
        // подпись под полосой прогресса — слева от кнопки
        if (bar.isVisible()) {
            Component cap = v.hero() == LobbyHome.Hero.WAITING_PLAYERS
                    ? tr("players_bar", state.onlinePlayers, state.minPlayers)
                    : tr("prep_bar", state.prepPercent);
            int capY = bar.y() + bar.height() + Spacing.XXS;
            int capW = (mainShown ? mainR.x() : in.right()) - in.x() - Spacing.XS;
            if (capY + font.lineHeight <= hero.bottom()) {
                UIDraw.text(
                        g,
                        font,
                        UIDraw.ellipsize(font, cap, capW),
                        in.x(),
                        capY,
                        UIDraw.fade(PWPTheme.Text.MUTED, fade),
                        false);
            }
        }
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

    /**
     * Карта и режим текущего этапа: в голосовании за карту — лидирующая карта (или моя), за режим — лидирующий режим,
     * дальше — итог голосования. Новичку видно, где и во что будет бой.
     */
    private void renderPreview(GuiGraphics g, Font font, Rect r, float fade) {
        if (state == null || r.h() < font.lineHeight * 2 || r.w() < 60) return;
        int mapIdx = state.phase == LobbyStatePacket.PHASE_MAP_VOTE
                ? (state.myMapVote >= 0 ? state.myMapVote : argmax(state.voteCounts))
                : indexOf(state.mapNames, state.resultMap);
        String mapName = at(state.mapDisplayNames, mapIdx);
        if (mapName == null) mapName = at(state.mapNames, mapIdx);
        if (mapName == null && state.resultMap != null && !state.resultMap.isBlank()) mapName = state.resultMap;
        String modeId = state.phase == LobbyStatePacket.PHASE_MODE_VOTE
                ? at(state.modeNames, state.myModeVote >= 0 ? state.myModeVote : argmax(state.modeVoteCounts))
                : state.resultMode;
        if (mapName == null && (modeId == null || modeId.isBlank())) return;
        int x = r.x();
        ResourceLocation img =
                mapIdx >= 0 ? PWPLobbyScreen.getTexture("preview", at(state.worldPaths, mapIdx), "map_") : null;
        // описание режима — целиком, переносом: не влезает рядом с картинкой — картинка меньше, в крайнем
        // случае без неё (GUI 4: «…тикеты тают у того, к…» резалось троеточием)
        int side = 0;
        if (img != null) {
            int base = Math.min(r.h(), r.w() / 3);
            for (int cand : new int[] {base, base * 2 / 3, base / 2, 0}) {
                if (cand != 0 && cand < 24) continue;
                side = cand;
                if (previewTextFits(font, r, side, mapName, modeId)) break;
            }
        }
        if (img != null && side >= 24) {
            UIDraw.image(g, img, Rect.of(x, r.y(), side, side), UIDraw.fade(0xFFFFFFFF, fade));
            UIDraw.outline(g, Rect.of(x, r.y(), side, side), UIDraw.fade(Colors.ACCENT_DIM, fade));
            x += side + Spacing.SM;
        }
        int w = r.right() - x;
        int y = r.y();
        if (mapName != null) {
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, tr("preview.map", mapName), w),
                    x,
                    y,
                    UIDraw.fade(PWPTheme.Text.HEADING, fade),
                    false);
            y += font.lineHeight + PWPTheme.Text.LINE_GAP;
        }
        if (modeId != null && !modeId.isBlank()) {
            String id = modeId.toLowerCase(java.util.Locale.ROOT);
            // значок режима слева от названия и описания (две строки высотой), если помещается
            int icon = modeIconSize(font, w, r.bottom() - y);
            if (icon > 0) {
                Rect ir = Rect.of(x, y, icon, icon);
                UIDraw.image(g, com.pwp.coreclient.gui.ModeIcons.of(modeId, icon), ir, UIDraw.fade(0xFFFFFFFF, fade));
                x += icon + Spacing.SM;
                w -= icon + Spacing.SM;
            }
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, tr("preview.mode", VoteTabRenderer.modeLabel(modeId)), w),
                    x,
                    y,
                    UIDraw.fade(PWPTheme.Text.ACCENT, fade),
                    false);
            y += font.lineHeight + PWPTheme.Text.LINE_GAP;
            String descKey = "pwp_core.mode." + id + ".desc";
            if (net.minecraft.client.resources.language.I18n.exists(descKey)) {
                int maxLines = Math.max(1, (r.bottom() - y) / (font.lineHeight + PWPTheme.Text.LINE_GAP));
                for (var part : UIDraw.wrap(font, Component.translatable(descKey), w, maxLines)) {
                    g.drawString(font, part, x, y, UIDraw.fade(PWPTheme.Text.MUTED, fade), false);
                    y += font.lineHeight + PWPTheme.Text.LINE_GAP;
                }
            }
        }
    }

    /** Значок режима слева от названия и описания: сторона или 0, если не помещается (как в {@link #renderPreview}). */
    private static int modeIconSize(Font font, int textW, int roomH) {
        int icon = Math.min(2 * font.lineHeight + PWPTheme.Text.LINE_GAP, roomH);
        return icon >= font.lineHeight && icon + Spacing.SM < textW / 4 ? icon : 0;
    }

    /** Карта, режим и описание режима целиком помещаются в {@code r} при картинке стороной {@code side}. */
    private static boolean previewTextFits(Font font, Rect r, int side, String mapName, String modeId) {
        int w = r.w() - (side >= 24 ? side + Spacing.SM : 0);
        int step = font.lineHeight + PWPTheme.Text.LINE_GAP;
        int h = mapName != null ? step : 0;
        if (modeId != null && !modeId.isBlank()) {
            int icon = modeIconSize(font, w, r.h() - h);
            int mw = w - (icon > 0 ? icon + Spacing.SM : 0);
            h += step;
            String descKey = "pwp_core.mode." + modeId.toLowerCase(java.util.Locale.ROOT) + ".desc";
            if (net.minecraft.client.resources.language.I18n.exists(descKey)) {
                h += step
                        * UIDraw.wrap(font, Component.translatable(descKey), Math.max(1, mw), 0)
                                .size();
            }
        }
        return h - PWPTheme.Text.LINE_GAP <= r.h();
    }

    /** Полоса шагов: пройденные — серые, текущий — акцент, будущие — тусклые. Возвращает низ строки. */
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
                    false);
            return y + font.lineHeight;
        }
        // контрастнее, чем было (пройденные и будущие почти сливались с фоном): пройденные — светлые, текущий —
        // акцент с тенью и подчёркиванием 2 px, будущие — серые, но читаемые
        int x = in.x();
        for (int i = 0; i < steps.length; i++) {
            if (i > 0) {
                UIDraw.text(g, font, sep, x, y, UIDraw.fade(PWPTheme.Text.CAPTION, fade), false);
                x += font.width(sep);
            }
            boolean now = i == current.ordinal();
            int c = i < current.ordinal() ? PWPTheme.Text.BODY : now ? Colors.TEXT_ACCENT : PWPTheme.Text.CAPTION;
            Component name = stepName(steps[i]);
            UIDraw.text(g, font, name, x, y, UIDraw.fade(c, fade), now);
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

    private Component heroTitle(LobbyHome.View v) {
        return switch (v.hero()) {
            case VOTE_NOW, VOTED -> tr(
                    "title.vote_" + v.step().name().toLowerCase(), LobbyText.clock(state.remainingSeconds));
            default -> tr("title." + v.hero().name().toLowerCase());
        };
    }

    private List<Component> heroLines(LobbyHome.View v) {
        List<Component> out = new ArrayList<>();
        if (state == null) {
            out.add(tr("connecting"));
            return out;
        }
        // «ждём N игроков»: до старта голосования, до «Плацдарм» (разминка) или до больших режимов (сидинг)
        LobbyHome.Goal goal = LobbyHome.goal(
                state.onlinePlayers, state.minPlayers, seedingBelow, warmupBelow, warmupDeclared, microDeclared);
        switch (v.hero()) {
            case WAITING_PLAYERS -> {
                out.add(tr("waiting_hint", state.minPlayers - state.onlinePlayers));
                out.add(tr("how_it_works"));
            }
            case READY -> {
                // запуск матчей закрыт владельцем (core): причина — свободный текст из core
                if (!state.canStartNewMatch) {
                    out.add(tr("blocked"));
                    if (state.policyReason != null && !state.policyReason.isBlank()) {
                        out.add(Component.literal(state.policyReason));
                    }
                } else out.add(tr("ready_hint"));
                out.add(tr("how_it_works"));
            }
            case VOTE_NOW, VOTED -> {
                out.add(Component.translatable("pwp_core.lobby.vote.turnout", state.totalVotes, state.onlinePlayers));
                if (state.leadingName != null && !state.leadingName.isBlank()) {
                    out.add(Component.translatable("pwp_core.lobby.vote.leading", leadingLabel(state.leadingName)));
                }
                out.add(v.hero() == LobbyHome.Hero.VOTED ? tr("voted_hint") : tr("vote_hint"));
            }
            case STARTING, JOIN, MATCH_CLOSED -> {
                String map = state.matchMapDisplay != null ? state.matchMapDisplay : "—";
                String mode = VoteTabRenderer.modeLabel(state.matchModeDisplay);
                out.add(Component.literal(mode.isBlank() ? map : map + " · " + mode));
                if (state.matchBlueFaction != null && !state.matchBlueFaction.isBlank()) {
                    out.add(Component.translatable(
                            "pwp_core.lobby.versus",
                            LobbyText.faction(state.matchBlueFaction),
                            LobbyText.faction(state.matchRedFaction)));
                }
                if (v.hero() != LobbyHome.Hero.STARTING) {
                    out.add(tr(
                            "match_line",
                            state.matchBlueTickets,
                            state.matchRedTickets,
                            LobbyText.clock(state.matchElapsed),
                            state.matchPlayers,
                            state.matchMaxPlayers));
                } else {
                    out.add(Component.translatable(
                            "pwp_core.lobby.match.players", state.matchPlayers, state.matchMaxPlayers));
                }
                if (v.hero() == LobbyHome.Hero.MATCH_CLOSED) out.add(tr("closed_hint"));
            }
            case FAILED -> {
                Component prep = com.pwp.coreclient.lobby.LobbyHud.prepLine(state);
                if (prep != null) out.add(prep);
                out.add(tr("failed_hint"));
            }
        }
        if (goal.kind() == LobbyHome.GoalKind.MICRO
                || goal.kind() == LobbyHome.GoalKind.FULL
                || goal.kind() == LobbyHome.GoalKind.WARMUP) {
            if (v.hero() != LobbyHome.Hero.JOIN && v.hero() != LobbyHome.Hero.MATCH_CLOSED) {
                out.add(tr("goal." + goal.kind().name().toLowerCase(java.util.Locale.ROOT), goal.need())
                        .copy()
                        .withStyle(s -> s.withColor(Colors.TEXT_ACCENT)));
            }
        }
        // подготовка сервера идёт параллельно голосованию — одной строкой (полоса — у сбора игроков)
        if (v.hero() != LobbyHome.Hero.FAILED && v.hero() != LobbyHome.Hero.WAITING_PLAYERS) {
            Component prep = com.pwp.coreclient.lobby.LobbyHud.prepLine(state);
            if (prep != null && !bar.isVisible())
                out.add(prep.copy().withStyle(s -> s.withColor(Colors.TEXT_SECONDARY)));
        }
        return out;
    }

    /** Лидер голосования: режим — подписью режима, фракции — из lang, карта — как есть. */
    private Component leadingLabel(String raw) {
        if (state.phase == LobbyStatePacket.PHASE_MODE_VOTE) return Component.literal(VoteTabRenderer.modeLabel(raw));
        return Component.literal(raw);
    }

    private void renderProfile(GuiGraphics g, Font font, float fade) {
        UIDraw.glass(g, profileR, fade, false);
        Rect in = profileR.inset(Spacing.SM - 2);
        UIDraw.icon(g, UIIcon.PROFILE, in.x(), in.y(), font.lineHeight, UIDraw.fade(Colors.ACCENT, fade));
        int hx = in.x() + font.lineHeight + Spacing.XS;
        if (profile == null) {
            UIDraw.text(g, font, tr("profile.title"), hx, in.y(), UIDraw.fade(PWPTheme.Text.HEADING, fade), false);
            UIDraw.text(
                    g,
                    font,
                    Component.translatable("pwp_core.gui.loading_profile"),
                    in.x(),
                    in.y() + font.lineHeight + Spacing.XS,
                    UIDraw.fade(PWPTheme.Text.MUTED, fade),
                    false);
            return;
        }
        JsonObject player = profile.has("player") ? profile.getAsJsonObject("player") : null;
        JsonObject st = profile.has("stats") ? profile.getAsJsonObject("stats") : profile;
        String nick = player != null && player.has("nickname")
                ? player.get("nickname").getAsString()
                : "—";
        UIDraw.text(g, font, tr("profile.title"), hx, in.y(), UIDraw.fade(PWPTheme.Text.CAPTION, fade), false);
        int nickY = in.y() + font.lineHeight + Spacing.XXS;
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.literal(nick), in.w()),
                in.x(),
                nickY,
                UIDraw.fade(PWPTheme.Text.HEADING, fade),
                false);
        int kills = i(st, "kills"), deaths = i(st, "deaths"), played = i(st, "matchesPlayed"), wins = i(st, "wins");
        Component[][] rows = {
            {tr("profile.level"), Component.literal(String.valueOf(i(profile, "level")))},
            {Component.literal("K/D"), Component.literal(String.format("%.2f", LobbyHome.kd(kills, deaths)))},
            {tr("profile.wins"), Component.literal(wins + " · " + LobbyHome.winrate(wins, played) + "%")},
            {tr("profile.matches"), Component.literal(String.valueOf(played))}
        };
        int y = nickY + font.lineHeight + Spacing.XXS;
        int fit = Math.max(0, (in.bottom() + 1 - y) / (font.lineHeight + 1));
        if (fit < rows.length && fit > 0) {
            // мало высоты (GUI 4): одна строка-сводка вместо двух первых строк и обрыва
            Component sum = tr(
                    "profile.short",
                    i(profile, "level"),
                    String.format("%.2f", LobbyHome.kd(kills, deaths)),
                    LobbyHome.winrate(wins, played));
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, sum, in.w()),
                    in.x(),
                    y,
                    UIDraw.fade(PWPTheme.Text.BODY, fade),
                    false);
            return;
        }
        for (Component[] r : rows) {
            if (y + font.lineHeight > in.bottom() + 1) break;
            UIDraw.keyValue(g, font, Rect.of(in.x(), y, in.w(), font.lineHeight), r[0], r[1], fade);
            y += font.lineHeight + 1;
        }
    }

    private void renderLeaders(GuiGraphics g, Font font, float fade) {
        if (leadersR.h() <= 0 || leadersR.h() < font.lineHeight * 2) return;
        UIDraw.glass(g, leadersR, fade, false);
        Rect in = leadersR.inset(Spacing.SM - 2);
        UIDraw.text(g, font, tr("leaders.title"), in.x(), in.y(), UIDraw.fade(PWPTheme.Text.HEADING, fade), false);
        int y = in.y() + font.lineHeight + Spacing.XS;
        if (leaders.isEmpty()) {
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, Component.translatable("pwp_core.lobby.leaders.empty_hint"), in.w()),
                    in.x(),
                    y,
                    UIDraw.fade(PWPTheme.Text.MUTED, fade),
                    false);
            return;
        }
        for (int k = 0; k < leaders.size(); k++) {
            if (y + font.lineHeight > in.bottom() + 1) break;
            String[] r = leaders.get(k);
            int c = k == 0 ? Colors.TEXT_ACCENT : PWPTheme.Text.BODY;
            UIDraw.keyValue(
                    g,
                    font,
                    Rect.of(in.x(), y, in.w(), font.lineHeight),
                    Component.literal((k + 1) + ". " + r[0]).withStyle(s -> s.withColor(c)),
                    tr("leaders.points", r[1]),
                    fade);
            y += font.lineHeight + 1;
        }
    }

    /**
     * Главная кнопка «Главной»: подпись x2 (пиксельный шрифт целым масштабом — чёткий), если кнопка высокая и
     * подпись помещается; иначе — как обычная {@link UIButton}.
     */
    private static final class BigButton extends UIButton {
        BigButton(Runnable onPress) {
            super(Component.empty(), onPress);
        }

        @Override
        protected void renderContent(GuiGraphics g, int textColor) {
            Font font = PWPTheme.Fonts.display();
            int lh = font.lineHeight;
            Rect b = bounds();
            int is = Spacing.ICON_SIZE;
            int iconBlock = icon != null ? is + Spacing.SM : 0;
            int tw = font.width(label) * 2;
            if (b.h() < 2 * lh + 2 * Spacing.XS || tw + iconBlock + 2 * Spacing.MD > b.w()) {
                super.renderContent(g, textColor);
                return;
            }
            int cx = b.x() + (b.w() - tw - iconBlock) / 2;
            int top = b.y() + contentShift;
            if (icon != null) UIDraw.icon(g, icon, cx, top + (b.h() - is) / 2, is, contentIconColor);
            UIDraw.textScaled(
                    g,
                    font,
                    label,
                    cx + iconBlock,
                    top + (b.h() - 2 * lh) / 2 + 1,
                    2,
                    textColor,
                    style != Style.ACCENT);
        }
    }

    // ================================================================ ввод

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (layer.mouseClicked(mx, my, button)) return true;
        if (sideSlot != null && slotR.h() > 0 && slotR.contains(mx, my) && sideSlot.mouseClicked(mx, my, button)) {
            return true;
        }
        return list.h() >= 48 && state != null && state.matchCount > 0 && matches.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        layer.mouseReleased(mx, my, button);
        return matches.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        return matches.mouseScrolled(mx, my, delta);
    }
}
