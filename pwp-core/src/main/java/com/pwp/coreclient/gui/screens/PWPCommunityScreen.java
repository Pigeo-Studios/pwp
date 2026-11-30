package com.pwp.coreclient.gui.screens;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.moderation.TicketRules;
import com.pwp.coreclient.admin.TicketJson;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.network.data.ReportData;
import com.pwp.coreclient.progress.InfoBlock;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.UIScrollList;
import com.pwp.coreclient.ui.UITabs;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * «Сообщество» из паузы и «Меню PWP»: жалоба на игрока (список с поиском, причина, подробности), «позвать админа» и
 * «мои обращения» с перепиской ({@link MyTicketsPane}); внизу — привязка Discord и магазин. Тест-стенд: {@code /pwpui open core.community}
 * (без пакетов).
 */
@OnlyIn(Dist.CLIENT)
public class PWPCommunityScreen extends Screen {
    private static final Logger LOG = LoggerFactory.getLogger(PWPCommunityScreen.class);
    /** Совпадает с ReportService.REASONS на сервере (сервер проверяет сам). */
    static final String[] REASONS = {"teamkill", "grief", "cheat", "toxic", "spam", "afk", "rules"};

    private static final int TAB_REPORT = 0;
    private static final int TAB_HELP = 1;
    private static final int TAB_MINE = 2;
    private static final int POLL_TICKS = 100;
    private static final int ROW_H = 14;

    /** Строка списка игроков: {@code left} — уже вышел с сервера. */
    private record Target(String name, boolean left) {}

    private final Screen parent;
    private final boolean preview;
    private final UILayer layer = new UILayer();
    private final List<Target> targets = new ArrayList<>();
    private final MyTicketsPane mine;
    private final UITextField search = new UITextField(Component.translatable("pwp_core.community.search"), 16);
    private final UITextField details =
            new UITextField(Component.translatable("pwp_core.community.details"), TicketRules.TEXT_MAX);
    private final UITextField helpText =
            new UITextField(Component.translatable("pwp_core.community.help_text"), TicketRules.TEXT_MAX);

    private int tab = TAB_REPORT;
    private String target = "";
    private int reason = -1;
    private int staff = -1;
    private int ticks;
    private Component status = Component.empty();
    private int statusColor = PWPTheme.Text.MUTED;
    private Rect panel = Rect.of(0, 0, 0, 0);
    private UIScrollList<Target> playerList;
    private String lastTargets = "";

    public PWPCommunityScreen(Screen parent) {
        this(parent, false);
    }

    private PWPCommunityScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_core.community.title"));
        this.parent = parent;
        this.preview = preview;
        this.mine = new MyTicketsPane(preview);
        search.responder(v -> refreshPlayerList());
    }

    public static PWPCommunityScreen preview(boolean empty) {
        PWPCommunityScreen s = new PWPCommunityScreen(null, true);
        s.staff = empty ? 0 : 2;
        if (!empty) {
            s.targets.add(new Target("Griefer_1", false));
            s.targets.add(new Target("Steve", false));
            s.targets.add(new Target("Alex_Sniper_With_A_Long_Name", true));
            s.mine.fixture();
        }
        return s;
    }

    @Override
    protected void init() {
        if (!preview && targets.isEmpty()) targetsFromTabList();
        layer.clear();
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d);
        int footer = PWPChrome.footerHeight(d);
        int actionH = d == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        int w = Math.min(width - 2 * m, Spacing.MENU_WIDTH_MAX * 2);
        Rect body = Rect.of((width - w) / 2, top + m / 2, w, height - top - footer - m);
        Rect[] v = Flow.column(body, Spacing.SM, Flow.Justify.START, Flow.flex(1), actionH);
        panel = v[0];

        Rect in = panel.inset(Spacing.SM);
        UITabs tabs = new UITabs(
                in.x(),
                in.y(),
                in.w(),
                List.of(
                        Component.translatable("pwp_core.community.tab.report"),
                        Component.translatable("pwp_core.community.tab.help"),
                        Component.translatable("pwp_core.community.tab.mine")),
                i -> {
                    tab = i;
                    UITextField.clearFocus();
                    status = Component.empty();
                    ticks = POLL_TICKS;
                    rebuildWidgets();
                });
        tabs.select(tab, false);
        layer.add(tabs);
        int tabsH = tabs.height() + Spacing.SM;
        Rect content = Rect.of(in.x(), in.y() + tabsH, in.w(), in.h() - tabsH);
        if (tab == TAB_REPORT) initReport(content);
        else if (tab == TAB_HELP) initHelp(content);
        else mine.build(content, layer, this::rebuildWidgets);

        int bw = Math.min(Spacing.BUTTON_WIDTH, w / 3);
        Rect[] foot = Flow.row(v[1], Spacing.SM, Flow.Justify.START, bw, bw, Flow.flex(1), bw);
        add(
                new UIButton(Component.translatable("pwp_core.community.link"), this::link)
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.PROFILE),
                foot[0]);
        add(
                new UIButton(Component.translatable("pwp_core.pause.shop"), () -> Minecraft.getInstance()
                                .setScreen(preview ? PWPShopScreen.preview(false) : new PWPShopScreen(this)))
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.PROFILE),
                foot[1]);
        add(
                new UIButton(Component.translatable("pwp_core.ui_settings.done"), this::onClose)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK),
                foot[3]);
    }

    // ---------------------------------------------------------------- жалоба

    private void initReport(Rect r) {
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        int leftW = Math.max(90, r.w() * 2 / 5);
        Rect[] cols = Flow.row(r, Spacing.SM, Flow.Justify.START, leftW, Flow.flex(1));
        Rect[] left = Flow.column(cols[0], Spacing.XS, Flow.Justify.START, bh, Flow.flex(1));
        add(search, left[0]);
        playerList = new UIScrollList<>(left[1].x(), left[1].y(), left[1].w(), left[1].h(), ROW_H, this::playerRow);
        playerList.onSelect(t -> {
            target = t.name();
            status = Component.empty();
            rebuildWidgets();
        });
        refreshPlayerList();
        layer.add(playerList);

        // причины — две колонки кнопок, видно всё сразу (без перелистывания стрелками)
        Rect right = cols[1];
        int half = (right.w() - Spacing.XS) / 2;
        for (int i = 0; i < REASONS.length; i++) {
            final int idx = i;
            UIButton b = new UIButton(TicketJson.reason(REASONS[i]), () -> {
                        reason = idx;
                        rebuildWidgets();
                    })
                    .style(reason == i ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                    .selected(reason == i);
            add(
                    b,
                    Rect.of(
                            right.x() + (i % 2) * (half + Spacing.XS),
                            right.y() + (i / 2) * (bh + Spacing.XXS),
                            half,
                            bh));
        }
        int y = right.y() + ((REASONS.length + 1) / 2) * (bh + Spacing.XXS) + Spacing.XS;
        add(details, Rect.of(right.x(), y, right.w(), bh));
        y += bh + Spacing.XS;
        UIButton send = new UIButton(
                        target.isEmpty()
                                ? Component.translatable("pwp_core.community.pick_player")
                                : Component.translatable("pwp_core.community.send_on", target),
                        this::send)
                .style(UIButton.Style.DANGER)
                .icon(UIIcon.WARNING);
        send.setEnabled(!target.isEmpty() && reason >= 0);
        add(send, Rect.of(right.x(), y, right.w(), bh));
        y += bh + Spacing.XS;
        hint(Rect.of(right.x(), y, right.w(), right.bottom() - y), "pwp_core.community.report_hint");
    }

    private void playerRow(GuiGraphics g, Target t, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(x, y, x + w, y + h, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        Component name =
                t.left() ? Component.translatable("pwp_core.community.left", t.name()) : Component.literal(t.name());
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, name, w - 8),
                x + 4,
                y + (h - font.lineHeight) / 2 + 1,
                t.left() ? PWPTheme.Text.MUTED : PWPTheme.Text.BODY,
                false);
    }

    private void refreshPlayerList() {
        if (playerList == null) return;
        String q = search.value().trim().toLowerCase(Locale.ROOT);
        List<Target> shown = targets.stream()
                .filter(t -> q.isEmpty() || t.name().toLowerCase(Locale.ROOT).contains(q))
                .toList();
        playerList.setItems(shown);
        playerList.select(-1);
        for (int i = 0; i < shown.size(); i++) if (shown.get(i).name().equals(target)) playerList.select(i);
    }

    /** До ответа сервера — игроки из таб-листа, кроме себя. */
    private void targetsFromTabList() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null) return;
        String me = mc.getUser().getName();
        for (PlayerInfo pi : mc.getConnection().getOnlinePlayers()) {
            String n = pi.getProfile().getName();
            if (!n.equals(me)) targets.add(new Target(n, false));
        }
        targets.sort((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.name(), b.name()));
    }

    private void send() {
        if (target.isEmpty() || reason < 0) return;
        String text = details.value().trim();
        if (preview) {
            LOG.info("[PWPUI] community: report {} {} (preview — без пакета)", target, REASONS[reason]);
        } else {
            PacketHandler.INSTANCE.sendToServer(new ReportData.Send(target, REASONS[reason], text));
        }
        details.value("");
        sent(Component.translatable("pwp_core.community.sent_status", target));
    }

    // ---------------------------------------------------------------- позвать админа

    private void initHelp(Rect r) {
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        InfoBlock info = new InfoBlock(
                () -> Component.translatable("pwp_core.community.help_title"),
                () -> List.of(
                        InfoBlock.Row.text(Component.translatable("pwp_core.community.help_hint")),
                        InfoBlock.Row.kv(
                                Component.translatable("pwp_core.community.staff_online"),
                                Component.literal(staff < 0 ? "…" : Integer.toString(staff)))));
        int h = Math.min(info.measure(r.w()), Math.max(0, r.h() - 2 * bh - 2 * Spacing.XS));
        add(info, Rect.of(r.x(), r.y(), r.w(), h));
        int y = r.y() + h + Spacing.XS;
        add(helpText, Rect.of(r.x(), y, r.w(), bh));
        y += bh + Spacing.XS;
        add(
                new UIButton(Component.translatable("pwp_core.community.call"), this::call)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.WARNING),
                Rect.of(r.x(), y, r.w(), bh));
    }

    private void call() {
        String text = helpText.value().trim();
        if (text.isEmpty()) {
            helpText.focus();
            return;
        }
        if (preview) LOG.info("[PWPUI] community: help (preview — без пакета)");
        else PacketHandler.INSTANCE.sendToServer(new ReportData.Help(text));
        helpText.value("");
        sent(Component.translatable("pwp_core.community.help_status"));
    }

    // ---------------------------------------------------------------- общее

    private void hint(Rect r, String key) {
        if (r.h() < Minecraft.getInstance().font.lineHeight) return;
        UIScrollArea area = new UIScrollArea();
        area.setBounds(r);
        InfoBlock b = new InfoBlock(
                () -> Component.translatable("pwp_core.community.tab.report"),
                () -> List.of(InfoBlock.Row.text(Component.translatable(key))));
        int h = b.measure(r.w());
        int w = area.contentWidth(h);
        area.place(b, Rect.of(0, 0, w, b.measure(w)));
        layer.add(area);
    }

    private void add(UIWidget widget, Rect r) {
        widget.setBounds(r);
        layer.add(widget);
    }

    private void sent(Component text) {
        status = text;
        statusColor = PWPTheme.Text.ACCENT;
    }

    private void link() {
        Minecraft mc = Minecraft.getInstance();
        if (preview) {
            LOG.info("[PWPUI] community: /link (preview — без команды)");
        } else if (mc.getConnection() != null) {
            mc.getConnection().sendCommand("link");
        }
        sent(Component.translatable("pwp_core.community.link_status"));
    }

    void onData(String type, JsonObject o) {
        if (preview) return;
        if (mine.accept(type, o)) {
            if (tab == TAB_MINE) rebuildWidgets();
            return;
        }
        if (o.has("staff")) staff = o.get("staff").getAsInt();
        if (ReportData.TARGETS_TYPE.equals(type)) {
            String now = o.toString();
            if (now.equals(lastTargets)) return;
            lastTargets = now;
            targets.clear();
            addTargets(o, "online", false);
            addTargets(o, "left", true);
            refreshPlayerList();
        }
    }

    private void addTargets(JsonObject o, String key, boolean left) {
        if (!o.has(key) || !o.get(key).isJsonArray()) return;
        JsonArray a = o.getAsJsonArray(key);
        List<Target> add = new ArrayList<>();
        for (JsonElement e : a) add.add(new Target(e.getAsString(), left));
        if (!left) add.sort((x, y) -> String.CASE_INSENSITIVE_ORDER.compare(x.name(), y.name()));
        targets.addAll(add);
    }

    @Override
    public void added() {
        super.added();
        ticks = POLL_TICKS;
    }

    @Override
    public void tick() {
        UITextField.tickFocused();
        if (preview || Minecraft.getInstance().getConnection() == null) return;
        if (++ticks < POLL_TICKS) return;
        ticks = 0;
        if (tab == TAB_MINE) mine.request();
        else PacketHandler.INSTANCE.sendToServer(new DataRequest(ReportData.TARGETS_TYPE, ""));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PWPPauseScreen.renderMenuBackground(g, width, height);
        Fit.Density d = PWPChrome.density(width, height);
        PWPChrome.topBar(g, PWPTheme.Fonts.display(), width, d, 1F, title);
        UIDraw.glass(g, panel, 1F, false);
        layer.render(g, mouseX, mouseY, partialTick, width, height);
        if (!status.getString().isEmpty()) {
            UIDraw.text(
                    g,
                    PWPTheme.Fonts.display(),
                    UIDraw.ellipsize(PWPTheme.Fonts.display(), status, panel.w() - 2 * Spacing.SM),
                    panel.x() + Spacing.SM,
                    panel.bottom() + 2,
                    statusColor,
                    false);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (UITextField.hasFocus()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                UITextField.clearFocus();
                return true;
            }
            if (UITextField.keyPressedFocused(keyCode, scanCode, modifiers)) return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return UITextField.charTypedFocused(c, modifiers) || super.charTyped(c, modifiers);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (layer.mouseClicked(mx, my, button)) return true;
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        layer.mouseReleased(mx, my, button);
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (layer.mouseDragged(mx, my, button, dx, dy)) return true;
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (layer.mouseScrolled(mx, my, delta)) return true;
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return parent == null || parent.isPauseScreen();
    }

    @Override
    public void onClose() {
        UITextField.clearFocus();
        Minecraft.getInstance().setScreen(parent);
    }
}
