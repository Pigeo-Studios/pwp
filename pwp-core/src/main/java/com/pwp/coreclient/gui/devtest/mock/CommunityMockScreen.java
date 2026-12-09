package com.pwp.coreclient.gui.devtest.mock;

import com.pwp.api.social.ClanLevels;
import com.pwp.api.social.ClanPerks;
import com.pwp.api.social.ClanPermissions;
import com.pwp.api.social.ClanRules.Role;
import com.pwp.api.social.SocialMenu;
import com.pwp.api.social.SocialMenu.Presence;
import com.pwp.coreclient.gui.devtest.UiGallery;
import com.pwp.coreclient.gui.devtest.mock.CommunityMockData.Clan;
import com.pwp.coreclient.gui.devtest.mock.CommunityMockData.Inbox;
import com.pwp.coreclient.gui.devtest.mock.CommunityMockData.Person;
import com.pwp.coreclient.gui.screens.PWPChrome;
import com.pwp.coreclient.gui.screens.PWPPauseScreen;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.hub.HubRailItem;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UISegmented;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Макеты «Сообщества» ({@code docs/ui-mocks/community.md}): три варианта Главной и «Клан / Обзор» на фикстурах.
 * Колонка разделов — как в лобби ({@link HubRailItem}). Галерея: {@code core.mock.community.<a|b|c>[.clan]}. Сети нет.
 * После выбора варианта класс удаляется.
 */
@OnlyIn(Dist.CLIENT)
public final class CommunityMockScreen extends Screen {
    public enum Variant {
        A,
        B,
        C
    }

    enum Section {
        HOME,
        FRIENDS,
        PARTY,
        CLAN,
        TOURNAMENTS
    }

    private static final int ROW_H = 14;

    private final Variant variant;
    private Section section;
    private final UILayer layer = new UILayer();
    private Rect content = Rect.of(0, 0, 0, 0);
    private int clanSub;
    private int selected = 1;
    /** Строки списка B для выбора кликом (пересобираются каждый кадр). */
    private final List<Object[]> clickRows = new ArrayList<>();

    private CommunityMockScreen(Variant variant, Section section) {
        super(Component.literal("Сообщество"));
        this.variant = variant;
        this.section = section;
    }

    public static void register() {
        for (Variant v : Variant.values()) {
            String id = "core.mock.community." + v.name().toLowerCase(java.util.Locale.ROOT);
            UiGallery.register(id, () -> new CommunityMockScreen(v, Section.HOME));
            UiGallery.register(id + ".clan", () -> new CommunityMockScreen(v, Section.CLAN));
        }
    }

    // ---------------------------------------------------------------- раскладка

    @Override
    protected void init() {
        layer.clear();
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d) + Spacing.SM;
        Rect body = Rect.of(m, top, width - 2 * m, height - top - Spacing.MD);
        Font font = PWPTheme.Fonts.display();
        Object[][] rail = {
            {UIIcon.PLAY, "Главная", Section.HOME, 0},
            {UIIcon.PROFILE, "Друзья", Section.FRIENDS, CommunityMockData.empty() ? 0 : 1},
            {UIIcon.SUPPORT, "Пати", Section.PARTY, 0},
            {UIIcon.SHIELD, "Клан", Section.CLAN, CommunityMockData.empty() ? 0 : 1},
            {UIIcon.STAR, "Турниры", Section.TOURNAMENTS, 0}
        };
        int labelW = 0;
        for (Object[] r : rail) labelW = Math.max(labelW, font.width((String) r[1]) + font.width("00"));
        int railW = Math.max(96, Math.min(body.w() / 4, labelW + Spacing.ICON_SIZE + 3 * Spacing.SM));
        int y = body.y();
        for (Object[] r : rail) {
            Section s = (Section) r[2];
            layer.add(new HubRailItem(
                            (UIIcon) r[0], Component.literal((String) r[1]), (int) r[3], () -> section == s, () -> {
                                section = s;
                                rebuildWidgets();
                            }))
                    .setBounds(Rect.of(body.x(), y, railW, Spacing.BUTTON_HEIGHT));
            y += Spacing.BUTTON_HEIGHT + 2;
        }
        int cx = body.x() + railW + Spacing.MD;
        content = Rect.of(cx, body.y(), body.right() - cx, body.h());
        if (section == Section.HOME) initHome();
        else if (section == Section.CLAN) initClan();
    }

    private UIButton button(String label, UIIcon icon, UIButton.Style style, Rect r) {
        UIButton b = new UIButton(Component.literal(label), () -> {}).style(style);
        if (icon != null) b.icon(icon);
        b.setBounds(r);
        return layer.add(b);
    }

    private int btnW(String label, boolean icon) {
        return PWPTheme.Fonts.display().width(label) + 2 * Spacing.SM + (icon ? Spacing.ICON_SIZE + Spacing.XS : 0);
    }

    // Прямоугольники плиток считаются одной функцией и для кнопок (init), и для рисунка (render).

    private Rect[] homeA() {
        int lw = content.w() * 3 / 5;
        Rect left = Rect.of(content.x(), content.y(), lw - Spacing.SM / 2, content.h());
        Rect right =
                Rect.of(content.x() + lw + Spacing.SM / 2, content.y(), content.w() - lw - Spacing.SM / 2, content.h());
        int ph = Math.min(left.h() / 2, 22 + 4 * ROW_H + Spacing.BUTTON_SMALL_HEIGHT + Spacing.SM);
        Rect party = left.withHeight(ph);
        Rect friends = Rect.of(left.x(), party.bottom() + Spacing.SM, left.w(), left.h() - ph - Spacing.SM);
        int ch = Math.min(right.h() / 2 + 10, 116);
        Rect clan = right.withHeight(ch);
        Rect inbox = Rect.of(right.x(), clan.bottom() + Spacing.SM, right.w(), right.h() - ch - Spacing.SM);
        return new Rect[] {party, friends, clan, inbox};
    }

    private Rect[] homeB() {
        Rect strip = content.withHeight(CommunityMockData.empty() ? 0 : 22);
        int top = strip.h() > 0 ? strip.bottom() + Spacing.SM : content.y();
        int lw = content.w() * 11 / 20;
        Rect list = Rect.of(content.x(), top, lw - Spacing.SM / 2, content.bottom() - top);
        Rect card = Rect.of(list.right() + Spacing.SM, top, content.right() - list.right() - Spacing.SM, list.h());
        return new Rect[] {strip, list, card};
    }

    private Rect[] homeC() {
        Rect banner = content.withHeight(58);
        Rect strip =
                Rect.of(content.x(), banner.bottom() + Spacing.SM, content.w(), CommunityMockData.empty() ? 0 : 18);
        int top = (strip.h() > 0 ? strip.bottom() : banner.bottom()) + Spacing.SM;
        int cw = (content.w() - 2 * Spacing.SM) / 3;
        int h = content.bottom() - top;
        return new Rect[] {
            banner,
            strip,
            Rect.of(content.x(), top, cw, h),
            Rect.of(content.x() + cw + Spacing.SM, top, cw, h),
            Rect.of(content.x() + 2 * (cw + Spacing.SM), top, content.right() - content.x() - 2 * (cw + Spacing.SM), h)
        };
    }

    private void initHome() {
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        boolean empty = CommunityMockData.empty();
        switch (variant) {
            case A -> {
                Rect[] t = homeA();
                Rect party = t[0].inset(Spacing.SM);
                if (empty) {
                    button(
                            "Позвать друзей",
                            UIIcon.PROFILE,
                            UIButton.Style.ACCENT,
                            Rect.of(party.x(), party.bottom() - bh, btnW("Позвать друзей", true), bh));
                } else {
                    int w1 = btnW("В очередь", true);
                    button(
                            "В очередь",
                            UIIcon.PLAY,
                            UIButton.Style.ACCENT,
                            Rect.of(party.x(), party.bottom() - bh, w1, bh));
                    button(
                            "Позвать",
                            UIIcon.PROFILE,
                            UIButton.Style.DARK,
                            Rect.of(party.x() + w1 + Spacing.XS, party.bottom() - bh, btnW("Позвать", true), bh));
                    inboxButtons(t[3].inset(Spacing.SM), 22);
                }
                Rect clan = t[2].inset(Spacing.SM);
                String cl = empty ? "Найти клан" : "Открыть клан";
                button(
                        cl,
                        UIIcon.SHIELD,
                        UIButton.Style.DARK,
                        Rect.of(clan.right() - btnW(cl, true), clan.bottom() - bh, btnW(cl, true), bh));
            }
            case B -> {
                Rect[] t = homeB();
                if (!empty) {
                    Rect s = t[0];
                    int w2 = btnW("Отказать", false), w1 = btnW("Принять", true);
                    button(
                            "Отказать",
                            null,
                            UIButton.Style.GHOST,
                            Rect.of(s.right() - 4 - w2, s.y() + 2, w2, s.h() - 4));
                    button(
                            "Принять",
                            UIIcon.CHECK,
                            UIButton.Style.ACCENT,
                            Rect.of(s.right() - 8 - w2 - w1, s.y() + 2, w1, s.h() - 4));
                }
                cardButtons(t[2].inset(Spacing.SM));
            }
            case C -> {
                Rect[] t = homeC();
                Rect b = t[0].inset(Spacing.SM);
                String cl = empty ? "Найти клан" : "Открыть клан";
                button(
                        cl,
                        UIIcon.SHIELD,
                        UIButton.Style.DARK,
                        Rect.of(b.right() - btnW(cl, true), b.y(), btnW(cl, true), bh));
                Rect party = t[2].inset(Spacing.SM);
                String pl = empty ? "Позвать друзей" : "В очередь";
                button(
                        pl,
                        empty ? UIIcon.PROFILE : UIIcon.PLAY,
                        UIButton.Style.ACCENT,
                        Rect.of(party.x(), party.bottom() - bh, Math.min(party.w(), btnW(pl, true)), bh));
                if (!empty) {
                    Rect s = t[1];
                    String il = "Ответить";
                    button(
                            il,
                            null,
                            UIButton.Style.GHOST,
                            Rect.of(s.right() - btnW(il, false), s.y(), btnW(il, false), s.h()));
                }
            }
        }
    }

    /** Кнопки «Принять/Отказать» у строк «Ждут ответа». */
    private void inboxButtons(Rect r, int rowH) {
        int y = r.y() + 14;
        for (Inbox ignored : CommunityMockData.inbox()) {
            if (y + rowH > r.bottom()) break;
            int s = 14;
            button("", UIIcon.CLOSE, UIButton.Style.GHOST, Rect.of(r.right() - s, y + (rowH - s) / 2, s, s));
            button("", UIIcon.CHECK, UIButton.Style.ACCENT, Rect.of(r.right() - 2 * s - 3, y + (rowH - s) / 2, s, s));
            y += rowH;
        }
    }

    /** Кнопки карточки выбранного (вариант B) — из {@link SocialMenu}. */
    private void cardButtons(Rect r) {
        Person p = selectedPerson();
        if (p == null) return;
        int y = r.y() + 58;
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        for (SocialMenu.Entry e : menu(p)) {
            if (e.item() == SocialMenu.Item.REPORT || e.item() == SocialMenu.Item.BLOCK) continue;
            if (y + bh > r.bottom() - 12) break;
            UIButton b = button(
                    itemName(e),
                    itemIcon(e.item()),
                    primaryOf(p) == e.item() ? UIButton.Style.ACCENT : UIButton.Style.DARK,
                    Rect.of(r.x(), y, r.w(), bh));
            b.setEnabled(e.enabled());
            y += bh + 2;
        }
    }

    private void initClan() {
        List<Component> subs = List.of(
                Component.literal("Обзор"),
                Component.literal("Состав"),
                Component.literal("Чат"),
                Component.literal("Соревнование"),
                Component.literal(CommunityMockData.empty() ? "Управление" : "Управление  1"));
        UISegmented seg = new UISegmented(subs, () -> clanSub, i -> clanSub = i);
        int sw = Math.min(content.w(), seg.preferredWidth());
        Rect segR = variant == Variant.B
                ? Rect.of(content.x(), content.y() + 34, sw, Spacing.BUTTON_SMALL_HEIGHT)
                : Rect.of(
                        content.x(),
                        clanBodyTop() - Spacing.BUTTON_SMALL_HEIGHT - Spacing.SM,
                        sw,
                        Spacing.BUTTON_SMALL_HEIGHT);
        seg.setBounds(segR);
        layer.add(seg);
        if (!CommunityMockData.empty()) {
            // «К ним» — к соклановцам в бою
            Rect online = clanOnlineRect();
            String l = "К ним";
            button(
                    l,
                    UIIcon.PLAY,
                    UIButton.Style.ACCENT,
                    Rect.of(
                            online.right() - Spacing.SM - btnW(l, true),
                            online.y() + Spacing.SM - 3,
                            btnW(l, true),
                            Spacing.BUTTON_SMALL_HEIGHT));
        }
    }

    private int clanBodyTop() {
        return switch (variant) {
            case A -> content.y() + 62 + Spacing.BUTTON_SMALL_HEIGHT + 2 * Spacing.SM;
            case B -> content.y() + 34 + Spacing.BUTTON_SMALL_HEIGHT + Spacing.SM;
            case C -> content.y() + 58 + Spacing.SM + 50 + Spacing.BUTTON_SMALL_HEIGHT + 2 * Spacing.SM;
        };
    }

    private Rect clanOnlineRect() {
        int top = clanBodyTop();
        int lw = content.w() / 2;
        return variant == Variant.B
                ? Rect.of(content.x(), top, content.w() * 11 / 20 - Spacing.SM / 2, content.bottom() - top)
                : Rect.of(
                        content.x() + lw + Spacing.SM / 2,
                        top,
                        content.w() - lw - Spacing.SM / 2,
                        content.bottom() - top);
    }

    // ---------------------------------------------------------------- рисунок

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PWPPauseScreen.renderMenuBackground(g, width, height);
        Font font = PWPTheme.Fonts.display();
        Fit.Density d = PWPChrome.density(width, height);
        PWPChrome.topBar(g, font, width, d, 1F, Component.literal("Сообщество · макет " + variant));
        clickRows.clear();
        switch (section) {
            case HOME -> {
                switch (variant) {
                    case A -> renderHomeA(g, font);
                    case B -> renderHomeB(g, font, mouseX, mouseY);
                    case C -> renderHomeC(g, font);
                }
            }
            case CLAN -> renderClan(g, font);
            default -> UIDraw.emptyState(
                    g,
                    font,
                    content,
                    UIIcon.INFO,
                    Component.literal("В макете не нарисовано"),
                    Component.literal("Смотрите «Главную» и «Клан»"),
                    1F);
        }
        layer.render(g, mouseX, mouseY, partialTick, width, height);
    }

    private static Rect tile(GuiGraphics g, Font font, Rect r, String title) {
        UIDraw.glass(g, r, 1F, false);
        Rect in = r.inset(Spacing.SM);
        if (title != null) g.drawString(font, title, in.x(), in.y(), PWPTheme.Text.HEADING, true);
        return in;
    }

    private void rows(
            GuiGraphics g, Font font, int x, int y, int w, int bottom, List<Person> people, boolean readyMarks) {
        for (Person p : people) {
            if (y + ROW_H > bottom) break;
            Rect rr = Rect.of(x, y, w, ROW_H);
            CommunityMockDraw.row(g, font, readyMarks ? rr.inset(0, 0, 14, 0) : rr, p, false, false);
            if (readyMarks)
                UIDraw.icon(
                        g,
                        p.ready() ? UIIcon.CHECK : UIIcon.CLOSE,
                        rr.right() - 12,
                        y + 1,
                        12,
                        p.ready() ? Colors.SUCCESS_LIGHT : PWPTheme.Text.CAPTION);
            y += ROW_H;
        }
    }

    private void renderHomeA(GuiGraphics g, Font font) {
        Rect[] t = homeA();
        boolean empty = CommunityMockData.empty();
        List<Person> party = CommunityMockData.party();
        Rect in = tile(g, font, t[0], empty ? "Ты не в пати" : "Моя пати  " + party.size() + "/9");
        if (empty)
            CommunityMockDraw.caption(
                    g,
                    font,
                    "Позови друзей или соклановцев — в бой пойдёте одной командой и отрядом.",
                    in.x(),
                    in.y() + 14,
                    in.w(),
                    PWPTheme.Text.CAPTION,
                    3);
        else {
            g.drawString(
                    font,
                    "готовы 2 из 3",
                    in.right() - font.width("готовы 2 из 3"),
                    in.y(),
                    PWPTheme.Text.CAPTION,
                    false);
            rows(g, font, in.x(), in.y() + 14, in.w(), in.bottom() - Spacing.BUTTON_SMALL_HEIGHT - 2, party, true);
        }

        in = tile(g, font, t[1], "Друзья в сети");
        List<Person> fr = CommunityMockData.friends();
        if (fr.isEmpty())
            CommunityMockDraw.caption(
                    g,
                    font,
                    "Пока никого. Добавь тех, с кем играл, — раздел «Друзья» › «Недавние».",
                    in.x(),
                    in.y() + 14,
                    in.w(),
                    PWPTheme.Text.CAPTION,
                    3);
        rows(g, font, in.x(), in.y() + 14, in.w(), in.bottom(), fr, false);

        in = tile(g, font, t[2], null);
        if (empty) {
            g.drawString(font, "Клан", in.x(), in.y(), PWPTheme.Text.HEADING, true);
            CommunityMockDraw.caption(
                    g,
                    font,
                    "Свой тег у ника, общий чат, задания и вызовы. Найди клан с открытым набором.",
                    in.x(),
                    in.y() + 14,
                    in.w(),
                    PWPTheme.Text.CAPTION,
                    4);
        } else {
            Clan c = CommunityMockData.MY_CLAN;
            CommunityMockDraw.emblem(g, c.emblem(), in.x(), in.y(), 24);
            int tw = CommunityMockDraw.tag(g, font, c, in.x() + 30, in.y(), 2, false);
            String name = CommunityMockData.clanName();
            g.drawString(
                    font,
                    UIDraw.ellipsize(font, Component.literal(name), in.w() - 30 - tw - 6),
                    in.x() + 30 + tw + 6,
                    in.y() + 5,
                    PWPTheme.Text.BODY,
                    false);
            g.drawString(
                    font,
                    "ур. " + c.level() + " · " + c.online() + " в сети · 2 в бою",
                    in.x() + 30,
                    in.y() + 19,
                    PWPTheme.Text.CAPTION,
                    false);
            int y = in.y() + 32;
            y += CommunityMockDraw.caption(
                            g,
                            font,
                            "«Сегодня в 20:00 сбор на вызов Дубраве — все в Discord»",
                            in.x(),
                            y,
                            in.w(),
                            PWPTheme.Text.MUTED,
                            2)
                    + 2;
            g.drawString(font, "Задание: 3 победы вместе — 2/3", in.x(), y, PWPTheme.Text.BODY, false);
            CommunityMockDraw.bar(
                    g,
                    Rect.of(in.x(), y + 11, in.w() - btnW("Открыть клан", true) - Spacing.SM, 5),
                    2 / 3F,
                    Colors.ACCENT);
        }

        if (!empty) {
            in = tile(g, font, t[3], "Ждут ответа  " + CommunityMockData.inbox().size());
            int y = in.y() + 14;
            for (Inbox i : CommunityMockData.inbox()) {
                if (y + 22 > in.bottom()) break;
                UIIcon ic = "party".equals(i.kind())
                        ? UIIcon.SUPPORT
                        : "clan".equals(i.kind()) ? UIIcon.SHIELD : UIIcon.PROFILE;
                UIDraw.icon(g, ic, in.x(), y + 3, 12, PWPTheme.Text.MUTED);
                int tx = in.x() + 16, tw = in.w() - 16 - 34;
                g.drawString(
                        font,
                        UIDraw.ellipsize(font, Component.literal(i.who()), tw),
                        tx,
                        y + 1,
                        PWPTheme.Text.BODY,
                        false);
                g.drawString(
                        font,
                        UIDraw.ellipsize(font, Component.literal(i.text()), tw),
                        tx,
                        y + 11,
                        PWPTheme.Text.CAPTION,
                        false);
                y += 22;
            }
        } else {
            tile(g, font, t[3], "Ждут ответа");
            CommunityMockDraw.caption(
                    g,
                    font,
                    "Новых приглашений нет",
                    t[3].x() + Spacing.SM,
                    t[3].y() + 22,
                    t[3].w() - 16,
                    PWPTheme.Text.CAPTION,
                    1);
        }
    }

    /** Все люди варианта B группами: {заголовок, список}. */
    private static List<Object[]> groupsB() {
        List<Object[]> out = new ArrayList<>();
        List<Person> party = CommunityMockData.party();
        out.add(new Object[] {"Пати " + party.size() + "/9", party});
        out.add(new Object[] {
            "Клан в сети",
            CommunityMockData.clanOnline().stream()
                    .filter(p -> p.presence() != Presence.OFFLINE)
                    .toList()
        });
        out.add(new Object[] {"Друзья", CommunityMockData.friends()});
        out.add(new Object[] {"Недавние", CommunityMockData.recent()});
        return out;
    }

    @SuppressWarnings("unchecked")
    private Person selectedPerson() {
        int i = 0;
        for (Object[] grp : groupsB()) {
            for (Person p : (List<Person>) grp[1]) {
                if (i++ == selected) return p;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private void renderHomeB(GuiGraphics g, Font font, int mx, int my) {
        Rect[] t = homeB();
        boolean empty = CommunityMockData.empty();
        if (!empty) {
            Rect s = t[0];
            UIDraw.box(g, s.x(), s.y(), s.w(), s.h(), 2, Colors.SURFACE, Colors.ACCENT_DIM);
            UIDraw.accentBar(g, s.x(), s.y(), s.h(), 2, Colors.ACCENT);
            Inbox i = CommunityMockData.inbox().get(0);
            int ty = s.y() + (s.h() - font.lineHeight) / 2 + 1;
            String txt = i.who() + " " + i.text() + "   · ещё 2";
            int maxW = s.w() - 12 - btnW("Отказать", false) - btnW("Принять", true) - 16;
            g.drawString(
                    font,
                    UIDraw.ellipsize(font, Component.literal(txt), maxW),
                    s.x() + 8,
                    ty,
                    PWPTheme.Text.BODY,
                    false);
        }
        Rect list = tile(g, font, t[1], null);
        int y = list.y();
        int idx = 0;
        if (empty) {
            CommunityMockDraw.caption(
                    g,
                    font,
                    "Здесь будут пати, клан и друзья. Начни с «Друзья» › «Недавние» — там те, с кем ты играл.",
                    list.x(),
                    list.y(),
                    list.w(),
                    PWPTheme.Text.CAPTION,
                    4);
        }
        for (Object[] grp : groupsB()) {
            List<Person> ps = (List<Person>) grp[1];
            if (ps.isEmpty()) continue;
            if (y + 12 + ROW_H > list.bottom()) break;
            CommunityMockDraw.group(g, font, list.x(), y, list.w(), (String) grp[0], -1);
            y += 12;
            for (Person p : ps) {
                if (y + ROW_H > list.bottom()) break;
                Rect rr = Rect.of(list.x(), y, list.w(), ROW_H);
                boolean hov = rr.contains(mx, my);
                CommunityMockDraw.row(g, font, rr, p, idx == selected, hov);
                clickRows.add(new Object[] {rr, idx});
                idx++;
                y += ROW_H;
            }
            y += 4;
        }

        Rect card = tile(g, font, t[2], null);
        Person p = selectedPerson();
        if (p == null) {
            CommunityMockDraw.caption(
                    g, font, "Выбери человека слева", card.x(), card.y(), card.w(), PWPTheme.Text.CAPTION, 1);
            return;
        }
        int x = card.x();
        if (p.clan() != null) {
            CommunityMockDraw.emblem(g, p.clan().emblem(), x, card.y(), 24);
            x += 30;
        }
        // одно крупное на экране — ник выбранного
        Component nick = UIDraw.ellipsize(font, Component.literal(p.nick()), (card.right() - x) / 2);
        UIDraw.textScaled(g, font, nick, x, card.y(), 2, PWPTheme.Text.HEADING, true);
        int y2 = card.y() + 20;
        if (p.clan() != null) {
            int tw = CommunityMockDraw.tag(g, font, p.clan(), x, y2, 1, true);
            String role = CommunityMockDraw.roleName(p.role());
            g.drawString(
                    font,
                    UIDraw.ellipsize(
                            font,
                            Component.literal(p.clan().name() + (role.isEmpty() ? "" : " · " + role)),
                            card.right() - x - tw - 4),
                    x + tw + 4,
                    y2,
                    PWPTheme.Text.MUTED,
                    false);
        }
        CommunityMockDraw.dot(g, p.presence(), card.x(), card.y() + 40);
        g.drawString(
                font,
                UIDraw.ellipsize(font, Component.literal(p.where()), card.w() - 10),
                card.x() + 10,
                card.y() + 39,
                PWPTheme.Text.CAPTION,
                false);
        g.drawString(
                font, "Пожаловаться · Блок", card.x(), card.bottom() - font.lineHeight, PWPTheme.Text.CAPTION, false);
    }

    private void renderHomeC(GuiGraphics g, Font font) {
        Rect[] t = homeC();
        boolean empty = CommunityMockData.empty();
        Rect b = tile(g, font, t[0], null);
        if (empty) {
            g.drawString(font, "Ты пока без клана", b.x(), b.y(), PWPTheme.Text.HEADING, true);
            CommunityMockDraw.caption(
                    g,
                    font,
                    "Тег у ника, герб, клановые отделки и вызовы клан на клан.",
                    b.x(),
                    b.y() + 14,
                    b.w() - btnW("Найти клан", true) - Spacing.SM,
                    PWPTheme.Text.CAPTION,
                    2);
        } else {
            Clan c = CommunityMockData.MY_CLAN;
            UIDraw.gradientH(
                    g, t[0].inset(1), Colors.withAlpha(ClanLevels.rgb(c.style().c1()), 0x30), 0x00000000);
            CommunityMockDraw.emblem(g, c.emblem(), b.x(), b.y(), 40);
            int x = b.x() + 48;
            int tw = CommunityMockDraw.tag(g, font, c, x, b.y() + 1, 2, false);
            g.drawString(
                    font,
                    UIDraw.ellipsize(
                            font,
                            Component.literal(CommunityMockData.clanName()),
                            b.right() - btnW("Открыть клан", true) - x - tw - 12),
                    x + tw + 6,
                    b.y() + 6,
                    PWPTheme.Text.BODY,
                    false);
            long next = ClanLevels.nextLevelAt(c.level());
            float prog =
                    (float) (c.xp() - ClanLevels.levelStart(c.level())) / (next - ClanLevels.levelStart(c.level()));
            g.drawString(
                    font,
                    "Уровень " + c.level() + " · " + c.online() + " из " + c.members() + " в сети",
                    x,
                    b.y() + 22,
                    PWPTheme.Text.CAPTION,
                    false);
            CommunityMockDraw.bar(g, Rect.of(x, b.y() + 34, b.right() - x, 5), prog, Colors.ACCENT);
        }
        if (!empty) {
            Rect s = t[1];
            UIDraw.box(g, s.x(), s.y(), s.w(), s.h(), 2, Colors.SURFACE, 0);
            UIDraw.accentBar(g, s.x(), s.y(), s.h(), 2, Colors.ACCENT);
            g.drawString(
                    font,
                    UIDraw.ellipsize(
                            font,
                            Component.literal(
                                    "Ждут ответа 3:  Gunner_K зовёт в пати · Новичок12 в друзья · заявка в клан"),
                            s.w() - btnW("Ответить", false) - 12),
                    s.x() + 8,
                    s.y() + (s.h() - font.lineHeight) / 2 + 1,
                    PWPTheme.Text.BODY,
                    false);
        }
        List<Person> party = CommunityMockData.party();
        Rect in = tile(g, font, t[2], empty ? "Пати" : "Пати  " + party.size() + "/9");
        if (empty)
            CommunityMockDraw.caption(g, font, "Ты не в пати", in.x(), in.y() + 14, in.w(), PWPTheme.Text.CAPTION, 2);
        rows(g, font, in.x(), in.y() + 14, in.w(), in.bottom() - Spacing.BUTTON_SMALL_HEIGHT - 2, party, true);
        in = tile(g, font, t[3], "Клан в сети");
        rows(g, font, in.x(), in.y() + 14, in.w(), in.bottom(), CommunityMockData.clanOnline(), false);
        in = tile(g, font, t[4], "Друзья");
        rows(g, font, in.x(), in.y() + 14, in.w(), in.bottom(), CommunityMockData.friends(), false);
    }

    private void renderClan(GuiGraphics g, Font font) {
        Clan c = CommunityMockData.MY_CLAN;
        boolean empty = CommunityMockData.empty();
        long start = ClanLevels.levelStart(c.level());
        float prog = (float) (c.xp() - start) / (ClanLevels.nextLevelAt(c.level()) - start);
        int next = ClanPerks.nextUnlockLevel(c.level(), com.pwp.api.social.SocialConfig.defaults());
        int matches = ClanPerks.matchesTo(c.xp(), next, 24);
        String nextLine = "до " + next + "-го ~" + matches + " матчей · откроется: " + perkNames(next);

        // шапка
        if (variant == Variant.B) {
            Rect h = content.withHeight(28);
            UIDraw.box(g, h.x(), h.y(), h.w(), h.h(), 2, Colors.SURFACE, 0);
            CommunityMockDraw.emblem(g, c.emblem(), h.x() + 6, h.y() + 6, 16);
            int x = h.x() + 28;
            int tw = CommunityMockDraw.tag(g, font, c, x, h.y() + 10, 1, false);
            g.drawString(font, CommunityMockData.clanName(), x + tw + 6, h.y() + 10, PWPTheme.Text.BODY, false);
            int bx = h.x() + h.w() / 2 + 20;
            g.drawString(font, "ур. " + c.level(), bx, h.y() + 6, PWPTheme.Text.CAPTION, false);
            CommunityMockDraw.bar(g, Rect.of(bx, h.y() + 17, h.right() - bx - 8, 4), prog, Colors.ACCENT);
        } else {
            int hh = variant == Variant.A ? 62 : 58;
            Rect hdr = content.withHeight(hh);
            Rect b = tile(g, font, hdr, null);
            if (variant == Variant.C)
                UIDraw.gradientH(
                        g,
                        hdr.inset(1),
                        Colors.withAlpha(ClanLevels.rgb(c.style().c1()), 0x30),
                        0);
            int es = variant == Variant.A ? 32 : 40;
            CommunityMockDraw.emblem(g, c.emblem(), b.x(), b.y(), es);
            int x = b.x() + es + 8;
            int tw = CommunityMockDraw.tag(g, font, c, x, b.y() + 1, 2, false);
            g.drawString(
                    font,
                    UIDraw.ellipsize(font, Component.literal(CommunityMockData.clanName()), b.right() - x - tw - 6),
                    x + tw + 6,
                    b.y() + 6,
                    PWPTheme.Text.BODY,
                    false);
            g.drawString(
                    font,
                    "Уровень " + c.level() + " · " + c.online() + " из " + c.members() + " в сети · рейтинг 1 184",
                    x,
                    b.y() + 21,
                    PWPTheme.Text.CAPTION,
                    false);
            CommunityMockDraw.bar(g, Rect.of(x, b.y() + 32, b.right() - x, 5), prog, Colors.ACCENT);
            if (variant == Variant.A)
                g.drawString(
                        font,
                        UIDraw.ellipsize(font, Component.literal(nextLine), b.right() - x),
                        x,
                        b.y() + 40,
                        PWPTheme.Text.MUTED,
                        false);
        }

        if (variant == Variant.C)
            renderLadder(
                    g, font, c, Rect.of(content.x(), content.y() + 58 + Spacing.SM, content.w(), 50), next, matches);

        int top = clanBodyTop();
        Rect online = clanOnlineRect();
        Rect left = variant == Variant.B
                ? Rect.of(
                        online.right() + Spacing.SM,
                        top,
                        content.right() - online.right() - Spacing.SM,
                        content.bottom() - top)
                : Rect.of(content.x(), top, content.w() / 2 - Spacing.SM / 2, content.bottom() - top);

        // кто в сети — группами по «где»
        Rect in = tile(g, font, online, variant == Variant.B ? "Состав по местам" : "Кто в сети");
        int y = in.y() + 16;
        if (empty)
            CommunityMockDraw.caption(
                    g, font, "Никого из клана нет в сети", in.x(), y, in.w(), PWPTheme.Text.CAPTION, 1);
        String last = null;
        for (Person p : CommunityMockData.clanOnline()) {
            String grp = p.presence() == Presence.MATCH
                    ? "В бою · " + p.where().replace("Матч 2 · ", "матч 2, ")
                    : p.presence() == Presence.LOBBY ? "В лобби" : "Не в сети";
            if (!grp.equals(last)) {
                if (y + 12 + ROW_H > in.bottom()) break;
                CommunityMockDraw.group(g, font, in.x(), y, in.w(), grp, -1);
                y += 12;
                last = grp;
            }
            if (y + ROW_H > in.bottom()) break;
            CommunityMockDraw.row(g, font, Rect.of(in.x(), y, in.w(), ROW_H), p, false, false);
            y += ROW_H;
        }

        // объявление + задание + лента
        Rect l = tile(g, font, left, "Объявление");
        int ly = l.y() + 12;
        ly += CommunityMockDraw.caption(
                        g,
                        font,
                        empty
                                ? "Пока пусто"
                                : "«Сегодня в 20:00 вызов Дубраве. Сбор в лобби в 19:50, все в Discord.» — Ворон",
                        l.x(),
                        ly,
                        l.w(),
                        PWPTheme.Text.MUTED,
                        3)
                + 4;
        if (variant != Variant.C) {
            g.drawString(font, "Задание недели: 3 победы вместе", l.x(), ly, PWPTheme.Text.BODY, false);
            CommunityMockDraw.bar(g, Rect.of(l.x(), ly + 11, l.w(), 5), 2 / 3F, Colors.ACCENT);
            g.drawString(font, "2/3", l.right() - font.width("2/3"), ly, PWPTheme.Text.ACCENT, false);
            ly += 22;
        }
        if (ly + 12 < l.bottom()) {
            CommunityMockDraw.group(g, font, l.x(), ly, l.w(), "Лента", -1);
            ly += 12;
            for (String f : CommunityMockData.feed()) {
                if (ly + 10 > l.bottom()) break;
                ly += CommunityMockDraw.caption(g, font, "· " + f, l.x(), ly, l.w(), PWPTheme.Text.CAPTION, 2) + 1;
            }
        }
    }

    /** Лесенка «награды по уровням» (вариант C): 10 ступеней, открытые ярко, следующая — акцентом. */
    private void renderLadder(GuiGraphics g, Font font, Clan c, Rect r, int next, int matches) {
        int n = ClanLevels.MAX_LEVEL;
        int cw = (r.w() - (n - 1) * 2) / n;
        for (int lvl = 1; lvl <= n; lvl++) {
            Rect cell = Rect.of(r.x() + (lvl - 1) * (cw + 2), r.y(), cw, r.h());
            boolean open = lvl <= c.level();
            boolean isNext = lvl == next;
            int bg = open ? Colors.SURFACE_LIGHT : Colors.SURFACE_DIM;
            int border = isNext ? Colors.ACCENT : lvl == c.level() ? Colors.ACCENT_DIM : 0;
            UIDraw.box(g, cell.x(), cell.y(), cell.w(), cell.h(), 2, bg, border);
            int col = open ? PWPTheme.Text.HEADING : isNext ? PWPTheme.Text.ACCENT : PWPTheme.Text.CAPTION;
            g.drawString(font, String.valueOf(lvl), cell.x() + 3, cell.y() + 3, col, false);
            if (open) UIDraw.icon(g, UIIcon.CHECK, cell.right() - 11, cell.y() + 2, 9, Colors.SUCCESS_LIGHT);
            CommunityMockDraw.caption(
                    g,
                    font,
                    perkNames(lvl),
                    cell.x() + 3,
                    cell.y() + 14,
                    cell.w() - 5,
                    open ? PWPTheme.Text.MUTED : isNext ? PWPTheme.Text.BODY : PWPTheme.Text.CAPTION,
                    3);
            if (isNext)
                g.drawString(
                        font,
                        "~" + matches,
                        cell.right() - 3 - font.width("~" + matches),
                        cell.y() + 3,
                        PWPTheme.Text.ACCENT,
                        false);
        }
    }

    private static String perkNames(int level) {
        List<String> out = new ArrayList<>();
        for (ClanPerks.Perk p : ClanPerks.at(level)) {
            out.add(
                    switch (p) {
                        case TAG -> "тег, герб";
                        case CARD_FRAME -> "рамка карточки";
                        case COLORS_5 -> "5 цветов";
                        case PATCH -> "нашивка-герб";
                        case TAG_FRAMES_1 -> "рамки тега";
                        case GRADIENT -> "градиент";
                        case COLORS_9 -> "9 цветов";
                        case CLAN_FINISH -> "отделка клана";
                        case PULSE -> "пульс";
                        case SHIMMER -> "перелив";
                        case TAG_FRAMES_2 -> "ещё рамки";
                        case ALL_SYMBOLS -> "все символы";
                        case GOLD -> "золото";
                    });
        }
        return String.join(", ", out);
    }

    // ---------------------------------------------------------------- меню из правила

    private static List<SocialMenu.Entry> menu(Person p) {
        SocialMenu.Viewer me = new SocialMenu.Viewer(true, true, false, Role.LEADER, false, true);
        boolean inMyParty =
                CommunityMockData.party().stream().anyMatch(x -> x.nick().equals(p.nick()));
        Role role = p.clan() == CommunityMockData.MY_CLAN ? p.role() : null;
        SocialMenu.Target t = new SocialMenu.Target(
                "PIGEO".equals(p.nick()),
                p.presence(),
                false,
                true,
                p.friend(),
                false,
                inMyParty,
                false,
                role == null && p.clan() == CommunityMockData.MY_CLAN ? Role.MEMBER : role,
                p.clan() != null && p.clan() != CommunityMockData.MY_CLAN,
                false,
                false,
                false,
                false,
                false);
        return SocialMenu.menuFor(me, t, ClanPermissions.Capacity.UNLIMITED);
    }

    private static SocialMenu.Item primaryOf(Person p) {
        return SocialMenu.primary(menu(p), p.friend() ? SocialMenu.Section.FRIENDS : SocialMenu.Section.LOBBY);
    }

    private static String itemName(SocialMenu.Entry e) {
        String base =
                switch (e.item()) {
                    case MESSAGE -> "Написать";
                    case PROFILE -> "Профиль";
                    case JOIN_GAME -> "К нему в матч";
                    case PARTY_INVITE -> "Позвать в пати";
                    case PARTY_REQUEST -> "Попроситься в пати";
                    case PARTY_PROMOTE -> "Сделать лидером пати";
                    case PARTY_KICK -> "Убрать из пати";
                    case FRIEND_ADD -> "В друзья";
                    case FRIEND_REMOVE -> "Убрать из друзей";
                    case CLAN_INVITE -> "Позвать в клан";
                    case CLAN_ACTION -> switch (e.clan().action()) {
                        case PROMOTE -> "Повысить";
                        case DEMOTE -> "Понизить";
                        case MUTE -> "Заглушить в чате клана";
                        case UNMUTE -> "Снять мут";
                        case KICK -> "Исключить из клана";
                        case TRANSFER -> "Передать главу";
                        default -> e.clan().action().name();
                    };
                    case REPORT -> "Пожаловаться";
                    case BLOCK -> "Блок";
                    case UNBLOCK -> "Снять блок";
                };
        if (e.enabled() || e.reason() == null) return base;
        String why =
                switch (e.reason()) {
                    case "dm_friends" -> "только друзьям";
                    case "in_match" -> "он в бою";
                    case "offline" -> "не в сети";
                    default -> e.reason();
                };
        return base + " — " + why;
    }

    private static UIIcon itemIcon(SocialMenu.Item i) {
        return switch (i) {
            case MESSAGE -> UIIcon.CHAT;
            case PROFILE -> UIIcon.PROFILE;
            case JOIN_GAME, PARTY_INVITE, PARTY_REQUEST -> UIIcon.PLAY;
            case FRIEND_ADD, FRIEND_REMOVE -> UIIcon.STAR;
            case CLAN_INVITE, CLAN_ACTION -> UIIcon.SHIELD;
            default -> null;
        };
    }

    // ---------------------------------------------------------------- ввод

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (layer.mouseClicked(mx, my, button)) return true;
        for (Object[] r : clickRows) {
            if (((Rect) r[0]).contains(mx, my)) {
                selected = (int) r[1];
                rebuildWidgets();
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        layer.mouseReleased(mx, my, button);
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
