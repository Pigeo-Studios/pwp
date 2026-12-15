package com.pwp.coreclient.gui.devtest.mock;

import com.pwp.api.chat.ChatChannel;
import com.pwp.api.chat.ChatRelation;
import com.pwp.api.social.TagStyle;
import com.pwp.coreclient.chat.ChatNet;
import com.pwp.coreclient.chat.ClientChat;
import com.pwp.coreclient.gui.devtest.CoreUiFixtures;
import com.pwp.coreclient.gui.devtest.UiGallery;
import com.pwp.coreclient.gui.screens.PWPLobbyScreen;
import com.pwp.coreclient.gui.screens.tabs.LobbyTab;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UIPlayerRow;
import com.pwp.coreclient.ui.UIStatus;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Макеты «Чат и кто здесь» в меню лобби ({@code docs/ui-mocks/lobby-chat.md}, аудит {@code docs/LOBBY_AUDIT.md}
 * P1 №13–14): меню лобби само открывается и закрывает чат — болтать нельзя. Три варианта на фикстурах:
 *
 * <ul>
 *   <li>A — колонка справа «Кто здесь» + «Чат лобби» (как средняя колонка деплоя Squad);
 *   <li>B — полоса чата снизу во всю ширину разделов, справа в ней — сводка «кто здесь»;
 *   <li>C — меню как сейчас + язычок «Чат» у правого края; открытая панель выезжает поверх.
 * </ul>
 *
 * Галерея: {@code core.mock.lobby_chat.<a|b|c>[.vote|.open]}. Сети нет. После выбора варианта класс удаляется.
 */
@OnlyIn(Dist.CLIENT)
public final class LobbyChatMock implements PWPLobbyScreen.SidePanel {
    public enum Variant {
        A,
        B,
        C
    }

    private static final int LINE_H = 10;
    private static final int INPUT_H = 14;

    private final Variant variant;
    private boolean open;
    private Rect panel = Rect.of(0, 0, 0, 0);
    private Rect handle = Rect.of(0, 0, 0, 0);

    private LobbyChatMock(Variant variant, boolean open) {
        this.variant = variant;
        this.open = open;
    }

    public static void register() {
        for (Variant v : Variant.values()) {
            String id = "core.mock.lobby_chat." + v.name().toLowerCase(java.util.Locale.ROOT);
            UiGallery.register(id, () -> CoreUiFixtures.lobbyMock(false, LobbyTab.IGRA, new LobbyChatMock(v, false)));
            UiGallery.register(
                    id + ".vote",
                    () -> CoreUiFixtures.lobbyMock(true, LobbyTab.GOLOSOVANIE, new LobbyChatMock(v, false)));
        }
        UiGallery.register(
                "core.mock.lobby_chat.c.open",
                () -> CoreUiFixtures.lobbyMock(false, LobbyTab.IGRA, new LobbyChatMock(Variant.C, true)));
    }

    // ================================================================ фикстуры

    private record Person(String nick, String tag, int tagRgb, String where, boolean hot, UIStatus.Kind status) {}

    private static List<Person> party() {
        if (UiGallery.emptyData()) return List.of();
        return List.of(
                new Person("AnquineNFT", "PWP", 0xEBCB35, "голосует", true, UIStatus.Kind.ONLINE),
                new Person(
                        UiGallery.longStrings() ? "Very_Long_Nick_16" : "Bravo_SL",
                        "PWP",
                        0xEBCB35,
                        "стрельбище",
                        false,
                        UIStatus.Kind.ONLINE));
    }

    private static List<Person> friends() {
        if (UiGallery.emptyData()) return List.of();
        return List.of(
                new Person("Charlie", "", 0, "танкодром", false, UIStatus.Kind.ONLINE),
                new Person("Delta_Medic", "RUS", 0x6FB3E0, "голосует", true, UIStatus.Kind.ONLINE));
    }

    private static List<Person> others() {
        if (UiGallery.emptyData()) return List.of();
        List<Person> out = new ArrayList<>();
        String[] nicks = {"Echo", "Foxtrot_77", "Golf", "Hotel", "India_Sniper", "Juliet", "Kilo", "Lima"};
        for (int i = 0; i < nicks.length; i++) {
            out.add(new Person(
                    nicks[i],
                    i % 3 == 0 ? "KRK" : "",
                    0xD9694A,
                    i % 2 == 0 ? "голосует" : "",
                    i % 2 == 0,
                    UIStatus.Kind.ONLINE));
        }
        return out;
    }

    private static int lobbyCount() {
        return UiGallery.emptyData() ? 1 : 24;
    }

    private static List<ChatNet.Line> lines() {
        List<ChatNet.Line> out = new ArrayList<>();
        if (UiGallery.emptyData()) return out;
        String clan = TagStyle.DEFAULT.encode();
        out.add(line(ChatChannel.ALL, "Echo", "кто за Такмачку? там RAAS норм", "", "", ""));
        out.add(line(ChatChannel.ALL, "Bravo_SL", "я соберу отряд пехоты, нужен медик", "PWP", clan, "p:shield"));
        out.add(line(ChatChannel.ALL, "Delta_Medic", "+ медик", "RUS", clan, "p:medic_1"));
        out.add(line(
                ChatChannel.ALL,
                UiGallery.longStrings() ? "Very_Long_Nick_16" : "Foxtrot_77",
                UiGallery.longStrings()
                        ? "Очень длинная строка, чтобы проверить перенос по словам в узкой колонке чата лобби и что ник не режется"
                        : "го на стрельбище пока ждём, трасса на время",
                "",
                "",
                ""));
        out.add(line(ChatChannel.CLAN, "Charlie", "кланом в один отряд?", "PWP", clan, ""));
        out.add(line(ChatChannel.ALL, "AnquineNFT", "Такмачка, голосую", "PWP", clan, "p:star"));
        return out;
    }

    private static ChatNet.Line line(ChatChannel ch, String nick, String text, String tag, String style, String av) {
        String uuid = "00000000-0000-0000-0000-00000000000" + Math.abs(nick.hashCode() % 10);
        return new ChatNet.Line(ch.ordinal(), uuid, nick, text, tag, style, ChatRelation.NONE.ordinal(), av, 0);
    }

    // ================================================================ разметка

    @Override
    public Rect layout(Rect content, int screenW, int screenH) {
        switch (variant) {
            case A -> {
                int w = Math.max(150, Math.min(content.w() * 34 / 100, 230));
                panel = content.rightStrip(w);
                return content.withWidth(content.w() - w - Spacing.MD);
            }
            case B -> {
                int h = 5 * LINE_H + INPUT_H + 2 * Spacing.XS + 2;
                panel = content.bottomStrip(h);
                return content.withHeight(content.h() - h - Spacing.SM);
            }
            default -> {
                int w = Math.max(170, Math.min(content.w() * 42 / 100, 260));
                panel = Rect.of(content.right() - w, content.y(), w, content.h());
                int hw = 14, hh = 58;
                handle = Rect.of(screenW - hw, content.y() + content.h() / 2 - hh / 2, hw, hh);
                return content;
            }
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (variant != Variant.C) return false;
        if (handle.contains((int) mx, (int) my) || (open && !panel.contains((int) mx, (int) my))) {
            open = !open;
            return true;
        }
        return false;
    }

    // ================================================================ рисование

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        Font font = Minecraft.getInstance().font;
        switch (variant) {
            case A -> renderColumn(g, font);
            case B -> renderStrip(g, font);
            default -> renderDrawer(g, font, mx, my);
        }
    }

    /** A: «Кто здесь» сверху (пати и друзья первыми), «Чат лобби» снизу до низа колонки. */
    private void renderColumn(GuiGraphics g, Font font) {
        UIDraw.rect(g, panel, Colors.SURFACE);
        Rect in = panel.inset(Spacing.SM, Spacing.XS);
        int y = in.y();
        UIDraw.sectionTitle(
                g,
                font,
                Rect.of(in.x(), y, in.w(), font.lineHeight + 2),
                Component.literal("Кто здесь  " + lobbyCount()),
                PWPTheme.Text.HEADING,
                1F);
        y += font.lineHeight + Spacing.XS + 2;
        int peopleBottom = in.y() + in.h() * 45 / 100;
        y = people(g, font, in.x(), y, in.w(), peopleBottom, true);
        int chatTop = peopleBottom + Spacing.XS;
        UIDraw.hline(g, in.x(), in.right(), chatTop - 2, Colors.BORDER);
        UIDraw.text(g, font, Component.literal("Чат лобби"), in.x(), chatTop + 1, PWPTheme.Text.HEADING, false);
        Rect chat = Rect.of(in.x(), chatTop + font.lineHeight + 4, in.w(), in.bottom() - chatTop - font.lineHeight - 4);
        chatBox(g, font, chat);
    }

    /** B: полоса — чат слева (70 %), сводка «кто здесь» справа. */
    private void renderStrip(GuiGraphics g, Font font) {
        UIDraw.rect(g, panel, Colors.SURFACE);
        Rect in = panel.inset(Spacing.SM, Spacing.XS);
        int peopleW = Math.max(110, in.w() * 30 / 100);
        Rect chat = in.withWidth(in.w() - peopleW - Spacing.MD);
        chatBox(g, font, chat);
        int px = chat.right() + Spacing.MD;
        UIDraw.rect(g, Rect.of(px - Spacing.MD / 2, in.y(), 1, in.h()), Colors.BORDER);
        UIDraw.text(
                g, font, Component.literal("В лобби " + lobbyCount()), px, in.y() + 1, PWPTheme.Text.HEADING, false);
        int y = in.y() + font.lineHeight + 4;
        y = people(g, font, px, y, in.right() - px, in.bottom(), false);
    }

    /** C: язычок у правого края; открытая панель — поверх разделов, с затемнением остального. */
    private void renderDrawer(GuiGraphics g, Font font, int mx, int my) {
        boolean hover = handle.contains(mx, my);
        UIDraw.rect(g, handle, hover ? Colors.SURFACE_LIGHT : Colors.SURFACE);
        UIDraw.rect(g, Rect.of(handle.x(), handle.y(), 2, handle.h()), Colors.ACCENT);
        UIDraw.icon(g, UIIcon.CHAT, handle.x() + 3, handle.y() + 4, 9, PWPTheme.Text.BODY);
        // счётчик новых строк — как у «Сообщества» (UIStatus.badge)
        if (!open && !UiGallery.emptyData()) {
            String n = "3";
            int bx = handle.x() + (handle.w() - font.width(n)) / 2;
            UIDraw.box(g, handle.x() + 2, handle.y() + 16, handle.w() - 3, 11, 2, Colors.ACCENT, 0);
            g.drawString(font, n, bx + 1, handle.y() + 18, 0xFF15130F, false);
        }
        // «Т» — подсказка клавиши чата (в живом экране — KeyNames.of(keyChat))
        g.drawString(
                font,
                "T",
                handle.x() + (handle.w() - font.width("T")) / 2 + 1,
                handle.bottom() - 11,
                PWPTheme.Text.MUTED,
                false);
        if (!open) return;
        UIDraw.rect(g, panel.outset(Spacing.XS), PWPTheme.Colors.BACKGROUND_DIM);
        UIDraw.rect(g, panel, 0xF02B2925);
        UIDraw.rect(g, Rect.of(panel.x(), panel.y(), 2, panel.h()), Colors.ACCENT);
        Rect in = panel.inset(Spacing.SM, Spacing.XS);
        // «Чат | Люди 24» — переключатель (в живом — UISegmented)
        int segH = 14;
        int half = in.w() / 2;
        UIDraw.box(g, in.x(), in.y(), half, segH, 2, Colors.SURFACE_LIGHT, Colors.ACCENT_DIM);
        UIDraw.box(g, in.x() + half, in.y(), in.w() - half, segH, 2, Colors.SURFACE_DIM, 0);
        centered(g, font, "Чат", in.x(), half, in.y() + 3, PWPTheme.Text.HEADING);
        centered(g, font, "Люди " + lobbyCount(), in.x() + half, in.w() - half, in.y() + 3, PWPTheme.Text.MUTED);
        int top = in.y() + segH + Spacing.XS;
        // пати — всегда видна над чатом одной строкой
        List<Person> p = party();
        if (!p.isEmpty()) {
            StringBuilder sb = new StringBuilder("Пати: ");
            for (int i = 0; i < p.size(); i++)
                sb.append(i > 0 ? ", " : "").append(p.get(i).nick());
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, Component.literal(sb.toString()), in.w()),
                    in.x(),
                    top,
                    PWPTheme.Text.ACCENT,
                    false);
            top += font.lineHeight + Spacing.XS;
        }
        chatBox(g, font, Rect.of(in.x(), top, in.w(), in.bottom() - top));
    }

    // ================================================================ части

    /** Список людей: пати, друзья, остальные — группами; не влезло — «ещё N». Возвращает низ. */
    private int people(GuiGraphics g, Font font, int x, int y, int w, int bottom, boolean groups) {
        int rowH = groups ? UIPlayerRow.HEIGHT - 2 : UIPlayerRow.HEIGHT - 3;
        Object[][] sets = {{"Пати", party()}, {"Друзья", friends()}, {"В лобби", others()}};
        int shown = 0;
        int total = party().size() + friends().size() + others().size();
        if (total == 0) {
            UIDraw.text(g, font, Component.literal("Пока вы один — позовите друзей"), x, y, PWPTheme.Text.MUTED, false);
            return y + font.lineHeight;
        }
        for (Object[] set : sets) {
            @SuppressWarnings("unchecked")
            List<Person> list = (List<Person>) set[1];
            if (list.isEmpty()) continue;
            if (groups) {
                if (y + font.lineHeight + rowH > bottom) break;
                UIPlayerRow.group(g, font, x, y, w, Component.literal((String) set[0]), list.size());
                y += font.lineHeight + 1;
            }
            for (Person p : list) {
                if (y + rowH > bottom - (groups ? 0 : font.lineHeight)) {
                    int rest = total - shown;
                    UIDraw.text(g, font, Component.literal("ещё " + rest + "…"), x + 4, y, PWPTheme.Text.MUTED, false);
                    return y + font.lineHeight;
                }
                UIPlayerRow.draw(
                        g,
                        font,
                        Rect.of(x, y, w, rowH),
                        new UIPlayerRow.Data(
                                p.status(),
                                p.tag().isEmpty() ? null : p.tag(),
                                p.tagRgb(),
                                p.nick(),
                                null,
                                p.where().isEmpty() ? null : Component.literal(p.where()),
                                p.hot()),
                        false,
                        false);
                y += rowH;
                shown++;
            }
        }
        return y;
    }

    /** Строки чата снизу вверх (как ванильный чат) + строка ввода с плашкой канала. */
    private void chatBox(GuiGraphics g, Font font, Rect r) {
        Rect input = r.bottomStrip(INPUT_H);
        Rect log = r.withHeight(r.h() - INPUT_H - Spacing.XS);
        List<FormattedCharSequence> rows = new ArrayList<>();
        for (ChatNet.Line l : lines())
            rows.addAll(font.split(ClientChat.format(l, l.text().contains("@")), log.w()));
        int maxRows = Math.max(0, log.h() / LINE_H);
        int from = Math.max(0, rows.size() - maxRows);
        int y = log.bottom() - (rows.size() - from) * LINE_H;
        if (rows.isEmpty()) {
            UIDraw.text(
                    g,
                    font,
                    Component.literal("Здесь пишут все в лобби. Tab — канал"),
                    log.x(),
                    log.bottom() - LINE_H,
                    PWPTheme.Text.MUTED,
                    false);
        }
        for (int i = from; i < rows.size(); i++) {
            g.drawString(font, rows.get(i), log.x(), y, PWPTheme.Text.BODY, true);
            y += LINE_H;
        }
        // строка ввода: плашка канала + подсказка
        UIDraw.box(g, input.x(), input.y(), input.w(), input.h(), 2, 0xB0000000, Colors.BORDER);
        Component plate = ClientChat.label(ChatChannel.ALL);
        int pw = font.width(plate) + 6;
        UIDraw.box(g, input.x() + 2, input.y() + 2, pw, input.h() - 4, 1, Colors.SURFACE_LIGHT, 0);
        g.drawString(font, plate, input.x() + 5, input.y() + 3, PWPTheme.Text.HEADING, false);
        g.drawString(font, "Написать… (Enter)", input.x() + pw + 6, input.y() + 3, PWPTheme.Text.MUTED, false);
    }

    private static void centered(GuiGraphics g, Font font, String s, int x, int w, int y, int color) {
        g.drawString(font, s, x + (w - font.width(s)) / 2, y, color, false);
    }
}
