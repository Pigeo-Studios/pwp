package com.pwp.coreclient.social;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.TournamentData;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UIScrollList;
import com.pwp.coreclient.ui.UITabs;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * «Турниры» ({@code docs/SOCIAL_PLAN.md} §3.6). Слева — список (идёт, регистрация, прошедшие), справа — выбранный:
 * «Обзор» (что это, «Что делать» сейчас, моя команда, заявить/войти/выйти, «В бой»), «Сетка» (живая, раз в 20 с),
 * «Команды», «Как это работает» (шаги турнира, {@link SocialHelp}; она же — при пустом списке), «Судья»
 * (модератор: итог матча, переигровка; админ — статус турнира). Создают турнир на сайте модерации. Правила — core.
 * Превью: {@code /pwpui open core.tournaments}.
 */
@OnlyIn(Dist.CLIENT)
public class PWPTournamentScreen extends SocialScreen {
    private static final Logger LOG = LoggerFactory.getLogger(PWPTournamentScreen.class);
    private static final int ROW_H = 22;
    private static final int POLL_TICKS = 400; // 20 с, как сайт
    private static final long CONFIRM_MS = 3000;
    private static final int BOX_H = 22;

    private enum Tab {
        OVERVIEW,
        BRACKET,
        TEAMS,
        HOWTO,
        JUDGE
    }

    private final UITextField teamName = new UITextField(Component.translatable("pwp_core.tournament.team_hint"), 20);
    private final UITextField code = new UITextField(Component.translatable("pwp_core.tournament.code_hint"), 8);

    private Tab tab = Tab.OVERVIEW;
    private long selected;
    private long viewRequestedFor;
    private int selectedMatch = -1;
    private int ticks;
    private String confirmKey = "";
    private long confirmUntil;
    private int bracketScroll;

    private ClientTournaments.State previewState;
    private ClientTournaments.View previewView;

    private Rect infoRect = Rect.of(0, 0, 0, 0);
    private Rect bracketRect = Rect.of(0, 0, 0, 0);
    private Rect captionRect = Rect.of(0, 0, 0, 0);
    private Component caption = Component.empty();
    private Rect codeRect = Rect.of(0, 0, 0, 0);
    private Rect helpRect = Rect.of(0, 0, 0, 0);
    private List<SocialHelp.Item> help = List.of();
    private int helpScroll;

    public PWPTournamentScreen(Screen parent) {
        this(parent, false);
    }

    private PWPTournamentScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_core.tournament.title"), parent, preview);
        teamName.onEnter(this::register);
        code.onEnter(this::joinByCode);
    }

    public static PWPTournamentScreen preview(boolean longNames, boolean judge, String tab) {
        PWPTournamentScreen s = new PWPTournamentScreen(null, true);
        s.previewState = ClientTournaments.fixture(longNames, judge);
        s.previewView = ClientTournaments.fixtureView();
        s.selected = 1;
        if (tab != null) s.tab = Tab.valueOf(tab);
        return s;
    }

    /** Превью выбранного турнира фикстуры (2 — регистрация сборных: строка «Что делать»). */
    public static PWPTournamentScreen previewSelected(long id, String tab) {
        PWPTournamentScreen s = preview(false, false, tab);
        s.selected = id;
        return s;
    }

    /** Превью пустого списка: подпись и справка «Как это работает». */
    public static PWPTournamentScreen previewEmpty() {
        PWPTournamentScreen s = preview(false, false, null);
        s.previewState = new ClientTournaments.State(true, false, List.of(), false, false, true);
        return s;
    }

    private ClientTournaments.State st() {
        return previewState != null ? previewState : ClientTournaments.state();
    }

    private ClientTournaments.View view() {
        ClientTournaments.View v = previewView != null ? previewView : ClientTournaments.view();
        return v != null && v.id() == selected ? v : null;
    }

    @Override
    protected int dataVersion() {
        return previewState != null ? 0 : ClientTournaments.version();
    }

    @Override
    public void added() {
        super.added();
        if (!preview) ClientTournaments.request();
    }

    @Override
    protected void onTick() {
        if (selected > 0 && (viewRequestedFor != selected || ++ticks >= POLL_TICKS)) {
            ticks = 0;
            viewRequestedFor = selected;
            ClientTournaments.requestView(selected);
        }
    }

    private void send(Object packet, String what) {
        if (preview) {
            LOG.info("[PWPUI] tournament: {} (preview — без пакета)", what);
            return;
        }
        PacketHandler.INSTANCE.sendToServer(packet);
    }

    private ClientTournaments.Tournament current(ClientTournaments.State s) {
        for (ClientTournaments.Tournament t : s.list()) if (t.id() == selected) return t;
        return null;
    }

    @Override
    protected void build(Rect r) {
        ClientTournaments.State s = st();
        infoRect = Rect.of(0, 0, 0, 0);
        bracketRect = Rect.of(0, 0, 0, 0);
        captionRect = Rect.of(0, 0, 0, 0);
        codeRect = Rect.of(0, 0, 0, 0);
        helpRect = Rect.of(0, 0, 0, 0);
        if (!s.loaded() && !preview) {
            captionRect = r;
            caption = Component.translatable(s.error() ? "pwp_core.tournament.offline" : "pwp_core.tournament.loading");
            return;
        }
        if (s.list().isEmpty()) {
            // турниров нет — сразу объясняем, как они устроены: первый раз игрок попадает сюда именно так
            Font font = Minecraft.getInstance().font;
            int ch = (font.lineHeight + PWPTheme.Text.LINE_GAP) * 2 + Spacing.SM;
            captionRect = Rect.of(r.x(), r.y(), r.w(), ch);
            caption = Component.translatable("pwp_core.tournament.empty");
            helpRect = Rect.of(r.x(), r.y() + ch, r.w(), r.h() - ch);
            help = howto(null);
            return;
        }
        if (current(s) == null) selected = s.list().get(0).id();
        int lw = Math.max(110, Math.min(200, r.w() * 3 / 10));
        Rect[] cols = Flow.row(r, Spacing.SM, Flow.Justify.START, lw, Flow.flex(1));
        UIScrollList<ClientTournaments.Tournament> list =
                new UIScrollList<>(cols[0].x(), cols[0].y(), cols[0].w(), cols[0].h(), ROW_H, this::listRow);
        list.setItems(s.list());
        for (int i = 0; i < s.list().size(); i++) if (s.list().get(i).id() == selected) list.select(i);
        list.onSelect(t -> {
            selected = t.id();
            selectedMatch = -1;
            bracketScroll = 0;
            rebuildWidgets();
        });
        layer.add(list);
        ClientTournaments.Tournament t = current(s);
        List<Tab> tabs = new ArrayList<>(List.of(Tab.OVERVIEW, Tab.BRACKET, Tab.TEAMS, Tab.HOWTO));
        if (s.judge()) tabs.add(Tab.JUDGE);
        if (!tabs.contains(tab)) tab = Tab.OVERVIEW;
        List<Component> labels = new ArrayList<>();
        for (Tab x : tabs)
            labels.add(
                    Component.translatable("pwp_core.tournament.tab." + x.name().toLowerCase(Locale.ROOT)));
        Rect right = cols[1];
        UITabs tabsW = new UITabs(right.x(), right.y(), right.w(), labels, i -> {
            tab = tabs.get(i);
            helpScroll = 0;
            rebuildWidgets();
        });
        tabsW.select(tabs.indexOf(tab), false);
        layer.add(tabsW);
        int th = Spacing.BUTTON_TAB_HEIGHT + Spacing.SM;
        Rect content = Rect.of(right.x(), right.y() + th, right.w(), right.h() - th);
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        switch (tab) {
            case OVERVIEW -> buildOverview(content, s, t, bh);
            case BRACKET -> bracketRect = content;
            case TEAMS -> buildTeams(content);
            case HOWTO -> {
                helpRect = content;
                help = howto(t);
            }
            case JUDGE -> buildJudge(content, s, t, bh);
        }
    }

    // ───────────────────────────── как это работает ─────────────────────────────

    /** Справка по шагам турнира; {@code t == null} — общая (турниров нет), иначе под вид и размер выбранного. */
    private static List<SocialHelp.Item> howto(ClientTournaments.Tournament t) {
        String k = "pwp_core.tournament.howto.";
        List<SocialHelp.Item> out = new ArrayList<>();
        out.add(SocialHelp.Item.of(UIIcon.STAR, k + "what"));
        if (t == null || t.clan()) out.add(SocialHelp.Item.of(UIIcon.SHIELD, k + "clan"));
        if (t == null || !t.clan()) out.add(SocialHelp.Item.of(UIIcon.PROFILE, k + "open"));
        out.add(SocialHelp.Item.of(UIIcon.MAP, k + "bracket"));
        if (t == null) out.add(SocialHelp.Item.of(UIIcon.PLAY, k + "day"));
        else
            out.add(SocialHelp.Item.of(
                    UIIcon.PLAY, k + "day_n", com.pwp.api.social.TournamentRules.minToStart(t.teamSize())));
        out.add(SocialHelp.Item.of(UIIcon.CHECK, k + "result"));
        return out;
    }

    /** Что делать игроку прямо сейчас — по этапу турнира и его месту в нём; null — подсказывать нечего. */
    private static String nextStep(ClientTournaments.Tournament t) {
        ClientTournaments.MyTeam my = t.myTeam();
        boolean bracket = "LOCKED".equals(t.status()) || "RUNNING".equals(t.status());
        if (t.open() && my == null) {
            if (!t.registerDeny().isEmpty() && !t.clanTeam()) return null; // причину отказа покажет строка deny
            if (t.clan()) return t.clanTeam() ? "join_clan" : "register_clan";
            return "open";
        }
        if (t.open()) return my.captain() ? "captain" : "member";
        if (bracket && my != null && t.myMatch() == null) return "wait";
        if (bracket && my == null) return "watch";
        return null;
    }

    // ───────────────────────────── список ─────────────────────────────

    private static int statusColor(String status) {
        return switch (status) {
            case "RUNNING" -> Colors.SUCCESS_LIGHT;
            case "REGISTRATION" -> Colors.ACCENT;
            case "LOCKED" -> PWPTheme.Text.BODY;
            default -> PWPTheme.Text.MUTED;
        };
    }

    private static Component statusText(String status) {
        return Component.translatable("pwp_core.tournament.status." + status.toLowerCase(Locale.ROOT));
    }

    private void listRow(
            GuiGraphics g, ClientTournaments.Tournament t, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(x, y, x + w, y + h, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        g.fill(x, y + 2, x + 2, y + h - 2, statusColor(t.status()));
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.literal(t.title()), w - 10),
                x + 6,
                y + 2,
                PWPTheme.Text.HEADING,
                false);
        Component sub = t.myTeam() != null
                ? Component.translatable(
                        "pwp_core.tournament.row_mine",
                        statusText(t.status()),
                        t.myTeam().name())
                : Component.translatable("pwp_core.tournament.row", statusText(t.status()), t.teams(), t.maxTeams());
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, sub, w - 10),
                x + 6,
                y + 3 + font.lineHeight,
                statusColor(t.status()),
                false);
    }

    // ───────────────────────────── обзор ─────────────────────────────

    private void buildOverview(Rect r, ClientTournaments.State s, ClientTournaments.Tournament t, int bh) {
        int actions = 0;
        boolean reg = t.open();
        ClientTournaments.MyTeam my = t.myTeam();
        if (reg && my == null) actions = t.clan() ? 1 : 2;
        if (my != null && (reg || ("RUNNING".equals(t.status()) && t.myMatch() != null))) actions = 1;
        Rect info = Rect.of(r.x(), r.y(), r.w(), Math.max(20, r.h() - actions * (bh + Spacing.XS)));
        infoRect = info;
        int y = info.bottom() + Spacing.XS;
        int bw = Math.max(70, Math.min(Spacing.BUTTON_WIDTH, r.w() / 3));
        if (reg && my == null && t.clan()) {
            Rect[] row =
                    Flow.row(Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), Flow.flex(1));
            UIButton regB = add(
                    new UIButton(Component.translatable("pwp_core.tournament.register_clan"), this::register)
                            .style(UIButton.Style.ACCENT)
                            .icon(UIIcon.SHIELD),
                    row[0]);
            regB.setEnabled(t.registerDeny().isEmpty());
            UIButton joinB = add(
                    new UIButton(
                                    Component.translatable("pwp_core.tournament.join_clan"),
                                    () -> send(new TournamentData.Join(t.id(), ""), "join clan"))
                            .style(UIButton.Style.DARK)
                            .icon(UIIcon.PROFILE),
                    row[1]);
            joinB.setEnabled(t.clanTeam());
        } else if (reg && my == null) {
            Rect[] a = Flow.row(Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), bw);
            add(teamName, a[0]);
            add(
                    new UIButton(Component.translatable("pwp_core.tournament.create_team"), this::register)
                            .style(UIButton.Style.ACCENT)
                            .icon(UIIcon.STAR),
                    a[1]);
            y += bh + Spacing.XS;
            Rect[] b = Flow.row(Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), bw);
            add(code, b[0]);
            add(
                    new UIButton(Component.translatable("pwp_core.tournament.join_code"), this::joinByCode)
                            .style(UIButton.Style.DARK)
                            .icon(UIIcon.PROFILE),
                    b[1]);
        } else if (my != null && reg) {
            Rect[] row = Flow.row(Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), bw);
            codeRect = my.captain() && !my.code().isEmpty() ? row[0] : Rect.of(0, 0, 0, 0);
            boolean confirming = confirmUntil > net.minecraft.Util.getMillis() && confirmKey.equals("leave");
            add(
                    new UIButton(
                                    Component.translatable(
                                            confirming ? "pwp_core.clan.confirm" : "pwp_core.tournament.leave"),
                                    () -> confirm("leave", () -> send(new TournamentData.Leave(t.id()), "leave")))
                            .style(UIButton.Style.DANGER)
                            .icon(UIIcon.BACK),
                    row[1]);
        } else if (my != null && t.myMatch() != null) {
            Rect[] row = Flow.row(Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), bw);
            UIButton play = add(
                    new UIButton(
                                    Component.translatable("pwp_core.tournament.play"),
                                    () -> send(new TournamentData.Play(t.id()), "play"))
                            .style(UIButton.Style.ACCENT)
                            .icon(UIIcon.PLAY),
                    row[1]);
            play.setEnabled(t.myMatch().live() && s.lobby());
        }
    }

    private void register() {
        ClientTournaments.Tournament t = current(st());
        if (t == null) return;
        String name = t.clan() ? "" : teamName.value().trim();
        if (!t.clan() && name.isEmpty()) {
            teamName.focus();
            return;
        }
        send(new TournamentData.Register(t.id(), name), "register " + name);
    }

    private void joinByCode() {
        ClientTournaments.Tournament t = current(st());
        String c = code.value().trim();
        if (t == null) return;
        if (c.isEmpty()) {
            code.focus();
            return;
        }
        send(new TournamentData.Join(t.id(), c), "join " + c);
        code.value("");
    }

    private void confirm(String key, Runnable run) {
        long now = net.minecraft.Util.getMillis();
        if (key.equals(confirmKey) && now < confirmUntil) {
            confirmUntil = 0;
            confirmKey = "";
            run.run();
        } else {
            confirmKey = key;
            confirmUntil = now + CONFIRM_MS;
            status(Component.translatable("pwp_core.clan.confirm_hint"), false);
        }
        rebuildWidgets();
    }

    /** Строки «Обзора»: что за турнир, моя команда, ближайший матч. */
    private List<Component[]> overviewLines(ClientTournaments.Tournament t) {
        List<Component[]> out = new ArrayList<>();
        out.add(line("status", statusText(t.status())));
        out.add(line(
                "format",
                Component.translatable("pwp_core.tournament.format." + t.format()),
                Component.translatable("pwp_core.tournament.kind." + t.kind())));
        out.add(line(
                "size",
                Component.literal(t.teamSize() + "×" + t.teamSize()),
                Component.literal(t.teams() + "/" + t.maxTeams())));
        out.add(line("mode", Component.translatable("pwp_core.mode." + (t.mode().isEmpty() ? "micro" : t.mode()))));
        if (t.startsAt() > 0) {
            out.add(line(
                    "starts", Component.literal(new SimpleDateFormat("dd.MM HH:mm").format(new Date(t.startsAt())))));
        }
        if (!t.champion().isEmpty()) out.add(line("champion", Component.literal(t.champion())));
        ClientTournaments.MyTeam my = t.myTeam();
        if (my != null) {
            out.add(line(
                    "my_team",
                    Component.literal(my.name()),
                    Component.translatable(
                            my.ready() ? "pwp_core.tournament.ready" : "pwp_core.tournament.not_ready",
                            my.players().size(),
                            t.teamSize())));
            out.add(new Component[] {Component.literal(String.join(", ", my.players())), null});
        }
        if (t.myMatch() != null) {
            out.add(line(
                    t.myMatch().live() ? "match_live" : "match_next",
                    Component.literal(t.myMatch().vs())));
        } else if (my == null && t.open() && !t.registerDeny().isEmpty()) {
            out.add(new Component[] {Component.translatable("pwp_core.tournament.deny." + t.registerDeny()), null});
        }
        String next = nextStep(t);
        if (next != null) {
            // третья ячейка — признак «что делать сейчас»: рисуется акцентом сразу под статусом, чтобы не обрезалось
            out.add(1, new Component[] {
                Component.translatable("pwp_core.tournament.next." + next), Component.empty(), Component.empty()
            });
        }
        return out;
    }

    private static Component[] line(String key, Object... args) {
        return new Component[] {Component.translatable("pwp_core.tournament.info." + key, args), Component.empty()};
    }

    // ───────────────────────────── команды ─────────────────────────────

    private void buildTeams(Rect r) {
        ClientTournaments.View v = view();
        if (v == null) {
            captionRect = r;
            caption = Component.translatable("pwp_core.tournament.loading");
            return;
        }
        if (v.teams().isEmpty()) {
            captionRect = r;
            caption = Component.translatable("pwp_core.tournament.no_teams");
            return;
        }
        UIScrollList<ClientTournaments.Team> list =
                new UIScrollList<>(r.x(), r.y(), r.w(), r.h(), ROW_H, this::teamRow);
        list.setItems(v.teams());
        layer.add(list);
    }

    private void teamRow(
            GuiGraphics g, ClientTournaments.Team t, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (hover) g.fill(x, y, x + w, y + h, Styles.Control.BG_HOVER);
        int color = t.mine() ? PWPTheme.Text.ACCENT : PWPTheme.Text.HEADING;
        String seed = t.seed() > 0 ? "#" + t.seed() + " " : "";
        Component head = Component.literal(seed + t.name());
        UIDraw.text(g, font, UIDraw.ellipsize(font, head, w - 60), x + 4, y + 2, color, false);
        Component ready = Component.translatable(
                t.ready() ? "pwp_core.tournament.team_ready" : "pwp_core.tournament.team_not_ready",
                t.players().size());
        int rw = font.width(ready);
        UIDraw.text(
                g, font, ready, x + w - rw - 4, y + 2, t.ready() ? Colors.SUCCESS_LIGHT : PWPTheme.Text.MUTED, false);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.literal(String.join(", ", t.players())), w - 8),
                x + 4,
                y + 3 + font.lineHeight,
                PWPTheme.Text.MUTED,
                false);
    }

    // ───────────────────────────── судья ─────────────────────────────

    private void buildJudge(Rect r, ClientTournaments.State s, ClientTournaments.Tournament t, int bh) {
        ClientTournaments.View v = view();
        int adminRows = s.admin() ? 1 : 0;
        Rect listR = Rect.of(r.x(), r.y(), r.w(), Math.max(ROW_H, r.h() - (1 + adminRows) * (bh + Spacing.XS)));
        List<ClientTournaments.Match> matches = new ArrayList<>();
        if (v != null) {
            for (ClientTournaments.Match m : v.matches()) if (!m.bye() && m.a() > 0 && m.b() > 0) matches.add(m);
        }
        if (matches.isEmpty()) {
            captionRect = listR;
            caption = Component.translatable("pwp_core.tournament.judge_empty");
        } else {
            UIScrollList<ClientTournaments.Match> list = new UIScrollList<>(
                    listR.x(),
                    listR.y(),
                    listR.w(),
                    listR.h(),
                    14,
                    (g, m, x, y, w, h, hover, sel) -> judgeRow(g, v, m, x, y, w, h, hover, sel));
            list.setItems(matches);
            for (int i = 0; i < matches.size(); i++) if (matches.get(i).idx() == selectedMatch) list.select(i);
            list.onSelect(m -> {
                selectedMatch = m.idx();
                rebuildWidgets();
            });
            layer.add(list);
        }
        ClientTournaments.Match sel = null;
        for (ClientTournaments.Match m : matches) if (m.idx() == selectedMatch) sel = m;
        int y = listR.bottom() + Spacing.XS;
        Rect[] row = Flow.row(
                Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), Flow.flex(1), Flow.flex(1));
        ClientTournaments.Match m = sel;
        boolean running = "RUNNING".equals(t.status());
        UIButton winA = add(
                new UIButton(
                                Component.translatable(
                                        "pwp_core.tournament.win", m == null || v == null ? "A" : v.name(m.a())),
                                () -> send(new TournamentData.Judge(t.id(), m.idx(), m.a()), "win a"))
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.CHECK),
                row[0]);
        winA.setEnabled(running && m != null && m.playable());
        UIButton winB = add(
                new UIButton(
                                Component.translatable(
                                        "pwp_core.tournament.win", m == null || v == null ? "B" : v.name(m.b())),
                                () -> send(new TournamentData.Judge(t.id(), m.idx(), m.b()), "win b"))
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.CHECK),
                row[1]);
        winB.setEnabled(running && m != null && m.playable());
        boolean confirming =
                confirmUntil > net.minecraft.Util.getMillis() && confirmKey.equals("reset" + selectedMatch);
        UIButton reset = add(
                new UIButton(
                                Component.translatable(
                                        confirming ? "pwp_core.clan.confirm" : "pwp_core.tournament.reset"),
                                () -> confirm(
                                        "reset" + m.idx(),
                                        () -> send(new TournamentData.Judge(t.id(), m.idx(), 0), "reset")))
                        .style(UIButton.Style.DANGER)
                        .icon(UIIcon.REPLAY),
                row[2]);
        reset.setEnabled(running && m != null && (m.playable() || "DONE".equals(m.status())));
        if (!s.admin()) return;
        y += bh + Spacing.XS;
        List<String> next =
                switch (t.status()) {
                    case "DRAFT" -> List.of("REGISTRATION");
                    case "REGISTRATION" -> List.of("LOCKED", "DRAFT");
                    case "LOCKED" -> List.of("RUNNING", "REGISTRATION");
                    default -> List.of();
                };
        int[] widths = new int[next.size() + 1];
        java.util.Arrays.fill(widths, Flow.flex(1));
        Rect[] a = Flow.row(Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, widths);
        for (int i = 0; i < next.size(); i++) {
            String to = next.get(i);
            add(
                    new UIButton(
                                    Component.translatable("pwp_core.tournament.to." + to.toLowerCase(Locale.ROOT)),
                                    () -> send(new TournamentData.SetStatus(t.id(), to), "status " + to))
                            .style(i == 0 ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                            .icon(i == 0 ? UIIcon.PLAY : UIIcon.BACK),
                    a[i]);
        }
        boolean over = "FINISHED".equals(t.status()) || "CANCELLED".equals(t.status());
        boolean confirmingCancel = confirmUntil > net.minecraft.Util.getMillis() && confirmKey.equals("cancel");
        UIButton cancel = add(
                new UIButton(
                                Component.translatable(
                                        confirmingCancel
                                                ? "pwp_core.clan.confirm"
                                                : "pwp_core.tournament.to.cancelled"),
                                () -> confirm(
                                        "cancel",
                                        () -> send(new TournamentData.SetStatus(t.id(), "CANCELLED"), "cancel")))
                        .style(UIButton.Style.DANGER)
                        .icon(UIIcon.CLOSE),
                a[next.size()]);
        cancel.setEnabled(!over);
    }

    private void judgeRow(
            GuiGraphics g,
            ClientTournaments.View v,
            ClientTournaments.Match m,
            int x,
            int y,
            int w,
            int h,
            boolean hover,
            boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(x, y, x + w, y + h, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        String text = "#" + (m.idx() + 1) + " " + v.name(m.a()) + " — " + v.name(m.b());
        Component st =
                Component.translatable("pwp_core.tournament.match." + m.status().toLowerCase(Locale.ROOT));
        int sw = font.width(st);
        int color = "LIVE".equals(m.status())
                ? Colors.SUCCESS_LIGHT
                : "DONE".equals(m.status()) ? PWPTheme.Text.MUTED : PWPTheme.Text.BODY;
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.literal(text), w - sw - 12),
                x + 4,
                y + 3,
                PWPTheme.Text.BODY,
                false);
        UIDraw.text(g, font, st, x + w - sw - 4, y + 3, color, false);
    }

    // ───────────────────────────── рисунок ─────────────────────────────

    @Override
    protected void renderUnder(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Font font = Minecraft.getInstance().font;
        ClientTournaments.Tournament t = current(st());
        if (infoRect.w() > 0 && t != null) drawOverview(g, font, t);
        if (bracketRect.w() > 0) drawBracket(g, font, bracketRect);
        if (captionRect.w() > 0) caption(g, font, caption, captionRect, PWPTheme.Text.MUTED);
        if (helpRect.w() > 0) SocialHelp.draw(g, font, helpRect, help, helpScroll);
        if (codeRect.w() > 0 && t != null && t.myTeam() != null) {
            Component c = Component.translatable(
                    "pwp_core.tournament.my_code", t.myTeam().code());
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, c, codeRect.w()),
                    codeRect.x(),
                    codeRect.y() + (codeRect.h() - font.lineHeight) / 2 + 1,
                    PWPTheme.Text.ACCENT,
                    false);
        }
    }

    private void drawOverview(GuiGraphics g, Font font, ClientTournaments.Tournament t) {
        int x = infoRect.x();
        int y = infoRect.y();
        // одна деталь: крупное название турнира
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(1.5F, 1.5F, 1F);
        String title = font.plainSubstrByWidth(t.title(), (int) (infoRect.w() / 1.5F));
        g.drawString(font, title, 0, 0, Colors.ACCENT, true);
        g.pose().popPose();
        y += (int) (font.lineHeight * 1.5F) + Spacing.XS;
        if (!t.description().isEmpty()) {
            for (var l : font.split(Component.literal(t.description()), infoRect.w())) {
                if (y + font.lineHeight > infoRect.bottom()) return;
                g.drawString(font, l, x, y, PWPTheme.Text.MUTED, false);
                y += font.lineHeight + 1;
            }
            y += Spacing.XS;
        }
        for (Component[] l : overviewLines(t)) {
            for (var part : font.split(l[0], infoRect.w())) {
                if (y + font.lineHeight > infoRect.bottom()) return;
                int color =
                        l.length > 2 ? PWPTheme.Text.ACCENT : l[1] == null ? PWPTheme.Text.MUTED : PWPTheme.Text.BODY;
                g.drawString(font, part, x, y, color, false);
                y += font.lineHeight + 2;
            }
        }
    }

    /** Сетка: колонки по раундам верхней сетки, ниже — нижняя (двойное выбывание), финал справа. */
    private void drawBracket(GuiGraphics g, Font font, Rect r) {
        ClientTournaments.View v = view();
        if (v == null || v.matches().isEmpty()) {
            caption(
                    g,
                    font,
                    Component.translatable(
                            v == null ? "pwp_core.tournament.loading" : "pwp_core.tournament.no_bracket"),
                    r,
                    PWPTheme.Text.MUTED);
            return;
        }
        Map<String, List<ClientTournaments.Match>> cols = new LinkedHashMap<>();
        for (ClientTournaments.Match m : v.matches()) {
            cols.computeIfAbsent(m.side() + m.round(), k -> new ArrayList<>()).add(m);
        }
        int wRounds = 0;
        int lRounds = 0;
        for (ClientTournaments.Match m : v.matches()) {
            if ("W".equals(m.side())) wRounds = Math.max(wRounds, m.round());
            if ("L".equals(m.side())) lRounds = Math.max(lRounds, m.round());
        }
        boolean dbl = lRounds > 0;
        int columns = Math.max(wRounds + (dbl ? 1 : 0), lRounds);
        int gap = Spacing.SM;
        int colW = Math.max(60, (r.w() - gap * (columns - 1)) / Math.max(1, columns));
        List<ClientTournaments.Match> w1 = cols.getOrDefault("W1", List.of());
        int wHeight = Math.max(1, w1.size()) * (BOX_H + Spacing.XS);
        int lHeight = 0;
        for (int lr = 1; lr <= lRounds; lr++)
            lHeight = Math.max(lHeight, cols.getOrDefault("L" + lr, List.of()).size() * (BOX_H + Spacing.XS));
        int total = wHeight + (dbl ? lHeight + font.lineHeight + Spacing.MD : 0);
        bracketScroll = Math.max(0, Math.min(bracketScroll, Math.max(0, total - r.h())));
        g.enableScissor(r.x(), r.y(), r.right(), r.bottom());
        int top = r.y() - bracketScroll;
        for (int round = 1; round <= wRounds; round++) {
            List<ClientTournaments.Match> ms = cols.getOrDefault("W" + round, List.of());
            int cx = r.x() + (round - 1) * (colW + gap);
            int slotH = wHeight / Math.max(1, ms.size());
            for (ClientTournaments.Match m : ms) {
                int by = top + m.slot() * slotH + (slotH - BOX_H) / 2;
                drawBox(g, font, v, m, cx, by, colW);
            }
        }
        if (dbl) {
            List<ClientTournaments.Match> gf = cols.getOrDefault("F1", List.of());
            int cx = r.x() + wRounds * (colW + gap);
            for (ClientTournaments.Match m : gf) drawBox(g, font, v, m, cx, top + (wHeight - BOX_H) / 2, colW);
            int ly = top + wHeight + Spacing.MD;
            g.drawString(
                    font, Component.translatable("pwp_core.tournament.lower"), r.x(), ly, PWPTheme.Text.MUTED, false);
            ly += font.lineHeight + 2;
            for (int lr = 1; lr <= lRounds; lr++) {
                List<ClientTournaments.Match> ms = cols.getOrDefault("L" + lr, List.of());
                int lcolW = Math.max(50, (r.w() - gap * (lRounds - 1)) / lRounds);
                int lx = r.x() + (lr - 1) * (lcolW + gap);
                for (ClientTournaments.Match m : ms)
                    drawBox(g, font, v, m, lx, ly + m.slot() * (BOX_H + Spacing.XS), lcolW);
            }
        }
        g.disableScissor();
    }

    private void drawBox(
            GuiGraphics g, Font font, ClientTournaments.View v, ClientTournaments.Match m, int x, int y, int w) {
        boolean live = "LIVE".equals(m.status());
        int border =
                live ? Colors.SUCCESS_LIGHT : m.idx() == v.matches().size() - 1 ? Colors.ACCENT : Colors.ACCENT_DIM;
        UIDraw.box(g, x, y, w, BOX_H, 0, 0xAA101010, border);
        drawSide(g, font, v, m, m.a(), x, y + 2, w);
        drawSide(g, font, v, m, m.b(), x, y + 2 + font.lineHeight + 1, w);
    }

    private void drawSide(
            GuiGraphics g,
            Font font,
            ClientTournaments.View v,
            ClientTournaments.Match m,
            long team,
            int x,
            int y,
            int w) {
        String name = team < 0 ? "…" : team == 0 ? "—" : v.name(team);
        ClientTournaments.Team t = team > 0 ? v.team(team) : null;
        boolean won = team > 0 && m.winner() == team;
        boolean lost = m.winner() > 0 && team > 0 && m.winner() != team;
        int color = won
                ? Colors.ACCENT
                : lost ? PWPTheme.Text.MUTED : t != null && t.mine() ? PWPTheme.Text.ACCENT : PWPTheme.Text.BODY;
        g.drawString(font, font.plainSubstrByWidth(name, w - 6), x + 3, y, color, false);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (bracketRect.w() > 0 && bracketRect.contains(mx, my)) {
            bracketScroll -= (int) (delta * BOX_H);
            return true;
        }
        if (helpRect.w() > 0 && helpRect.contains(mx, my)) {
            helpScroll = SocialHelp.scroll(helpScroll, delta, Minecraft.getInstance().font, help, helpRect);
            return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }

    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new PWPTournamentScreen(mc.screen));
    }
}
