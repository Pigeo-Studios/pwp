package com.pwp.coreclient.admin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.pwp.api.moderation.ModerationAdvice;
import com.pwp.api.moderation.ReportCases;
import com.pwp.api.moderation.TicketRules;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.ModerationAction;
import com.pwp.coreclient.network.data.ReportData;
import com.pwp.coreclient.progress.InfoBlock;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIChat;
import com.pwp.coreclient.ui.UIChoice;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIModal;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.UIScrollList;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Вкладка «Жалобы» (MODERATOR+): очередь дел всех серверов. Жалобы на одного игрока склеены в одно дело ({@link
 * ReportCases}), просьбы о помощи — сверху. Слева список, справа — переписка, история игрока, подсказка «что
 * обычно делают» и действия: наблюдать, телепорт, наказать, ответить авторам, закрыть дело с вердиктом (авторы получат
 * итог). Core недоступен — обращения этого сервера, без ответов и закрытия. Опрос раз в 5 с.
 */
@OnlyIn(Dist.CLIENT)
public class ReportsTab implements AdminTab {
    private static final Logger LOG = LoggerFactory.getLogger(ReportsTab.class);
    private static final int POLL_TICKS = 100;
    private static final int ROW_H = 24;
    private static final int TEMPLATES = 5;

    private final List<ReportCases.Case> cases = new ArrayList<>();
    private List<String> online = new ArrayList<>();
    private String me = "";
    private String source = "";
    private boolean closed;
    private String selectedKey = "";
    private String lastJson = "";
    private int ticks;
    private int template = -1;
    private Host host;
    private AdminBackend backend;

    /** История выбранного: для кого пришла и что в ней. */
    private String targetUuid = "";

    private List<ModerationAdvice.Past> history = new ArrayList<>();
    private int[] counts;

    private UIScrollList<ReportCases.Case> list;
    private final UIChat chat = new UIChat();
    private final UITextField reply =
            new UITextField(Component.translatable("pwp_core.admin.reports.reply_hint"), TicketRules.TEXT_MAX);

    public ReportsTab() {
        reply.onEnter(this::sendReply);
    }

    public ReportsTab(JsonObject preset) {
        this();
        accept(preset);
    }

    /** Общая вкладка: данные нужны и пока эта половина не показана. */
    void attach(Host host) {
        this.host = host;
        this.backend = host.backend();
    }

    /** Дел, где ждут ответа или разбора — для подписи переключателя. */
    int waiting() {
        return closed ? 0 : cases.size();
    }

    public static JsonObject fixture(boolean empty) {
        JsonObject o = new JsonObject();
        o.addProperty("source", "core");
        o.addProperty("me", "ModerMax");
        JsonArray online = new JsonArray();
        online.add("Griefer_1");
        online.add("Kate");
        o.add("online", online);
        JsonArray arr = new JsonArray();
        if (!empty) {
            String[][] rows = {
                {"15", "help", "Kate", "", "help", "Застряла в стене у ФОБа, не могу выбраться"},
                {"14", "report", "Steve", "Griefer_1", "teamkill", "убил меня трижды на мейне"},
                {"13", "report", "Alex", "Griefer_1", "grief", "взорвал нашу технику"},
                {"12", "report", "PWP", "Griefer_1", "teamkill", "5 тимкиллов за матч"},
                {"11", "report", "Alex", "ToxicGuy_With_A_Long_Name", "toxic", ""}
            };
            for (String[] r : rows) {
                JsonObject e = new JsonObject();
                e.addProperty("id", Long.parseLong(r[0]));
                e.addProperty("kind", r[1]);
                e.addProperty("server", "match_01");
                e.addProperty("reporter", r[2]);
                e.addProperty("reporterUuid", r[2]);
                e.addProperty("target", r[3]);
                e.addProperty("reason", r[4]);
                e.addProperty("details", r[5]);
                e.addProperty("status", "open");
                e.addProperty("createdAt", System.currentTimeMillis() - 600_000L);
                arr.add(e);
            }
        }
        if (!empty) {
            JsonObject said = new JsonObject();
            said.addProperty("author", "ModerMax");
            said.addProperty("staff", true);
            said.addProperty("text", "Иду к вам, не выходите");
            said.addProperty("at", System.currentTimeMillis() - 300_000L);
            JsonArray talk = new JsonArray();
            talk.add(said);
            arr.get(0).getAsJsonObject().add("messages", talk);
        }
        o.add("tickets", arr);
        return o;
    }

    @Override
    public boolean wide() {
        return true;
    }

    @Override
    public void onShown() {
        ticks = POLL_TICKS;
    }

    @Override
    public void tick() {
        if (backend == null || backend.preview()) return;
        if (++ticks >= POLL_TICKS) {
            ticks = 0;
            JsonObject q = new JsonObject();
            q.addProperty("status", closed ? "closed" : "open");
            backend.request(ReportData.REPORTS_TYPE, q.toString());
        }
    }

    @Override
    public void onData(String type, String json) {
        try {
            if (ReportData.REPORTS_TYPE.equals(type)) {
                if (json.equals(lastJson)) return;
                lastJson = json;
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                // опоздавший ответ другого фильтра
                if (o.has("status") && "closed".equals(TicketJson.str(o, "status")) != closed) return;
                accept(o);
                if (host != null) host.relayout();
            } else if (ReportData.TARGET_TYPE.equals(type)) {
                acceptTarget(JsonParser.parseString(json).getAsJsonObject());
                if (host != null) host.relayout();
            }
        } catch (JsonParseException | IllegalStateException | UnsupportedOperationException e) {
            LOG.warn("ReportsTab: битый ответ {}", type, e);
        }
    }

    private void accept(JsonObject o) {
        source = TicketJson.str(o, "source");
        me = TicketJson.str(o, "me");
        online = TicketJson.strings(o, "online");
        cases.clear();
        cases.addAll(ReportCases.group(TicketJson.tickets(o)));
        if (current() == null) select(cases.isEmpty() ? null : cases.get(0));
    }

    private void acceptTarget(JsonObject o) {
        if (!TicketJson.str(o, "uuid").equals(targetUuid)) return;
        history = new ArrayList<>();
        if (o.has("history") && o.get("history").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("history")) {
                JsonObject h = e.getAsJsonObject();
                history.add(new ModerationAdvice.Past(TicketJson.str(h, "type"), TicketJson.num(h, "createdAt")));
            }
        }
        counts = null;
        if (o.has("counts") && o.get("counts").isJsonObject()) {
            JsonObject c = o.getAsJsonObject("counts");
            counts = new int[] {
                (int) TicketJson.num(c, "open"), (int) TicketJson.num(c, "closed"), (int) TicketJson.num(c, "action")
            };
        }
    }

    private ReportCases.Case current() {
        for (ReportCases.Case c : cases) if (c.key().equals(selectedKey)) return c;
        return null;
    }

    private void select(ReportCases.Case c) {
        String key = c == null ? "" : c.key();
        if (!key.equals(selectedKey)) {
            reply.value("");
            template = -1;
        }
        selectedKey = key;
        String uuid = c == null ? "" : c.subjectUuid();
        if (!uuid.equals(targetUuid)) {
            targetUuid = uuid;
            history = new ArrayList<>();
            counts = null;
            if (!uuid.isEmpty() && backend != null && !backend.preview()) {
                JsonObject q = new JsonObject();
                q.addProperty("uuid", uuid);
                backend.request(ReportData.TARGET_TYPE, q.toString());
            }
        }
    }

    // ---------------------------------------------------------------- раскладка

    @Override
    public void init(Host host, Rect area) {
        this.host = host;
        boolean first = backend == null;
        backend = host.backend();
        if (first && !targetUuid.isEmpty()) {
            targetUuid = "";
            select(current());
        }
        // не уже 136: иначе «Открытые» и «Закрытые» обрезаются в маленьком окне
        int leftW = Math.max(136, Math.min(220, area.w() * 34 / 100));
        Rect[] cols = Flow.row(area, Spacing.SM, Flow.Justify.START, leftW, Flow.flex(1));
        initList(host, cols[0]);
        initDetails(host, cols[1]);
    }

    private void initList(Host host, Rect r) {
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        Rect[] v = Flow.column(r, Spacing.XS, Flow.Justify.START, bh, Flow.flex(1));
        Rect[] f = Flow.row(v[0], Spacing.XS, Flow.Justify.START, Flow.flex(1), Flow.flex(1));
        place(host, filter("open", false), f[0]);
        place(host, filter("closed", true), f[1]);
        int keepScrollW = v[1].w();
        if (list == null || list.width() != keepScrollW || list.x() != v[1].x() || list.height() != v[1].h()) {
            list = new UIScrollList<>(v[1].x(), v[1].y(), v[1].w(), v[1].h(), ROW_H, this::row);
            list.onSelect(c -> {
                select(c);
                host.relayout();
            });
        }
        list.setItems(cases);
        list.select(cases.indexOf(current()));
        host.add(list);
    }

    private UIButton filter(String id, boolean value) {
        return new UIButton(Component.translatable("pwp_core.admin.reports.filter." + id), () -> {
                    if (closed == value) return;
                    closed = value;
                    cases.clear();
                    lastJson = "";
                    select(null);
                    ticks = POLL_TICKS;
                    host.relayout();
                })
                .style(closed == value ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                .selected(closed == value);
    }

    private void row(GuiGraphics g, ReportCases.Case c, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) {
            g.fill(x, y, x + w, y + h - 1, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        }
        // полоса срочности: помощь без ответа и тяжёлые дела заметны сразу
        int bar = c.help() && c.awaitingReply()
                ? PWPTheme.Text.ACCENT
                : c.score() >= 6 ? 0xFFE06C5A : c.score() >= 3 ? 0xFFE0B85A : 0xFF6A7480;
        g.fill(x, y, x + 2, y + h - 1, bar);
        Component title = c.help()
                ? Component.translatable("pwp_core.admin.reports.row_help", c.subject())
                : c.tickets().size() > 1
                        ? Component.translatable(
                                "pwp_core.admin.reports.row_many",
                                c.subject(),
                                c.tickets().size())
                        : Component.literal(c.subject());
        Component sub = c.help()
                ? Component.translatable("pwp_core.admin.reports.row_help_sub", TicketJson.ago(c.lastAt()), c.server())
                : Component.translatable(
                        "pwp_core.admin.reports.row_sub",
                        TicketJson.reason(c.topReason()),
                        c.reporters(),
                        TicketJson.ago(c.lastAt()));
        if (!c.claimedBy().isEmpty()) {
            sub = Component.translatable("pwp_core.admin.reports.row_claimed", c.claimedBy())
                    .append(" · ")
                    .append(sub);
        }
        UIDraw.text(g, font, UIDraw.ellipsize(font, title, w - 10), x + 6, y + 3, PWPTheme.Text.BODY, false);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, sub, w - 10),
                x + 6,
                y + 3 + font.lineHeight + 1,
                PWPTheme.Text.MUTED,
                false);
    }

    private void initDetails(Host host, Rect r) {
        ReportCases.Case c = current();
        if (c == null) {
            InfoBlock none = new InfoBlock(
                    () -> Component.translatable("pwp_core.admin.reports.none"),
                    () -> List.of(InfoBlock.Row.text(sourceLine())));
            none.setBounds(Rect.of(r.x(), r.y(), r.w(), Math.min(r.h(), none.measure(r.w()))));
            host.add(none);
            return;
        }
        boolean actionable = c.open() && c.ids().stream().allMatch(id -> id > 0);
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        int rows = c.open() ? (c.help() ? 3 : 4) : 1;
        int actionsH = rows * bh + (rows - 1) * Spacing.XXS;
        Rect[] v = Flow.column(r, Spacing.XS, Flow.Justify.START, Flow.flex(1), actionsH);
        initText(host, v[0], c);

        int y = v[1].y();
        boolean here = online.contains(c.subject());
        Rect line = Rect.of(r.x(), y, r.w(), bh);
        row(host, line, who(c, here), claim(c, actionable));
        if (!c.open()) return;
        y += bh + Spacing.XXS;
        if (!c.help()) {
            row(
                    host,
                    Rect.of(r.x(), y, r.w(), bh),
                    punish(c, here, "warn", () -> new ModerationAction.Warn(c.subject(), why(c))),
                    punish(c, here, "chat_mute", () -> new ModerationAction.ChatMute(c.subject(), 30, why(c))),
                    punish(c, here, "kick", () -> new ModerationAction.Kick(c.subject(), why(c))),
                    punish(c, here, "ban_1d", () -> new ModerationAction.Ban(c.subject(), "1d", why(c))));
            y += bh + Spacing.XXS;
        }
        Rect[] input = Flow.row(
                Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), Math.max(96, r.w() / 3));
        reply.setBounds(input[0]);
        reply.setEnabled(actionable);
        host.add(reply);
        UIChoice templates = new UIChoice(
                () -> template < 0
                        ? Component.translatable("pwp_core.admin.reports.template")
                        : Component.translatable("pwp_core.admin.reports.template_n", template + 1, TEMPLATES),
                d -> {
                    template = template < 0 ? 0 : Math.floorMod(template + d, TEMPLATES);
                    reply.value(Component.translatable("pwp_core.ticket.template." + (template + 1))
                            .getString());
                });
        templates.setEnabled(actionable);
        place(host, templates, input[1]);
        y += bh + Spacing.XXS;

        List<UIButton> end = new ArrayList<>();
        end.add(send(c, actionable));
        if (c.help()) {
            end.add(resolve(c, actionable, TicketRules.Verdict.ANSWERED));
            end.add(resolve(c, actionable, TicketRules.Verdict.REJECTED));
        } else {
            end.add(resolve(c, actionable, TicketRules.Verdict.ACTION));
            end.add(resolve(c, actionable, TicketRules.Verdict.CLEAN));
            end.add(resolve(c, actionable, TicketRules.Verdict.UNCLEAR));
        }
        row(host, Rect.of(r.x(), y, r.w(), bh), end.toArray(UIButton[]::new));
    }

    /** Сверху сводка по делу (прокручивается, не больше двух пятых), под ней переписка всех жалоб дела. */
    private void initText(Host host, Rect r, ReportCases.Case c) {
        InfoBlock summary = new InfoBlock(() -> caseTitle(c), () -> summaryRows(c));
        int h = summary.measure(r.w());
        int top = Math.min(h, r.h() * 2 / 5);
        UIScrollArea area = new UIScrollArea();
        area.setBounds(Rect.of(r.x(), r.y(), r.w(), top));
        int w = area.contentWidth(h);
        area.place(summary, Rect.of(0, 0, w, summary.measure(w)));
        host.add(area);
        chat.thread(c.key(), TicketBubbles.of(c));
        chat.setBounds(Rect.of(r.x(), r.y() + top + Spacing.XS, r.w(), r.h() - top - Spacing.XS));
        host.add(chat);
    }

    private Component caseTitle(ReportCases.Case c) {
        return c.help()
                ? Component.translatable("pwp_core.admin.reports.row_help", c.subject())
                : Component.translatable("pwp_core.admin.reports.case", c.subject());
    }

    private List<InfoBlock.Row> summaryRows(ReportCases.Case c) {
        List<InfoBlock.Row> rows = new ArrayList<>();
        if (!c.help()) {
            c.reasons()
                    .forEach((reason, n) -> rows.add(InfoBlock.Row.kv(
                            TicketJson.reason(reason),
                            Component.translatable("pwp_core.admin.reports.from_players", n))));
        }
        rows.add(InfoBlock.Row.kv(
                Component.translatable("pwp_core.admin.reports.where"),
                online.contains(c.subject())
                        ? Component.translatable("pwp_core.admin.reports.here")
                        : Component.translatable("pwp_core.admin.reports.elsewhere", c.server())));
        if (!c.help()) {
            if (counts != null) {
                rows.add(InfoBlock.Row.kv(
                        Component.translatable("pwp_core.admin.reports.past"),
                        Component.translatable("pwp_core.admin.reports.past_value", counts[1], counts[2])));
            }
            long now = System.currentTimeMillis();
            rows.add(InfoBlock.Row.kv(
                    Component.translatable("pwp_core.admin.reports.punished"),
                    Component.translatable(
                            "pwp_core.admin.reports.punished_value",
                            ModerationAdvice.recent(history, now),
                            ModerationAdvice.bans(history))));
            ModerationAdvice.Step step = ModerationAdvice.suggest(c.topReason(), history, now);
            rows.add(InfoBlock.Row.accent(
                    Component.translatable("pwp_core.admin.reports.advice"),
                    Component.translatable("pwp_core.admin.reports.advice." + step.key())));
        }
        if (c.open() && !c.claimedBy().isEmpty()) {
            rows.add(InfoBlock.Row.kv(
                    Component.translatable("pwp_core.admin.reports.claimed"), Component.literal(c.claimedBy())));
        }
        if ("local".equals(source)) rows.add(InfoBlock.Row.text(sourceLine()));
        return rows;
    }

    // ---------------------------------------------------------------- кнопки

    private UIButton[] who(ReportCases.Case c, boolean here) {
        UIButton watch = button(
                "spectate",
                () -> backend.perform(
                        ModerationAction.SPECTATE,
                        () -> PacketHandler.INSTANCE.sendToServer(new ModerationAction.Spectate(c.subject()))));
        UIButton tp = button(
                "goto",
                () -> backend.perform(
                        ModerationAction.TELEPORT,
                        () -> PacketHandler.INSTANCE.sendToServer(new ModerationAction.Teleport(c.subject()))));
        watch.setEnabled(here);
        tp.setEnabled(here);
        return new UIButton[] {watch, tp};
    }

    private UIButton claim(ReportCases.Case c, boolean actionable) {
        boolean mine = !me.isEmpty() && me.equals(c.claimedBy());
        UIButton b = button(
                mine ? "release" : "claim",
                () -> backend.perform(
                        ReportData.ACTION_CLAIM,
                        () -> PacketHandler.INSTANCE.sendToServer(new ReportData.Claim(c.ids(), !mine))));
        b.setEnabled(actionable);
        return b;
    }

    private UIButton punish(ReportCases.Case c, boolean here, String id, Supplier<Object> packet) {
        Component label = Component.translatable("pwp_core.admin.reports." + id);
        UIButton b = new UIButton(
                        label,
                        () -> host.showModal(new UIModal(
                                        label,
                                        Component.translatable(
                                                "pwp_core.admin.mod.confirm",
                                                label,
                                                c.subject(),
                                                TicketJson.reason(c.topReason())))
                                .button(Component.translatable("pwp_core.ui.cancel"), UIButton.Style.DARK, null)
                                .button(
                                        label,
                                        UIButton.Style.DANGER,
                                        () -> backend.perform(
                                                "mod." + id, () -> PacketHandler.INSTANCE.sendToServer(packet.get())))))
                .style(id.equals("warn") || id.equals("chat_mute") ? UIButton.Style.DARK : UIButton.Style.DANGER);
        b.setEnabled(here);
        return b;
    }

    /** Причина для наказания — на языке модератора. */
    private static String why(ReportCases.Case c) {
        return TicketJson.reason(c.topReason()).getString();
    }

    private UIButton send(ReportCases.Case c, boolean actionable) {
        UIButton b = button("send", this::sendReply);
        b.setEnabled(actionable);
        return b;
    }

    private void sendReply() {
        ReportCases.Case c = current();
        if (c == null || !c.open() || !c.ids().stream().allMatch(id -> id > 0)) return;
        String text = reply.value().trim();
        if (text.isEmpty()) {
            reply.focus();
            return;
        }
        backend.perform(
                ReportData.ACTION_REPLY,
                () -> PacketHandler.INSTANCE.sendToServer(new ReportData.Reply(c.ids(), text)));
        reply.value("");
        ticks = POLL_TICKS - 30;
    }

    private UIButton resolve(ReportCases.Case c, boolean actionable, TicketRules.Verdict v) {
        UIButton b = button("resolve." + v.code(), () -> {
            String text = reply.value().trim();
            backend.perform(
                    ReportData.ACTION_RESOLVE,
                    () -> PacketHandler.INSTANCE.sendToServer(new ReportData.Resolve(c.ids(), v.code(), text)));
            reply.value("");
        });
        b.style(
                v == TicketRules.Verdict.ACTION || v == TicketRules.Verdict.ANSWERED
                        ? UIButton.Style.ACCENT
                        : UIButton.Style.DARK);
        b.setEnabled(actionable);
        return b;
    }

    private UIButton button(String id, Runnable action) {
        return new UIButton(Component.translatable("pwp_core.admin.reports." + id), action).style(UIButton.Style.DARK);
    }

    private void row(Host host, Rect r, UIButton[] buttons, UIButton more) {
        UIButton[] all = java.util.Arrays.copyOf(buttons, buttons.length + 1);
        all[buttons.length] = more;
        row(host, r, all);
    }

    private static void row(Host host, Rect r, UIButton... buttons) {
        int[] flex = new int[buttons.length];
        for (int i = 0; i < flex.length; i++) flex[i] = Flow.flex(1);
        Rect[] p = Flow.row(r, Spacing.XS, Flow.Justify.START, flex);
        for (int i = 0; i < buttons.length; i++) {
            buttons[i].tooltip(com.pwp.coreclient.ui.UITooltip.Content.of(buttons[i].label()));
            place(host, buttons[i], p[i]);
        }
    }

    private static void place(Host host, com.pwp.coreclient.ui.UIWidget w, Rect r) {
        w.setBounds(r);
        host.add(w);
    }

    private Component sourceLine() {
        return Component.translatable(
                "local".equals(source) ? "pwp_core.admin.reports.source_local" : "pwp_core.admin.reports.source_core");
    }
}
