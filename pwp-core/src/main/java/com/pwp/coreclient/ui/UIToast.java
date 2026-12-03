package com.pwp.coreclient.ui;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Animations;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.hud.Hud;
import com.pwp.coreclient.ui.hud.HudDraw;
import com.pwp.coreclient.ui.hud.HudZones;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * ЕДИНСТВЕННАЯ система уведомлений PWP (раньше их было три: этот класс, {@code PWPToastManager} экранов и
 * {@code NotificationFeed} HUD матча). Стеклянная плашка с цветной полосой и иконкой по типу.
 *
 * <ul>
 *   <li>поверх экранов ({@link #render}) — справа сверху, въезд справа, до {@link #MAX_VISIBLE}, текст до 2 строк;
 *   <li>в HUD ({@link #renderHud}) — ярус ленты {@link HudZones#feed()} (низ-центр, над фидбеком), столько
 *       записей, сколько слотов даёт раскладка; свежая — сверху; лишнее не рисуется, а не накладывается.
 * </ul>
 *
 * Одинаковый ключ продлевает существующую запись вместо дубля (зажатый ЛКМ в мейн-зоне не спамит).
 */
@OnlyIn(Dist.CLIENT)
public final class UIToast {
    public enum Kind {
        SUCCESS(Styles.Toast.BG_SUCCESS),
        ERROR(Styles.Toast.BG_ERROR),
        INFO(Styles.Toast.BG_INFO),
        XP(Styles.Toast.BG_XP);

        final int bg;

        Kind(int bg) {
            this.bg = bg;
        }

        int accent() {
            return switch (this) {
                case SUCCESS -> PWPTheme.Colors.SUCCESS_LIGHT;
                case ERROR -> PWPTheme.Text.DANGER;
                default -> PWPTheme.Colors.ACCENT;
            };
        }

        UIIcon icon() {
            return switch (this) {
                case SUCCESS -> UIIcon.CHECK;
                case ERROR -> UIIcon.WARNING;
                case XP -> UIIcon.PLAY;
                default -> UIIcon.INFO;
            };
        }
    }

    /** Время жизни по умолчанию, мс. */
    public static final long DEFAULT_MS = 3500;

    private static final int MAX_VISIBLE = 4;
    /** Высота плашки в HUD (базовые единицы; слот ленты HudZones минус зазор). */
    private static final int HUD_H = HudZones.FEED_SLOT_H - 1;

    private static final List<Entry> ENTRIES = new ArrayList<>();

    private UIToast() {}

    private static final class Entry {
        final String key;
        Component text;
        Kind kind;
        long until;
        final UIAnim slide = new UIAnim(0F, Animations.DURATION_NORMAL, UIAnim.EASE_OUT_CUBIC);

        Entry(String key) {
            this.key = key;
        }
    }

    /** Показать (или продлить по ключу) уведомление. */
    public static void show(String key, Component text, Kind kind, long durationMs) {
        long now = UIAnim.REAL_TIME.getAsLong();
        for (Entry e : ENTRIES) {
            if (e.key.equals(key)) {
                e.text = text;
                e.kind = kind;
                e.until = now + durationMs;
                e.slide.to(1F);
                return;
            }
        }
        Entry e = new Entry(key);
        e.text = text;
        e.kind = kind;
        e.until = now + durationMs;
        e.slide.to(1F);
        ENTRIES.add(0, e);
        while (ENTRIES.size() > MAX_VISIBLE) ENTRIES.remove(ENTRIES.size() - 1);
    }

    /** Короткая форма: ключ дедупа — сам текст, время — {@link #DEFAULT_MS}. */
    public static void show(Component text, Kind kind) {
        show(text.getString(), text, kind, DEFAULT_MS);
    }

    /** По ключу lang (сервер шлёт ключ — клиент переводит). */
    public static void showKey(String langKey, Kind kind) {
        show(langKey, Component.translatable(langKey), kind, DEFAULT_MS);
    }

    /** Есть живые (не уходящие) уведомления — для гейта боевого HUD SBW. */
    public static boolean hasVisible() {
        long now = UIAnim.REAL_TIME.getAsLong();
        for (Entry e : ENTRIES) {
            if (now <= e.until) return true;
        }
        return false;
    }

    public static void clear() {
        ENTRIES.clear();
    }

    /** Прямоугольники экрана, которые тосты обходят в этом кадре (таймер голосования и т.п.); сброс после отрисовки. */
    private static final List<Rect> AVOID = new ArrayList<>();

    /**
     * Экран просит не закрывать область (например, таймер в правом верхнем углу): тосты этого кадра встанут ниже неё.
     * Звать каждый кадр из отрисовки экрана.
     */
    public static void avoid(Rect r) {
        if (AVOID.size() > 32) AVOID.clear(); // кадр без отрисовки тостов — не копить
        if (r != null && r.w() > 0 && r.h() > 0) AVOID.add(r);
    }

    /** Область тостов этого кадра, которую задал экран ({@link #slot}); null — справа сверху, как раньше. */
    private static Rect slotArea;

    private static Object slotOwner;
    private static final List<Rect> SLOT_PROTECT = new ArrayList<>();

    /**
     * Экран задаёт область для тостов на этот кадр: стопка встаёт по центру {@code area} и не закрывает ни одну
     * из {@code protect} (списки, колонки, кнопки) — правило {@code ToastSlot} (pwp-logic). Звать каждый кадр из
     * отрисовки экрана; область действует, только пока {@code owner} — текущий экран, и сбрасывается после каждой
     * отрисовки тостов: закрыли экран — тосты снова справа сверху. Живая игра 02.12: на экране K тост лёг на «Роли».
     */
    public static void slot(Object owner, Rect area, List<Rect> protect) {
        if (owner == null || area == null || area.w() <= 0 || area.h() <= 0) return;
        slotOwner = owner;
        slotArea = area;
        SLOT_PROTECT.clear();
        if (protect != null) for (Rect p : protect) if (p != null && p.w() > 0 && p.h() > 0) SLOT_PROTECT.add(p);
    }

    /** Снять область тостов (экран закрывается). */
    public static void clearSlot() {
        slotOwner = null;
        slotArea = null;
        SLOT_PROTECT.clear();
    }

    /** Поверх экрана: справа сверху, каждый кадр. */
    public static void render(GuiGraphics g, int screenW) {
        long now = UIAnim.REAL_TIME.getAsLong();
        Font font = Minecraft.getInstance().font;
        // ширина экрана могла остаться от другого масштаба («Размер экранов PWP», автооткрытие лобби в тот же кадр):
        // тост «Началось голосование — [J]» уезжал за правый край при GUI 3 — берём меньшую из ширин окна и экрана
        int winW = Minecraft.getInstance().getWindow().getGuiScaledWidth();
        if (winW > 0) screenW = Math.min(screenW, winW);
        int maxW = Math.min(Spacing.TOAST_MAX_W, screenW - 2 * Spacing.SM);
        int y = Spacing.TOAST_TOP; // под шапкой экранов PWP (вкладки лобби, заголовок панели)
        // поверх всего экрана и по глубине: текст карточек лобби (z выше нуля) проступал сквозь плашку —
        // «Задания и уровень» и «Профиль ›» поверх текста тоста
        g.flush();
        g.pose().pushPose();
        g.pose().translate(0F, 0F, TOAST_Z);
        try {
            // область от экрана — только пока этот экран открыт (иначе тосты «уехали» бы навсегда)
            boolean useSlot = slotArea != null && slotOwner != null && slotOwner == Minecraft.getInstance().screen;
            if (useSlot) renderSlot(g, font, now, screenW, maxW);
            else renderStack(g, font, now, screenW, maxW, y);
        } finally {
            g.flush();
            g.pose().popPose();
            AVOID.clear();
            clearSlot();
        }
    }

    /** Стопка в области экрана ({@link #slot}): по центру, мимо защищённых областей, не за экран с полем. */
    private static void renderSlot(GuiGraphics g, Font font, long now, int screenW, int maxW) {
        int screenH = Minecraft.getInstance().getWindow().getGuiScaledHeight();
        int margin = com.pwp.coreclient.ui.layout.GridGuide.margin(screenW);
        int y = slotArea.y();
        Iterator<Entry> it = ENTRIES.iterator();
        while (it.hasNext()) {
            Entry e = it.next();
            float t = advance(e, now);
            if (t < 0F) {
                it.remove();
                continue;
            }
            int areaW = Math.min(maxW, slotArea.w());
            List<FormattedCharSequence> lines =
                    UIDraw.wrap(font, e.text, areaW - textInset() - Spacing.SM, SCREEN_LINES);
            int textW = 0;
            for (FormattedCharSequence l : lines) textW = Math.max(textW, font.width(l));
            int w = textW + textInset() + Spacing.SM;
            int h = Math.max(Spacing.ICON_SIZE, UIDraw.linesHeight(font, lines.size())) + 2 * Spacing.XS + 2;
            Rect r = com.pwp.coreclient.ui.layout.ToastSlot.place(
                    w, h, y, slotArea, screenW, screenH, margin, SLOT_PROTECT);
            if (r == null) break; // места в области нет — остальные тосты подождут (запись живёт своё время)
            plate(g, font, r, e.kind, lines, t);
            y = r.bottom() + com.pwp.coreclient.ui.layout.ToastSlot.GAP;
        }
    }

    /**
     * Строк текста у тоста поверх экрана: отказ с причиной не режется «…» (живая проба 03.12: «…столько же или…» при двух
     * строках). В HUD — прежние две ({@code HudZones.feed}).
     */
    private static final int SCREEN_LINES = 3;

    /** Глубина тостов поверх экрана: выше слоёв экранов PWP, ниже ванильных подсказок (400). */
    private static final float TOAST_Z = 300F;

    private static void renderStack(GuiGraphics g, Font font, long now, int screenW, int maxW, int y) {
        Iterator<Entry> it = ENTRIES.iterator();
        while (it.hasNext()) {
            Entry e = it.next();
            float t = advance(e, now);
            if (t < 0F) {
                it.remove();
                continue;
            }
            List<FormattedCharSequence> lines =
                    UIDraw.wrap(font, e.text, maxW - textInset() - Spacing.SM, SCREEN_LINES);
            int textW = 0;
            for (FormattedCharSequence l : lines) textW = Math.max(textW, font.width(l));
            int w = textW + textInset() + Spacing.SM;
            int h = Math.max(Spacing.ICON_SIZE, UIDraw.linesHeight(font, lines.size())) + 2 * Spacing.XS + 2;
            Rect r = Rect.of(Math.max(Spacing.SM, screenW - Spacing.SM - Math.round(w * t)), y, w, h);
            // обойти занятые экраном области: сдвинуть тост (и всю стопку ниже) под них
            for (boolean moved = true; moved; ) {
                moved = false;
                for (Rect a : AVOID) {
                    if (r.intersects(a)) {
                        y = a.bottom() + Spacing.XS;
                        r = Rect.of(r.x(), y, w, h);
                        moved = true;
                    }
                }
            }
            plate(g, font, r, e.kind, lines, t);
            y += Math.round((h + Spacing.XS) * t);
        }
    }

    /** В HUD (без экрана): ярус ленты HudZones, масштаб HUD. Гейт F1 — на вызывающем. */
    public static void renderHud(GuiGraphics g) {
        long now = UIAnim.REAL_TIME.getAsLong();
        HudZones z = Hud.zones();
        Rect feed = z.feed();
        int slots = Math.max(0, z.feedSlots());
        Font font = Minecraft.getInstance().font;
        List<Entry> live = new ArrayList<>();
        Iterator<Entry> it = ENTRIES.iterator();
        while (it.hasNext()) {
            Entry e = it.next();
            if (advance(e, now) < 0F) {
                it.remove();
                continue;
            }
            if (live.size() < slots) live.add(e);
        }
        if (live.isEmpty()) return;
        HudDraw.begin(g, feed.centerX(), feed.bottom(), z.scale());
        // снизу вверх: старшая — внизу, свежая (i = 0) — сверху. Длинный текст — в две строки на два места яруса, если
        // они свободны (проба 03.12: тост о мейн-зоне резался «…» в одну строку); иначе — одна строка, как раньше
        int used = 0;
        for (int i = live.size() - 1; i >= 0 && used < slots; i--) {
            Entry e = live.get(i);
            int textW = HudZones.BOTTOM_W - textInset() - Spacing.SM;
            boolean two = slots - used - i >= 2 && font.width(e.text) > textW;
            List<FormattedCharSequence> lines = UIDraw.wrap(font, e.text, textW, two ? 2 : 1);
            int span = lines.size() >= 2 ? 2 : 1;
            int w = textInset() + Spacing.SM;
            int lw = 0;
            for (FormattedCharSequence l : lines) lw = Math.max(lw, font.width(l));
            w += lw;
            used += span;
            int y = -used * HudZones.FEED_SLOT_H + 1;
            int h = HUD_H + (span - 1) * HudZones.FEED_SLOT_H;
            plate(g, font, Rect.of(-w / 2, y, w, h), e.kind, lines, e.slide.value() * Hud.plateOpacity());
        }
        HudDraw.end(g);
    }

    /** Прогресс въезда 0..1; &lt; 0 — запись ушла, снять. */
    private static float advance(Entry e, long now) {
        if (now > e.until) e.slide.to(0F);
        if (now > e.until && e.slide.done()) return -1F;
        return e.slide.value();
    }

    private static int textInset() {
        return Spacing.ACCENT_BAR_SELECTED + Spacing.SM + Spacing.ICON_SIZE + Spacing.SM;
    }

    private static void plate(GuiGraphics g, Font font, Rect r, Kind kind, List<FormattedCharSequence> lines, float a) {
        if (a <= 0.02F) return;
        int accent = kind.accent();
        UIDraw.glass(g, r, a, true);
        UIDraw.accentBar(g, r.x(), r.y(), r.h(), Spacing.ACCENT_BAR_SELECTED, UIDraw.fade(accent, a));
        int ix = r.x() + Spacing.ACCENT_BAR_SELECTED + Spacing.SM;
        int is = Math.min(Spacing.ICON_SIZE, r.h() - 2);
        UIDraw.icon(g, kind.icon(), ix, r.y() + (r.h() - is) / 2, is, UIDraw.fade(accent, a));
        // текст с альфой < 4 ваниль рисует непрозрачным — на хвосте фейда не рисуем
        if (a < 0.05F) return;
        int th = UIDraw.linesHeight(font, lines.size());
        Rect text = Rect.of(r.x() + textInset(), r.y() + (r.h() - th) / 2 + 1, r.w() - textInset(), th);
        UIDraw.lines(g, font, lines, text, false, UIDraw.fade(Styles.Toast.TEXT, a), false);
    }
}
