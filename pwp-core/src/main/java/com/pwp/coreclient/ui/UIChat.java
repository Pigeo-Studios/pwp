package com.pwp.coreclient.ui;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Переписка пузырями: свои реплики справа, чужие слева, служебные («статус: взяли в работу») — по центру. Открывается
 * на последней реплике и держится на ней; колесо листает вверх. Экран держит один экземпляр между пересборками, чтобы
 * прокрутка не сбрасывалась: она сбрасывается только при смене переписки ({@link #thread}).
 */
@OnlyIn(Dist.CLIENT)
public class UIChat extends UIWidget {
    /**
     * @param header «кто · когда»; null — служебная строка по центру
     * @param own реплика того, кто смотрит (справа)
     */
    public record Bubble(Component header, Component text, boolean own) {
        public static Bubble note(Component text) {
            return new Bubble(null, text, false);
        }
    }

    private static final int PAD = 4;
    private static final int OWN_BG = 0xB0234A38;
    private static final int OTHER_BG = 0xB0262C36;

    private List<Bubble> bubbles = List.of();
    private String key = "";
    /** Насколько отлистали вверх от последней реплики. */
    private double fromBottom;

    private int total;

    public UIChat() {
        super(0, 0, 0, 0);
    }

    /** Показать переписку {@code key}; та же самая — прокрутка остаётся на месте. */
    public UIChat thread(String key, List<Bubble> bubbles) {
        if (!this.key.equals(key)) fromBottom = 0;
        this.key = key;
        this.bubbles = List.copyOf(bubbles);
        return this;
    }

    private record Laid(Bubble bubble, List<FormattedCharSequence> lines, int w, int h) {}

    private List<Laid> layout(Font f, int width) {
        List<Laid> out = new ArrayList<>(bubbles.size());
        int max = Math.max(1, width * 4 / 5 - 2 * PAD);
        for (Bubble b : bubbles) {
            boolean note = b.header() == null;
            List<FormattedCharSequence> lines = UIDraw.wrap(f, b.text(), note ? width - 2 * PAD : max, 0);
            int w = note ? width : f.width(b.header());
            if (!note) for (FormattedCharSequence line : lines) w = Math.max(w, f.width(line));
            w = note ? width : Math.min(width, Math.min(w, max) + 2 * PAD);
            int textH = lines.size() * (f.lineHeight + PWPTheme.Text.LINE_GAP);
            int h = note ? textH + Spacing.XXS : textH + f.lineHeight + PWPTheme.Text.LINE_GAP + 2 * PAD;
            out.add(new Laid(b, lines, w, h));
        }
        return out;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Rect r = bounds();
        if (r.w() <= 0 || r.h() <= 0) return;
        Font f = font();
        float o = opacity;
        UIDraw.glass(g, r, o, false);
        Rect in = r.inset(Spacing.XS);
        int width = in.w() - Spacing.SCROLLBAR_WIDTH - Spacing.XXS;
        List<Laid> laid = layout(f, width);
        total = 0;
        for (Laid l : laid) total += l.h() + Spacing.XS;
        total = Math.max(0, total - Spacing.XS);
        int overflow = Math.max(0, total - in.h());
        fromBottom = Math.max(0, Math.min(overflow, fromBottom));
        // не помещается — прижато к последней реплике, помещается — сверху
        int y = overflow == 0 ? in.y() : in.bottom() - total + (int) Math.round(fromBottom);
        g.enableScissor(in.x(), in.y(), in.right(), in.bottom());
        for (Laid l : laid) {
            if (y + l.h() >= in.y() && y <= in.bottom()) draw(g, f, l, in.x(), y, width, o);
            y += l.h() + Spacing.XS;
        }
        g.disableScissor();
        if (overflow > 0) {
            int sbw = Spacing.SCROLLBAR_WIDTH;
            int tx = in.right() - sbw;
            UIDraw.rect(g, Rect.of(tx, in.y(), sbw, in.h()), UIDraw.fade(Styles.Loader.TRACK, o));
            int thumb = Math.max(Spacing.LG, in.h() * in.h() / total);
            int ty = in.y() + (int) ((in.h() - thumb) * (overflow - fromBottom) / overflow);
            UIDraw.rect(g, Rect.of(tx, ty, sbw, thumb), UIDraw.fade(Styles.ScrollBar.THUMB, o));
        }
    }

    private static void draw(GuiGraphics g, Font f, Laid l, int x, int y, int width, float o) {
        Bubble b = l.bubble();
        int step = f.lineHeight + PWPTheme.Text.LINE_GAP;
        if (b.header() == null) {
            for (FormattedCharSequence line : l.lines()) {
                UIDraw.text(g, f, line, x + (width - f.width(line)) / 2, y, UIDraw.fade(PWPTheme.Text.MUTED, o), false);
                y += step;
            }
            return;
        }
        int bx = b.own() ? x + width - l.w() : x;
        UIDraw.rect(g, Rect.of(bx, y, l.w(), l.h()), UIDraw.fade(b.own() ? OWN_BG : OTHER_BG, o));
        int tx = bx + PAD;
        int ty = y + PAD;
        UIDraw.text(
                g,
                f,
                UIDraw.ellipsize(f, b.header(), l.w() - 2 * PAD),
                tx,
                ty,
                UIDraw.fade(b.own() ? PWPTheme.Text.ACCENT : PWPTheme.Text.MUTED, o),
                false);
        ty += step;
        for (FormattedCharSequence line : l.lines()) {
            UIDraw.text(g, f, line, tx, ty, UIDraw.fade(PWPTheme.Text.BODY, o), false);
            ty += step;
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (!isMouseOver(mx, my) || total <= bounds().h() - 2 * Spacing.XS) return false;
        fromBottom = Math.max(0, fromBottom + delta * Spacing.XXL);
        return true;
    }
}
