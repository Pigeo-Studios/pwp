package com.pwp.coreclient.hub;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIAnim;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UISound;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Плитка «Меню PWP»: обложка на всю плитку (картинка карточки или крупный силуэт её значка), снизу — название и «живая
 * строка» (состояние) либо описание. Наведение: плитка чуть приподнимается, светлеет, обложка смещается за мышью и
 * приближается, по низу прорастает жёлтая линия, звучит тихий щелчок. Большая плитка «сейчас» — название вдвое крупнее
 * и пометка «сейчас» сверху.
 */
@OnlyIn(Dist.CLIENT)
public final class HubTile extends UIWidget {
    /** Высота затемнения низа под текст (доля плитки). */
    private static final float SHADE_FRACTION = 0.62F;

    private final PwpHub.Entry entry;
    private final PwpHub.Tile style;
    private final boolean hero;
    private final Runnable onPress;
    private final UIAnim hover = new UIAnim(0F, PWPTheme.Animations.DURATION_NORMAL, UIAnim.EASE_OUT_CUBIC);
    private final UIAnim press = new UIAnim(0F, PWPTheme.Animations.DURATION_PRESS, UIAnim.EASE_OUT_CUBIC);
    private boolean hoverSound;
    private boolean pressed;
    /** Параллакс −1..1 от центра экрана (ставит экран каждый кадр). */
    private float px;

    private float py;
    private Component badge;

    public HubTile(PwpHub.Entry entry, PwpHub.Tile style, boolean hero, Runnable onPress) {
        super(0, 0, 0, 0);
        this.entry = entry;
        this.style = style;
        this.hero = hero;
        this.onPress = onPress;
    }

    public PwpHub.Entry entry() {
        return entry;
    }

    public HubTile badge(Component key) {
        this.badge = key;
        return this;
    }

    public void parallax(float px, float py) {
        this.px = px;
        this.py = py;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        boolean over = isMouseOver(mouseX, mouseY);
        hoverSound = UISound.hoverEdge(hoverSound, over);
        float h = hover.to(over ? 1F : 0F).value();
        float p = press.to(pressed && over ? 1F : 0F).value();
        float a = opacity;
        int lift = Math.round(h * 2F - p * 2F);
        Rect r = Rect.of(x, y - lift, width, height);
        Font font = PWPTheme.Fonts.display();

        // подложка и обложка
        UIDraw.rect(g, r, UIDraw.fade(Colors.lerp(Colors.SURFACE, Colors.SURFACE_LIGHT, h), a));
        g.enableScissor(r.x(), r.y(), r.right(), r.bottom());
        PwpHub.Cover cover = style.cover();
        if (cover != null) {
            cover.draw(g, r, h, a, px, py);
        } else {
            iconCover(g, r, entry.icon(), h, a, px, py);
        }
        // затемнение низа под текст
        int shadeH = Math.round(r.h() * SHADE_FRACTION);
        UIDraw.gradientV(g, Rect.of(r.x(), r.bottom() - shadeH, r.w(), shadeH), 0x00000000, UIDraw.fade(0xE0141311, a));
        g.disableScissor();

        // текст снизу: название (у «сейчас» — ×2), под ним живая строка или описание
        int pad = hero ? Spacing.MD : Spacing.SM;
        int textW = Math.max(1, r.w() - 2 * pad);
        Component live = style.live();
        Component sub = live != null ? live : Component.translatable(entry.descKey());
        int subColor = live != null ? PWPTheme.Text.ACCENT : PWPTheme.Text.MUTED;
        // описание целиком: сколько строк влезает под названием (до четырёх), без «…» посреди фразы
        int lh = font.lineHeight;
        Component full = style.title();
        if (full == null) full = Component.translatable(entry.titleKey());
        int scale = hero && font.width(full) * 2 <= textW ? 2 : 1;
        // длинное название — две строки, а не «Задания и урове…»
        List<FormattedCharSequence> titleLines =
                scale == 1 && font.width(full) > textW ? UIDraw.wrap(font, full, textW, 2) : null;
        int titleH = titleLines != null ? titleLines.size() * lh : (lh - 1) * scale;
        int room = r.h() - 2 * pad - Spacing.XS - titleH - (hero ? lh + Spacing.XS : 0);
        int maxLines = Math.max(1, Math.min(hero ? 3 : 4, room / lh));
        List<FormattedCharSequence> lines = UIDraw.wrap(font, sub, textW, maxLines);
        int y0 = r.bottom() - pad - lines.size() * lh - Spacing.XS - titleH;
        if (titleLines != null) {
            int ty = y0;
            for (FormattedCharSequence tl : titleLines) {
                UIDraw.text(g, font, tl, r.x() + pad, ty, UIDraw.fade(PWPTheme.Text.HEADING, a), true);
                ty += lh;
            }
        } else {
            Component title = UIDraw.ellipsize(font, full, textW / scale);
            UIDraw.textScaled(g, font, title, r.x() + pad, y0, scale, UIDraw.fade(PWPTheme.Text.HEADING, a), true);
        }
        int ly = y0 + titleH + Spacing.XS;
        for (FormattedCharSequence line : lines) {
            UIDraw.text(g, font, line, r.x() + pad, ly, UIDraw.fade(subColor, a), true);
            ly += lh;
        }

        // «сейчас» у главной плитки и клавиша справа сверху
        if (hero) {
            Component now = style.nowLabel();
            if (now == null) now = Component.translatable("pwp_core.hub.now");
            UIDraw.rect(g, Rect.of(r.x(), r.y() + pad, 2, lh), UIDraw.fade(Colors.ACCENT, a));
            UIDraw.text(g, font, now, r.x() + pad, r.y() + pad + 1, UIDraw.fade(PWPTheme.Text.ACCENT, a), true);
        }
        if (badge != null) {
            int bw = font.width(badge) + 2 * Spacing.XS;
            Rect b = Rect.of(r.right() - pad - bw, r.y() + pad - 1, bw, lh + 2);
            UIDraw.rect(g, b, UIDraw.fade(0x99000000, a));
            UIDraw.outline(g, b, UIDraw.fade(0x40FFFFFF, a));
            UIDraw.text(g, font, badge, b.x() + Spacing.XS, b.y() + 2, UIDraw.fade(PWPTheme.Text.MUTED, a), false);
        }

        // жёлтая линия по низу прорастает от левого края при наведении; у «сейчас» видна всегда
        float lineK = hero ? Math.max(0.35F, h) : h;
        int lw = Math.round(r.w() * lineK);
        if (lw > 0) UIDraw.rect(g, Rect.of(r.x(), r.bottom() - 2, lw, 2), UIDraw.fade(Colors.ACCENT, a));
    }

    /** Обложка по умолчанию: крупный силуэт значка справа, едет за мышью и чуть растёт при наведении. */
    public static void iconCover(GuiGraphics g, Rect r, UIIcon icon, float hover, float alpha, float px, float py) {
        if (icon == null) return;
        int base = Math.min(56, Math.min(r.h() - 2 * Spacing.SM, r.w() / 3));
        int size = Math.round(base * (1F + 0.08F * hover));
        int cx = r.right() - Spacing.MD - base / 2 + Math.round(px * 3F);
        int cy = r.y() + Spacing.MD + base / 2 + Math.round(py * 2F);
        int c = UIDraw.fade(Colors.lerp(0x1AFFFFFF, 0x40EBCB35, hover), alpha);
        UIDraw.icon(g, icon, cx - size / 2, cy - size / 2, size, c);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || !isMouseOver(mx, my)) return false;
        pressed = true;
        UISound.click();
        if (onPress != null) onPress.run();
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        boolean was = pressed;
        if (button == 0) pressed = false;
        return was;
    }
}
