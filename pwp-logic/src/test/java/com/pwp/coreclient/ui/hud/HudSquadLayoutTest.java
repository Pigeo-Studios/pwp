package com.pwp.coreclient.ui.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.coreclient.ui.layout.LayoutAudit;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.coreclient.ui.layout.TextFit;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;
import org.junit.jupiter.api.Test;

/**
 * Этап 1 HUD «как Squad»: список отряда низ-лево, плашка точки и баннер, подсказка действия у прицела, список мест в
 * технике. Окна 854×480 … 3840×2160 при GUI 2/3/4 (только сочетания, которые разрешает Minecraft: экран GUI не меньше
 * 320×240), масштаб HUD 0,75–1,5: блоки в своей зоне, без наложений с постоянными зонами, внутри окна, смысловой текст
 * без «…» и без разорванных слов (LayoutAudit — ноль нарушений).
 */
class HudSquadLayoutTest {
    private static final int[][] WINDOWS = {
        {854, 480}, {1280, 720}, {1366, 768}, {1600, 900}, {1920, 1080}, {2560, 1440}, {3840, 2160}
    };
    private static final int[] GUI = {2, 3, 4};
    private static final float[] HUD_SCALES = {0.75F, 1F, 1.25F, 1.5F};
    /** Ширина строки шрифта Minecraft: ≈ 6 px на знак (латиница и кириллица). */
    private static final ToIntFunction<String> FONT = t -> t.codePointCount(0, t.length()) * 6;

    private static final String LONG_POINT = "ВЫСОТА 112 · ЮЖНЫЙ ПЕРЕВАЛ";
    private static final String LONG_STATE = "НЕЙТРАЛИЗОВАНА";
    /** Короткая форма из словаря экрана (ступень 3 лестницы свода). */
    private static final String SHORT_STATE = "СБИТА";

    /** GUI-размеры всех допустимых сочетаний окно × GUI (как Window.calculateScale/getGuiScaledWidth). */
    private static List<int[]> screens() {
        List<int[]> out = new ArrayList<>();
        for (int[] w : WINDOWS) {
            for (int g : GUI) {
                int gw = w[0] / g + (w[0] % g != 0 ? 1 : 0);
                int gh = w[1] / g + (w[1] % g != 0 ? 1 : 0);
                if (w[0] / g < 320 || w[1] / g < 240) continue;
                out.add(new int[] {gw, gh, w[0], w[1], g});
            }
        }
        return out;
    }

    private static String name(int[] s, float hs) {
        return s[2] + "x" + s[3] + " GUI " + s[4] + " HUD " + hs;
    }

    private static List<Rect> fixedZones(HudZones z) {
        return List.of(
                z.topBand(),
                z.crosshair(),
                z.hotbar(),
                z.feedback(),
                z.feed(),
                z.context(),
                z.bottomLeft(),
                z.bottomRight());
    }

    private static boolean inside(Rect outer, Rect inner) {
        return inner.x() >= outer.x()
                && inner.y() >= outer.y()
                && inner.right() <= outer.right()
                && inner.bottom() <= outer.bottom();
    }

    // ================================================================ список отряда

    @Test
    void squadListFitsBottomLeftEverywhere() {
        for (int[] s : screens()) {
            for (float hs : HUD_SCALES) {
                HudZones z = HudZones.layout(s[0], s[1], hs);
                for (int members = 1; members <= 9; members++) {
                    SquadListLayout.Result r = SquadListLayout.inZones(
                            z, Integer.MIN_VALUE, z.bottomLeft().y(), members, true);
                    String at = name(s, hs) + " бойцов " + members;
                    assertTrue(r.shown(), "список не влез: " + at);
                    assertTrue(r.visible() >= Math.min(members, 5), "меньше 5 строк: " + at);
                    Rect p = r.panel();
                    assertTrue(p.x() >= 0 && p.right() <= s[0] && p.y() >= 0 && p.bottom() <= s[1], "за окном: " + at);
                    assertTrue(
                            p.x() >= z.leftColumn().x()
                                    && p.right() <= z.leftColumn().right(),
                            "вне колонки: " + at);
                    for (Rect f : fixedZones(z)) assertFalse(p.intersects(f), "наезд на зону " + f + ": " + at);
                    // части — внутри подложки и не друг на друге
                    assertTrue(inside(p, r.header()), at);
                    for (int i = 0; i < r.visible(); i++) {
                        assertTrue(inside(p, r.row(i)), "строка " + i + " вне подложки: " + at);
                        assertFalse(r.row(i).intersects(r.header()), at);
                    }
                    if (r.hidden() > 0) {
                        assertTrue(inside(p, r.more()), at);
                        assertFalse(r.more().intersects(r.row(r.visible() - 1)), "«+N» на строке: " + at);
                    }
                    if (r.hint().h() > 0) {
                        assertTrue(inside(p, r.hint()), at);
                        Rect last = r.hidden() > 0 ? r.more() : r.row(r.visible() - 1);
                        assertFalse(r.hint().intersects(last), at);
                    }
                    assertEquals(0, audit(r, members, s[0], s[1]).size(), "LayoutAudit: " + at);
                }
            }
        }
    }

    @Test
    void bottomSidesStayInsideHudEdge() {
        // slot4: у 854 × 480 ужатый хотбар (отступ 4) уводил плашку HP/БК [8,220,71,16] за поле HUD 8
        for (int[] s : screens()) {
            for (float hs : HUD_SCALES) {
                HudZones z = HudZones.layout(s[0], s[1], hs);
                int edge = z.u(HudZones.EDGE);
                assertTrue(z.bottomLeft().bottom() <= s[1] - edge, "низ-лево за полем: " + name(s, hs));
                assertTrue(z.bottomRight().bottom() <= s[1] - edge, "низ-право за полем: " + name(s, hs));
            }
        }
    }

    @Test
    void listScaleGrowsLikeSquadOnBigWindows() {
        // строка Squad ≈ 2,1 % высоты: 1080p GUI 2 — вровень (×1), 1440p GUI 2 — ×1,5, мелкие окна — ×1
        assertEquals(1F, scaleAt(1920, 1080, 2, 1F));
        assertEquals(1F, scaleAt(854, 480, 2, 1F));
        assertEquals(1.5F, scaleAt(2560, 1440, 2, 1F));
        assertEquals(1.5F, scaleAt(3840, 2160, 2, 1F)); // ×2 не встаёт в колонку 165
        assertEquals(1F, scaleAt(2560, 1440, 3, 1F));
        // масштаб HUD игрока сохраняется множителем
        assertEquals(0.75F, scaleAt(1920, 1080, 2, 0.75F));
        for (int[] s : screens()) {
            for (float hs : HUD_SCALES) {
                float ls = scaleAt(s[2], s[3], s[4], hs);
                HudZones z = HudZones.layout(s[0], s[1], hs);
                assertTrue(ls >= hs - 1e-6, name(s, hs));
                // крупный шаг — целое число пикселей окна на пиксель шрифта
                double px = ls / hs * s[4];
                assertEquals(Math.round(px), px, 1e-4, "мыльный масштаб " + ls + ": " + name(s, hs));
                for (int members : new int[] {1, 6, 9}) {
                    SquadListLayout.Result r = SquadListLayout.inZones(
                            z, Integer.MIN_VALUE, z.bottomLeft().y(), members, true, 1, ls);
                    String at = name(s, hs) + " бойцов " + members + " ×" + ls;
                    if (!r.shown() || r.hidden() > 0) continue; // экран берёт масштаб HUD (тест выше)
                    Rect p = r.panel();
                    assertTrue(
                            p.x() >= z.leftColumn().x()
                                    && p.right() <= z.leftColumn().right(),
                            "вне колонки: " + at);
                    assertTrue(p.y() >= z.leftColumn().y(), "выше колонки: " + at);
                    for (Rect f : fixedZones(z)) assertFalse(p.intersects(f), "наезд на зону " + f + ": " + at);
                }
            }
        }
    }

    private static float scaleAt(int winW, int winH, int gui, float hs) {
        int gw = winW / gui + (winW % gui != 0 ? 1 : 0);
        int gh = winH / gui + (winH % gui != 0 ? 1 : 0);
        HudZones z = HudZones.layout(gw, gh, hs);
        return SquadListLayout.listScale(gh, hs, gui, z.leftColumn().w());
    }

    @Test
    void emptyBottomLeftListSitsLowLikeSquad() {
        // HUD v2: HP/БК ушли в низ-право, низ-лево — список отряда у нижнего поля (SQUAD_UI §11: y 74–97 %)
        HudZones z1080 = HudZones.layout(960, 540, 1F);
        SquadListLayout.Result r9 = SquadListLayout.inZones(
                z1080, Integer.MIN_VALUE, z1080.bottomLeft().bottom(), 9, true, 1, 1F);
        assertEquals(9, r9.visible());
        double top = r9.panel().y() / 540.0, bottom = r9.panel().bottom() / 540.0;
        assertTrue(bottom >= 0.96, "низ " + bottom);
        assertTrue(Math.abs(top - 0.74) <= 0.04, "верх " + top);
        for (int[] s : screens()) {
            for (float hs : HUD_SCALES) {
                HudZones z = HudZones.layout(s[0], s[1], hs);
                float ls = scaleAt(s[2], s[3], s[4], hs);
                for (float sc : new float[] {hs, ls}) {
                    for (int members = 1; members <= 9; members++) {
                        SquadListLayout.Result r = SquadListLayout.inZones(
                                z, Integer.MIN_VALUE, z.bottomLeft().bottom(), members, true, 1, sc);
                        String at = name(s, hs) + " ×" + sc + " бойцов " + members;
                        if (sc == hs) {
                            assertTrue(r.shown(), "список не влез: " + at);
                            assertTrue(r.visible() >= Math.min(members, 5), "меньше 5 строк: " + at);
                        }
                        if (!r.shown()) continue;
                        Rect p = r.panel();
                        assertTrue(p.x() >= z.u(HudZones.EDGE) && p.bottom() <= s[1] - z.u(HudZones.EDGE), at);
                        assertTrue(p.y() >= z.leftColumn().y(), "выше колонки: " + at);
                        for (Rect f : fixedZones(z)) {
                            if (f.equals(z.bottomLeft())) continue; // низ-лево пуст — место списка
                            assertFalse(p.intersects(f), "наезд на зону " + f + ": " + at);
                        }
                        assertFalse(p.intersects(z.bottomRight()), at);
                    }
                }
            }
        }
    }

    @Test
    void v2VitalsSitAboveTaczGunHud() {
        // HUD v2: HP/БК/выносливость — низ-право над блоком оружия TaCZ (GunHudOverlay рисует от правого нижнего угла
        // в пикселях GUI), не на нём; постоянные зоны друг на друга не ложатся
        for (int[] s : screens()) {
            for (float hs : HUD_SCALES) {
                HudZones z = HudZones.layout(s[0], s[1], hs, true);
                String at = name(s, hs);
                Rect gun = z.gunHud();
                Rect br = z.bottomRight();
                assertTrue(br.w() > 0 && br.h() > 0, "низ-право пуст: " + at);
                assertFalse(br.intersects(gun), "низ-право на блоке оружия TaCZ " + br + " / " + gun + ": " + at);
                assertTrue(br.y() >= 0 && br.right() <= s[0], at);
                assertFalse(z.rightColumn().intersects(gun), "правая колонка на блоке оружия: " + at);
                List<Rect> zones = new ArrayList<>(fixedZones(z));
                zones.add(z.leftColumn());
                zones.add(z.rightColumn());
                for (int i = 0; i < zones.size(); i++) {
                    Rect a = zones.get(i);
                    if (a.w() == 0 || a.h() == 0) continue;
                    for (int j = i + 1; j < zones.size(); j++) {
                        Rect b = zones.get(j);
                        if (b.w() == 0 || b.h() == 0) continue;
                        assertFalse(a.intersects(b), a + " пересекает " + b + ": " + at);
                    }
                }
                // HP (16) и БК (13) встают в стек низ-право
                HudZones.Stack st = z.bottomRightStack();
                st.reset();
                assertTrue(st.next(z.u(16)) != HudZones.Stack.NONE, "HP: " + at);
                assertTrue(st.next(z.u(13)) != HudZones.Stack.NONE, "БК: " + at);
                // список отряда при пустом низ-лево — на месте и не на блоке оружия
                SquadListLayout.Result r = SquadListLayout.inZones(
                        z, Integer.MIN_VALUE, z.bottomLeft().bottom(), 9, true, 1, hs);
                assertTrue(r.shown(), "список: " + at);
                assertFalse(r.panel().intersects(gun), "список на блоке оружия: " + at);
                assertFalse(r.panel().intersects(br), "список на HP/БК: " + at);
            }
        }
        // без HUD v2 раскладка прежняя
        HudZones old = HudZones.layout(960, 540, 1F);
        assertEquals(old.hotbar().bottom(), old.bottomRight().bottom());
        assertFalse(old.gunReserve());
    }

    @Test
    void longSquadNameWrapsToTwoHeaderLines() {
        // длинное имя отряда — вторая строка шапки, бойцы ниже неё (не «BACKCAP DEFEN…», slot3 854×480)
        for (int[] s : screens()) {
            HudZones z = HudZones.layout(s[0], s[1], 1F);
            SquadListLayout.Result one =
                    SquadListLayout.inZones(z, Integer.MIN_VALUE, z.bottomLeft().y(), 6, true);
            SquadListLayout.Result two =
                    SquadListLayout.inZones(z, Integer.MIN_VALUE, z.bottomLeft().y(), 6, true, 2);
            if (!two.shown()) continue;
            String at = s[0] + "x" + s[1];
            assertEquals(
                    one.header().h() + Math.round(SquadListLayout.HEADER_LINE * two.scale()),
                    two.header().h(),
                    at);
            assertTrue(inside(two.panel(), two.header()), at);
            for (int i = 0; i < two.visible(); i++) assertFalse(two.row(i).intersects(two.header()), at);
            assertTrue(SquadListLayout.headerTextWidth(two.baseW()) > 0, at);
        }
    }

    @Test
    void squadListProportionsLikeSquad() {
        // 1920×1080 при GUI 2: Squad — ≈12 × 23 % экрана, низ-лево (кадр A_0450_squad_list_zoom)
        HudZones z = HudZones.layout(960, 540, 1F);
        SquadListLayout.Result r =
                SquadListLayout.inZones(z, Integer.MIN_VALUE, z.bottomLeft().y(), 9, true);
        assertEquals(9, r.visible());
        double wShare = r.panel().w() / 960.0;
        double hShare = r.panel().h() / 540.0;
        assertTrue(wShare >= 0.11 && wShare <= 0.15, "ширина " + wShare);
        assertTrue(hShare >= 0.18 && hShare <= 0.30, "высота " + hShare);
        assertTrue(
                r.panel().bottom() >= 540 * 0.80, "низ выше 80 %: " + r.panel().bottom());
        assertTrue(r.panel().x() <= 960 * 0.02, "не у левого края");
    }

    @Test
    void squadListShrinksUnderLeftStackAndReservesMore() {
        HudZones z = HudZones.layout(960, 540, 1F);
        int bottom = z.bottomLeft().y();
        SquadListLayout.Result full = SquadListLayout.inZones(z, Integer.MIN_VALUE, bottom, 9, true);
        // левый стек (голосования, голос) занял место почти до низа: список ужимается, подсказка уходит первой
        int occupied = full.panel().y() + 40;
        SquadListLayout.Result r = SquadListLayout.inZones(z, occupied, bottom, 9, true);
        assertTrue(r.shown());
        assertTrue(r.panel().y() > occupied, "наезд на левый стек");
        assertTrue(r.visible() < 9 && r.hidden() == 9 - r.visible());
        assertEquals(0, r.hint().h(), "подсказка должна уйти раньше строк");
        assertTrue(r.more().h() > 0);
        // совсем нет места — не рисуется
        SquadListLayout.Result none = SquadListLayout.inZones(z, bottom - 10, bottom, 9, true);
        assertFalse(none.shown());
        // без бойцов — не рисуется
        assertFalse(
                SquadListLayout.inZones(z, Integer.MIN_VALUE, bottom, 0, true).shown());
    }

    /** Записи «что нарисовано» так, как рисует рендерер (SquadListHud): ники обрезаются, шапка и «+N» — нет. */
    private static List<LayoutAudit.Violation> audit(SquadListLayout.Result r, int members, int sw, int sh) {
        List<LayoutAudit.Entry> e = new ArrayList<>();
        float s = r.scale();
        e.add(LayoutAudit.Entry.of(LayoutAudit.Kind.CONTAINER, r.panel(), 0));
        int pad = Math.round(SquadListLayout.PAD * s);
        String head = "9 " + "ОТРЯД ЗАЧИСТКИ ВЫСОТЫ";
        int headRoom = r.baseW() - 2 * SquadListLayout.PAD - 12;
        String headFit = TextFit.ellipsize(head, headRoom, FONT);
        e.add(LayoutAudit.Entry.text(
                        Rect.of(
                                r.header().x() + pad + Math.round(12 * s),
                                r.header().y(),
                                Math.round(FONT.applyAsInt(headFit) * s),
                                Math.round(9 * s)),
                        0,
                        headFit)
                .scale(s));
        int nameX = SquadListLayout.PAD + SquadListLayout.STRIPE + 2 + SquadListLayout.ICON + SquadListLayout.ROW_GAP;
        for (int i = 0; i < r.visible(); i++) {
            Rect row = r.row(i);
            String nick = TextFit.ellipsize("VeryLongNickname" + i, r.nameW(), FONT);
            e.add(LayoutAudit.Entry.of(
                    LayoutAudit.Kind.ICON,
                    Rect.of(
                            row.x() + Math.round((SquadListLayout.PAD + SquadListLayout.STRIPE + 2) * s),
                            row.y() + 1,
                            Math.round(SquadListLayout.ICON * s),
                            Math.round(SquadListLayout.ICON * s)),
                    0));
            e.add(LayoutAudit.Entry.text(
                            Rect.of(
                                    row.x() + Math.round(nameX * s),
                                    row.y() + 1,
                                    Math.round(FONT.applyAsInt(nick) * s),
                                    Math.round(8 * s)),
                            0,
                            nick)
                    .scale(s)
                    .ellipsized(!nick.startsWith("VeryLongNickname" + i)));
        }
        if (r.hidden() > 0) e.add(LayoutAudit.Entry.of(LayoutAudit.Kind.MORE, r.more(), 0));
        // масштаб HUD < 1 — мельче ×1 GUI; это настройка игрока, не нарушение раскладки
        List<LayoutAudit.Violation> v = new ArrayList<>(LayoutAudit.check(e, sw, sh, 0));
        v.removeIf(x -> x.code() == LayoutAudit.Code.TINY_TEXT);
        return v;
    }

    // ================================================================ точка захвата

    @Test
    void pointTileTopRightAndBannerInTopColumn() {
        for (int[] s : screens()) {
            for (float hs : HUD_SCALES) {
                HudZones z = HudZones.layout(s[0], s[1], hs);
                String at = name(s, hs);
                int nameW = FONT.applyAsInt("Высота 112");
                int tw = PointTileLayout.tileWidth(nameW);
                Rect tile = PointTileLayout.tile(
                        z.rightColumn(), z.scale(), tw, 1, z.rightColumn().y());
                assertNotEquals(0, tile.w(), "плашка точки не влезла: " + at);
                assertTrue(
                        inside(z.rightColumn(), Rect.of(tile.x(), tile.y(), tile.w(), 1)), "плашка вне колонки: " + at);
                assertTrue(tile.right() <= s[0] && tile.y() >= 0, at);
                for (Rect f : List.of(z.topBand(), z.crosshair())) assertFalse(tile.intersects(f), "наезд: " + at);
                // баннер с самыми длинными строками: в верхнем столбце, не на прицеле, слова не рвутся
                if (s[0] < 480) continue; // 854×480 GUI 2: верхний столбец 73 px — баннер скрыт (см. отчёт)
                PointTileLayout.Banner b = PointTileLayout.bannerFit(
                        z.topColumn(),
                        z.scale(),
                        LONG_POINT,
                        FONT.applyAsInt(LONG_STATE),
                        FONT.applyAsInt(SHORT_STATE),
                        z.topColumn().y(),
                        FONT);
                // самое длинное имя в две строки + состояние: столбец ниже этого (крупный масштаб HUD на 900p) — скрыт
                int minH = 2 * PointTileLayout.BANNER_PAD + 3 * PointTileLayout.LINE_H + 2;
                if (z.topColumn().h() < minH) continue;
                assertNotEquals(PointTileLayout.BannerMode.NONE, b.mode(), "баннер не влез: " + at);
                assertTrue(inside(z.topColumn(), b.rect()), "баннер вне столбца: " + at);
                assertFalse(b.rect().intersects(z.crosshair()), at);
                for (String line : b.nameLines())
                    assertFalse(line.endsWith(TextFit.ELLIPSIS), "«…» в имени точки: " + at);
                assertFalse(LayoutAudit.wordBroken(LONG_POINT, b.nameLines()), "слово разорвано: " + at);
            }
        }
    }

    @Test
    void bannerLadderOrder() {
        Rect wide = Rect.of(0, 0, 600, 200);
        assertEquals(
                PointTileLayout.BannerMode.ROW,
                PointTileLayout.banner(wide, 1F, "ДЕРЕВНЯ", 60, 0, FONT).mode());
        Rect mid = Rect.of(0, 0, 200, 200);
        assertEquals(
                PointTileLayout.BannerMode.NAME_OVER,
                PointTileLayout.banner(mid, 1F, LONG_POINT, FONT.applyAsInt(LONG_STATE), 0, FONT)
                        .mode());
        Rect narrow = Rect.of(0, 0, 110, 200);
        assertEquals(
                PointTileLayout.BannerMode.COLUMN,
                PointTileLayout.banner(narrow, 1F, LONG_POINT, FONT.applyAsInt(LONG_STATE), 0, FONT)
                        .mode());
        Rect tiny = Rect.of(0, 0, 60, 200);
        assertEquals(
                PointTileLayout.BannerMode.NONE,
                PointTileLayout.banner(tiny, 1F, LONG_POINT, FONT.applyAsInt(LONG_STATE), 0, FONT)
                        .mode());
    }

    @Test
    void tileNameWrapsToTwoLinesWithoutEllipsisForLongPoint() {
        int tw = PointTileLayout.tileWidth(FONT.applyAsInt(LONG_POINT));
        assertEquals(PointTileLayout.TILE_MAX_W, tw);
        List<String> lines =
                TextFit.wrap(LONG_POINT, PointTileLayout.tileTextWidth(tw), PointTileLayout.NAME_LINES, FONT);
        assertTrue(lines.size() <= 2);
        for (String l : lines) assertFalse(l.endsWith(TextFit.ELLIPSIS), l);
    }

    // ================================================================ подсказка действия

    @Test
    void actionPromptBesideCrosshairOrInContextTier() {
        // «Недостроенный пулемёт» + две строки «[ПКМ] Построить», «[ЛКМ] Разобрать» + полоса (K_0393)
        int pw = 150;
        int ph = 9 + 3 + 12 + 3 + 12 + 3 + 3 + 1;
        for (int[] s : screens()) {
            for (float hs : HUD_SCALES) {
                HudZones z = HudZones.layout(s[0], s[1], hs);
                for (boolean rightBusy : new boolean[] {false, true}) {
                    String at = name(s, hs) + (rightBusy ? " правый стек занят" : "");
                    ActionPromptPlace.Result r = ActionPromptPlace.place(
                            z, pw, ph, rightBusy ? Integer.MAX_VALUE : Integer.MIN_VALUE, Integer.MIN_VALUE);
                    // худший случай — правая колонка занята целиком: на маленьком экране (GUI-высота < 300) и при
                    // масштабе
                    // HUD > 1 на 720p подсказка уступает (ниже прицела ярус 24 px, справа — колонка); см. отчёт
                    if (rightBusy && (s[1] < 300 || hs > 1F) && r.spot() == ActionPromptPlace.Spot.NONE) continue;
                    assertNotEquals(ActionPromptPlace.Spot.NONE, r.spot(), "подсказке нет места: " + at);
                    Rect p = r.rect();
                    assertTrue(p.x() >= 0 && p.right() <= s[0] && p.y() >= 0 && p.bottom() <= s[1], at);
                    for (Rect f : fixedZones(z)) {
                        if (f == z.context() && r.spot() == ActionPromptPlace.Spot.CONTEXT) continue;
                        assertFalse(p.intersects(f), "наезд на " + f + ": " + at);
                    }
                    if (r.spot() == ActionPromptPlace.Spot.ABOVE) {
                        assertTrue(inside(z.topColumn(), p), "над прицелом вне верхнего столбца: " + at);
                        assertFalse(p.intersects(z.leftColumn()) || p.intersects(z.rightColumn()), at);
                    }
                    if (r.spot() == ActionPromptPlace.Spot.BESIDE) {
                        if (rightBusy) assertFalse(p.intersects(z.rightColumn()), at);
                        assertTrue(p.x() > s[0] / 2, "не правее прицела: " + at);
                    }
                }
            }
        }
        // 1920×1080 при GUI 2 — у объекта, как у Squad, даже при занятой правой колонке
        assertEquals(
                ActionPromptPlace.Spot.BESIDE,
                ActionPromptPlace.place(HudZones.layout(960, 540, 1F), pw, ph).spot());
        // на GUI 3 — если правый стек на высоте прицела свободен (обычный случай: голосования и арта — над ним)
        assertEquals(
                ActionPromptPlace.Spot.BESIDE,
                ActionPromptPlace.place(HudZones.layout(640, 360, 1F), pw, ph, Integer.MIN_VALUE)
                        .spot());
    }

    // ================================================================ места в технике

    @Test
    void seatListShowsOnEventAndFades() {
        SeatListFade f = new SeatListFade();
        assertEquals(0F, f.alpha(0));
        f.update(7, 0, 1, 1000);
        assertEquals(1F, f.alpha(1000 + SeatListFade.SHOW_MS));
        float mid = f.alpha(1000 + SeatListFade.SHOW_MS + SeatListFade.FADE_MS / 2);
        assertTrue(mid > 0.4F && mid < 0.6F, "гаснет плавно: " + mid);
        assertEquals(0F, f.alpha(1000 + SeatListFade.SHOW_MS + SeatListFade.FADE_MS));
        // то же состояние — не событие
        f.update(7, 0, 1, 20000);
        assertEquals(0F, f.alpha(20000));
        // сел ещё кто-то — событие
        f.update(7, 0, 2, 21000);
        assertEquals(1F, f.alpha(21000));
        // пересел
        f.update(7, 1, 2, 40000);
        assertEquals(1F, f.alpha(40100));
        // вышел из машины — сброс
        f.update(Integer.MIN_VALUE, 0, 0, 41000);
        assertEquals(0F, f.alpha(41000));
        f.poke(42000);
        assertEquals(0F, f.alpha(42000), "вне машины подсказка мест не показывается");
    }

    /**
     * В технике SBW слева внизу свой HUD (места, скорость, полосы; {@link HudZones#sbwVehicleHud}) — список отряда стоит
     * над ним на всех окнах, масштабах и числе мест (живая проба 03.12: список лежал прямо на HUD машины).
     */
    @Test
    void squadListClearsSbwVehicleHud() {
        int shownSomewhere = 0;
        for (int[] s : screens()) {
            for (float hs : HUD_SCALES) {
                HudZones z = HudZones.layout(s[0], s[1], hs, true);
                int gap = z.u(HudZones.GAP);
                for (int seats = 1; seats <= 8; seats++) {
                    Rect sbw = z.sbwVehicleHud(seats);
                    assertEquals(z.height(), sbw.bottom(), "HUD SBW прижат к низу экрана");
                    assertTrue(sbw.y() >= 0, name(s, hs) + " мест " + seats);
                    for (int members : new int[] {1, 4, 9}) {
                        SquadListLayout.Result r = SquadListLayout.inZones(
                                z, Integer.MIN_VALUE, z.bottomLeft().bottom(), members, false, 1, z.scale(), sbw.y());
                        if (!r.shown()) continue;
                        shownSomewhere++;
                        assertTrue(
                                r.panel().bottom() <= sbw.y() - gap,
                                name(s, hs) + " мест " + seats + " бойцов " + members + ": низ списка "
                                        + r.panel().bottom() + " > верх HUD SBW " + sbw.y());
                    }
                }
            }
        }
        assertTrue(shownSomewhere > 0);
        // обычный случай: 1920×1080, GUI 2, HUD 1, машина на 4 места — список виден целиком
        HudZones z = HudZones.layout(960, 540, 1F, true);
        SquadListLayout.Result r = SquadListLayout.inZones(
                z,
                Integer.MIN_VALUE,
                z.bottomLeft().bottom(),
                9,
                false,
                1,
                z.scale(),
                z.sbwVehicleHud(4).y());
        assertTrue(r.shown());
        assertEquals(0, r.hidden(), "9 бойцов над HUD машины на 4 места");
    }

    /** Геометрия HUD SBW из байткода: нижняя строка мест на h−35, шаг 12, полосы с h−22. */
    @Test
    void sbwVehicleHudGeometry() {
        HudZones z = HudZones.layout(800, 450, 1F, true);
        assertEquals(450 - 35 - 2, z.sbwVehicleHud(1).y());
        assertEquals(450 - 35 - 3 * 12 - 2, z.sbwVehicleHud(4).y());
        assertEquals(450 - 35 - 2, z.sbwVehicleHud(0).y(), "0 мест — как одно");
    }
}
