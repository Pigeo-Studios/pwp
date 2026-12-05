package com.pwp.coreclient.gui.devtest;

import com.pwp.api.util.Parse;
import com.pwp.coreclient.settings.CoreUiSettings;
import com.pwp.coreclient.ui.ScreenScale;
import com.pwp.coreclient.ui.UIAudit;
import com.pwp.coreclient.ui.layout.LayoutAudit;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.lwjgl.glfw.GLFW;

/**
 * Автосъёмка галереи для UX-аудита и снимков «до/после»: без мира, по очереди открывает экраны стенда и снимает
 * каждый при нескольких масштабах GUI и языках. Включается только со стендом ({@link UiGallery#enabled()}):
 *
 * <ul>
 *   <li>{@code -Dpwp.uitest.shoot=all} или список префиксов id через запятую ({@code core.community,warfare.deploy})
 *   <li>{@code -Dpwp.uitest.shoot.scales=2,3} — масштабы GUI (по умолчанию текущий)
 *   <li>{@code -Dpwp.uitest.shoot.langs=ru_ru,en_us,uk_ua} — языки (по умолчанию текущий)
 *   <li>{@code -Dpwp.uitest.shoot.combos=ru_ru:2,ru_ru:3,en_us:3} — явные пары вместо всех сочетаний
 *   <li>{@code -Dpwp.uitest.shoot.windows=854x480,1920x1080,2560x1440} — размеры окна (GLFW); пусто — текущее
 *   <li>{@code -Dpwp.uitest.shoot.data=normal,long,empty,max} — наборы данных фикстур; пусто — как стоят переключатели
 *   <li>{@code -Dpwp.uitest.shoot.dir=ui_audit} — папка внутри {@code screenshots}
 *   <li>{@code -Dpwp.uitest.shoot.visions=normal,deuteranopia} — перебор режимов цветового зрения (сегмент пути
 *       {@code /<режим>/}; docs/COLORBLIND.md, разбор — {@code tools/colorblind_sim.py})
 *   <li>{@code -Dpwp.uitest.shoot.quit=true} — закрыть игру по окончании
 *   <li>{@code -Dpwp.uitest.audit=true} — проверка наложений и срезов ({@link UIAudit}, {@link LayoutAudit}): рядом с
 *       каждым снимком {@code <id>_g<N>.audit.txt}, в конце {@code audit_summary.txt}; при нарушениях P1/P2 и
 *       {@code shoot.quit} — выход с кодом 3
 *   <li>{@code -Dpwp.uitest.longStrings=true} / {@code emptyData} / {@code maxRows} — один набор данных на весь прогон
 *   <li>{@code -Dpwp.uitest.grid=true} — снимать с сеткой-наложением ({@link UiGalleryGrid})
 * </ul>
 *
 * Файлы — {@code screenshots/<dir>/<язык>[/<окно>][/<данные>]/<id>_g<масштаб>.png} (сегменты окна и данных — только при
 * переборе, {@code ShotPlan}); в лог — {@code [PWPUI] shot …} и {@code [PWPUI] shoot done}. Язык, масштаб и окно по
 * окончании возвращаются прежние.
 */
@OnlyIn(Dist.CLIENT)
public final class UiGalleryShooter {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(UiGalleryShooter.class);
    /** Тиков на экран до снимка: анимации появления и первые данные фикстур. */
    private static final int SETTLE_TICKS = 25;
    /** Тиков после смены размера окна: GLFW меняет размер не сразу. */
    private static final int WINDOW_TICKS = 10;
    /** Пауза перед выходом по {@code shoot.quit}: успеть сохранить вернутые настройки. */
    private static final int QUIT_DELAY_TICKS = 40;
    /** Код выхода при нарушениях P1/P2 проверки. */
    private static final int AUDIT_FAIL_EXIT = 3;

    private static int quitIn = -1;

    private static final Deque<ShotPlan.Shot> QUEUE = new ArrayDeque<>();
    private static boolean started;
    private static ShotPlan.Shot current;
    private static int wait;
    private static CompletableFuture<Void> reload;
    private static String dir = "ui_audit";
    private static String startLang;
    private static int startScale;
    private static float startScreenScale = 1F;
    private static int startWinW, startWinH;
    private static boolean startLong, startEmpty, startMax;
    /** Масштаб, под который окно уже пересобрано в этой съёмке (-1 — ещё ни под какой). */
    private static int applied = -1;

    private static ShotPlan.Window appliedWindow;
    private static ShotPlan.Data appliedData;
    private static String appliedVision;

    /** Режим цвета по id ({@code deuteranopia}); неизвестный — null. */
    private static com.pwp.coreclient.ui.color.ColorVision vision(String id) {
        for (com.pwp.coreclient.ui.color.ColorVision v : com.pwp.coreclient.ui.color.ColorVision.values()) {
            if (v.name().equalsIgnoreCase(id == null ? "" : id.trim())) return v;
        }
        return null;
    }

    private static final List<String> SUMMARY = new ArrayList<>();
    private static int auditShots, auditFailed, totalP1, totalP2, totalP3;

    private UiGalleryShooter() {}

    /** Подписка на тик — из {@link UiTestCommand#init()}. */
    static void init() {
        MinecraftForge.EVENT_BUS.addListener(UiGalleryShooter::onTick);
    }

    /** Из главного меню: один раз собрать очередь, если просили. */
    public static void startIfRequested() {
        String want = System.getProperty("pwp.uitest.shoot");
        if (started || !UiGallery.enabled() || want == null || want.isBlank()) return;
        started = true;
        Minecraft mc = Minecraft.getInstance();
        startLang = mc.options.languageCode;
        startScale = mc.options.guiScale().get();
        startWinW = mc.getWindow().getScreenWidth();
        startWinH = mc.getWindow().getScreenHeight();
        startLong = UiGallery.longStrings();
        startEmpty = UiGallery.emptyData();
        startMax = UiGallery.maxRows();
        // «Размер экранов PWP» — как у игроков по умолчанию (100%); по окончании вернётся
        startScreenScale = CoreUiSettings.SCREEN_SCALE.get();
        CoreUiSettings.SCREEN_SCALE.set(1F);
        ScreenScale.forget();
        applied = -1; // первый снимок в очереди точно пересоберёт окно
        appliedWindow = null;
        appliedData = null;
        dir = System.getProperty("pwp.uitest.shoot.dir", "ui_audit").replaceAll("[^A-Za-z0-9_.-]", "_");
        List<String> langs = list(System.getProperty("pwp.uitest.shoot.langs", startLang));
        List<Integer> scales = new ArrayList<>();
        for (String s : list(System.getProperty("pwp.uitest.shoot.scales", Integer.toString(startScale)))) {
            int v = Parse.intOr(s, -1);
            if (v >= 0) scales.add(v);
        }
        List<String> prefixes = list(want);
        // явные пары «язык:масштаб» вместо всех сочетаний (ru на трёх масштабах, en/uk — на одном)
        List<String> combos = list(System.getProperty("pwp.uitest.shoot.combos", ""));
        if (combos.isEmpty()) combos = ShotPlan.combos(langs, scales);
        List<ShotPlan.Window> windows = new ArrayList<>();
        for (String w : list(System.getProperty("pwp.uitest.shoot.windows", ""))) {
            ShotPlan.Window win = ShotPlan.Window.parse(w);
            if (win != null) windows.add(win);
            else LOG.warn("[PWPUI] shoot: окно «{}» не разобрано (нужно ШxВ, не меньше 320x240)", w);
        }
        List<ShotPlan.Data> data = new ArrayList<>();
        for (String d : list(System.getProperty("pwp.uitest.shoot.data", ""))) {
            ShotPlan.Data v = ShotPlan.Data.parse(d);
            if (v != null) data.add(v);
            else LOG.warn("[PWPUI] shoot: набор данных «{}» не разобран (normal, long, empty, max)", d);
        }
        List<String> ids = new ArrayList<>();
        for (String id : UiGallery.ids()) if (matches(id, prefixes)) ids.add(id);
        // режимы цветового зрения (docs/COLORBLIND.md): normal,protanopia,deuteranopia,tritanopia,high_contrast,custom
        List<String> visions = new ArrayList<>();
        for (String v : list(System.getProperty("pwp.uitest.shoot.visions", ""))) {
            if (vision(v) != null) visions.add(v.trim().toLowerCase(java.util.Locale.ROOT));
            else LOG.warn("[PWPUI] shoot: неизвестный режим цвета {}", v);
        }
        QUEUE.addAll(ShotPlan.build(combos, ids, windows, data, visions));
        SUMMARY.clear();
        auditShots = auditFailed = totalP1 = totalP2 = totalP3 = 0;
        LOG.info(
                "[PWPUI] shoot: {} снимков → screenshots/{}{}",
                QUEUE.size(),
                dir,
                UIAudit.ALWAYS ? " (с проверкой)" : "");
    }

    private static boolean matches(String id, List<String> prefixes) {
        for (String p : prefixes) if (p.equals("all") || id.startsWith(p)) return true;
        return false;
    }

    private static List<String> list(String csv) {
        List<String> out = new ArrayList<>();
        for (String s : csv.split(",")) if (!s.isBlank()) out.add(s.trim().toLowerCase(Locale.ROOT));
        return out;
    }

    private static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (quitIn > 0) {
            if (--quitIn == 0) quit(mc);
            return;
        }
        if (!started) return;
        // заставка загрузки ресурсов ещё на экране — снимок ушёл бы поверх неё (04.12: первый кадр — логотип)
        if (mc.getOverlay() != null) return;
        if (reload != null) {
            if (!reload.isDone() || mc.getOverlay() != null) return;
            reload = null;
        }
        if (wait > 0 && current == null) {
            wait--; // ждём, пока GLFW применит размер окна
            return;
        }
        if (current != null) {
            if (--wait > 0) return;
            // проверка: снимать, только когда проверен свежий кадр именно этого экрана (02.12 первый кадр после
            // смены окна ушёл с пустым отчётом «screen= entries=0» — ложный PASS)
            if (UIAudit.ALWAYS && !freshFrame(mc) && extraWait < MAX_EXTRA_TICKS) {
                extraWait++;
                return;
            }
            take(mc, current);
            current = null;
            return;
        }
        ShotPlan.Shot next = QUEUE.poll();
        if (next == null) {
            finish(mc);
            return;
        }
        if (next.window() != null && !next.window().equals(appliedWindow)) {
            appliedWindow = next.window();
            QUEUE.addFirst(next);
            GLFW.glfwSetWindowSize(
                    mc.getWindow().getWindow(), next.window().w(), next.window().h());
            applied = -1; // после смены окна масштаб пересчитать
            wait = WINDOW_TICKS;
            return;
        }
        if (next.data() != null && next.data() != appliedData) {
            appliedData = next.data();
            UiGallery.setLongStrings(next.data() == ShotPlan.Data.LONG);
            UiGallery.setEmptyData(next.data() == ShotPlan.Data.EMPTY);
            UiGallery.setMaxRows(next.data() == ShotPlan.Data.MAX);
        }
        if (next.vision() != null && !next.vision().equals(appliedVision)) {
            appliedVision = next.vision();
            com.pwp.coreclient.ui.color.ColorVision v = vision(next.vision());
            com.pwp.coreclient.gui.theme.TeamColors.force(
                    com.pwp.coreclient.ui.color.TeamPalette.of(
                            v, com.pwp.coreclient.ui.color.TeamHue.BLUE, com.pwp.coreclient.ui.color.TeamHue.ORANGE),
                    com.pwp.coreclient.ui.color.TeamShape.enabled(com.pwp.coreclient.ui.color.TeamShape.Mode.AUTO, v));
            // значки карты перекрашиваются в конце тика — экран открыть на следующем
            QUEUE.addFirst(next);
            wait = 2;
            return;
        }
        if (!next.lang().equals(mc.options.languageCode)) {
            // язык — перезагрузка ресурсов; экран откроем после неё
            QUEUE.addFirst(next);
            setLanguage(mc, next.lang());
            return;
        }
        if (applied != next.scale()) {
            applied = next.scale();
            mc.options.guiScale().set(next.scale());
            // экраны PWP рисуются в своём масштабе от обычного — иначе остался бы масштаб первого экрана
            ScreenScale.forget();
            mc.resizeDisplay();
        }
        if (!UiGallery.open(next.id())) return;
        current = next;
        wait = SETTLE_TICKS;
        extraWait = 0;
        framesAtOpen = UIAudit.frames();
    }

    /** Ждать свежий кадр проверки не дольше (тики). */
    private static final int MAX_EXTRA_TICKS = 100;

    private static int extraWait;
    private static int framesAtOpen;

    /** С открытия экрана проверено не меньше двух кадров, и последний — этого экрана. */
    private static boolean freshFrame(Minecraft mc) {
        if (UIAudit.frames() - framesAtOpen < 2) return false;
        return mc.screen != null && mc.screen.getClass().getSimpleName().equals(UIAudit.lastScreen());
    }

    private static void setLanguage(Minecraft mc, String code) {
        mc.options.languageCode = code;
        mc.getLanguageManager().setSelected(code);
        reload = mc.reloadResourcePacks();
    }

    private static void take(Minecraft mc, ShotPlan.Shot s) {
        String base = s.path(dir);
        String name = base + ".png";
        File png = new File(new File(mc.gameDirectory, "screenshots"), name);
        File parent = png.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) {
            LOG.warn("[PWPUI] shoot: папка {} не создана", parent);
            return;
        }
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), msg -> {});
        LOG.info("[PWPUI] shot {}", name);
        if (UIAudit.ALWAYS) writeAudit(new File(parent, png.getName().replace(".png", ".audit.txt")), s, base);
    }

    /** Отчёт проверки последнего кадра рядом со снимком; строка в сводку. */
    private static void writeAudit(File file, ShotPlan.Shot s, String base) {
        List<String> report = new ArrayList<>(UIAudit.lastReport());
        report.add(
                0,
                "id=" + s.id() + " lang=" + s.lang() + " gui=" + s.scale() + " window="
                        + (s.window() == null ? "current" : s.window().tag()) + " data="
                        + (s.data() == null ? "toggles" : s.data().name().toLowerCase(Locale.ROOT)));
        var count = LayoutAudit.count(UIAudit.lastViolations());
        int p1 = count.get(LayoutAudit.Severity.P1), p2 = count.get(LayoutAudit.Severity.P2);
        int p3 = count.get(LayoutAudit.Severity.P3);
        auditShots++;
        totalP1 += p1;
        totalP2 += p2;
        totalP3 += p3;
        // нет проверенного кадра этого экрана — не PASS, а провал прогона (отчёт был бы пустым)
        boolean noFrame = !freshFrame(Minecraft.getInstance());
        if (noFrame) {
            report.add(1, "NO_FRAME — кадр этого экрана не проверен (за " + MAX_EXTRA_TICKS + " тиков ожидания)");
            p1++;
            totalP1++;
        }
        boolean fail = p1 + p2 > 0;
        if (fail) auditFailed++;
        SUMMARY.add((fail ? "FAIL " : "ok   ") + base + "  P1=" + p1 + " P2=" + p2 + " P3=" + p3);
        try {
            Files.write(file.toPath(), report, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.warn("[PWPUI] audit: не записан {}", file, e);
        }
    }

    private static void writeSummary(Minecraft mc) {
        if (!UIAudit.ALWAYS) return;
        List<String> out = new ArrayList<>();
        boolean fail = totalP1 + totalP2 > 0;
        out.add((fail ? "FAIL" : "PASS") + "  кадров=" + auditShots + " с нарушениями P1/P2=" + auditFailed + "  P1="
                + totalP1 + " P2=" + totalP2 + " P3=" + totalP3);
        out.addAll(SUMMARY);
        File f = new File(new File(new File(mc.gameDirectory, "screenshots"), dir), "audit_summary.txt");
        try {
            if (!f.getParentFile().isDirectory() && !f.getParentFile().mkdirs()) LOG.warn("[PWPUI] audit: папка {}", f);
            Files.write(f.toPath(), out, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.warn("[PWPUI] audit: сводка не записана {}", f, e);
        }
        LOG.info("[PWPUI] audit {}: P1={} P2={} P3={} → {}", fail ? "FAIL" : "PASS", totalP1, totalP2, totalP3, f);
    }

    private static void finish(Minecraft mc) {
        started = false;
        writeSummary(mc);
        if (appliedVision != null) {
            com.pwp.coreclient.gui.theme.TeamColors.force(null, null);
            appliedVision = null;
        }
        CoreUiSettings.SCREEN_SCALE.set(startScreenScale);
        // файл настроек пишется только по закрытию экрана настроек — сохранить возвращённое значение сразу
        com.pwp.coreclient.settings.UiSettingsFile.saveIfDirty();
        UiGallery.setLongStrings(startLong);
        UiGallery.setEmptyData(startEmpty);
        UiGallery.setMaxRows(startMax);
        if (appliedWindow != null && startWinW > 0 && startWinH > 0) {
            GLFW.glfwSetWindowSize(mc.getWindow().getWindow(), startWinW, startWinH);
            appliedWindow = null;
        }
        if (mc.options.guiScale().get() != startScale) {
            mc.options.guiScale().set(startScale);
            ScreenScale.forget();
            mc.resizeDisplay();
        }
        if (startLang != null && !startLang.equals(mc.options.languageCode)) setLanguage(mc, startLang);
        mc.options.save();
        LOG.info("[PWPUI] shoot done");
        // выход — через 2 с: настройки PWP (ползунок «Размер экранов») сохраняются отложенно, иначе остался бы 100%
        if (Boolean.getBoolean("pwp.uitest.shoot.quit")) quitIn = QUIT_DELAY_TICKS;
        else UiGallery.openGallery();
    }

    /**
     * Выход по {@code shoot.quit}: без нарушений — обычная остановка (код 0); с нарушениями P1/P2 проверки — код
     * {@value #AUDIT_FAIL_EXIT} через {@code Runtime.halt} (обычный выход Minecraft кода не передаёт). Настройки и сводка к
     * этому моменту записаны; в сводке и в логе — строка {@code FAIL}.
     */
    private static void quit(Minecraft mc) {
        if (UIAudit.ALWAYS && totalP1 + totalP2 > 0) {
            LOG.warn("[PWPUI] audit FAIL — выход с кодом {}", AUDIT_FAIL_EXIT);
            Runtime.getRuntime().halt(AUDIT_FAIL_EXIT);
        }
        mc.stop();
    }
}
