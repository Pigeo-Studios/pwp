package com.pigeostudios.pwp.warfare.client.gui.deploy;

import com.pigeostudios.pwp.warfare.client.gui.ui.AnimMap;
import com.pigeostudios.pwp.warfare.client.gui.ui.Scroll;
import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.layout.Align;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Вкладка «Правила» экрана деплоя: сворачиваемые разделы, пункты с переносом строк (длинные
 * правила больше не обрезаются), плавная прокрутка. Тексты правил — контент сервера (на
 * русском, как и раньше), а не подписи интерфейса.
 */
@OnlyIn(Dist.CLIENT)
public class RulesPanel {
    record RuleCategory(String name, List<Rule> rules) {}

    record Rule(String name) {}

    private record Row(int category, boolean header, List<FormattedCharSequence> lines, Rect rect) {}

    static final List<RuleCategory> RULES = List.of(
            new RuleCategory(
                    "1. СЕРВЕР",
                    List.of(
                            new Rule("Сервер может отключаться — прогресс текущего матча тогда пропадает"),
                            new Rule("Правила могут меняться без предупреждения"),
                            new Rule("Не использовать ограничения сервера ради преимущества"))),
            new RuleCategory(
                    "2. ПОВЕДЕНИЕ",
                    List.of(
                            new Rule("Без оскорблений, травли, угроз и провокаций — в чате и голосе"),
                            new Rule("Без спама и флуда"),
                            new Rule("Без рекламы чужих проектов без разрешения"),
                            new Rule("Не выдавать себя за администрацию или других игроков"),
                            new Rule("Ник — без оскорблений и рекламы"),
                            new Rule("Не мешать другим и не саботировать матч"),
                            new Rule("Не выходить из матча, чтобы уйти от наказания"))),
            new RuleCategory(
                    "3. СВОИ",
                    List.of(
                            new Rule("Не стрелять по своим и их технике, даже «в шутку»"),
                            new Rule("Не перекрывать своим проходы и не строить им ловушки"),
                            new Rule("Не ломать постройки своей команды без нужды"),
                            new Rule("5 тимкиллов за матч — 5 минут без выхода из мейна, 8 — бан на час"),
                            new Rule("За намеренный тимкилл модератор может наказать строже"))),
            new RuleCategory(
                    "4. ОТРЯДЫ",
                    List.of(
                            new Rule("Командир отряда координирует отряд"),
                            new Rule("Не игнорировать приказы, чтобы навредить"),
                            new Rule("Не занимать слот, чтобы мешать отряду"),
                            new Rule("Не создавать и не менять отряды в обход ограничений"))),
            new RuleCategory(
                    "5. ТЕХНИКА",
                    List.of(
                            new Rule("Не бросать исправную технику и не уничтожать свою"),
                            new Rule("Не угонять занятую и не держать технику без дела"),
                            new Rule("Не перекрывать техникой проходы своим"),
                            new Rule("CAS и ударные вертолёты — только опытным пилотам"),
                            new Rule("Транспорт снабжения — только по задаче"),
                            new Rule("Не тратить боекомплект впустую"))),
            new RuleCategory(
                    "6. СНАРЯЖЕНИЕ",
                    List.of(
                            new Rule("Не брать роль или снаряжение, лишь бы не достались другим"),
                            new Rule("Не тратить ресурсы команды впустую"),
                            new Rule("Не уничтожать и не прятать снаряжение команды"))),
            new RuleCategory(
                    "7. СПАВН",
                    List.of(
                            new Rule("Не блокировать и не ломать точки появления своих"),
                            new Rule("Не запирать своих блоками и не строить ловушки у спавна"),
                            new Rule("Не менять объекты карты во вред своим"))),
            new RuleCategory(
                    "8. AFK",
                    List.of(
                            new Rule("Не стоять без дела большую часть матча"),
                            new Rule("Без AFK ради наград и макросов"))),
            new RuleCategory(
                    "9. ЧИТЫ И БАГИ",
                    List.of(
                            new Rule("Читы и сторонние программы запрещены"),
                            new Rule("Не использовать баги и не делиться способами"),
                            new Rule("Нашли баг — сообщите"),
                            new Rule("Читы и серьёзный багоюз — бан навсегда"))),
            new RuleCategory(
                    "10. АККАУНТЫ И ЛАУНЧЕР",
                    List.of(
                            new Rule("Не обходить бан, мут и другие наказания"),
                            new Rule("Без вторых аккаунтов и передачи аккаунта ради обхода"),
                            new Rule("Играть только через лаунчер PWP"),
                            new Rule("Не менять файлы игры и не вмешиваться в защиту"),
                            new Rule("Вопросы — в тикеты"))),
            new RuleCategory(
                    "11. КОНТЕНТ ИГРОКОВ",
                    List.of(
                            new Rule("Незаконное и запрещённое правилами Discord удаляется, за это можно получить бан"),
                            new Rule("Администрация не отвечает за контент игроков"))),
            new RuleCategory(
                    "12. НАКАЗАНИЯ",
                    List.of(
                            new Rule("Предупреждение, мут, кик, временный или постоянный бан"),
                            new Rule("Зависит от тяжести и повторов"))));

    private final Set<Integer> collapsed = new HashSet<>();
    private final Scroll scroll = new Scroll();
    private final AnimMap hover = new AnimMap();

    public void scroll(double delta) {
        scroll.wheel(delta);
    }

    private List<Row> layout(Rect area, Font font) {
        List<Row> rows = new ArrayList<>();
        int headH = font.lineHeight + Spacing.SM;
        int textW = area.w() - WTheme.SCROLLBAR_W - Spacing.SM - WTheme.ICON_SMALL - Spacing.SM;
        int y = area.y() - scroll.offset();
        for (int i = 0; i < RULES.size(); i++) {
            rows.add(new Row(
                    i, true, List.of(), Rect.of(area.x(), y, area.w() - WTheme.SCROLLBAR_W - Spacing.XS, headH)));
            y += headH + Spacing.XXS;
            if (collapsed.contains(i)) continue;
            for (Rule r : RULES.get(i).rules()) {
                List<FormattedCharSequence> lines =
                        UIDraw.wrap(font, Component.literal(r.name()), Math.max(1, textW), 0);
                int h = UIDraw.linesHeight(font, lines.size()) + Spacing.XXS;
                rows.add(new Row(i, false, lines, Rect.of(area.x(), y, area.w() - WTheme.SCROLLBAR_W - Spacing.XS, h)));
                y += h + 1;
            }
            y += Spacing.XS;
        }
        return rows;
    }

    private static int contentH(List<Row> rows, Rect area, Scroll s) {
        if (rows.isEmpty()) return 0;
        return rows.get(rows.size() - 1).rect().bottom() + s.offset() - area.y();
    }

    public void render(GuiGraphics g, Rect area, int mx, int my, float o) {
        Font font = Minecraft.getInstance().font;
        List<Row> rows = layout(area, font);
        scroll.clamp(contentH(rows, area, scroll), area.h());
        g.enableScissor(area.x(), area.y(), area.right(), area.bottom());
        for (Row row : rows) {
            Rect r = row.rect();
            // только строки, видные целиком (свод, раздел 24 п. 6; аудит slot4 при 854×480: срезанные краем
            // «2. ПОВЕДЕНИЕ» и «9» торчали из колонки) — остальные видны после прокрутки
            if (r.y() < area.y() || r.bottom() > area.bottom()) continue;
            if (row.header()) {
                boolean isCollapsed = collapsed.contains(row.category());
                float h = hover.get(row.category(), area.contains(mx, my) && r.contains(mx, my));
                WDraw.tile(g, r, h, isCollapsed ? 0F : 0.5F, 1F, o);
                WDraw.icon(
                        g,
                        isCollapsed ? WarfareIcon.PLUS : WarfareIcon.MINUS,
                        r.x() + Spacing.SM,
                        r.centerY() - WTheme.ICON_SMALL / 2,
                        WTheme.ICON_SMALL,
                        UIDraw.fade(Colors.ACCENT, o));
                Component title = Component.literal(RULES.get(row.category()).name());
                Component count = Component.literal(
                        String.valueOf(RULES.get(row.category()).rules().size()));
                int cw = font.width(count);
                UIDraw.text(
                        g,
                        font,
                        count,
                        r.right() - Spacing.SM - cw,
                        r.centerY() - font.lineHeight / 2 + 1,
                        UIDraw.fade(PWPTheme.Text.MUTED, o),
                        false);
                int tx = r.x() + Spacing.SM + WTheme.ICON_SMALL + Spacing.SM;
                WDraw.text(
                        g,
                        font,
                        title,
                        Rect.of(tx, r.y(), r.right() - tx - cw - Spacing.MD, r.h()),
                        Align.START,
                        PWPTheme.Colors.TEXT_ACCENT,
                        true,
                        o);
            } else {
                int tx = r.x() + Spacing.SM + WTheme.ICON_SMALL + Spacing.SM;
                UIDraw.rect(
                        g,
                        Rect.of(
                                r.x() + Spacing.SM + WTheme.ICON_SMALL / 2 - 1,
                                r.y() + font.lineHeight / 2 - 1,
                                Spacing.XXS,
                                Spacing.XXS),
                        UIDraw.fade(Colors.ACCENT_DIM, o));
                UIDraw.lines(
                        g,
                        font,
                        row.lines(),
                        Rect.of(tx, r.y(), r.right() - tx, r.h()),
                        false,
                        UIDraw.fade(PWPTheme.Text.BODY, o),
                        false);
            }
        }
        g.disableScissor();
        WDraw.scrollbar(g, area, contentH(rows, area, scroll), scroll.offset(), o);
    }

    public boolean mouseClicked(double mx, double my, int btn, Rect area) {
        if (btn != 0 || !area.contains(mx, my)) return false;
        for (Row row : layout(area, Minecraft.getInstance().font)) {
            Rect r = row.rect();
            boolean whole = r.y() >= area.y() && r.bottom() <= area.bottom();
            if (row.header() && whole && r.contains(mx, my)) {
                if (!collapsed.remove(row.category())) collapsed.add(row.category());
                return true;
            }
        }
        return false;
    }
}
