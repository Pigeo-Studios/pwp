package com.pwp.coreclient.gui.devtest;

import com.pwp.api.util.Parse;
import com.pwp.coreclient.settings.CoreUiSettings;
import com.pwp.coreclient.ui.ScreenScale;
import java.io.File;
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

/**
 * Автосъёмка галереи для UX-аудита и снимков «до/после»: без мира, по очереди открывает экраны стенда и снимает
 * каждый при нескольких масштабах GUI и языках. Включается только со стендом ({@link UiGallery#enabled()}):
 *
 * <ul>
 *   <li>{@code -Dpwp.uitest.shoot=all} или список префиксов id через запятую ({@code core.community,warfare.deploy})
 *   <li>{@code -Dpwp.uitest.shoot.scales=2,3} — масштабы GUI (по умолчанию текущий)
 *   <li>{@code -Dpwp.uitest.shoot.langs=ru_ru,en_us,uk_ua} — языки (по умолчанию текущий)
 *   <li>{@code -Dpwp.uitest.shoot.combos=ru_ru:2,ru_ru:3,en_us:3} — явные пары вместо всех сочетаний
 *   <li>{@code -Dpwp.uitest.shoot.dir=ui_audit} — папка внутри {@code screenshots}
 *   <li>{@code -Dpwp.uitest.shoot.quit=true} — закрыть игру по окончании
 * </ul>
 *
 * Файлы — {@code screenshots/<dir>/<язык>/<id>_g<масштаб>.png}; в лог — {@code [PWPUI] shot …} и {@code [PWPUI] shoot
 * done}. Язык и масштаб по окончании возвращаются прежние.
 */
@OnlyIn(Dist.CLIENT)
public final class UiGalleryShooter {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(UiGalleryShooter.class);
    /** Тиков на экран до снимка: анимации появления и первые данные фикстур. */
    private static final int SETTLE_TICKS = 25;
    /** Пауза перед выходом по {@code shoot.quit}: успеть сохранить вернутые настройки. */
    private static final int QUIT_DELAY_TICKS = 40;

    private static int quitIn = -1;

    private record Shot(String lang, int scale, String id) {}

    private static final Deque<Shot> QUEUE = new ArrayDeque<>();
    private static boolean started;
    private static Shot current;
    private static int wait;
    private static CompletableFuture<Void> reload;
    private static String dir = "ui_audit";
    private static String startLang;
    private static int startScale;
    private static float startScreenScale = 1F;
    /** Масштаб, под который окно уже пересобрано в этой съёмке (-1 — ещё ни под какой). */
    private static int applied = -1;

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
        // «Размер экранов PWP» — как у игроков по умолчанию (100%); по окончании вернётся
        startScreenScale = CoreUiSettings.SCREEN_SCALE.get();
        CoreUiSettings.SCREEN_SCALE.set(1F);
        ScreenScale.forget();
        applied = -1; // первый снимок в очереди точно пересоберёт окно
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
        if (combos.isEmpty()) {
            for (String lang : langs) for (int scale : scales) combos.add(lang + ":" + scale);
        }
        for (String combo : combos) {
            int at = combo.indexOf(':');
            String lang = at < 0 ? startLang : combo.substring(0, at);
            int scale = at < 0 ? Parse.intOr(combo, startScale) : Parse.intOr(combo.substring(at + 1), startScale);
            for (String id : UiGallery.ids()) {
                if (matches(id, prefixes)) QUEUE.add(new Shot(lang, scale, id));
            }
        }
        LOG.info("[PWPUI] shoot: {} снимков → screenshots/{}", QUEUE.size(), dir);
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
            if (--quitIn == 0) mc.stop();
            return;
        }
        if (!started) return;
        if (reload != null) {
            if (!reload.isDone() || mc.getOverlay() != null) return;
            reload = null;
        }
        if (current != null) {
            if (--wait > 0) return;
            take(mc, current);
            current = null;
            return;
        }
        Shot next = QUEUE.poll();
        if (next == null) {
            finish(mc);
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
    }

    private static void setLanguage(Minecraft mc, String code) {
        mc.options.languageCode = code;
        mc.getLanguageManager().setSelected(code);
        reload = mc.reloadResourcePacks();
    }

    private static void take(Minecraft mc, Shot s) {
        String name = dir + "/" + s.lang() + "/" + s.id() + "_g" + s.scale() + ".png";
        File parent = new File(new File(mc.gameDirectory, "screenshots"), dir + "/" + s.lang());
        if (!parent.isDirectory() && !parent.mkdirs()) {
            LOG.warn("[PWPUI] shoot: папка {} не создана", parent);
            return;
        }
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), msg -> {});
        LOG.info("[PWPUI] shot {}", name);
    }

    private static void finish(Minecraft mc) {
        started = false;
        CoreUiSettings.SCREEN_SCALE.set(startScreenScale);
        // файл настроек пишется только по закрытию экрана настроек — сохранить возвращённое значение сразу
        com.pwp.coreclient.settings.UiSettingsFile.saveIfDirty();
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
}
