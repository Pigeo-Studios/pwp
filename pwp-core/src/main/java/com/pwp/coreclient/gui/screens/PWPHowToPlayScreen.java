package com.pwp.coreclient.gui.screens;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UINav;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * «Как играть» (этап 4, переписано на этапе 5 беты): слева — клавиши PWP из РЕАЛЬНЫХ KeyMapping (категории
 * {@code key.categories.pwp*}, подпись — {@code KeyNames.of}, т.е. как переназначил игрок; админские и отладочные
 * клавиши игроку не показываются), справа — карточки пути новичка (лобби → команда → отряд и роль → деплой → точки →
 * нок и медик → снабжение → связь) в прокрутке {@link UIScrollArea}: текст целиком, без обрезки. Жаргон объяснён в
 * тексте (Офицер = лидер отряда, ралли, ФОБ). Открывается из главного меню и паузы. Тест-стенд:
 * {@code /pwpui open core.howto}.
 */
@OnlyIn(Dist.CLIENT)
public class PWPHowToPlayScreen extends Screen {
    private static final String[] CARDS = {
        "lobby", "staging", "squad", "deploy", "points", "medic", "supply", "progress", "comms"
    };
    private static final UIIcon[] CARD_ICONS = {
        UIIcon.SERVER,
        UIIcon.PLAY,
        UIIcon.INFO,
        UIIcon.PLAY,
        UIIcon.INFO,
        UIIcon.INFO,
        UIIcon.INFO,
        UIIcon.CHECK,
        UIIcon.INFO
    };

    /**
     * Клавиши, которые игроку в «Как играть» не нужны: админ-панель, отладка, запасные клавиши голосований. Общие
     * «принять / отклонить запрос» ({@code art_confirm/art_deny}, PageUp/PageDown — все запросы) теперь видны.
     */
    private static final String[] HIDDEN_KEYS = {"admin", "debug", "vote_"};

    /** Карточка цикла матча: значок, заголовок, текст целиком (высота — по числу строк). */
    private static final class Card extends com.pwp.coreclient.ui.UIWidget {
        private final UIIcon icon;
        private final Component title;
        private final List<FormattedCharSequence> lines;

        Card(UIIcon icon, Component title, List<FormattedCharSequence> lines) {
            super(0, 0, 0, 0);
            this.icon = icon;
            this.title = title;
            this.lines = lines;
        }

        static int height(Font font, int lineCount) {
            return Spacing.ICON_SIZE + Spacing.SM + UIDraw.linesHeight(font, lineCount) + Spacing.SM;
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            Font font = PWPTheme.Fonts.display();
            Rect c = Rect.of(x, y, width, height);
            UIDraw.rect(g, c, PWPTheme.Styles.Glass.HEADER_BOTTOM);
            UIDraw.accentBar(g, c.x(), c.y(), c.h(), Spacing.ACCENT_BAR, PWPTheme.Colors.ACCENT);
            int is = Spacing.ICON_SIZE;
            UIDraw.icon(g, icon, c.x() + Spacing.SM, c.y() + Spacing.XS, is, PWPTheme.Text.ACCENT);
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, title, c.w() - is - 3 * Spacing.SM),
                    c.x() + is + 2 * Spacing.SM,
                    c.y() + Spacing.XS + (is - font.lineHeight) / 2 + 1,
                    PWPTheme.Text.HEADING,
                    true);
            Rect body = Rect.of(
                    c.x() + Spacing.SM,
                    c.y() + is + Spacing.SM,
                    c.w() - 2 * Spacing.SM,
                    UIDraw.linesHeight(font, lines.size()));
            UIDraw.lines(g, font, lines, body, false, PWPTheme.Text.BODY, false);
        }
    }

    private final UIScrollArea cardsScroll = new UIScrollArea();

    private final Screen parent;
    private final UILayer layer = new UILayer();
    private Rect keysPanel = Rect.of(0, 0, 0, 0);
    private Rect cardsPanel = keysPanel;
    private double keysScroll;
    private List<KeyMapping> keys = List.of();

    public PWPHowToPlayScreen(Screen parent) {
        super(Component.translatable("pwp_core.howto.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        layer.clear();
        Minecraft mc = Minecraft.getInstance();
        List<KeyMapping> list = new ArrayList<>();
        for (KeyMapping k : mc.options.keyMappings) {
            if (!k.getCategory().startsWith("key.categories.pwp")) continue;
            boolean hidden = false;
            for (String h : HIDDEN_KEYS) hidden |= k.getName().contains(h);
            if (!hidden) list.add(k);
        }
        list.sort(Comparator.comparing(KeyMapping::getCategory).thenComparing(KeyMapping::getName));
        keys = list;
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d);
        int footer = PWPChrome.footerHeight(d);
        Rect body = Rect.of(m, top + m / 2, width - 2 * m, height - top - footer - m);
        int actionH = d == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        Rect[] v = Flow.column(body, Spacing.SM, Flow.Justify.START, Flow.flex(1), actionH);
        int keysW = Math.min(Spacing.HOWTO_KEYS_W, v[0].w() * 2 / 5);
        Rect[] cols = Flow.row(v[0], Spacing.SM, Flow.Justify.START, keysW, Flow.flex(1));
        keysPanel = cols[0];
        cardsPanel = cols[1];
        layoutCards(d == Fit.Density.COMPACT ? Spacing.PANEL_HEADER_COMPACT : Spacing.PANEL_HEADER);
        int bw = Math.min(Spacing.BUTTON_WIDTH, v[1].w());
        layer.add(new UIButton(
                                Component.translatable("pwp_core.howto.controls"),
                                () -> mc.setScreen(
                                        new net.minecraft.client.gui.screens.controls.KeyBindsScreen(this, mc.options)))
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.KEYBOARD))
                .setBounds(Rect.of(v[1].x(), v[1].y(), bw, v[1].h()));
        layer.add(new UIButton(UINav.backLabel(parent), this::onClose)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK))
                .setBounds(Rect.of(v[1].right() - bw, v[1].y(), bw, v[1].h()));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PWPPauseScreen.renderMenuBackground(g, width, height);
        Font font = PWPTheme.Fonts.display();
        Fit.Density d = PWPChrome.density(width, height);
        PWPChrome.topBar(g, font, width, d, 1F, title);
        int headerH = d == Fit.Density.COMPACT ? Spacing.PANEL_HEADER_COMPACT : Spacing.PANEL_HEADER;
        renderKeys(g, font, headerH);
        renderCards(g, font, headerH);
        layer.render(g, mouseX, mouseY, partialTick, width, height);
    }

    private void renderKeys(GuiGraphics g, Font font, int headerH) {
        UIDraw.glass(g, keysPanel, 1F, false);
        Rect[] v = Flow.column(keysPanel, 0, Flow.Justify.START, headerH, Flow.flex(1));
        UIDraw.header(
                g,
                font,
                v[0],
                UIIcon.KEYBOARD,
                Component.translatable("pwp_core.howto.keys"),
                PWPTheme.Text.HEADING,
                1F);
        Rect list = v[1].inset(Spacing.SM);
        // строки переносом (до 3 строк названия, до 2 — клавиши), высота строки — по тексту; при GUI 4 было
        // «Свободный об… / Alt сле…» троеточием. Колонка прокручивается колесом (keysScroll).
        int step = font.lineHeight + PWPTheme.Text.LINE_GAP;
        List<KeyRow> rows = new java.util.ArrayList<>(keys.size());
        int total = 0;
        for (KeyMapping k : keys) {
            Component key = k.isUnbound()
                    ? Component.translatable("pwp_core.howto.unbound")
                    : com.pwp.coreclient.ui.KeyNames.of(k);
            int kw = Math.min(font.width(key), list.w() / 3);
            List<FormattedCharSequence> keyLines = UIDraw.wrap(font, key, Math.max(1, kw), 2);
            List<FormattedCharSequence> nameLines =
                    UIDraw.wrap(font, Component.translatable(k.getName()), Math.max(1, list.w() - kw - Spacing.SM), 3);
            int h = Math.max(1, Math.max(keyLines.size(), nameLines.size())) * step
                    - PWPTheme.Text.LINE_GAP
                    + Spacing.XS;
            rows.add(new KeyRow(nameLines, keyLines, h, k.isUnbound()));
            total += h;
        }
        double max = Math.max(0, total - list.h());
        keysScroll = Math.max(0, Math.min(keysScroll, max));
        g.enableScissor(list.x(), list.y(), list.right(), list.bottom());
        int y = list.y() - (int) keysScroll;
        String lastCat = "";
        for (int i = 0; i < rows.size(); i++) {
            KeyRow r = rows.get(i);
            if (y + r.h() >= list.y() && y <= list.bottom()) {
                int ny = y;
                for (FormattedCharSequence line : r.name()) {
                    UIDraw.text(g, font, line, list.x(), ny, PWPTheme.Text.BODY, false);
                    ny += step;
                }
                int ky = y;
                for (FormattedCharSequence line : r.key()) {
                    UIDraw.text(
                            g,
                            font,
                            line,
                            list.right() - font.width(line),
                            ky,
                            r.unbound() ? PWPTheme.Text.MUTED : PWPTheme.Text.ACCENT,
                            false);
                    ky += step;
                }
            }
            lastCat = keys.get(i).getCategory();
            y += r.h();
        }
        g.disableScissor();
        if (keys.isEmpty() && lastCat.isEmpty()) {
            UIDraw.emptyState(
                    g,
                    font,
                    list,
                    UIIcon.KEYBOARD,
                    Component.translatable("pwp_core.howto.keys_empty"),
                    Component.empty(),
                    1F);
        }
    }

    /** Строка колонки клавиш: название и клавиша переносом, высота по большему. */
    private record KeyRow(List<FormattedCharSequence> name, List<FormattedCharSequence> key, int h, boolean unbound) {}

    /** Карточки в прокрутке: одна или две колонки, высота каждой — по тексту (раньше не влезшие не рисовались). */
    private void layoutCards(int headerH) {
        Font font = PWPTheme.Fonts.display();
        Rect[] v = Flow.column(cardsPanel, 0, Flow.Justify.START, headerH, Flow.flex(1));
        Rect area = v[1].inset(Spacing.SM);
        cardsScroll.clear();
        cardsScroll.setBounds(area);
        int cols = area.w() >= 2 * Spacing.HINT_MAX_W ? 2 : 1;
        // ширина под скроллбар — заранее (контент почти всегда выше окна при GUI 3–4)
        int contentW = area.w() - Spacing.SCROLLBAR_WIDTH - Spacing.XS;
        int cardW = (contentW - (cols - 1) * Spacing.SM) / cols;
        int[] colY = new int[cols];
        for (int i = 0; i < CARDS.length; i++) {
            int col = cols == 1 ? 0 : (colY[0] <= colY[1] ? 0 : 1);
            List<FormattedCharSequence> lines = UIDraw.wrap(
                    font,
                    Component.translatable("pwp_core.howto.card." + CARDS[i] + ".body"),
                    cardW - 2 * Spacing.SM,
                    0);
            Component t = Component.literal((i + 1) + ". ")
                    .append(Component.translatable("pwp_core.howto.card." + CARDS[i] + ".title"));
            int h = Card.height(font, lines.size());
            cardsScroll.place(
                    new Card(CARD_ICONS[i], t, lines), Rect.of(col * (cardW + Spacing.SM), colY[col], cardW, h));
            colY[col] += h + Spacing.SM;
        }
        layer.add(cardsScroll);
    }

    private void renderCards(GuiGraphics g, Font font, int headerH) {
        UIDraw.glass(g, cardsPanel, 1F, false);
        Rect[] v = Flow.column(cardsPanel, 0, Flow.Justify.START, headerH, Flow.flex(1));
        UIDraw.header(
                g, font, v[0], UIIcon.PLAY, Component.translatable("pwp_core.howto.cycle"), PWPTheme.Text.HEADING, 1F);
        // сами карточки рисует cardsScroll в слое (layer.render)
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (keysPanel.contains((int) mx, (int) my)) {
            keysScroll -= delta * (font.lineHeight + Spacing.XS) * 2;
            return true;
        }
        if (cardsScroll.mouseScrolled(mx, my, delta)) return true;
        return super.mouseScrolled(mx, my, delta);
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
    public boolean isPauseScreen() {
        return parent == null || parent.isPauseScreen();
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }
}
