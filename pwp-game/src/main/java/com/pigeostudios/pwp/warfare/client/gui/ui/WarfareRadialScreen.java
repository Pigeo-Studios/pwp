package com.pigeostudios.pwp.warfare.client.gui.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.pigeostudios.pwp.warfare.item.RallyItem;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.UIAnim;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.layout.RadialLayout;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.coreclient.ui.layout.TextFit;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.joml.Matrix4f;

/**
 * Общая база всех радиальных меню warfare (рация, оборона, стены, установки, снабжение FOB/ящика,
 * тактические маркеры). Наследник отдаёт только СПИСОК пунктов ({@link #entries()}, пересобирается
 * каждый кадр — кулдауны/материалы живые); геометрия, hit-test, анимации и рисование — здесь.
 *
 * <p>Раскладка: пункт 0 — вверху, далее по часовой стрелке; сектор i занимает
 * [i·step − step/2, i·step + step/2] от «вверх». Пункт выбирается при расстоянии от центра больше
 * мёртвой зоны (как в прежних радиалках — без внешнего предела). Опционально — действие центра
 * ({@link #centerAction()}), правый клик — {@link #onBack()}.
 */
@OnlyIn(Dist.CLIENT)
public abstract class WarfareRadialScreen extends Screen {
    private static final int ARC_STEPS = 32;

    /**
     * Пункт радиалки.
     *
     * @param detail вторая строка (стоимость, кулдаун) или null
     * @param accent цвет иконки/акцента пункта
     * @param warn красная подсветка (кулдаун/нет материалов), но клик проходит (как раньше)
     * @param action действие; null — пункт выключен (клик поглощается, меню не закрывается)
     * @param hold пункт «удерживать» (запуск мотора и т.п.): кольцо прогресса, отпустил — отмена; null — обычный клик
     */
    public record Entry(
            Component label, WarfareIcon icon, Component detail, int accent, boolean warn, Runnable action, Hold hold) {
        public Entry(Component label, WarfareIcon icon, Component detail, int accent, boolean warn, Runnable action) {
            this(label, icon, detail, accent, warn, action, null);
        }

        public static Entry of(Component label, WarfareIcon icon, Runnable action) {
            return new Entry(label, icon, null, Colors.ACCENT, false, action);
        }

        /** Пункт с удержанием ЛКМ (см. {@link Hold}). */
        public static Entry hold(Component label, WarfareIcon icon, Hold hold) {
            return new Entry(label, icon, null, Colors.ACCENT, false, null, hold);
        }

        public Entry detail(Component d) {
            return new Entry(label, icon, d, accent, warn, action, hold);
        }

        public Entry accent(int c) {
            return new Entry(label, icon, detail, c, warn, action, hold);
        }

        public Entry warn(boolean w) {
            return new Entry(label, icon, detail, accent, w, action, hold);
        }

        public boolean enabled() {
            return action != null || hold != null;
        }
    }

    /**
     * Пункт с удержанием: ЛКМ зажата на пункте — {@link #start}, отпустил или увёл курсор до конца — {@link #cancel}.
     * Прогресс ({@link #progress}, 0..1) — от источника правды (сервер), меню рисует кольцо по сектору и в центре.
     */
    public interface Hold {
        void start();

        void cancel();

        float progress();

        /** Удержание закончено (действие выполнено) — меню перестаёт считать его активным. */
        default boolean done() {
            return progress() >= 1F;
        }
    }

    private final UIAnim open = new UIAnim(0F, PWPTheme.Animations.DURATION_FAST, UIAnim.EASE_OUT_CUBIC);
    private final List<UIAnim> hover = new ArrayList<>();
    private final UIAnim centerHover = new UIAnim(0F, PWPTheme.Animations.DURATION_FAST, UIAnim.EASE_OUT_CUBIC);
    /** Переход в другую радиалку — не проигрывать анимацию «закрыть» рации. */
    private boolean switching;
    /** Тест-стенд: клики по пунктам ничего не выполняют (никаких пакетов). */
    private boolean preview;
    /** Индекс удерживаемого пункта (-1 — нет). */
    private int holding = -1;

    private Hold activeHold;

    protected WarfareRadialScreen(Component title) {
        super(title);
    }

    /** Тест-стенд UI: пункты рисуются, но клики не выполняют действий. */
    public WarfareRadialScreen asPreview() {
        this.preview = true;
        return this;
    }

    /** Пункты по часовой стрелке от верхнего. */
    protected abstract List<Entry> entries();

    /** Действие клика в центр (null — нет). */
    protected Runnable centerAction() {
        return null;
    }

    /** Подпись центра, когда ничего не наведено (по умолчанию — заголовок). */
    protected Component centerText() {
        return title;
    }

    /** Вторая строка центра (материалы и т.п.) или null. */
    protected Component centerInfo() {
        return null;
    }

    /** Правый клик (по умолчанию — ничего, как у радиалок без родителя). */
    protected boolean onBack() {
        return false;
    }

    /** Проигрывать анимацию рации (deploy/close) при открытии/закрытии. */
    protected boolean radioAnimations() {
        return false;
    }

    /** Открыть другую радиалку без анимации «закрыть» рации. */
    protected void switchTo(Screen next) {
        switching = true;
        Minecraft.getInstance().setScreen(next);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        super.init();
        open.snap(0F);
        open.to(1F);
        if (radioAnimations()) triggerRadioAnim("deploy");
    }

    @Override
    public void onClose() {
        if (radioAnimations() && !switching) triggerRadioAnim("close");
        super.onClose();
    }

    private void triggerRadioAnim(String animName) {
        var mc = Minecraft.getInstance();
        if (mc.player != null) {
            ItemStack stack = mc.player.getMainHandItem();
            if (stack.getItem() instanceof RallyItem radio) {
                long instanceId = stack.getOrCreateTag().getLong("GeckoLibID");
                radio.triggerAnim(mc.player, instanceId, "RadioController", animName);
            }
        }
    }

    // ================================================================ геометрия

    private int cx() {
        return width / 2;
    }

    private int cy() {
        return height / 2;
    }

    /** Внешний радиус под текущие подписи (пересчитывается каждый кадр в {@link #render}). */
    private float fitOuter;

    private float outer() {
        float base = Math.max(
                WTheme.RADIAL_OUTER_MIN,
                Math.min(WTheme.RADIAL_OUTER_MAX, Math.min(width, height) * WTheme.RADIAL_OUTER_FRACTION));
        // рост под текст — не больше чем в 1.35 раза от обычного предела, и в пределах экрана
        float limit = Math.min(
                Math.min(width, height) / 2F - Spacing.SM - WTheme.RADIAL_GROW, WTheme.RADIAL_OUTER_MAX * 1.35F);
        return Math.min(Math.max(base, fitOuter), limit);
    }

    /**
     * Радиус, при котором самая длинная подпись встаёт в 2 строки внутри своего сектора. Вторая строка (стоимость,
     * причина отказа) радиус не раздувает — она сокращается, полностью видна в центре при наведении.
     */
    private float fitFor(List<Entry> list) {
        int n = list.size();
        if (n == 0) return 0F;
        int need = 0;
        double step = 360.0 / n;
        // самое длинное слово каждого пункта — на его месте, с высотой блока, как в drawLabel: иначе у боковых секторов
        // слово рвалось по буквам («Логисти / ка») при свободном месте на экране (UX-аудит 30.11)
        float byWord = 0F;
        for (int i = 0; i < n; i++) {
            Entry e = list.get(i);
            String l = e.label().getString();
            need = Math.max(need, RadialLayout.need(font.width(l), longestWord(l), LABEL_LINES));
            int blockH = (e.icon() != null ? Spacing.ICON_SIZE_MED + Spacing.XXS : 0)
                    + (LABEL_LINES + (e.detail() != null ? 1 : 0)) * (font.lineHeight + 1);
            byWord = Math.max(
                    byWord,
                    RadialLayout.outerForLabel(
                            longestWord(l), step, i * step, blockH, WTheme.RADIAL_INNER_RATIO, 0F, 4096F));
        }
        float byChord = RadialLayout.outerFor(need, step, WTheme.RADIAL_INNER_RATIO, 0F, Float.MAX_VALUE);
        // боковые секторы (от 3 пунктов): подпись поперёк кольца — кольцо не тоньше её
        if (n < 3) return Math.max(byChord, byWord);
        return Math.max(
                Math.max(byChord, byWord),
                RadialLayout.outerForRing(need, WTheme.RADIAL_INNER_RATIO, 0F, Float.MAX_VALUE));
    }

    private int longestWord(String s) {
        int w = 0;
        for (String word : s.split(" +")) w = Math.max(w, font.width(word));
        return w;
    }

    private static final int LABEL_LINES = 2;
    /** Мельче этого подпись сектора не ужимается (дальше — перенос по буквам, как раньше). */
    private static final float LABEL_MIN_SCALE = 0.6F;
    /** Причина/стоимость в центре — до 3 строк (в секторе она сокращена). */
    private static final int CENTER_SUB_LINES = 3;

    private float inner() {
        return outer() * WTheme.RADIAL_INNER_RATIO;
    }

    /** Индекс пункта под курсором; -1 — в центре; -2 — центр с действием. */
    private int hovered(double mx, double my, int n) {
        double dx = mx - cx();
        double dy = my - cy();
        double dist = Math.sqrt(dx * dx + dy * dy);
        if (centerAction() != null && dist < inner()) return -2;
        if (dist <= WTheme.RADIAL_DEADZONE || n == 0) return -1;
        double angle = Math.toDegrees(Math.atan2(dx, -dy));
        if (angle < 0) angle += 360.0;
        double step = 360.0 / n;
        return (int) Math.floor((angle + step / 2) / step) % n;
    }

    // ================================================================ рисование

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        List<Entry> list = entries();
        int n = list.size();
        fitOuter = fitFor(list);
        while (hover.size() < n) hover.add(new UIAnim(0F, PWPTheme.Animations.DURATION_FAST, UIAnim.EASE_OUT_CUBIC));
        float a = open.value();

        UIDraw.gradientV(
                g,
                Rect.screen(width, height),
                UIDraw.fade(WTheme.RADIAL_SCRIM_TOP, a),
                UIDraw.fade(WTheme.RADIAL_SCRIM_BOTTOM, a));
        UIDraw.vignette(g, width, height, UIDraw.fade(Styles.Backdrop.VIGNETTE, a), Styles.Backdrop.VIGNETTE_FRACTION);

        int hov = hovered(mx, my, n);
        float r1 = outer() * (0.85F + 0.15F * a);
        float r0 = inner();
        double step = n > 0 ? 360.0 / n : 360.0;
        double gap = n > 1 ? Math.min(WTheme.RADIAL_GAP_DEG, step * 0.08) : 0;

        // кольцо-подложка (тень) под секторами
        arc(g, cx(), cy(), r0 - 1, r1 + WTheme.RADIAL_GROW + 2, 0, 360, UIDraw.fade(WTheme.RADIAL_RING_SHADOW, a));
        for (int i = 0; i < n; i++) {
            Entry e = list.get(i);
            float h = hover.get(i).to(i == hov ? 1F : 0F).value();
            double c = i * step;
            double a0 = c - step / 2 + gap;
            double a1 = c + step / 2 - gap;
            float grow = r1 + h * WTheme.RADIAL_GROW;
            int base = !e.enabled()
                    ? Styles.Radial.SECTOR_DISABLED
                    : Colors.lerp(Styles.Radial.SECTOR, Styles.Radial.SECTOR_HOVER, h);
            if (e.warn()) base = Colors.lerp(base, Colors.withAlpha(WTheme.STATUS_BAD, 0x66), 0.5F);
            arc(g, cx(), cy(), r0, grow, a0, a1, UIDraw.fade(base, a));
            // внутренний блик к центру и тонкая кромка
            arc(g, cx(), cy(), grow - 1, grow, a0, a1, UIDraw.fade(Styles.Glass.BORDER, a));
            arc(g, cx(), cy(), r0, r0 + 1, a0, a1, UIDraw.fade(Styles.Glass.HIGHLIGHT, a));
            int edge = e.warn() ? WTheme.STATUS_BAD : (e.enabled() ? e.accent() : Colors.TEXT_DIM);
            if (h > 0.01F) arc(g, cx(), cy(), grow - WTheme.RADIAL_EDGE, grow, a0, a1, UIDraw.fade(edge, a * h));
            if (e.hold() != null && i == holding) {
                // прогресс удержания — полоса по внешнему краю сектора
                float p = Math.max(0F, Math.min(1F, e.hold().progress()));
                arc(g, cx(), cy(), grow + 1, grow + 1 + WTheme.RADIAL_HOLD_W, a0, a1, UIDraw.fade(0x66000000, a));
                if (p > 0F)
                    arc(
                            g,
                            cx(),
                            cy(),
                            grow + 1,
                            grow + 1 + WTheme.RADIAL_HOLD_W,
                            a0,
                            a0 + (a1 - a0) * p,
                            UIDraw.fade(e.accent(), a));
            }
            drawLabel(g, e, c, step, r0, grow, h, a);
        }
        drawCenter(g, list, hov, r0, a);
        tickHold(list, hov);
    }

    /** Удержание: курсор ушёл с пункта — отмена; действие закончилось — сброс. */
    private void tickHold(List<Entry> list, int hov) {
        if (activeHold == null) return;
        if (activeHold.done()) {
            activeHold = null;
            holding = -1;
            return;
        }
        if (hov != holding || holding >= list.size() || list.get(holding).hold() == null) cancelHold();
    }

    private void cancelHold() {
        if (activeHold != null) activeHold.cancel();
        activeHold = null;
        holding = -1;
    }

    private void drawLabel(
            GuiGraphics g, Entry e, double centerDeg, double step, float r0, float r1, float h, float a) {
        double rad = Math.toRadians(centerDeg);
        float mid = (r0 + r1) / 2F;
        int lx = cx() + (int) Math.round(Math.sin(rad) * mid);
        int ly = cy() - (int) Math.round(Math.cos(rad) * mid);
        boolean big = r1 - r0 >= WTheme.RADIAL_BIG_ICON_MIN;
        int is = big ? Spacing.ICON_SIZE_MED : Spacing.ICON_SIZE;
        // ширина — с учётом угла сектора и высоты блока: подпись не упирается в кромку сектора
        int estH = (e.icon() != null ? is + Spacing.XXS : 0)
                + (LABEL_LINES + (e.detail() != null ? 1 : 0)) * (font.lineHeight + 1);
        int maxW = RadialLayout.labelWidthAt(mid, step, r1 - r0, centerDeg, estH);
        // слово шире сектора (GUI 4: «Тактика», «Приказы») — подпись мельче, а не «Тактик / а» по буквам
        String raw = e.label().getString();
        int lw = longestWord(raw);
        float sc = lw > maxW ? Math.max(LABEL_MIN_SCALE, maxW / (float) lw) : 1F;
        List<String> label = TextFit.wrap(raw, Math.round(maxW / sc), LABEL_LINES, font::width);
        int lineH = Math.round((font.lineHeight + 1) * sc);
        int blockH = (e.icon() != null ? is + Spacing.XXS : 0)
                + label.size() * lineH
                + (e.detail() != null ? font.lineHeight + 1 : 0);
        int y = ly - blockH / 2;
        int iconColor = !e.enabled()
                ? Colors.TEXT_DIM
                : (e.warn() ? WTheme.STATUS_BAD : Colors.lerp(e.accent(), PWPTheme.Text.HEADING, h * 0.4F));
        if (e.icon() != null) {
            WDraw.icon(g, e.icon(), lx - is / 2, y, is, UIDraw.fade(iconColor, a));
            y += is + Spacing.XXS;
        }
        int text = e.enabled()
                ? Colors.lerp(Styles.Radial.TEXT, Styles.Control.TEXT_HOVER, h)
                : Styles.Radial.TEXT_DISABLED;
        var style = e.label().getStyle();
        for (int i = 0; i < label.size(); i++) {
            Component line = Component.literal(label.get(i)).withStyle(style);
            if (sc >= 0.999F) {
                UIDraw.text(g, font, line, lx - font.width(line) / 2, y, UIDraw.fade(text, a), true);
            } else {
                g.pose().pushPose();
                g.pose().translate(lx - font.width(line) * sc / 2F, y, 0);
                g.pose().scale(sc, sc, 1F);
                UIDraw.text(g, font, line, 0, 0, UIDraw.fade(text, a), true);
                g.pose().popPose();
            }
            y += lineH;
        }
        if (e.detail() != null) {
            Component d = UIDraw.ellipsize(font, e.detail(), maxW);
            UIDraw.text(
                    g,
                    font,
                    d,
                    lx - font.width(d) / 2,
                    y,
                    UIDraw.fade(e.warn() ? WTheme.STATUS_BAD : PWPTheme.Text.MUTED, a),
                    true);
        }
    }

    private void drawCenter(GuiGraphics g, List<Entry> list, int hov, float r0, float a) {
        float ch = centerHover.to(hov == -2 ? 1F : 0F).value();
        float cr = r0 - WTheme.RADIAL_CENTER_INSET;
        arc(
                g,
                cx(),
                cy(),
                0,
                cr,
                0,
                360,
                UIDraw.fade(Colors.lerp(Styles.Radial.CENTER, Styles.Radial.SECTOR_HOVER, ch), a));
        arc(g, cx(), cy(), cr - 1, cr, 0, 360, UIDraw.fade(Colors.lerp(Styles.Glass.BORDER, Colors.ACCENT, ch), a));
        if (activeHold != null && holding >= 0 && holding < list.size()) {
            float p = Math.max(0F, Math.min(1F, activeHold.progress()));
            float w = WTheme.RADIAL_HOLD_W + 1;
            arc(g, cx(), cy(), cr - w - 1, cr - 1, 0, 360, UIDraw.fade(0x55000000, a));
            if (p > 0F)
                arc(
                        g,
                        cx(),
                        cy(),
                        cr - w - 1,
                        cr - 1,
                        0,
                        360.0 * p,
                        UIDraw.fade(list.get(holding).accent(), a));
        }
        Component main;
        Component sub = centerInfo();
        int mainColor = Styles.Radial.TEXT;
        if (hov >= 0 && hov < list.size()) {
            Entry e = list.get(hov);
            main = e.label();
            if (e.detail() != null) {
                sub = e.detail(); // в секторе она сокращена — здесь целиком
                if (!e.enabled()) mainColor = Styles.Radial.TEXT_DISABLED;
            }
        } else {
            main = centerText();
        }
        // вписанный в круг центра прямоугольник: ширина ≈ √2·r
        int maxW = (int) (cr * 1.41F) - Spacing.XXS;
        List<String> mainLines = TextFit.wrap(main.getString(), maxW, LABEL_LINES, font::width);
        List<String> subLines =
                sub == null ? List.of() : TextFit.wrap(sub.getString(), maxW, CENTER_SUB_LINES, font::width);
        int total = mainLines.size() + subLines.size();
        int y = cy() - total * (font.lineHeight + 1) / 2;
        for (String line : mainLines) {
            UIDraw.text(
                    g, font, Component.literal(line), cx() - font.width(line) / 2, y, UIDraw.fade(mainColor, a), true);
            y += font.lineHeight + 1;
        }
        for (String line : subLines) {
            UIDraw.text(
                    g,
                    font,
                    Component.literal(line),
                    cx() - font.width(line) / 2,
                    y,
                    UIDraw.fade(PWPTheme.Colors.TEXT_ACCENT, a),
                    true);
            y += font.lineHeight + 1;
        }
        // не влезло в центр — целиком плашкой под кольцом (причина отказа должна читаться полностью)
        if (sub != null && TextFit.wrap(sub.getString(), maxW, 0, font::width).size() > CENTER_SUB_LINES)
            drawReasonPlate(g, sub, a);
    }

    private void drawReasonPlate(GuiGraphics g, Component text, float a) {
        int maxW = Math.min(width - 2 * Spacing.SM, (int) (outer() * 2F));
        List<String> lines = TextFit.wrap(text.getString(), maxW - 2 * Spacing.SM, 4, font::width);
        int w = 0;
        for (String l : lines) w = Math.max(w, font.width(l));
        w += 2 * Spacing.SM;
        int h = lines.size() * (font.lineHeight + 1) + 2 * Spacing.XS;
        int top = (int) (cy() + outer() + WTheme.RADIAL_GROW + Spacing.SM);
        if (top + h > height - Spacing.XS) top = height - Spacing.XS - h;
        Rect r = Rect.of(cx() - w / 2, top, w, h);
        UIDraw.rect(g, r, UIDraw.fade(PWPTheme.Styles.Tooltip.BG, a));
        int y = r.y() + Spacing.XS;
        for (String l : lines) {
            UIDraw.text(
                    g,
                    font,
                    Component.literal(l),
                    cx() - font.width(l) / 2,
                    y,
                    UIDraw.fade(PWPTheme.Colors.TEXT_ACCENT, a),
                    true);
            y += font.lineHeight + 1;
        }
    }

    /** Кольцевой сектор [a0, a1] (градусы от «вверх» по часовой) — triangle strip. */
    private static void arc(GuiGraphics g, int cx, int cy, float r0, float r1, double a0, double a1, int argb) {
        if (Colors.alpha(argb) == 0 || r1 <= r0) return;
        Matrix4f m = g.pose().last().pose();
        float al = Colors.alpha(argb) / 255F;
        float r = Colors.red(argb) / 255F;
        float gr = Colors.green(argb) / 255F;
        float b = Colors.blue(argb) / 255F;
        int steps = Math.max(4, (int) Math.ceil(ARC_STEPS * (a1 - a0) / 90.0));
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder buf = Tesselator.getInstance().getBuilder();
        buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= steps; i++) {
            double ang = Math.toRadians(a0 + (a1 - a0) * i / steps);
            float sx = (float) Math.sin(ang);
            float sy = (float) -Math.cos(ang);
            buf.vertex(m, cx + sx * r1, cy + sy * r1, 0).color(r, gr, b, al).endVertex();
            buf.vertex(m, cx + sx * r0, cy + sy * r0, 0).color(r, gr, b, al).endVertex();
        }
        Tesselator.getInstance().end();
        RenderSystem.disableBlend();
    }

    // ================================================================ ввод

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0) {
            List<Entry> list = entries();
            int h = hovered(mx, my, list.size());
            if (preview && h != -1) return true;
            if (h == -2) {
                centerAction().run();
                return true;
            }
            if (h >= 0) {
                Entry e = list.get(h);
                if (e.hold() != null) {
                    cancelHold();
                    holding = h;
                    activeHold = e.hold();
                    activeHold.start();
                } else if (e.action() != null) e.action().run();
                return true;
            }
        }
        if (button == 1 && onBack()) return true;
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (button == 0 && activeHold != null) {
            if (!activeHold.done()) cancelHold();
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public void removed() {
        cancelHold();
        super.removed();
    }
}
