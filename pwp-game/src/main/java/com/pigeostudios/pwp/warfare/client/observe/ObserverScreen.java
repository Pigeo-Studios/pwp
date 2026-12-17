package com.pigeostudios.pwp.warfare.client.observe;

import com.pigeostudios.pwp.warfare.observe.ObserverPackets;
import com.pwp.coreclient.gui.screens.PWPChrome;
import com.pwp.coreclient.gui.screens.PWPPauseScreen;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.data.ModerationAction;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIScrollList;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Окно наблюдения (клавиша O или «Меню PWP» → «Наблюдение»): что подсвечивать, чью команду показывать, и список
 * игроков — клик переводит камеру на игрока (и входит в наблюдение). «Свободная камера» и «Выйти из наблюдения» —
 * внизу. Всё проверяет сервер.
 */
@OnlyIn(Dist.CLIENT)
public class ObserverScreen extends Screen implements com.pwp.coreclient.ui.UINav.Child {
    private static final int ROW_H = 14;

    private record Row(String name, ObserverPackets.Entry data) {}

    private final Screen parent;
    private final UILayer layer = new UILayer();
    private Rect panel = Rect.of(0, 0, 0, 0);
    private UIScrollList<Row> list;
    private int ticks;

    public ObserverScreen(Screen parent) {
        super(Component.translatable("pwpwarfare.observer.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        layer.clear();
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d);
        int footer = PWPChrome.footerHeight(d);
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        int w = Math.min(width - 2 * m, Spacing.MENU_WIDTH_MAX * 2);
        Rect body = Rect.of((width - w) / 2, top + m / 2, w, height - top - footer - m);
        Rect[] v = Flow.column(body, Spacing.SM, Flow.Justify.START, Flow.flex(1), bh);
        panel = v[0];
        Rect in = panel.inset(Spacing.SM);
        Rect[] cols = Flow.row(in, Spacing.SM, Flow.Justify.START, Math.max(110, in.w() * 2 / 5), Flow.flex(1));

        int y = cols[0].y();
        y = toggle(cols[0], y, "overlay", () -> ObserverClient.enabled, () -> ObserverClient.enabled ^= true);
        y = toggle(cols[0], y, "tracers", () -> ObserverClient.tracers, () -> ObserverClient.tracers ^= true);
        y = toggle(cols[0], y, "boxes", () -> ObserverClient.boxes, () -> ObserverClient.boxes ^= true);
        y = toggle(cols[0], y, "labels", () -> ObserverClient.labels, () -> ObserverClient.labels ^= true);
        y = toggle(cols[0], y, "aim", () -> ObserverClient.aimLines, () -> ObserverClient.aimLines ^= true);
        y = toggle(cols[0], y, "shots", () -> ObserverClient.shots, () -> ObserverClient.shots ^= true);
        add(
                new UIButton(
                                Component.translatable(
                                        "pwpwarfare.observer.team",
                                        Component.translatable("pwpwarfare.observer.team."
                                                + (ObserverClient.teamFilter.isEmpty()
                                                        ? "all"
                                                        : ObserverClient.teamFilter.toLowerCase(
                                                                java.util.Locale.ROOT)))),
                                () -> {
                                    ObserverClient.teamFilter = switch (ObserverClient.teamFilter) {
                                        case "" -> "Blue";
                                        case "Blue" -> "Red";
                                        default -> "";
                                    };
                                    rebuildWidgets();
                                })
                        .style(UIButton.Style.DARK),
                Rect.of(cols[0].x(), y, cols[0].w(), bh));

        list = new UIScrollList<>(cols[1].x(), cols[1].y(), cols[1].w(), cols[1].h(), ROW_H, this::row);
        list.onSelect(r -> {
            ObserverClient.watch(r.name());
            onClose();
        });
        refresh();
        layer.add(list);

        Rect[] foot = Flow.row(v[1], Spacing.SM, Flow.Justify.START, Flow.flex(1), Flow.flex(1), Flow.flex(1));
        add(
                new UIButton(Component.translatable("pwpwarfare.observer.free_camera"), () -> {
                            ObserverClient.watch("");
                            onClose();
                        })
                        .style(UIButton.Style.DARK),
                foot[0]);
        UIButton stop = new UIButton(Component.translatable("pwpwarfare.observer.stop"), () -> {
                    // повторный Spectate при активном наблюдении — вернуться «в своё тело»
                    com.pwp.coreclient.network.PacketHandler.INSTANCE.sendToServer(new ModerationAction.Spectate(""));
                    onClose();
                })
                .style(UIButton.Style.DANGER);
        stop.setEnabled(ObserverClient.observing());
        add(stop, foot[1]);
        add(
                new UIButton(com.pwp.coreclient.ui.UINav.backLabel(parent), this::onClose).style(UIButton.Style.ACCENT),
                foot[2]);
    }

    private int toggle(Rect col, int y, String id, BooleanSupplier on, Runnable flip) {
        boolean value = on.getAsBoolean();
        add(
                new UIButton(
                                Component.translatable(
                                        value ? "pwpwarfare.observer.on" : "pwpwarfare.observer.off",
                                        Component.translatable("pwpwarfare.observer.show." + id)),
                                () -> {
                                    flip.run();
                                    rebuildWidgets();
                                })
                        .style(value ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                        .selected(value),
                Rect.of(col.x(), y, col.w(), Spacing.BUTTON_SMALL_HEIGHT));
        return y + Spacing.BUTTON_SMALL_HEIGHT + Spacing.XXS;
    }

    private void add(UIButton b, Rect r) {
        b.setBounds(r);
        layer.add(b);
    }

    /** Данные наблюдения (если уже идёт), иначе просто игроки из таб-листа. */
    private void refresh() {
        List<Row> rows = new ArrayList<>();
        for (ObserverPackets.Entry e : ObserverClient.players()) {
            if (ObserverClient.visible(e)) rows.add(new Row(e.name(), e));
        }
        Minecraft mc = Minecraft.getInstance();
        if (rows.isEmpty() && mc.getConnection() != null && mc.player != null) {
            for (PlayerInfo pi : mc.getConnection().getOnlinePlayers()) {
                String n = pi.getProfile().getName();
                if (!n.equals(mc.player.getGameProfile().getName())) rows.add(new Row(n, null));
            }
        }
        // подозрительные — сверху
        rows.sort((a, b) -> {
            boolean sa = a.data() != null && a.data().is(ObserverPackets.SUSPICIOUS);
            boolean sb = b.data() != null && b.data().is(ObserverPackets.SUSPICIOUS);
            return sa != sb ? (sa ? -1 : 1) : String.CASE_INSENSITIVE_ORDER.compare(a.name(), b.name());
        });
        list.setItems(rows);
    }

    private void row(GuiGraphics g, Row r, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (hover) g.fill(x, y, x + w, y + h, Styles.Control.BG_HOVER);
        ObserverPackets.Entry e = r.data();
        int color = PWPTheme.Text.BODY;
        Component text = Component.literal(r.name());
        if (e != null) {
            if (e.team().equalsIgnoreCase("Blue")) color = 0xFF4FA3FF;
            if (e.team().equalsIgnoreCase("Red")) color = 0xFFFF5C5C;
            int acc = e.shots() == 0 ? 0 : Math.min(100, e.hits() * 100 / e.shots());
            int head = e.hits() == 0 ? 0 : Math.min(100, e.headshots() * 100 / e.hits());
            text = Component.translatable(
                    "pwpwarfare.observer.row",
                    (e.is(ObserverPackets.SUSPICIOUS) ? "⚠ " : "") + r.name(),
                    Math.round(e.health()),
                    acc,
                    head);
        }
        UIDraw.text(
                g, font, UIDraw.ellipsize(font, text, w - 8), x + 4, y + (h - font.lineHeight) / 2 + 1, color, false);
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) refresh();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PWPPauseScreen.renderMenuBackground(g, width, height);
        Fit.Density d = PWPChrome.density(width, height);
        PWPChrome.topBar(g, PWPTheme.Fonts.display(), width, d, 1F, title);
        UIDraw.glass(g, panel, 1F, false);
        layer.render(g, mouseX, mouseY, partialTick, width, height);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (ObserverClient.MENU_KEY.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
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
        return false;
    }

    @Override
    public void onClose() {
        com.pwp.coreclient.ui.UINav.back(this);
    }

    @Override
    public Screen navParent() {
        return parent;
    }
}
