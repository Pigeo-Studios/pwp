package com.pwp.coreclient.ui;

import com.pwp.coreclient.ui.layout.GridGuide;
import com.pwp.coreclient.ui.layout.LayoutAudit;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.joml.Matrix4f;

/**
 * Запись «что нарисовано» для проверки наложений и срезов ({@link LayoutAudit}, UI_DESIGN_SYSTEM часть III). Каждый
 * текст ловит миксин на {@code GuiGraphics.drawString} ({@code GuiGraphicsAuditMixin}), рамки и значки пишут кит и
 * HUD-примитивы ({@link UIDraw}, {@link UIButton}, {@link UIListRow}, {@link UIFlatColumn}, {@code HudDraw}).
 *
 * <p>В обычной игре выключено и бесплатно: всё за проверкой {@link #ON} ({@code static final}, JIT выбрасывает ветку).
 * {@code ON} — при {@code -Dpwp.uitest.audit=true}, {@code -Dpwp.uitest=true} или в dev-окружении. Пишется кадр,
 * только если включена запись: {@code -Dpwp.uitest.audit=true} (всегда, для шутера) или «живой» режим
 * {@code Ctrl+Shift+G} ({@code UIAuditEvents}).
 *
 * <p>Координаты переводятся в единицы GUI экрана через текущую матрицу {@code PoseStack}; слой — по сдвигу Z (сотни:
 * экран 0, тост 3, подсказка 4); масштаб текста — относительно ×1 при GUI 2.
 */
@OnlyIn(Dist.CLIENT)
public final class UIAudit {
    private UIAudit() {}

    /** Проверка доступна (иначе все вызовы — пустые). */
    public static final boolean ON =
            Boolean.getBoolean("pwp.uitest.audit") || Boolean.getBoolean("pwp.uitest") || !FMLEnvironment.production;

    /** Писать каждый кадр (шутер): {@code -Dpwp.uitest.audit=true}. */
    public static final boolean ALWAYS = Boolean.getBoolean("pwp.uitest.audit");

    private static boolean live;
    private static boolean recording;
    private static int screenW, screenH, margin;
    private static final List<LayoutAudit.Entry> FRAME = new ArrayList<>();
    private static List<LayoutAudit.Entry> lastEntries = List.of();
    private static List<LayoutAudit.Violation> lastViolations = List.of();
    private static String lastScreen = "";

    private static int meaningDepth;
    private static LayoutAudit.Kind forcedKind;
    private static String lastEllipsized;
    private static final Set<String> BROKEN_LINES = new HashSet<>();

    /** Идёт запись кадра. */
    public static boolean active() {
        return ON && recording && !suspended;
    }

    private static boolean suspended;

    /** Не писать то, что рисуется сейчас (сетка-наложение, рамки самой проверки). */
    public static void suspend(boolean value) {
        suspended = value;
    }

    /** Писать ли следующий кадр. */
    public static boolean wanted() {
        return ON && (ALWAYS || live);
    }

    public static boolean live() {
        return live;
    }

    public static void setLive(boolean value) {
        live = value;
    }

    // ================================================================ кадр

    /** Начать кадр экрана ({@code withMargin} — проверять поле 1,5 %: экраны, не HUD). */
    public static void begin(int w, int h, boolean withMargin, String screen) {
        if (!wanted()) return;
        FRAME.clear();
        BROKEN_LINES.clear();
        meaningDepth = 0;
        forcedKind = null;
        lastEllipsized = null;
        screenW = w;
        screenH = h;
        margin = withMargin ? GridGuide.margin(w) : 0;
        lastScreen = screen == null ? "" : screen;
        recording = true;
    }

    /** Начать кадр HUD: поле экрана {@link LayoutAudit#HUD_MARGIN} (8 GUI-px), а не 1,5 % экранов. */
    public static void beginHud(int w, int h) {
        if (!wanted()) return;
        begin(w, h, false, "hud");
        margin = LayoutAudit.HUD_MARGIN;
    }

    /**
     * Текущий кадр экрана на самом деле — HUD (галерея рисует HUD v2 внутри экрана-превью): поле экрана — {@link
     * LayoutAudit#HUD_MARGIN}, как у живого HUD в {@link #beginHud}. Зоны HUD стоят в 8 GUI-px от края — это доля зон
     * Squad (низ-лево и верх-право с 1 % ширины, UI_DESIGN_SYSTEM раздел 19), а не поле экранов 1,5 %.
     */
    public static void hudFrame() {
        if (!recording) return;
        margin = LayoutAudit.HUD_MARGIN;
        lastScreen = "hud";
    }

    /** Закончить кадр и проверить. */
    public static void end() {
        if (!recording) return;
        recording = false;
        frames++;
        lastEntries = List.copyOf(FRAME);
        lastViolations = LayoutAudit.check(lastEntries, screenW, screenH, margin);
    }

    private static int frames;

    /** Сколько кадров проверено с запуска (шутер ждёт свежий кадр открытого экрана). */
    public static int frames() {
        return frames;
    }

    /** Имя экрана последнего проверенного кадра (простое имя класса или «hud»). */
    public static String lastScreen() {
        return lastScreen;
    }

    public static List<LayoutAudit.Violation> lastViolations() {
        return Collections.unmodifiableList(lastViolations);
    }

    public static List<LayoutAudit.Entry> lastEntries() {
        return lastEntries;
    }

    /** Отчёт последнего кадра для файла {@code *.audit.txt}. */
    public static List<String> lastReport() {
        List<String> out = new ArrayList<>();
        var c = LayoutAudit.count(lastViolations);
        out.add("screen=" + lastScreen + " size=" + screenW + "x" + screenH + " margin=" + margin + " entries="
                + lastEntries.size());
        out.add("P1=" + c.get(LayoutAudit.Severity.P1) + " P2=" + c.get(LayoutAudit.Severity.P2) + " P3="
                + c.get(LayoutAudit.Severity.P3) + (LayoutAudit.failing(lastViolations) ? " FAIL" : " OK"));
        for (LayoutAudit.Violation v : lastViolations) out.add(v.line());
        return out;
    }

    // ================================================================ флаги записи

    /** Смысловой текст (цена, причина, подпись кнопки, название роли/карты): «…» на нём — нарушение. */
    public static void meaning(boolean on) {
        if (!ON) return;
        meaningDepth = Math.max(0, meaningDepth + (on ? 1 : -1));
    }

    /** Вид следующих записей текста (например, {@link LayoutAudit.Kind#MORE} для «…и ещё N»); null — обычный. */
    public static void kind(LayoutAudit.Kind kind) {
        if (!ON) return;
        forcedKind = kind;
    }

    /** {@link UIDraw#ellipsize} обрезал строку — запомнить, чтобы пометить её при отрисовке. */
    public static void ellipsized(String shown) {
        if (!active()) return;
        lastEllipsized = shown;
    }

    /** Перенос строки: если слово разорвано — пометить эти строки. */
    public static void wrapped(String original, List<String> lines) {
        if (!active()) return;
        if (LayoutAudit.wordBroken(original, lines)) BROKEN_LINES.addAll(lines);
    }

    // ================================================================ записи

    /** Текст (зовёт миксин на {@code GuiGraphics.drawString}). */
    public static void text(GuiGraphics g, Font font, String text, int x, int y) {
        if (!active() || text == null || text.isEmpty()) return;
        add(g, x, y, font.width(text), font.lineHeight, text, true);
    }

    /** Текст из {@link FormattedCharSequence} (зовёт миксин). */
    public static void text(GuiGraphics g, Font font, FormattedCharSequence seq, int x, int y) {
        if (!active() || seq == null) return;
        StringBuilder sb = new StringBuilder();
        seq.accept((i, style, cp) -> {
            sb.appendCodePoint(cp);
            return true;
        });
        if (sb.length() == 0) return;
        add(g, x, y, font.width(seq), font.lineHeight, sb.toString(), true);
    }

    /** Рамка/значок/кнопка/строка в координатах текущей матрицы. */
    public static void box(GuiGraphics g, LayoutAudit.Kind kind, int x, int y, int w, int h) {
        if (!active() || w <= 0 || h <= 0) return;
        Matrix4f m = g.pose().last().pose();
        Rect r = toScreen(m, x, y, w, h);
        FRAME.add(LayoutAudit.Entry.of(kind, r, layer(m)));
    }

    private static void add(GuiGraphics g, int x, int y, int w, int h, String text, boolean isText) {
        Matrix4f m = g.pose().last().pose();
        Rect r = toScreen(m, x, y, w, h);
        LayoutAudit.Kind kind = forcedKind != null ? forcedKind : LayoutAudit.Kind.TEXT;
        double gui = Minecraft.getInstance().getWindow().getGuiScale();
        float scale = (float) (Math.abs(m.m00()) * gui / 2.0);
        boolean ell = text.equals(lastEllipsized);
        FRAME.add(new LayoutAudit.Entry(
                kind, r, layer(m), text, scale, meaningDepth > 0, false, ell, BROKEN_LINES.contains(text), null));
    }

    private static Rect toScreen(Matrix4f m, int x, int y, int w, int h) {
        float sx = m.m00(), sy = m.m11();
        int x0 = Math.round(sx * x + m.m30());
        int y0 = Math.round(sy * y + m.m31());
        int x1 = Math.round(sx * (x + w) + m.m30());
        int y1 = Math.round(sy * (y + h) + m.m31());
        return Rect.of(Math.min(x0, x1), Math.min(y0, y1), Math.abs(x1 - x0), Math.abs(y1 - y0));
    }

    private static int layer(Matrix4f m) {
        return Math.max(0, (int) Math.floor(m.m32() / 100F));
    }
}
