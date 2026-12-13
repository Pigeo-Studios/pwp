package com.pwp.coreclient.gui.screens;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pwp.api.moderation.ReportCases;
import com.pwp.api.moderation.TicketRules;
import com.pwp.coreclient.admin.FeedbackJson;
import com.pwp.coreclient.admin.TicketBubbles;
import com.pwp.coreclient.admin.TicketJson;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.network.data.FeedbackData;
import com.pwp.coreclient.network.data.ReportData;
import com.pwp.coreclient.progress.InfoBlock;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIChat;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIScrollList;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.Comparator;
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
 * «Мои обращения» — общая панель «Сообщества» и «Баг или идея»: жалобы, просьбы о помощи, баги и идеи одним списком
 * (свежая активность сверху), справа переписка с админами и поле ответа (пока обращение не закрыто).
 */
@OnlyIn(Dist.CLIENT)
final class MyTicketsPane {
    private static final Logger LOG = LoggerFactory.getLogger(MyTicketsPane.class);
    private static final int ROW_H = 24;

    private record Item(
            String key,
            long id,
            boolean feedback,
            Component title,
            Component state,
            boolean open,
            boolean answered,
            long createdAt,
            long lastAt,
            List<UIChat.Bubble> bubbles) {}

    private final boolean preview;
    private final List<ReportCases.Ticket> reports = new ArrayList<>();
    private final List<FeedbackJson.Entry> feedback = new ArrayList<>();
    private final List<Item> items = new ArrayList<>();
    private final UIChat chat = new UIChat();
    private final UITextField follow =
            new UITextField(Component.translatable("pwp_core.community.follow"), TicketRules.TEXT_MAX);
    private String selected = "";
    private String lastReports = "";
    private String lastFeedback = "";
    private boolean loaded;
    private boolean failed;

    MyTicketsPane(boolean preview) {
        this.preview = preview;
        follow.onEnter(this::send);
    }

    /** Спросить сервер (оба вида обращений). */
    void request() {
        PacketHandler.INSTANCE.sendToServer(new DataRequest(ReportData.MINE_TYPE, ""));
        PacketHandler.INSTANCE.sendToServer(new DataRequest(FeedbackData.MINE_TYPE, ""));
    }

    /** @return true — ответ наш и что-то изменилось: экрану пересобрать виджеты. */
    boolean accept(String type, JsonObject o) {
        boolean ours = ReportData.MINE_TYPE.equals(type);
        if (!ours && !FeedbackData.MINE_TYPE.equals(type)) return false;
        String now = o.toString();
        if (now.equals(ours ? lastReports : lastFeedback)) return false;
        loaded = true;
        failed = o.has("error");
        if (ours) {
            lastReports = now;
            reports.clear();
            reports.addAll(TicketJson.tickets(o));
        } else {
            lastFeedback = now;
            feedback.clear();
            feedback.addAll(FeedbackJson.items(o));
        }
        rebuildItems();
        return true;
    }

    /** Примеры для {@code /pwpui} (без пакетов). */
    void fixture() {
        long now = System.currentTimeMillis();
        reports.add(new ReportCases.Ticket(
                7,
                TicketRules.REPORT,
                "match_01",
                "",
                "me",
                "",
                "Griefer_1",
                "teamkill",
                "убил на мейне",
                2,
                now - 900_000L,
                0,
                "open",
                "ModerMax",
                "",
                "",
                List.of(new ReportCases.Message("ModerMax", true, "Смотрю, подождите.", now - 600_000L))));
        JsonObject e = new JsonObject();
        e.addProperty("id", 12);
        e.addProperty("kind", "bug");
        e.addProperty("name", "me");
        e.addProperty("text", "Проваливаюсь под пол у ФОБа после смерти в окопе");
        e.addProperty("status", "work");
        e.addProperty("createdAt", now - 3_600_000L);
        e.addProperty("updatedAt", now - 120_000L);
        JsonArray talk = new JsonArray();
        JsonObject m = new JsonObject();
        m.addProperty("author", "PIGEO");
        m.addProperty("staff", true);
        m.addProperty("status", "work");
        m.addProperty("text", "Нашли. А на какой карте это было чаще всего?");
        m.addProperty("at", now - 120_000L);
        talk.add(m);
        e.add("messages", talk);
        JsonArray list = new JsonArray();
        list.add(e);
        JsonObject o = new JsonObject();
        o.add("items", list);
        feedback.addAll(FeedbackJson.items(o));
        loaded = true;
        rebuildItems();
    }

    private void rebuildItems() {
        items.clear();
        for (ReportCases.Ticket t : reports) {
            Component title = t.help()
                    ? Component.translatable("pwp_core.community.ticket_help")
                    : Component.translatable("pwp_core.community.ticket_report", t.target());
            items.add(new Item(
                    "r" + t.id(),
                    t.id(),
                    false,
                    title,
                    state(t),
                    t.open(),
                    !t.awaitingReply(),
                    t.createdAt(),
                    Math.max(t.createdAt(), t.updatedAt()),
                    TicketBubbles.of(t, false)));
        }
        for (FeedbackJson.Entry f : feedback) {
            items.add(new Item(
                    "f" + f.id(),
                    f.id(),
                    true,
                    FeedbackJson.title(f),
                    FeedbackJson.status(f.status()),
                    f.open(),
                    !f.awaitingReply(),
                    f.createdAt(),
                    Math.max(f.createdAt(), f.updatedAt()),
                    TicketBubbles.of(f, false)));
        }
        items.sort(Comparator.comparingLong(Item::lastAt).reversed());
    }

    private static Component state(ReportCases.Ticket t) {
        if (!t.open()) {
            return t.verdict().isEmpty()
                    ? Component.translatable("pwp_core.community.state.closed")
                    : Component.translatable("pwp_core.ticket.verdict." + t.verdict());
        }
        if (t.claimedBy().isEmpty()) return Component.translatable("pwp_core.community.state.waiting");
        // переданное выше — без ника передавшего и служебной метки
        if (com.pwp.api.moderation.TicketClaim.escalated(t.claimedBy())) {
            return Component.translatable("pwp_core.community.state.escalated");
        }
        return Component.translatable("pwp_core.community.state.claimed", t.claimedBy());
    }

    private Item current() {
        for (Item i : items) if (i.key().equals(selected)) return i;
        return items.isEmpty() ? null : items.get(0);
    }

    void build(Rect r, UILayer layer, Runnable relayout) {
        Item current = current();
        if (current == null) {
            String key = failed
                    ? "pwp_core.admin.error.core_down"
                    : loaded ? "pwp_core.community.no_tickets" : "pwp_core.feedback.loading";
            InfoBlock none = new InfoBlock(
                    () -> Component.translatable("pwp_core.community.tab.mine"),
                    () -> List.of(InfoBlock.Row.text(Component.translatable(key))));
            none.setBounds(Rect.of(r.x(), r.y(), r.w(), Math.min(r.h(), none.measure(r.w()))));
            layer.add(none);
            return;
        }
        if (!current.key().equals(selected)) follow.value("");
        selected = current.key();
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        int leftW = Math.max(90, r.w() / 3);
        Rect[] cols = Flow.row(r, Spacing.SM, Flow.Justify.START, leftW, Flow.flex(1));
        UIScrollList<Item> list =
                new UIScrollList<>(cols[0].x(), cols[0].y(), cols[0].w(), cols[0].h(), ROW_H, this::row);
        list.setItems(items);
        list.select(items.indexOf(current));
        list.onSelect(i -> {
            selected = i.key();
            follow.value("");
            relayout.run();
        });
        layer.add(list);

        Rect right = cols[1];
        int inputH = current.open() ? bh + Spacing.XS : 0;
        chat.thread(current.key(), current.bubbles());
        chat.setBounds(Rect.of(right.x(), right.y(), right.w(), right.h() - inputH));
        layer.add(chat);
        if (!current.open()) return;
        Rect line = Rect.of(right.x(), right.bottom() - bh, right.w(), bh);
        Rect[] in = Flow.row(line, Spacing.XS, Flow.Justify.START, Flow.flex(1), Math.max(50, right.w() / 4));
        follow.setBounds(in[0]);
        layer.add(follow);
        UIButton send = new UIButton(Component.translatable("pwp_core.community.follow_send"), this::send)
                .style(UIButton.Style.ACCENT);
        send.setBounds(in[1]);
        layer.add(send);
    }

    private void send() {
        Item current = current();
        if (current == null || !current.open()) return;
        String text = follow.value().trim();
        if (text.isEmpty()) {
            follow.focus();
            return;
        }
        if (preview) {
            LOG.info("[PWPUI] my tickets: реплика (preview — без пакета)");
        } else if (current.feedback()) {
            PacketHandler.INSTANCE.sendToServer(new FeedbackData.Follow(current.id(), text));
        } else {
            PacketHandler.INSTANCE.sendToServer(new ReportData.Follow(current.id(), text));
        }
        follow.value("");
    }

    private void row(GuiGraphics g, Item i, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(x, y, x + w, y + h - 1, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        // полоса: админ ответил, дело ещё открыто
        if (i.open() && i.answered()) g.fill(x, y, x + 2, y + h - 1, PWPTheme.Text.ACCENT);
        UIDraw.text(g, font, UIDraw.ellipsize(font, i.title(), w - 8), x + 5, y + 3, PWPTheme.Text.BODY, false);
        Component sub = i.state().copy().append(" · ").append(TicketJson.ago(i.createdAt()));
        // не влезло — давность убираем, статус важнее, чем «…» посреди слова
        if (font.width(sub) > w - 8) sub = i.state();
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, sub, w - 8),
                x + 5,
                y + 4 + font.lineHeight,
                PWPTheme.Text.MUTED,
                false);
    }
}
