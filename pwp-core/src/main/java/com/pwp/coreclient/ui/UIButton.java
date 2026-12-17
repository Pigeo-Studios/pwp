package com.pwp.coreclient.ui;

import com.pwp.coreclient.gui.theme.PWPTheme.Animations;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.layout.Align;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Кнопка UI-кита в тактическом стиле: полупрозрачная заливка + вертикальный блик + 1px
 * обводка, акцентная полоса слева растёт при наведении/выборе. Состояния hover / pressed /
 * selected / disabled с плавными переходами {@link UIAnim} (реальное время).
 *
 * <p>Стили: ACCENT — главная (градиент акцента), DANGER — опасное действие, PRIMARY/DARK —
 * обычные, GHOST — без фона до наведения. Иконка ({@link #icon}) и выравнивание подписи
 * ({@link #align}) — опционально. Клик срабатывает на нажатии (как раньше).
 */
@OnlyIn(Dist.CLIENT)
public class UIButton extends UIWidget {
    public enum Style {
        PRIMARY,
        ACCENT,
        DANGER,
        DARK,
        GHOST,
        /**
         * Главная кнопка экрана «как Squad» (этап 0.3): одна на экран, справа внизу, плоская красная заливка, подпись
         * КАПСОМ («SELECT SPAWN»). Жёлтая главная — {@link #ACCENT}.
         */
        ACTION,
        /** Обычная «как Squad»: контур 1 px белый и «уголок» внизу слева, без заливки. */
        OUTLINE,
        /** Текстовая: только подпись, подчёркивание при наведении. */
        LINK,
        /** Зелёная «вступить/создать» (#2D8834, свод раздел 6): в строке списка 40–60 × 14. */
        JOIN
    }

    /** «Срочно» (свод, раздел 21): кнопка перекрашивается в красную плашку, место и подпись те же. */
    protected boolean urgent;

    protected Component label;
    protected Style style = Style.PRIMARY;
    protected Runnable onPress;
    protected UIIcon icon;
    /** Рамка клавиши перед подписью («[Enter] В лобби»), null — нет; см. {@link #keyHint}. */
    protected Component keyHint;

    protected Align align = Align.CENTER;
    protected boolean selected;
    protected boolean pressed;

    protected final UIAnim hover = new UIAnim(0F, Animations.DURATION_FAST, UIAnim.EASE_OUT_CUBIC);
    protected final UIAnim press = new UIAnim(0F, Animations.DURATION_PRESS, UIAnim.EASE_OUT_CUBIC);
    protected final UIAnim select = new UIAnim(0F, Animations.DURATION_NORMAL, UIAnim.EASE_OUT_CUBIC);
    protected final UIAnim enable = new UIAnim(1F, Animations.DURATION_NORMAL, UIAnim.EASE_OUT_CUBIC);

    /** Цвет иконки и сдвиг контента текущего кадра — для {@link #renderContent}. */
    protected int contentIconColor;

    protected int contentShift;

    public UIButton(int x, int y, int width, int height, Component label, Runnable onPress) {
        super(x, y, width, height);
        this.label = label;
        this.onPress = onPress;
    }

    /** Кнопка стандартной высоты {@link Spacing#BUTTON_HEIGHT}. */
    public UIButton(int x, int y, int width, Component label, Runnable onPress) {
        this(x, y, width, Spacing.BUTTON_HEIGHT, label, onPress);
    }

    /** Кнопка без позиции — положение задаёт лейаут через {@link #setBounds(Rect)}. */
    public UIButton(Component label, Runnable onPress) {
        this(0, 0, 0, Spacing.BUTTON_HEIGHT, label, onPress);
    }

    public UIButton style(Style style) {
        this.style = style;
        return this;
    }

    public UIButton label(Component label) {
        this.label = label;
        return this;
    }

    public Component label() {
        return label;
    }

    public UIButton icon(UIIcon icon) {
        this.icon = icon;
        return this;
    }

    /**
     * Клавиша кнопки — рамка клавиши ({@code HudPrompt.key}) перед подписью вместо значка. Подпись клавиши — только
     * {@link KeyNames#of}; null — убрать.
     */
    public UIButton keyHint(Component key) {
        this.keyHint = key;
        return this;
    }

    /** Ширина места под рамку клавиши с отступом до подписи (0 — клавиши нет). */
    private int keyBlock() {
        return keyHint == null ? 0 : com.pwp.coreclient.ui.hud.HudPrompt.keyWidth(font(), keyHint) + Spacing.SM;
    }

    /** START — подпись слева (меню), CENTER — по центру. */
    public UIButton align(Align align) {
        this.align = align == Align.END ? Align.END : (align == Align.START ? Align.START : Align.CENTER);
        return this;
    }

    public UIButton selected(boolean selected) {
        this.selected = selected;
        return this;
    }

    public boolean isSelected() {
        return selected;
    }

    public boolean isPressed() {
        return pressed;
    }

    /** Витрина и превью: рисовать как наведённую без мыши ({@code core.styleguide}). */
    protected boolean hoverPreview;
    /** Мышь была над кнопкой в прошлом кадре — для звука наведения. */
    private boolean hoverSound;

    public UIButton hoverPreview(boolean hoverPreview) {
        this.hoverPreview = hoverPreview;
        return this;
    }

    public UIButton urgent(boolean urgent) {
        this.urgent = urgent;
        return this;
    }

    public boolean isUrgent() {
        return urgent;
    }

    /** Ширина по своду (раздел 6): подпись + 16; иконка — ещё 16 + 4. */
    public int squadWidth() {
        // те же поля, что в renderContent: по 8 слева/справа, у подписи не по центру — ещё полоса выбора слева
        // (без неё «Назад» выходил «Наз…», проверка 02.12)
        int w = font().width(label)
                + Styles.Control.SQUAD_BUTTON_PAD
                + (align == Align.CENTER ? 0 : Spacing.ACCENT_BAR_SELECTED);
        if (keyHint != null) w += keyBlock();
        else if (icon != null) w += Spacing.ICON_SIZE + Spacing.SM;
        return w;
    }

    /**
     * Ширина кнопки действия справа внизу: не уже 125; короткая подпись — 125–140 по тексту, длинная (ru/uk) — по
     * подписи, чтобы не резать «…».
     */
    public int actionWidth() {
        return Math.max(Styles.Control.ACTION_W_MIN, squadWidth());
    }

    /**
     * Ширина кнопки в строке списка: подпись + 16, обычно 40–60; длинная подпись (ru «ВСТУПИТЬ») — по подписи, не «…»
     * (часть III свода: смысловой текст не режется).
     */
    public int rowWidth() {
        return Math.max(Styles.Control.ROW_BUTTON_W_MIN, squadWidth());
    }

    /** Стили «как Squad» нажатием не сдвигают подпись (свод, раздел 21: «подложка темнее, без сдвига»). */
    private boolean squadStyle() {
        return style == Style.ACTION || style == Style.OUTLINE || style == Style.LINK || style == Style.JOIN || urgent;
    }

    /**
     * Строки подписи, если она не влезает в одну и кнопка достаточно высока для двух: перенос по словам. {@code null} —
     * рисуем одной строкой (влезает, кнопка низкая, слово шире кнопки или нужно больше двух строк — тогда «…»).
     */
    private java.util.List<String> wrappedLines(net.minecraft.client.gui.Font font, int availW) {
        if (availW <= 0 || height < 2 * font.lineHeight + 2 || font.width(label) <= availW) return null;
        String text = label.getString();
        for (String word : text.split(" +")) {
            if (font.width(word) > availW) return null;
        }
        java.util.List<String> lines = com.pwp.coreclient.ui.layout.TextFit.wrap(text, availW, 0, font::width);
        return lines.size() == 2 ? lines : null;
    }

    /** Ширина «по контенту»: иконка + подпись + поля. */
    public int preferredWidth() {
        int w = font().width(label) + 2 * Spacing.MD + Spacing.ACCENT_BAR_SELECTED;
        if (keyHint != null) w += keyBlock();
        else if (icon != null) w += Spacing.ICON_SIZE + Spacing.SM;
        return w;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        boolean hovered = enabled && (hoverPreview || isMouseOver(mouseX, mouseY));
        hoverSound = UISound.hoverEdge(hoverSound, hovered && !hoverPreview);
        if (!enabled) pressed = false;
        float h = hover.to(hovered ? 1F : 0F).value();
        float p = press.to(pressed && hovered ? 1F : 0F).value();
        float s = select.to(selected ? 1F : 0F).value();
        float e = enable.to(enabled ? 1F : 0F).value();
        float o = opacity;
        Rect r = bounds();

        int text;
        if (urgent)
            text = renderFlat(
                    g,
                    r,
                    h,
                    p,
                    e,
                    Styles.Control.URGENT_BG,
                    Styles.Control.ACTION_BG_HOVER,
                    Styles.Control.URGENT_TEXT);
        else
            switch (style) {
                case ACTION -> text = renderFlat(
                        g,
                        r,
                        h,
                        p,
                        e,
                        Styles.Control.ACTION_BG,
                        Styles.Control.ACTION_BG_HOVER,
                        Styles.Control.ACTION_TEXT);
                case JOIN -> text = renderFlat(
                        g, r, h, p, e, Styles.Control.JOIN_BG, Styles.Control.JOIN_BG_HOVER, Styles.Control.JOIN_TEXT);
                case ACCENT -> text = renderFilled(
                        g,
                        r,
                        h,
                        p,
                        e,
                        Styles.Control.PRIMARY_TOP,
                        Styles.Control.PRIMARY_BOTTOM,
                        Styles.Control.PRIMARY_TOP_HOVER,
                        Styles.Control.PRIMARY_BOTTOM_HOVER,
                        Styles.Control.PRIMARY_BORDER,
                        Styles.Control.PRIMARY_TEXT);
                case DANGER -> text = renderFilled(
                        g,
                        r,
                        h,
                        p,
                        e,
                        Styles.Control.DANGER_TOP,
                        Styles.Control.DANGER_BOTTOM,
                        Styles.Button.DANGER_HOVER,
                        Styles.Button.DANGER_PRESSED,
                        Styles.Control.DANGER_BORDER,
                        Styles.Control.TEXT_HOVER);
                case OUTLINE -> text = renderOutline(g, r, h, p, s, e);
                case LINK -> text = renderLink(g, r, h, s, e);
                case DARK -> text = renderDark(g, r, h, p, s, e);
                default -> text = renderGlass(g, r, h, p, s, e);
            }
        contentShift = squadStyle() ? 0 : Math.round(Spacing.PRESS_SHIFT * p);
        // проверка наложений: кнопка — кликабельный контейнер, её подпись — смысловой текст (без «…»)
        if (UIAudit.ON) {
            UIAudit.box(g, com.pwp.coreclient.ui.layout.LayoutAudit.Kind.BUTTON, r.x(), r.y(), r.w(), r.h());
            UIAudit.meaning(true);
        }
        renderContent(g, UIDraw.fade(text, o));
        if (UIAudit.ON) UIAudit.meaning(false);
    }

    /**
     * Плоская заливка «как Squad» (ACTION, JOIN, «срочно»): без градиента, блика и рамки; наведение светлее, нажатие
     * темнее, недоступная — та же заливка на 40 % (свод, раздел 6).
     */
    private int renderFlat(GuiGraphics g, Rect r, float h, float p, float e, int bg, int bgHover, int text) {
        float o = opacity;
        int c = Colors.lerp(bg, bgHover, h);
        c = Colors.lerp(c, Styles.Control.BG_PRESSED, p * 0.35F);
        float dim = Styles.Control.DISABLED_FILL_ALPHA + (1F - Styles.Control.DISABLED_FILL_ALPHA) * e;
        UIDraw.rect(g, r, UIDraw.fade(c, o * dim));
        int t = Colors.multiplyAlpha(text, dim);
        contentIconColor = UIDraw.fade(t, o);
        return t;
    }

    /** Залитая кнопка (ACCENT/DANGER): вертикальный градиент, светлая кромка сверху. */
    private int renderFilled(
            GuiGraphics g,
            Rect r,
            float h,
            float p,
            float e,
            int top,
            int bottom,
            int topHover,
            int bottomHover,
            int border,
            int text) {
        float o = opacity;
        int t = Colors.lerp(top, topHover, h);
        int b = Colors.lerp(bottom, bottomHover, h);
        // нажатие — темнее, выключено — серое
        t = Colors.lerp(t, Styles.Control.BG_PRESSED, p * 0.35F);
        b = Colors.lerp(b, Styles.Control.BG_PRESSED, p * 0.35F);
        t = Colors.lerp(Styles.Control.BG_DISABLED, t, e);
        b = Colors.lerp(Styles.Control.BG_DISABLED, b, e);
        int br = Colors.lerp(Styles.Control.BORDER_DISABLED, Colors.lerp(Colors.withAlpha(border, 0x99), border, h), e);
        UIDraw.gradientV(g, r, UIDraw.fade(t, o), UIDraw.fade(b, o));
        UIDraw.hline(g, r.x() + 1, r.right() - 1, r.y() + 1, UIDraw.fade(Styles.Glass.HIGHLIGHT, o * e));
        UIDraw.outline(g, r, UIDraw.fade(br, o));
        contentIconColor = UIDraw.fade(Colors.lerp(Styles.Control.TEXT_DISABLED, text, e), o);
        return Colors.lerp(Styles.Control.TEXT_DISABLED, text, e);
    }

    /** Стеклянная кнопка (PRIMARY/DARK/GHOST) с акцентной полосой. */
    private int renderGlass(GuiGraphics g, Rect r, float h, float p, float s, float e) {
        float o = opacity;
        boolean ghost = style == Style.GHOST;
        int base = ghost ? Colors.withAlpha(Styles.Control.BG, 0) : Styles.Control.BG;
        int bg = Colors.lerp(base, Styles.Control.BG_HOVER, h);
        bg = Colors.lerp(bg, Styles.Control.BG_SELECTED, s);
        bg = Colors.lerp(bg, Styles.Control.BG_PRESSED, p);
        bg = Colors.lerp(Styles.Control.BG_DISABLED, bg, e);
        int borderBase = ghost ? Colors.withAlpha(Styles.Control.BORDER, 0) : Styles.Control.BORDER;
        int border = Colors.lerp(borderBase, Styles.Control.BORDER_HOVER, h);
        border = Colors.lerp(border, Styles.Control.BORDER_SELECTED, s);
        border = Colors.lerp(Styles.Control.BORDER_DISABLED, border, e);

        UIDraw.rect(g, r, UIDraw.fade(bg, o));
        float sheen = ghost ? Math.max(h, s) : 1F;
        UIDraw.gradientV(
                g,
                r,
                UIDraw.fade(Styles.Control.SHEEN_TOP, o * sheen * e),
                UIDraw.fade(Styles.Control.SHEEN_BOTTOM, o));
        UIDraw.outline(g, r, UIDraw.fade(border, o));

        float bar = Math.max(h * Spacing.ACCENT_BAR, s * Spacing.ACCENT_BAR_SELECTED) * e;
        int barW = Math.round(bar);
        if (barW > 0) {
            UIDraw.accentBar(g, r.x(), r.y(), r.h(), barW, UIDraw.fade(Styles.Control.ACCENT_BAR, o));
        }

        int textBase = ghost ? Styles.Control.SUBTEXT : Styles.Control.TEXT;
        int text = Colors.lerp(textBase, Styles.Control.TEXT_HOVER, Math.max(h, s));
        text = Colors.lerp(Styles.Control.TEXT_DISABLED, text, e);
        int iconColor = Colors.lerp(Styles.Control.ICON, Styles.Control.ICON_HOVER, Math.max(h, s));
        contentIconColor = UIDraw.fade(Colors.lerp(Styles.Control.TEXT_DISABLED, iconColor, e), o);
        return text;
    }

    /** Обычная кнопка «как Squad»: контур 1 px, «уголок» внизу слева, подложка только при наведении/выборе. */
    private int renderOutline(GuiGraphics g, Rect r, float h, float p, float s, float e) {
        float o = opacity;
        float lit = Math.max(h, s);
        int bg = Colors.lerp(Styles.Control.OUTLINE_BG, Styles.Control.OUTLINE_BG_HOVER, lit);
        bg = Colors.lerp(bg, Styles.Control.BG_PRESSED, p * 0.5F);
        bg = Colors.lerp(Colors.withAlpha(Styles.Control.OUTLINE_BG, 0), bg, e);
        int border = Colors.lerp(Styles.Control.OUTLINE_BORDER, Styles.Control.OUTLINE_BORDER_HOVER, lit);
        border = Colors.lerp(border, Styles.Control.BORDER_SELECTED, s);
        border = Colors.lerp(Styles.Control.BORDER_DISABLED, border, e);
        UIDraw.rect(g, r, UIDraw.fade(bg, o));
        UIDraw.outline(g, r, UIDraw.fade(border, o));
        // «уголок» внизу слева (A_0820_deploy.jpg): две короткие черты внутрь по краю
        int len = Math.min(Styles.Control.OUTLINE_CORNER_LEN, Math.min(r.w(), r.h()) / 3);
        int cw = Styles.Control.OUTLINE_CORNER_W;
        int corner = UIDraw.fade(Colors.lerp(Styles.Control.BORDER_DISABLED, Styles.Control.OUTLINE_CORNER, e), o);
        if (len > cw) {
            g.fill(r.x(), r.bottom() - cw, r.x() + len, r.bottom(), corner);
            g.fill(r.x(), r.bottom() - len, r.x() + cw, r.bottom(), corner);
        }
        int text = Colors.lerp(Styles.Control.TEXT, Styles.Control.TEXT_HOVER, lit);
        text = Colors.lerp(Styles.Control.TEXT_DISABLED, text, e);
        int iconColor = Colors.lerp(Styles.Control.ICON, Styles.Control.TEXT_HOVER, lit);
        contentIconColor = UIDraw.fade(Colors.lerp(Styles.Control.TEXT_DISABLED, iconColor, e), o);
        return text;
    }

    /** Текстовая кнопка: без фона и рамки, подчёркивание при наведении/выборе. */
    private int renderLink(GuiGraphics g, Rect r, float h, float s, float e) {
        float o = opacity;
        float lit = Math.max(h, s);
        int text = Colors.lerp(Styles.Control.LINK_TEXT, Styles.Control.LINK_TEXT_HOVER, lit);
        text = Colors.lerp(Styles.Control.TEXT_DISABLED, text, e);
        if (lit > 0.01F && e > 0.5F) {
            var font = font();
            // та же геометрия, что в renderContent (без иконки)
            int pad = Spacing.SM + (align == Align.CENTER ? 0 : Spacing.ACCENT_BAR_SELECTED);
            int innerW = Math.max(0, r.w() - pad - Spacing.SM);
            Component shown = UIDraw.ellipsize(font, label, innerW);
            int tw = font.width(shown);
            int x0 = r.x() + pad + align.offset(innerW, tw);
            int y = r.y() + (r.h() + font.lineHeight) / 2 + 1;
            UIDraw.hline(g, x0, x0 + tw, y, UIDraw.fade(Styles.Control.LINK_UNDERLINE, o * lit));
        }
        contentIconColor = UIDraw.fade(text, o);
        return text;
    }

    /** Тёмная кнопка: плотная заливка без рамки, рамка проявляется при наведении; подпись второстепенная. */
    private int renderDark(GuiGraphics g, Rect r, float h, float p, float s, float e) {
        float o = opacity;
        int bg = Colors.lerp(Styles.Control.DARK_BG, Styles.Control.DARK_BG_HOVER, h);
        bg = Colors.lerp(bg, Styles.Control.BG_SELECTED, s);
        bg = Colors.lerp(bg, Styles.Control.BG_PRESSED, p);
        bg = Colors.lerp(Styles.Control.BG_DISABLED, bg, e);
        int border = Colors.lerp(Styles.Control.DARK_BORDER, Styles.Control.DARK_BORDER_HOVER, h);
        border = Colors.lerp(border, Styles.Control.BORDER_SELECTED, s);
        border = Colors.lerp(Styles.Control.BORDER_DISABLED, border, e);
        UIDraw.rect(g, r, UIDraw.fade(bg, o));
        UIDraw.outline(g, r, UIDraw.fade(border, o));
        int barW = Math.round(Math.max(h * Spacing.ACCENT_BAR, s * Spacing.ACCENT_BAR_SELECTED) * e);
        if (barW > 0) UIDraw.accentBar(g, r.x(), r.y(), r.h(), barW, UIDraw.fade(Styles.Control.ACCENT_BAR, o));
        int text = Colors.lerp(Styles.Control.DARK_TEXT, Styles.Control.TEXT_HOVER, Math.max(h, s));
        text = Colors.lerp(Styles.Control.TEXT_DISABLED, text, e);
        int iconColor = Colors.lerp(Styles.Control.ICON, Styles.Control.ICON_HOVER, Math.max(h, s));
        contentIconColor = UIDraw.fade(Colors.lerp(Styles.Control.TEXT_DISABLED, iconColor, e), o);
        return text;
    }

    /** Подпись в прошлом кадре не влезла и показана с «…»: полный текст — во всплывающей подсказке. */
    private boolean labelCut;

    /**
     * Своя подсказка, а если её нет и подпись обрезана — полный текст подписи: на узких кнопках (GUI 3, длинные
     * переводы) иначе было не узнать, что за «Сбросить…».
     */
    @Override
    public UITooltip.Content tooltip() {
        UITooltip.Content own = super.tooltip();
        if (own != null || !labelCut || label == null) return own;
        return UITooltip.Content.of(label);
    }

    /**
     * Содержимое кнопки: иконка + подпись с «…» по ширине. Подпись важнее иконки: не влезает целиком — иконка
     * уступает ей место (раньше на GUI 3 оставалась иконка и «Исключ…»).
     */
    protected void renderContent(GuiGraphics g, int textColor) {
        if (keyHint != null) {
            renderKeyContent(g, textColor);
            return;
        }
        var font = font();
        int pad = Spacing.SM + (align == Align.CENTER ? 0 : Spacing.ACCENT_BAR_SELECTED);
        Rect inner = bounds().inset(pad, 0, Spacing.SM, 0).translate(0, contentShift);
        int iconSize = Spacing.ICON_SIZE;
        boolean showIcon = icon != null && height >= iconSize + 2 * Spacing.XXS && inner.w() > iconSize * 2;
        int labelW = label == null ? 0 : font.width(label);
        if (showIcon && labelW > 0 && iconSize + Spacing.SM + labelW > inner.w()) showIcon = false;
        int iconBlock = showIcon ? iconSize + Spacing.SM : 0;
        // подпись не влезает рядом с иконкой — иконка (украшение) уступает место тексту, а не режет его «…»
        if (showIcon && font.width(label) > inner.w() - iconBlock) {
            showIcon = false;
            iconBlock = 0;
        }
        // длинная подпись в кнопке повыше двух строк — переносится по словам (смысл не режется «…»)
        java.util.List<String> lines = wrappedLines(font, inner.w() - iconBlock);
        if (lines != null) {
            int lh = font.lineHeight;
            int blockH = lines.size() * lh;
            int ty = inner.y() + (height - blockH) / 2 + 1;
            if (showIcon) {
                UIDraw.icon(g, icon, inner.x(), inner.y() + (height - iconSize) / 2, iconSize, contentIconColor);
            }
            int availW = inner.w() - iconBlock;
            for (String line : lines) {
                int lw = font.width(line);
                int lx = inner.x() + iconBlock + align.offset(availW, lw);
                UIDraw.text(
                        g,
                        font,
                        Component.literal(line).withStyle(label.getStyle()),
                        lx,
                        ty,
                        textColor,
                        style != Style.ACCENT && !squadStyle());
                ty += lh;
            }
            return;
        }
        Component shown = UIDraw.ellipsize(font, label, inner.w() - iconBlock);
        labelCut = labelW > inner.w() - iconBlock;
        int contentW = iconBlock + font.width(shown);
        int startX = inner.x() + align.offset(inner.w(), contentW);
        int textY = inner.y() + (height - font.lineHeight) / 2 + 1;
        if (showIcon) {
            UIDraw.icon(g, icon, startX, inner.y() + (height - iconSize) / 2, iconSize, contentIconColor);
        }
        // тень — только у прежних стилей; «как Squad» на панели текст без тени (свод, раздел 3)
        UIDraw.text(g, font, shown, startX + iconBlock, textY, textColor, style != Style.ACCENT && !squadStyle());
    }

    /** Содержимое с клавишей: рамка клавиши + подпись одной строкой (с «…»), блок по выравниванию. */
    private void renderKeyContent(GuiGraphics g, int textColor) {
        var font = font();
        int pad = Spacing.SM + (align == Align.CENTER ? 0 : Spacing.ACCENT_BAR_SELECTED);
        Rect inner = bounds().inset(pad, 0, Spacing.SM, 0).translate(0, contentShift);
        int capW = com.pwp.coreclient.ui.hud.HudPrompt.keyWidth(font, keyHint);
        int block = capW + Spacing.SM;
        // подпись не влезает вместе с клавишей — клавиша уступает место (смысл подписи важнее)
        boolean showKey = label == null || font.width(label) + block <= inner.w();
        int keyW = showKey ? block : 0;
        Component shown = label == null ? Component.empty() : UIDraw.ellipsize(font, label, inner.w() - keyW);
        labelCut = label != null && font.width(label) > inner.w() - keyW;
        int startX = inner.x() + align.offset(inner.w(), keyW + font.width(shown));
        if (showKey) {
            int s = com.pwp.coreclient.ui.hud.HudTheme.PROMPT_KEY;
            com.pwp.coreclient.ui.hud.HudPrompt.key(
                    g, font, startX, inner.y() + (height - s) / 2, keyHint, enabled, opacity);
        }
        int textY = inner.y() + (height - font.lineHeight) / 2 + 1;
        UIDraw.text(g, font, shown, startX + keyW, textY, textColor, style != Style.ACCENT && !squadStyle());
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (!enabled || button != 0 || !isMouseOver(mx, my)) return false;
        pressed = true;
        UISound.click();
        if (onPress != null) onPress.run();
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        boolean was = pressed;
        if (button == 0) pressed = false;
        return was && button == 0;
    }
}
