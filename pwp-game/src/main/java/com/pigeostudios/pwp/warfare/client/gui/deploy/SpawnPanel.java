package com.pigeostudios.pwp.warfare.client.gui.deploy;

import com.pigeostudios.pwp.warfare.client.gui.SquadMapRenderer;
import com.pigeostudios.pwp.warfare.client.gui.ui.AnimMap;
import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Список точек спавна как SPAWN SELECT у Squad (A_0820): строка 22 px — значок типа (основа/ралли/ФОБ), имя и квадрат
 * карты, под ними статус цветом и, если влезают, патроны ФОБа и дистанция. Статус не режется никогда: не влезают —
 * уходят квадрат, патроны, дистанция (свод, раздел 24 п. 3). Прокрутка — целыми строками, рисуются только строки, что
 * видны целиком (раздел 24 п. 6: раньше полстроки ниже края выглядывала и ложилась на нижнюю полосу — slot3).
 * Заблокированные/уничтоженные — приглушены, клик по ним сбрасывает выбор (как раньше). Пусто — заглушка.
 */
@OnlyIn(Dist.CLIENT)
public class SpawnPanel {
    /** Высота строки точки (две строки текста 9 + 1 и поля по 2): раскладка колонки берёт её же. */
    public static final int ROW_H = com.pwp.coreclient.ui.layout.DeployLayout.SPAWN_ROW_H;
    /** Зазор между строками. */
    public static final int ROW_GAP = com.pwp.coreclient.ui.layout.DeployLayout.SPAWN_ROW_GAP;

    private record Card(DeployData.SpawnPoint sp, Rect rect) {}

    /** Первая видимая строка (прокрутка целыми строками). */
    private int first;

    private final AnimMap hover = new AnimMap();
    private final AnimMap select = new AnimMap(PWPTheme.Animations.DURATION_NORMAL);

    public void scroll(double delta) {
        first = Math.max(0, first - (int) Math.signum(delta));
    }

    /** Сколько строк видно целиком в высоте {@code h}. */
    public static int visibleRows(int h) {
        return Math.max(0, (h + ROW_GAP) / (ROW_H + ROW_GAP));
    }

    private int clampFirst(Rect area) {
        int n = DeployData.spawns.size();
        first = Math.max(0, Math.min(first, n - visibleRows(area.h())));
        return first;
    }

    /** Строк текста у точки: имя не влезает в строку рядом со статусом — две (длинное имя переносится, не «…»). */
    private static int lines(Font font, DeployData.SpawnPoint sp, int w) {
        return font.width(sp.name()) <= nameWidth(font, sp, w) ? 1 : 2;
    }

    /** Ширина под имя: строка минус значок и статус справа (у безопасной точки статуса нет — как у Squad). */
    private static int nameWidth(Font font, DeployData.SpawnPoint sp, int w) {
        int status = sp.status() == DeployData.SpawnStatus.SAFE || sp.status() == DeployData.SpawnStatus.HEALTHY
                ? 0
                : font.width(statusText(sp.status())) + Spacing.XS;
        return Math.max(0, w - (Spacing.ACCENT_BAR + Spacing.XS + ICON + Spacing.XS) - Spacing.XS - status);
    }

    /** Значок типа точки в строке. */
    private static final int ICON = 8;

    private List<Card> layout(Rect area) {
        Font font = Minecraft.getInstance().font;
        int vis = visibleRows(area.h());
        int f = clampFirst(area);
        boolean bar = DeployData.spawns.size() > vis;
        int w = area.w() - (bar ? WTheme.SCROLLBAR_W + ROW_GAP : 0);
        List<Card> out = new ArrayList<>();
        int y = area.y();
        for (int i = f; i < DeployData.spawns.size(); i++) {
            var sp = DeployData.spawns.get(i);
            int h = lines(font, sp, w) == 1 ? ROW_H : 2 * ROW_H;
            // рисуются только строки, что видны целиком
            if (y + h > area.bottom()) break;
            out.add(new Card(sp, Rect.of(area.x(), y, w, h)));
            y += h + ROW_GAP;
        }
        return out;
    }

    public static boolean blocked(DeployData.SpawnPoint sp) {
        return sp.status() == DeployData.SpawnStatus.BLOCKED
                || sp.status() == DeployData.SpawnStatus.DESTROYED
                || sp.status() == DeployData.SpawnStatus.NO_AMMO
                || sp.status() == DeployData.SpawnStatus.NO_HAB
                || sp.status() == DeployData.SpawnStatus.HAB_DOWN;
    }

    public static WarfareIcon typeIcon(String id) {
        if (id.startsWith("HUB")) return WarfareIcon.SPAWN_FOB;
        if (id.startsWith("RALLY")) return WarfareIcon.SPAWN_RALLY;
        return WarfareIcon.SPAWN_MAIN;
    }

    public static Component statusText(DeployData.SpawnStatus st) {
        return Component.translatable(
                "gui.pwpwarfare.deploy.spawn.status." + st.name().toLowerCase());
    }

    public static int statusColor(DeployData.SpawnStatus st) {
        return switch (st) {
            case SAFE, HEALTHY -> WTheme.STATUS_OK;
            case COOLDOWN -> WTheme.STATUS_WARN;
            case BLOCKED, DESTROYED, NO_AMMO, NO_HAB, HAB_DOWN -> WTheme.STATUS_BAD;
        };
    }

    public void render(GuiGraphics g, Rect area, int mx, int my, String selectedSpawn, float o) {
        Font font = Minecraft.getInstance().font;
        if (DeployData.spawns.isEmpty()) {
            WDraw.emptyState(
                    g,
                    font,
                    area,
                    WarfareIcon.SPAWN_MAIN,
                    Component.translatable("gui.pwpwarfare.deploy.spawn.empty"),
                    Component.translatable("gui.pwpwarfare.deploy.spawn.empty_hint"),
                    o);
            return;
        }
        boolean inside = area.contains(mx, my);
        for (Card c : layout(area)) renderCard(g, font, c, inside && c.rect().contains(mx, my), selectedSpawn, o);
        int n = DeployData.spawns.size();
        int vis = visibleRows(area.h());
        if (n > vis && vis > 0) {
            int step = ROW_H + ROW_GAP;
            Rect view = Rect.of(area.x(), area.y(), area.w(), vis * step - ROW_GAP);
            WDraw.scrollbar(g, view, n * step - ROW_GAP, first * step, o);
        }
    }

    private void renderCard(GuiGraphics g, Font font, Card c, boolean hovered, String sel, float o) {
        DeployData.SpawnPoint sp = c.sp();
        Rect r = c.rect();
        boolean off = blocked(sp);
        float h = hover.get(sp.id(), (hovered || sp.id().equals(externalHover)) && !off);
        float s = select.get(sp.id(), sel.equals(sp.id()));
        WDraw.tile(g, r, h, s, off ? 0F : 1F, o);

        // одна строка как у Squad: значок типа, имя и квадрат карты; справа статус — только у недоступной/КД точки
        int is = ICON;
        int ix = r.x() + Spacing.ACCENT_BAR + Spacing.XS;
        int ic = off ? Colors.TEXT_DIM : Colors.lerp(Colors.ACCENT, PWPTheme.Text.HEADING, s);
        WDraw.icon(g, typeIcon(sp.id()), ix, r.y() + (ROW_H - is) / 2, is, UIDraw.fade(ic, o));

        int tx = ix + is + Spacing.XS;
        int nw = nameWidth(font, sp, r.w());
        boolean safe = sp.status() == DeployData.SpawnStatus.SAFE || sp.status() == DeployData.SpawnStatus.HEALTHY;
        if (!safe) {
            Component st = statusText(sp.status());
            UIDraw.text(
                    g,
                    font,
                    st,
                    r.right() - Spacing.XS - font.width(st),
                    r.y() + (ROW_H - font.lineHeight) / 2 + 1,
                    UIDraw.fade(statusColor(sp.status()), o),
                    false);
        }
        String kp = SquadMapRenderer.getKP(sp.pos().getX(), sp.pos().getZ());
        int nameColor = off ? Colors.TEXT_DIM : Colors.lerp(PWPTheme.Text.HEADING, PWPTheme.Colors.TEXT_ACCENT, s);
        Component name = Component.literal(sp.name());
        Component withKp = name.copy()
                .append(" ")
                .append(Component.literal("(" + kp + ")").withStyle(st -> st.withColor(PWPTheme.Text.MUTED)));
        Component line = font.width(withKp) <= nw ? withKp : name;
        // длинное имя — две строки (строка точки двойной высоты), не «…» и не ужатие
        DeployText.wrap(
                g,
                font,
                line,
                Rect.of(tx, r.y() + (ROW_H - font.lineHeight) / 2 + 1, nw, r.h() - 2),
                UIDraw.fade(nameColor, o),
                false,
                false,
                false);
    }

    /** «СТАТУС • патроны N • 412 м»: статус всегда, остальное — по месту, без обрезки посреди. */
    static Component statusLine(Font font, DeployData.SpawnPoint sp, int width) {
        Component out = statusText(sp.status()).copy();
        Component sep = Component.literal("  •  ").withStyle(st -> st.withColor(PWPTheme.Text.MUTED));
        List<Component> extra = new ArrayList<>();
        if (sp.supplies() > 0) {
            extra.add(Component.translatable(
                    sp.id().startsWith("HUB")
                            ? "gui.pwpwarfare.deploy.spawn.ammo"
                            : "gui.pwpwarfare.deploy.spawn.supplies",
                    sp.supplies()));
        }
        if (sp.distance() > 0) {
            extra.add(Component.translatable("gui.pwpwarfare.deploy.spawn.distance", sp.distance()));
        }
        // дистанция короче и важнее для выбора — если влезает только одно, оставить её
        if (extra.size() == 2
                && font.width(out) + 2 * font.width(sep) + font.width(extra.get(0)) + font.width(extra.get(1)) > width)
            extra.remove(0);
        for (Component e : extra) {
            Component next = out.copy().append(sep).append(e.copy().withStyle(st -> st.withColor(PWPTheme.Text.MUTED)));
            if (font.width(next) > width) break;
            out = next;
        }
        return out;
    }

    /**
     * Почему на точке нельзя возродиться — одна фраза (Squad: «блокировка объясняется фразой», SU §0 п.8); null —
     * можно. Число патронов для ФОБа — цена спавна с сервера ({@code serverHubSpawnCostAmount}).
     */
    public static Component whyBlocked(DeployData.SpawnPoint sp) {
        return switch (sp.status()) {
            case BLOCKED -> Component.translatable("pwp_ui_game.spawn.why.blocked");
            case DESTROYED -> Component.translatable("pwp_ui_game.spawn.why.destroyed");
            case NO_AMMO -> Component.translatable(
                    "pwp_ui_game.spawn.why.no_ammo",
                    com.pigeostudios.pwp.warfare.client.ClientData.serverHubSpawnCostAmount,
                    sp.supplies());
            case COOLDOWN -> Component.translatable("pwp_ui_game.spawn.why.cooldown");
            case NO_HAB -> Component.translatable("pwp_ui_game.spawn.why.no_hab");
            case HAB_DOWN -> Component.translatable("pwp_ui_game.spawn.why.hab_down");
            default -> null;
        };
    }

    /**
     * Подсказка точки (список и карта деплоя): имя и квадрат, статус цветом, причина блокировки, патроны/припасы и
     * дистанция ({@link #statusLine} без обрезки), у доступной — «двойной щелчок — возродиться».
     */
    public static com.pwp.coreclient.ui.UITooltip.Content tooltip(DeployData.SpawnPoint sp, boolean canRespawn) {
        String kp = SquadMapRenderer.getKP(sp.pos().getX(), sp.pos().getZ());
        Component title = Component.literal(sp.name() + " (" + kp + ")");
        List<Component> lines = new ArrayList<>();
        lines.add(statusText(sp.status()).copy().withStyle(st -> st.withColor(statusColor(sp.status()))));
        Component why = whyBlocked(sp);
        if (why != null) lines.add(why);
        if (sp.supplies() > 0) {
            lines.add(Component.translatable(
                    sp.id().startsWith("HUB")
                            ? "gui.pwpwarfare.deploy.spawn.ammo"
                            : "gui.pwpwarfare.deploy.spawn.supplies",
                    sp.supplies()));
        }
        if (sp.distance() > 0) {
            lines.add(Component.translatable("gui.pwpwarfare.deploy.spawn.distance", sp.distance()));
        }
        if (canRespawn && !blocked(sp)) lines.add(Component.translatable("pwp_ui_game.spawn.double_click"));
        return new com.pwp.coreclient.ui.UITooltip.Content(title, lines);
    }

    /** Точка по id в списке (null — нет). */
    public static DeployData.SpawnPoint byId(String id) {
        if (id == null) return null;
        for (var sp : DeployData.spawns) if (sp.id().equals(id)) return sp;
        return null;
    }

    /** Точка под курсором на карте деплоя — подсвечивается в списке так же, как при наведении. */
    public String externalHover = "";

    /** id точки под курсором в списке (null — нет). */
    public String hoveredId(double mx, double my, Rect area) {
        if (!area.contains(mx, my)) return null;
        for (Card c : layout(area)) {
            if (c.rect().contains(mx, my)) return c.sp().id();
        }
        return null;
    }

    /** Точка под кликом, в т.ч. заблокированная (для причины отказа); null — мимо. */
    public DeployData.SpawnPoint pointAt(double mx, double my, Rect area) {
        if (!area.contains(mx, my)) return null;
        for (Card c : layout(area)) {
            if (c.rect().contains(mx, my)) return c.sp();
        }
        return null;
    }

    /** id выбранной точки, "" — заблокированная (сброс выбора, как раньше), null — мимо. */
    public String mouseClicked(double mx, double my, int btn, Rect area) {
        if (btn != 0 || !area.contains(mx, my)) return null;
        for (Card c : layout(area)) {
            if (c.rect().contains(mx, my)) return blocked(c.sp()) ? "" : c.sp().id();
        }
        return null;
    }
}
