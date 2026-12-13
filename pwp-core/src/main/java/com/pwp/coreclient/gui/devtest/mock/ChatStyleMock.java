package com.pwp.coreclient.gui.devtest.mock;

import com.pwp.api.chat.ChatChannel;
import com.pwp.api.social.Avatar;
import com.pwp.coreclient.chat.AvatarIcon;
import com.pwp.coreclient.chat.ClientChat;
import com.pwp.coreclient.gui.devtest.UiGallery;
import com.pwp.coreclient.gui.screens.PWPRotatingBackground;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.TeamColors;
import com.pwp.coreclient.ui.UIDraw;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Макеты «красивый чат» ({@code docs/ui-mocks/chat-style.md}): HUD-чат и строка ввода в бою, три варианта на
 * фикстурах поверх картинки «мира». Галерея: {@code core.mock.chat.<a|b|c>} (чат закрыт) и {@code .open} (T нажата).
 * Сети нет. После выбора варианта класс удаляется.
 *
 * <ul>
 *   <li>A — «как Squad»: ни одной подложки, текст с тенью, канал — цветом тега; старые строки тускнеют;
 *   <li>B — «лента»: одна мягкая панель на весь чат, у строки — полоса цвета канала вместо «[КАНАЛ]»;
 *   <li>C — «вкладки»: открытый чат — панель с вкладками каналов и счётчиком непрочитанного.
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
public final class ChatStyleMock extends Screen {
    public enum Variant {
        A,
        B,
        C
    }

    private static final int LINE_H = 10;

    private final Variant variant;
    private final boolean open;

    private ChatStyleMock(Variant variant, boolean open) {
        super(Component.literal("Чат"));
        this.variant = variant;
        this.open = open;
    }

    public static void register() {
        for (Variant v : Variant.values()) {
            String id = "core.mock.chat." + v.name().toLowerCase(java.util.Locale.ROOT);
            UiGallery.register(id, () -> new ChatStyleMock(v, false));
            UiGallery.register(id + ".open", () -> new ChatStyleMock(v, true));
        }
    }

    // ================================================================ фикстуры

    private record Msg(
            ChatChannel ch, String nick, String tag, int nickColor, String avatar, String text, boolean mention) {}

    private static List<Msg> msgs() {
        List<Msg> out = new ArrayList<>();
        if (UiGallery.emptyData()) return out;
        boolean longs = UiGallery.longStrings();
        out.add(new Msg(ChatChannel.ALL, "Echo", "", PWPTheme.Text.BODY, "", "gg, хорошая была оборона", false));
        out.add(new Msg(
                ChatChannel.TEAM, "Charlie", "", TeamColors.friendly(), "r:lat", "танк на B, нужен HAT", false));
        out.add(new Msg(
                ChatChannel.SQUAD,
                "Bravo_SL",
                "PWP",
                TeamColors.squad(),
                "p:shield",
                "ставлю ралли за домом у моста",
                false));
        out.add(new Msg(
                ChatChannel.SQUAD,
                longs ? "Very_Long_Nick_16" : "Delta_Medic",
                "RUS",
                TeamColors.squad(),
                "p:medic_1",
                longs
                        ? "Очень длинная строка чата, чтобы проверить перенос по словам и то, что аватарка, полоса канала и тег не наезжают на текст"
                        : "@AnquineNFT держись, бегу с бинтом",
                true));
        out.add(new Msg(
                ChatChannel.CLAN, "Foxtrot", "PWP", PWPTheme.Text.BODY, "", "после боя — тренировка в 20:00", false));
        return out;
    }

    /** Системная строка сервера (ванильная) — как она выглядит рядом с чатом людей. */
    private static Component system() {
        return Component.literal("Следующий бой: Такмачка · RAAS").withStyle(s -> s.withColor(0x9A968C));
    }

    // ================================================================ рисование

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        PWPRotatingBackground.renderImage(g, 0, 0, width, height);
        fakeHud(g);
        switch (variant) {
            case A -> renderA(g);
            case B -> renderB(g);
            default -> renderC(g);
        }
    }

    /** Стек HP/БК слева снизу — чтобы видеть, что чат над ним (HudZones.chatBottom). */
    private void fakeHud(GuiGraphics g) {
        int y = height - 28;
        UIDraw.box(g, 4, y, 90, 10, 2, 0x99000000, 0);
        UIDraw.box(g, 6, y + 2, 64, 6, 1, PWPTheme.Colors.SUCCESS, 0);
        UIDraw.box(g, 4, y + 13, 90, 10, 2, 0x99000000, 0);
        g.drawString(font, "30 / 120", 8, y + 14, PWPTheme.Text.BODY, true);
    }

    private int chatW() {
        return Math.min(280, width * 45 / 100);
    }

    private int bottom() {
        return open ? height - 18 : height - 34;
    }

    // ---------------------------------------------------------------- A: как Squad

    private void renderA(GuiGraphics g) {
        int w = chatW();
        List<FormattedCharSequence> rows = new ArrayList<>();
        List<Float> alpha = new ArrayList<>();
        List<Msg> list = msgs();
        for (int i = 0; i < list.size(); i++) {
            Msg m = list.get(i);
            // закрытый чат: старые строки тускнеют, как перед исчезновением
            float a = open ? 1F : Math.min(1F, 0.45F + 0.15F * (i + 5 - list.size()));
            for (FormattedCharSequence r : font.split(lineWithPlate(m), w)) {
                rows.add(r);
                alpha.add(a);
            }
        }
        for (FormattedCharSequence r : font.split(system(), w)) {
            rows.add(r);
            alpha.add(1F);
        }
        int y = bottom() - rows.size() * LINE_H;
        if (open) {
            // мягкий градиент слева направо — тексту есть на чём читаться на снегу, но коробки нет
            for (int x = 0; x < w + 24; x += 4) {
                int al = Math.max(0, 0x70 - x * 0x70 / (w + 24));
                g.fill(x, y - 4, x + 4, bottom() + 2, al << 24);
            }
        }
        for (int i = 0; i < rows.size(); i++) {
            int col = UIDraw.fade(0xFFFFFFFF, alpha.get(i));
            g.drawString(font, rows.get(i), 6, y, col, true);
            y += LINE_H;
        }
        if (open) inputLine(g, 4, height - 15, w, false);
    }

    // ---------------------------------------------------------------- B: лента с полосой канала

    private void renderB(GuiGraphics g) {
        int w = chatW();
        List<Object[]> rows = new ArrayList<>(); // {row, color, mention, first}
        for (Msg m : msgs()) {
            boolean first = true;
            for (FormattedCharSequence r : font.split(lineNoPlate(m), w - 10)) {
                rows.add(new Object[] {r, ClientChat.color(m.ch()), m.mention(), first});
                first = false;
            }
        }
        for (FormattedCharSequence r : font.split(system(), w - 10)) rows.add(new Object[] {r, 0, false, true});
        int top = bottom() - rows.size() * LINE_H - 4;
        int panelA = open ? 0xB0 : 0x60;
        UIDraw.box(g, 4, top, w + 4, bottom() - top + 2, 3, panelA << 24 | 0x15130F, 0);
        int y = top + 3;
        for (Object[] r : rows) {
            int color = (int) r[1];
            if ((boolean) r[2]) g.fill(5, y - 1, w + 7, y + LINE_H - 1, Colors.withAlpha(Colors.ACCENT, 0x30));
            if (color != 0) g.fill(6, y - 1, 8, y + LINE_H - 1, color);
            g.drawString(font, (FormattedCharSequence) r[0], 12, y, 0xFFFFFFFF, true);
            y += LINE_H;
        }
        if (open) {
            inputLine(g, 4, height - 15, w + 4, true);
            // легенда каналов над панелью — подсказка, что полоса значит
            int lx = 6;
            int ly = top - 10;
            for (ChatChannel ch :
                    new ChatChannel[] {ChatChannel.ALL, ChatChannel.TEAM, ChatChannel.SQUAD, ChatChannel.CLAN}) {
                g.fill(lx, ly + 2, lx + 2, ly + 8, ClientChat.color(ch));
                Component l = ClientChat.label(ch);
                g.drawString(font, l, lx + 5, ly + 1, PWPTheme.Text.MUTED, true);
                lx += font.width(l) + 14;
            }
        }
    }

    // ---------------------------------------------------------------- C: вкладки каналов

    private void renderC(GuiGraphics g) {
        int w = chatW();
        if (!open) {
            // закрытый: последние 4 строки без подложки, как A, но канал — полосой
            List<Msg> list = msgs();
            int from = Math.max(0, list.size() - 4);
            int y = bottom() - (list.size() - from) * LINE_H;
            for (int i = from; i < list.size(); i++) {
                Msg m = list.get(i);
                g.fill(4, y - 1, 6, y + LINE_H - 1, ClientChat.color(m.ch()));
                g.drawString(font, UIDraw.ellipsize(font, lineNoPlate(m), w), 10, y, 0xFFFFFFFF, true);
                y += LINE_H;
            }
            // «есть непрочитанное в отряде» — точка у края
            return;
        }
        int panelH = 7 * LINE_H + 22;
        int top = height - 18 - panelH;
        UIDraw.box(g, 4, top, w + 4, panelH, 3, 0xC015130F, Colors.BORDER);
        // вкладки
        String[] tabs = {"Все", "Команда", "Отряд", "Клан"};
        ChatChannel[] chs = {ChatChannel.ALL, ChatChannel.TEAM, ChatChannel.SQUAD, ChatChannel.CLAN};
        int[] unread = {0, 1, 2, 1};
        int tx = 8;
        int sel = 0;
        for (int i = 0; i < tabs.length; i++) {
            int tw = font.width(tabs[i]) + (unread[i] > 0 ? 14 : 8);
            boolean on = i == sel;
            if (on) {
                g.fill(tx - 2, top + 2, tx + tw - 2, top + 14, Colors.SURFACE_LIGHT);
                g.fill(tx - 2, top + 13, tx + tw - 2, top + 14, ClientChat.color(chs[i]) | 0xFF000000);
            }
            g.drawString(font, tabs[i], tx + 1, top + 4, on ? PWPTheme.Text.HEADING : PWPTheme.Text.MUTED, false);
            if (unread[i] > 0) {
                int bx = tx + font.width(tabs[i]) + 3;
                UIDraw.box(g, bx, top + 4, 8, 8, 2, Colors.ACCENT, 0);
                g.drawString(font, String.valueOf(unread[i]), bx + 2, top + 4, 0xFF15130F, false);
            }
            tx += tw + 4;
        }
        UIDraw.hline(g, 6, w + 6, top + 15, Colors.BORDER);
        // строки «Все»: полоса канала + текст
        List<FormattedCharSequence> rows = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        for (Msg m : msgs()) {
            for (FormattedCharSequence r : font.split(lineNoPlate(m), w - 8)) {
                rows.add(r);
                colors.add(ClientChat.color(m.ch()));
            }
        }
        int max = (panelH - 22) / LINE_H;
        int from = Math.max(0, rows.size() - max);
        int y = top + panelH - 4 - (rows.size() - from) * LINE_H;
        for (int i = from; i < rows.size(); i++) {
            g.fill(7, y - 1, 9, y + LINE_H - 1, colors.get(i));
            g.drawString(font, rows.get(i), 12, y, 0xFFFFFFFF, true);
            y += LINE_H;
        }
        inputLine(g, 4, height - 15, w + 4, true);
    }

    // ================================================================ части

    /** Строка как сейчас в игре ({@code ClientChat.format}): «[КАНАЛ] ник: текст». */
    private static Component lineWithPlate(Msg m) {
        MutableComponent out = Component.empty();
        if (m.mention()) out.append(Component.literal("▌").withStyle(s -> s.withColor(rgb(Colors.ACCENT))));
        out.append(AvatarIcon.of(Avatar.parse(m.avatar()), m.nickColor())).append(" ");
        out.append(Component.literal("[")
                .append(ClientChat.label(m.ch()))
                .append("] ")
                .withStyle(s -> s.withColor(rgb(ClientChat.color(m.ch())))));
        return tail(out, m);
    }

    /** Строка без «[КАНАЛ]» — канал показывает полоса. */
    private static Component lineNoPlate(Msg m) {
        MutableComponent out = Component.empty();
        out.append(AvatarIcon.of(Avatar.parse(m.avatar()), m.nickColor())).append(" ");
        return tail(out, m);
    }

    private static Component tail(MutableComponent out, Msg m) {
        if (!m.tag().isEmpty()) {
            out.append(Component.literal("[" + m.tag() + "] ").withStyle(s -> s.withColor(0xEBCB35)));
        }
        out.append(Component.literal(m.nick()).withStyle(s -> s.withColor(rgb(m.nickColor()))));
        out.append(Component.literal(": ").withStyle(s -> s.withColor(rgb(PWPTheme.Text.MUTED))));
        int tc = m.mention() ? Colors.ACCENT : PWPTheme.Text.BODY;
        out.append(Component.literal(m.text()).withStyle(s -> s.withColor(rgb(tc))));
        return out;
    }

    /** Строка ввода: короткая (ширина чата, а не весь экран), плашка канала, курсор. */
    private void inputLine(GuiGraphics g, int x, int y, int w, boolean panel) {
        ChatChannel ch = ChatChannel.SQUAD;
        int color = ClientChat.color(ch);
        UIDraw.box(g, x, y, w, 13, 2, panel ? 0xD015130F : 0x99000000, 0);
        g.fill(x, y + 12, x + w, y + 13, color | 0xFF000000);
        Component plate = ClientChat.label(ch);
        int pw = font.width(plate) + 8;
        g.fill(x + 1, y + 1, x + pw, y + 12, Colors.withAlpha(color, 0x55));
        g.drawString(font, plate, x + 5, y + 3, PWPTheme.Text.HEADING, false);
        String typed = "иду к тебе, прикрой";
        g.drawString(font, typed, x + pw + 5, y + 3, PWPTheme.Text.BODY, false);
        g.fill(x + pw + 6 + font.width(typed), y + 2, x + pw + 7 + font.width(typed), y + 11, PWPTheme.Text.BODY);
        Component hint = Component.literal("Tab — канал");
        g.drawString(font, hint, x + w - font.width(hint) - 4, y + 3, PWPTheme.Text.MUTED, false);
    }

    private static int rgb(int argb) {
        return argb & 0xFFFFFF;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
