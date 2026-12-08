package com.pwp.coreclient.admin;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.pwp.api.feedback.FeedbackContact;
import com.pwp.api.feedback.FeedbackStatus;
import com.pwp.api.moderation.TicketRules;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.FeedbackData;
import com.pwp.coreclient.progress.InfoBlock;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIChat;
import com.pwp.coreclient.ui.UIChoice;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.UIScrollList;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Половина «Баги и идеи» вкладки «Обращения» (ADMIN+): слева список (новые сверху), справа текст, связь автора и где это было. Ответ и
 * статус («в работу», «в планы», «сделано», «не будем») уходят автору уведомлением и видны ему в «Моих сообщениях».
 * Лог клиента — в веб-модерации. Опрос раз в 5 с.
 */
@OnlyIn(Dist.CLIENT)
public class FeedbackTab implements AdminTab {
    private static final Logger LOG = LoggerFactory.getLogger(FeedbackTab.class);
    private static final int POLL_TICKS = 100;
    private static final int ROW_H = 24;
    private static final int TEMPLATES = 5;

    private final List<FeedbackJson.Entry> items = new ArrayList<>();
    private boolean closed;
    private boolean failed;
    private long selected;
    private String lastJson = "";
    private int ticks;
    private Host host;
    private AdminBackend backend;
    private UIScrollList<FeedbackJson.Entry> list;
    private final UIChat chat = new UIChat();
    private final UITextField reply =
            new UITextField(Component.translatable("pwp_core.admin.reports.reply_hint"), TicketRules.TEXT_MAX);

    private int template = -1;

    public FeedbackTab() {
        reply.onEnter(this::sendReply);
    }

    public FeedbackTab(JsonObject preset) {
        this();
        accept(preset);
    }

    /** Общая вкладка: данные нужны и пока эта половина не показана. */
    void attach(Host host) {
        this.host = host;
        this.backend = host.backend();
    }

    /** Незаконченных, где последнее слово за игроком. */
    int waiting() {
        return closed
                ? 0
                : (int) items.stream().filter(FeedbackJson.Entry::awaitingReply).count();
    }

    private void sendReply() {
        FeedbackJson.Entry e = current();
        if (e != null) answer(e, "");
    }

    public static JsonObject fixture(boolean empty) {
        JsonObject o = new JsonObject();
        JsonArray arr = new JsonArray();
        if (!empty) {
            String[][] rows = {
                {"12", "bug", "Steve", "Проваливаюсь под пол у ФОБа после смерти в окопе", "open", "tg:steve_pwp", ""},
                {"11", "idea", "Kate", "Добавьте метку для минных полей на карте отряда", "planned", "", "Берём"},
                {"10", "bug", "Alex_Sniper", "Пропадает звук рации", "work", "ds:alex.sniper", ""}
            };
            for (String[] r : rows) {
                JsonObject e = new JsonObject();
                e.addProperty("id", Long.parseLong(r[0]));
                e.addProperty("kind", r[1]);
                e.addProperty("name", r[2]);
                e.addProperty("text", r[3]);
                e.addProperty("status", r[4]);
                e.addProperty("contact", r[5]);
                JsonArray talk = new JsonArray();
                if (!r[6].isEmpty()) {
                    JsonObject m = new JsonObject();
                    m.addProperty("author", "ModerMax");
                    m.addProperty("staff", true);
                    m.addProperty("status", r[4]);
                    m.addProperty("text", r[6]);
                    m.addProperty("at", System.currentTimeMillis() - 600_000L);
                    talk.add(m);
                }
                e.add("messages", talk);
                e.addProperty("server", "match_01");
                e.addProperty("map", "gorodok");
                e.addProperty("mode", "aas");
                e.addProperty("pos", "120 64 -340 overworld");
                e.addProperty("createdAt", System.currentTimeMillis() - 3_600_000L);
                arr.add(e);
            }
        }
        o.add("items", arr);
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
            backend.request(FeedbackData.ADMIN_TYPE, q.toString());
        }
    }

    @Override
    public void onData(String type, String json) {
        if (!FeedbackData.ADMIN_TYPE.equals(type) || json.equals(lastJson)) return;
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            // опоздавший ответ другого фильтра (после действия сервер присылает «открытые»)
            if (o.has("status") && "closed".equals(TicketJson.str(o, "status")) != closed) return;
            lastJson = json;
            accept(o);
            if (host != null) host.relayout();
        } catch (JsonParseException | IllegalStateException | UnsupportedOperationException e) {
            LOG.warn("FeedbackTab: битый ответ", e);
        }
    }

    private void accept(JsonObject o) {
        failed = o.has("error");
        items.clear();
        items.addAll(FeedbackJson.items(o));
        if (current() == null) select(items.isEmpty() ? 0 : items.get(0).id());
    }

    private FeedbackJson.Entry current() {
        for (FeedbackJson.Entry e : items) if (e.id() == selected) return e;
        return null;
    }

    private void select(long id) {
        if (id != selected) {
            reply.value("");
            template = -1;
        }
        selected = id;
    }

    @Override
    public void init(Host host, Rect area) {
        this.host = host;
        backend = host.backend();
        // не уже 136: иначе «Открытые» и «Закрытые» обрезаются в маленьком окне
        int leftW = Math.max(136, Math.min(220, area.w() * 34 / 100));
        Rect[] cols = Flow.row(area, Spacing.SM, Flow.Justify.START, leftW, Flow.flex(1));
        initList(cols[0]);
        initDetails(cols[1]);
    }

    private void initList(Rect r) {
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        Rect[] v = Flow.column(r, Spacing.XS, Flow.Justify.START, bh, Flow.flex(1));
        row(v[0], filter("open", false), filter("closed", true));
        if (list == null || list.width() != v[1].w() || list.x() != v[1].x() || list.height() != v[1].h()) {
            list = new UIScrollList<>(v[1].x(), v[1].y(), v[1].w(), v[1].h(), ROW_H, this::listRow);
            list.onSelect(e -> {
                select(e.id());
                host.relayout();
            });
        }
        list.setItems(items);
        list.select(items.indexOf(current()));
        host.add(list);
    }

    private UIButton filter(String id, boolean value) {
        return new UIButton(Component.translatable("pwp_core.admin.reports.filter." + id), () -> {
                    if (closed == value) return;
                    closed = value;
                    items.clear();
                    lastJson = "";
                    select(0);
                    ticks = POLL_TICKS;
                    host.relayout();
                })
                .style(closed == value ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                .selected(closed == value);
    }

    private void listRow(GuiGraphics g, FeedbackJson.Entry e, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) {
            g.fill(x, y, x + w, y + h - 1, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        }
        // полоса: неразобранные заметны сразу
        g.fill(x, y, x + 2, y + h - 1, "open".equals(e.status()) ? PWPTheme.Text.ACCENT : 0xFF6A7480);
        Component title = FeedbackJson.title(e).copy().append(" · " + e.name());
        Component sub = FeedbackJson.status(e.status()).copy().append(" · ").append(TicketJson.ago(e.createdAt()));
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

    private void initDetails(Rect r) {
        FeedbackJson.Entry e = current();
        if (e == null) {
            InfoBlock none = new InfoBlock(
                    () -> Component.translatable("pwp_core.admin.feedback.title"),
                    () -> List.of(InfoBlock.Row.text(Component.translatable(
                            failed ? "pwp_core.admin.error.core_down" : "pwp_core.admin.feedback.none"))));
            none.setBounds(Rect.of(r.x(), r.y(), r.w(), Math.min(r.h(), none.measure(r.w()))));
            host.add(none);
            return;
        }
        UIButton copy = button(
                "copy", () -> Minecraft.getInstance().keyboardHandler.setClipboard(FeedbackContact.nick(e.contact())));
        copy.setEnabled(!FeedbackContact.type(e.contact()).isEmpty());
        // залит только текущий статус: постоянная заливка «Сделано» читалась как «уже выбрано»
        List<UIButton> end = new ArrayList<>();
        end.add(new UIButton(Component.translatable("pwp_core.admin.reports.send"), () -> answer(e, ""))
                .style(UIButton.Style.DARK));
        for (FeedbackStatus s : FeedbackStatus.values()) {
            if (!s.settable()) continue;
            boolean now = s.code().equals(e.status());
            end.add(button("set." + s.code(), () -> answer(e, s.code()))
                    .style(now ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                    .selected(now));
        }
        // крупный интерфейс: пять кнопок в ряд превращаются в «В р…» — тогда по две в ряду
        boolean wide = fits(end, r.w());
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        int rows = wide ? 3 : 4;
        int actionsH = rows * bh + (rows - 1) * Spacing.XXS;
        Rect[] v = Flow.column(r, Spacing.XS, Flow.Justify.START, Flow.flex(1), actionsH);

        // сверху сведения (не больше двух пятых), под ними переписка
        InfoBlock info = new InfoBlock(() -> FeedbackJson.title(e), () -> details(e));
        int h = info.measure(v[0].w());
        int top = Math.min(h, v[0].h() * 2 / 5);
        UIScrollArea area = new UIScrollArea();
        area.setBounds(Rect.of(v[0].x(), v[0].y(), v[0].w(), top));
        int w = area.contentWidth(h);
        area.place(info, Rect.of(0, 0, w, info.measure(w)));
        host.add(area);
        chat.thread("f" + e.id(), TicketBubbles.of(e, true));
        chat.setBounds(Rect.of(v[0].x(), v[0].y() + top + Spacing.XS, v[0].w(), v[0].h() - top - Spacing.XS));
        host.add(chat);

        // тот же порядок, что у жалоб: действия с человеком, поле ответа с шаблонами, «Ответить» и решения
        int y = v[1].y();
        if (wide) {
            row(Rect.of(r.x(), y, r.w(), bh), copy);
            y += bh + Spacing.XXS;
        }
        Rect[] input = Flow.row(
                Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), Math.max(96, r.w() / 3));
        place(reply, input[0]);
        place(
                new UIChoice(
                        () -> template < 0
                                ? Component.translatable("pwp_core.admin.reports.template")
                                : Component.translatable("pwp_core.admin.reports.template_n", template + 1, TEMPLATES),
                        d -> {
                            template = template < 0 ? 0 : Math.floorMod(template + d, TEMPLATES);
                            reply.value(Component.translatable("pwp_core.feedback.template." + (template + 1))
                                    .getString());
                        }),
                input[1]);
        y += bh + Spacing.XXS;

        if (wide) {
            row(Rect.of(r.x(), y, r.w(), bh), end.toArray(UIButton[]::new));
            return;
        }
        // «Ответить» и «Скопировать связь», ниже статусы парами
        end.add(1, copy);
        for (int i = 0; i + 1 < end.size(); i += 2) {
            row(Rect.of(r.x(), y, r.w(), bh), end.get(i), end.get(i + 1));
            y += bh + Spacing.XXS;
        }
    }

    /** Влезают ли подписи, если кнопки поделят ширину поровну. */
    private static boolean fits(List<UIButton> buttons, int width) {
        Font font = Minecraft.getInstance().font;
        int each = (width - (buttons.size() - 1) * Spacing.XS) / buttons.size();
        for (UIButton b : buttons) if (font.width(b.label()) + 2 * Spacing.XS > each) return false;
        return true;
    }

    /** Статус ({@code ""} — только ответ) вместе с тем, что набрано в поле ответа. */
    private void answer(FeedbackJson.Entry e, String status) {
        String text = reply.value().trim();
        boolean changes = !status.isEmpty() && !status.equals(e.status());
        if (!changes && text.isEmpty()) {
            reply.focus();
            return;
        }
        backend.perform(
                FeedbackData.ACTION_ANSWER,
                () -> PacketHandler.INSTANCE.sendToServer(
                        new FeedbackData.Answer(e.id(), changes ? status : "", text)));
        reply.value("");
        ticks = POLL_TICKS - 30;
    }

    private static List<InfoBlock.Row> details(FeedbackJson.Entry e) {
        List<InfoBlock.Row> rows = new ArrayList<>();
        rows.add(kv("from", Component.literal(e.name())));
        rows.add(InfoBlock.Row.kv(Component.translatable("pwp_core.feedback.state"), FeedbackJson.status(e.status())));
        Component contact = FeedbackJson.contact(e.contact());
        if (contact != null) rows.add(kv("contact", contact));
        List<String> where = new ArrayList<>();
        for (String s : new String[] {e.server(), e.map(), e.mode()}) if (!s.isEmpty()) where.add(s);
        if (!where.isEmpty()) rows.add(kv("where", Component.literal(String.join(" · ", where))));
        if (!e.pos().isEmpty()) rows.add(kv("pos", Component.literal(e.pos())));
        if (!e.versions().isEmpty()) rows.add(InfoBlock.Row.text(Component.literal(e.versions())));
        return rows;
    }

    private static InfoBlock.Row kv(String id, Component value) {
        return InfoBlock.Row.kv(Component.translatable("pwp_core.admin.feedback." + id), value);
    }

    private static UIButton button(String id, Runnable action) {
        return new UIButton(Component.translatable("pwp_core.admin.feedback." + id), action).style(UIButton.Style.DARK);
    }

    private void row(Rect r, UIButton... buttons) {
        int[] flex = new int[buttons.length];
        for (int i = 0; i < flex.length; i++) flex[i] = Flow.flex(1);
        Rect[] p = Flow.row(r, Spacing.XS, Flow.Justify.START, flex);
        for (int i = 0; i < buttons.length; i++) {
            buttons[i].tooltip(com.pwp.coreclient.ui.UITooltip.Content.of(buttons[i].label()));
            place(buttons[i], p[i]);
        }
    }

    private void place(UIWidget w, Rect r) {
        w.setBounds(r);
        host.add(w);
    }
}
