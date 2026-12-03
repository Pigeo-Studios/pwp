package com.pigeostudios.pwp.warfare.client.gui.map;

import com.pigeostudios.pwp.warfare.client.gui.deploy.TeamRoster;
import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIType;
import com.pwp.coreclient.ui.layout.Align;
import com.pwp.coreclient.ui.layout.MapScreenLayout;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Обвязка тактической карты по Squad (UI-25): строка «позиция · курсор · тикеты · время · значки» над картой, кнопка и
 * список «Поддержка» командира, подсказка прицела. Геометрия — {@link MapScreenLayout} (pwp-logic, с тестами); здесь
 * только рисование в выданных прямоугольниках — общее для карты M, быстрой карты и фикстур галереи.
 *
 * <p>Плашки — плоская тёмная заливка без рамки, активное — жёлтая черта снизу (Squad: значок чата). Текст на плашках
 * без тени (свод: тень — только на мире).
 *
 * <p>Флаг {@link #V2}: новый вид карты M и быстрой карты включён по умолчанию (решение 03.12 после живой проверки),
 * откат — {@code -Dpwp.ui.map2=false}; галерея {@code /pwpui} рисует новый вид всегда.
 */
@OnlyIn(Dist.CLIENT)
public final class MapChrome {
    private MapChrome() {}

    /** Новый вид карты (включён по умолчанию). */
    public static final boolean V2 = Boolean.parseBoolean(System.getProperty("pwp.ui.map2", "true"));

    /** Поле внутри плашки. */
    public static final int PAD = 4;
    /** Зазор «значок — текст». */
    public static final int ICON_GAP = 2;

    /** Заливка плашек строки и списка. */
    public static final int PLATE_BG = PWPTheme.Styles.Column.BG;

    /** Шаблоны максимальной ширины (свод, раздел 24 п. 8: динамика резервирует ширину). */
    public static final String KP_WIDEST = "AA99-9";

    public static final String TICKETS_WIDEST = "9999";
    public static final String CLOCK_WIDEST = "888:88";

    /** Высота флага в строке и его ширина (флаги 64 × 36). */
    public static int flagH(int rowH) {
        return Math.max(6, rowH - 4);
    }

    public static int flagW(int rowH) {
        return Math.round(flagH(rowH) * 64F / 36F);
    }

    /** Значок в строке: строка текста. */
    public static int iconSize(Font f) {
        return f.lineHeight;
    }

    // ================================================================ ширины (для MapScreenLayout)

    public static int plateW(Font f, Component t) {
        return f.width(t) + 2 * PAD;
    }

    public static Component position(Object kp) {
        return Component.translatable("pwp_ui_map.pos.player", kp);
    }

    public static Component cursor(Object kp) {
        return Component.translatable("pwp_ui_map.pos.cursor", kp);
    }

    public static int positionW(Font f) {
        return plateW(f, position(KP_WIDEST));
    }

    public static int positionShortW(Font f) {
        return plateW(f, Component.literal(KP_WIDEST));
    }

    public static int cursorW(Font f) {
        return plateW(f, cursor(KP_WIDEST));
    }

    public static int ticketsW(Font f, int rowH, boolean flag, String tickets) {
        int tw = Math.max(f.width(TICKETS_WIDEST), f.width(tickets == null ? "" : tickets));
        return 2 * PAD + (flag ? flagW(rowH) + ICON_GAP + 2 : 0) + iconSize(f) + ICON_GAP + tw;
    }

    public static int clockW(Font f) {
        return 2 * PAD + iconSize(f) + ICON_GAP + f.width(CLOCK_WIDEST);
    }

    public static Component supportCaption() {
        return UIType.caps(Component.translatable("pwp_ui_map.support.button"));
    }

    public static int supportW(Font f) {
        return 2 * PAD + iconSize(f) + ICON_GAP + 2 + f.width(supportCaption());
    }

    public static int supportListW(Font f, List<SupportRow> rows) {
        int w = 0;
        for (SupportRow r : rows) {
            int sw = Math.max(f.width(r.state()), f.width(CLOCK_WIDEST));
            w = Math.max(w, 2 * PAD + iconSize(f) + ICON_GAP + 2 + f.width(r.name()) + 2 * PAD + sw);
        }
        return w;
    }

    // ================================================================ строка над картой

    /** Данные строки: позиция обязательна, курсор — при наведении на карту (иначе null). */
    public record Info(
            Component position,
            Component cursor,
            ResourceLocation flag,
            String tickets,
            int ticketColor,
            Component clock) {}

    /** Значок справа: что, подсказка, нажат ли (окно открыто). */
    public record Icon(WarfareIcon icon, Component tip, boolean active) {}

    /** Строка над картой; возвращает номер значка под курсором или −1. */
    public static int infoRow(
            GuiGraphics g, Font f, MapScreenLayout.InfoRow r, Info d, List<Icon> icons, int mx, int my) {
        textPlate(g, f, r.position(), d.position(), PWPTheme.Text.HEADING);
        if (d.cursor() != null) textPlate(g, f, r.cursor(), d.cursor(), PWPTheme.Text.MUTED);
        tickets(g, f, r.tickets(), d.flag(), d.tickets(), d.ticketColor());
        clock(g, f, r.clock(), d.clock());
        int hovered = -1;
        for (int i = 0; i < r.icons().length && i < icons.size(); i++) {
            boolean hover = r.icons()[i].contains(mx, my);
            if (hover) hovered = i;
            iconButton(g, r.icons()[i], icons.get(i).icon(), icons.get(i).active(), hover);
        }
        return hovered;
    }

    /** Плашка с текстом по левому краю; текст не шире плашки (ширину дала раскладка по максимуму). */
    public static void textPlate(GuiGraphics g, Font f, Rect r, Component t, int color) {
        if (r.w() <= 0 || r.h() <= 0 || t == null) return;
        UIDraw.rect(g, r, PLATE_BG);
        WDraw.text(g, f, t, r.inset(PAD, 0), Align.START, color, false, 1F);
    }

    /** Флаг своей команды, билет и свои тикеты (тикеты врага клиенту не приходят — TeamVisibility). */
    public static void tickets(GuiGraphics g, Font f, Rect r, ResourceLocation flag, String text, int color) {
        if (r.w() <= 0 || r.h() <= 0) return;
        UIDraw.rect(g, r, PLATE_BG);
        int x = r.x() + PAD;
        if (flag != null) {
            int fh = flagH(r.h()), fw = flagW(r.h());
            TeamRoster.drawFlag(g, flag, Rect.of(x, r.centerY() - fh / 2, fw, fh));
            x += fw + ICON_GAP + 2;
        }
        int is = iconSize(f);
        WDraw.icon(g, WarfareIcon.TICKET, x, r.centerY() - is / 2, is, PWPTheme.Colors.TEXT_ACCENT);
        x += is + ICON_GAP;
        WDraw.text(
                g,
                f,
                Component.literal(text),
                Rect.of(x, r.y(), r.right() - PAD - x, r.h()),
                Align.START,
                color,
                false,
                1F);
    }

    public static void clock(GuiGraphics g, Font f, Rect r, Component time) {
        if (r.w() <= 0 || r.h() <= 0 || time == null) return;
        UIDraw.rect(g, r, PLATE_BG);
        int is = iconSize(f);
        int x = r.x() + PAD;
        WDraw.icon(g, WarfareIcon.CLOCK, x, r.centerY() - is / 2, is, PWPTheme.Text.MUTED);
        x += is + ICON_GAP;
        WDraw.text(
                g, f, time, Rect.of(x, r.y(), r.right() - PAD - x, r.h()), Align.START, PWPTheme.Text.BODY, false, 1F);
    }

    /** Квадратная кнопка-значок: нажата — жёлтая черта снизу, наведение — светлее. */
    public static void iconButton(GuiGraphics g, Rect r, WarfareIcon icon, boolean active, boolean hover) {
        if (r.w() <= 0 || r.h() <= 0) return;
        UIDraw.rect(g, r, hover ? PWPTheme.Styles.Control.BG_HOVER : PLATE_BG);
        int s = Math.min(r.w(), r.h()) - 4;
        WDraw.icon(
                g,
                icon,
                r.centerX() - s / 2,
                r.centerY() - s / 2,
                s,
                active || hover ? PWPTheme.Text.HEADING : PWPTheme.Text.MUTED);
        if (active) UIDraw.accentBarH(g, r.x(), r.bottom() - 2, r.w(), 2, PWPTheme.Colors.ACCENT);
    }

    // ================================================================ поддержка командира

    /** Строка списка ударов: способность, значок, название, состояние («готово» / «3:20»), готова ли, выбрана ли. */
    public record SupportRow(
            String ability, WarfareIcon icon, Component name, Component state, boolean ready, boolean selected) {}

    /** Кнопка «★ ПОДДЕРЖКА» (Squad: {@code ★ SUPPORT} слева вверху карты). */
    public static void supportButton(GuiGraphics g, Font f, Rect r, boolean open, boolean hover) {
        if (r.w() <= 0 || r.h() <= 0) return;
        UIDraw.rect(g, r, hover ? PWPTheme.Styles.Control.BG_HOVER : PLATE_BG);
        int is = iconSize(f);
        int x = r.x() + PAD;
        WDraw.icon(g, WarfareIcon.STAR, x, r.centerY() - is / 2, is, PWPTheme.Colors.ACCENT);
        x += is + ICON_GAP + 2;
        WDraw.text(
                g,
                f,
                supportCaption(),
                Rect.of(x, r.y(), r.right() - PAD - x, r.h()),
                Align.START,
                PWPTheme.Text.HEADING,
                false,
                1F);
        if (open) UIDraw.accentBarH(g, r.x(), r.bottom() - 2, r.w(), 2, PWPTheme.Colors.ACCENT);
    }

    /** Список ударов под кнопкой; возвращает номер строки под курсором или −1. Не влезшие строки не рисуются. */
    public static int supportList(
            GuiGraphics g, Font f, MapScreenLayout.Overlay o, List<SupportRow> rows, int mx, int my) {
        int hovered = -1;
        for (int i = 0; i < o.supportRows() && i < rows.size(); i++) {
            Rect r = o.supportRow(i, f.lineHeight);
            SupportRow row = rows.get(i);
            boolean hover = r.contains(mx, my);
            if (hover) hovered = i;
            UIDraw.rect(g, r, hover && row.ready() ? PWPTheme.Styles.Control.BG_HOVER : PLATE_BG);
            if (row.selected()) UIDraw.rect(g, Rect.of(r.x(), r.y(), 2, r.h()), PWPTheme.Colors.ACCENT);
            int is = iconSize(f);
            int x = r.x() + PAD;
            int c = row.ready() ? PWPTheme.Text.HEADING : PWPTheme.Text.MUTED;
            WDraw.icon(g, row.icon(), x, r.centerY() - is / 2, is, c);
            x += is + ICON_GAP + 2;
            int sw = f.width(row.state());
            WDraw.text(
                    g,
                    f,
                    row.state(),
                    Rect.of(r.right() - PAD - sw, r.y(), sw, r.h()),
                    Align.END,
                    row.ready() ? WTheme.STATUS_OK : PWPTheme.Text.MUTED,
                    false,
                    1F);
            WDraw.text(
                    g,
                    f,
                    row.name(),
                    Rect.of(x, r.y(), r.right() - 2 * PAD - sw - x, r.h()),
                    Align.START,
                    c,
                    false,
                    1F);
        }
        return hovered;
    }

    // ================================================================ подсказка прицела

    /** Подсказка (прицел, путь, выбор цели) — плашка с переносом до двух строк, по центру прямоугольника. */
    public static void hint(GuiGraphics g, Font f, Rect r, Component text, int color) {
        if (r.w() <= 0 || r.h() <= 0 || text == null) return;
        List<FormattedCharSequence> lines = UIDraw.wrap(f, text, r.w() - 2 * PAD, 2);
        int h = lines.size() * (f.lineHeight + 2) + 2;
        int w = 0;
        for (FormattedCharSequence l : lines) w = Math.max(w, f.width(l));
        Rect plate = Rect.of(r.x(), r.bottom() - h, Math.min(r.w(), w + 2 * PAD), h);
        UIDraw.rect(g, plate, PWPTheme.Styles.Tooltip.BG | 0xFF000000);
        int y = plate.y() + 2;
        for (FormattedCharSequence l : lines) {
            g.drawString(f, l, plate.x() + PAD, y, color, false);
            y += f.lineHeight + 2;
        }
    }
}
