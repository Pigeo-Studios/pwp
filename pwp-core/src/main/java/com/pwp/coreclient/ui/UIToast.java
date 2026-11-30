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
        Iterator<Entry> it = ENTRIES.iterator();
        while (it.hasNext()) {
            Entry e = it.next();
            float t = advance(e, now);
            if (t < 0F) {
                it.remove();
                continue;
            }
            List<FormattedCharSequence> lines = UIDraw.wrap(font, e.text, maxW - textInset() - Spacing.SM, 2);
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
        AVOID.clear();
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
        for (int i = 0; i < live.size(); i++) {
            Entry e = live.get(i);
            int fromBottom = live.size() - 1 - i; // свежая (i = 0) — сверху
            List<FormattedCharSequence> lines =
                    UIDraw.wrap(font, e.text, HudZones.BOTTOM_W - textInset() - Spacing.SM, 1);
            int w = (lines.isEmpty() ? 0 : font.width(lines.get(0))) + textInset() + Spacing.SM;
            int y = -(fromBottom + 1) * HudZones.FEED_SLOT_H + 1;
            plate(g, font, Rect.of(-w / 2, y, w, HUD_H), e.kind, lines, e.slide.value() * Hud.plateOpacity());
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
