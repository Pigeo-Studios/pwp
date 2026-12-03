package com.pwp.coreclient.gui.devtest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.fml.loading.FMLEnvironment;

/**
 * Тест-стенд UI: реестр экранов на моковых данных. Любой мод регистрирует свои экраны:
 *
 * <pre>{@code
 * if (UiGallery.enabled()) UiGallery.register("warfare.deploy", () -> new DeployScreen(fixture()));
 * }</pre>
 *
 * Фабрика вызывается при КАЖДОМ открытии (свежий экран, актуальные переключатели
 * {@link #longStrings()} / {@link #emptyData()}). Экран из фабрики не должен ничего отправлять
 * на сервер — данные только из фикстур.
 *
 * <p>Включён, только если {@code -Dpwp.uitest=true} или dev-окружение
 * ({@code !FMLEnvironment.production}); в обычном проде команда {@code /pwpui} не регистрируется,
 * а {@link #register} просто запоминает фабрику (дёшево, без побочных эффектов).
 * Открытие пишет в лог строку {@code [PWPUI] opened <id>} — по ней обходит экраны автоматика.
 */
public final class UiGallery {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(UiGallery.class);

    private static final Map<String, Supplier<Screen>> SCREENS = new LinkedHashMap<>();
    /** Старт — {@code -Dpwp.uitest.longStrings=true} (шутер снимает с длинными строками). */
    private static boolean longStrings = Boolean.getBoolean("pwp.uitest.longStrings");
    /** Старт — {@code -Dpwp.uitest.emptyData=true} (шутер снимает пустые состояния). */
    private static boolean emptyData = Boolean.getBoolean("pwp.uitest.emptyData");

    private static String lastOpened;

    private UiGallery() {}

    /** Стенд доступен: {@code -Dpwp.uitest=true} или dev-окружение. */
    public static boolean enabled() {
        return Boolean.getBoolean("pwp.uitest") || !FMLEnvironment.production;
    }

    /**
     * Зарегистрировать экран стенда. {@code id} — уникальный, вида {@code <мод>.<экран>[.<состояние>]};
     * повторная регистрация того же id заменяет фабрику (порядок сохраняется).
     */
    public static synchronized void register(String id, Supplier<Screen> factory) {
        if (id == null || id.isBlank() || factory == null) {
            throw new IllegalArgumentException("UiGallery.register: пустой id или фабрика");
        }
        SCREENS.put(id, factory);
    }

    /** Фабрика экрана по id (для фикстур-вариантов поверх чужой фикстуры) или null. */
    public static synchronized Supplier<Screen> factory(String id) {
        return SCREENS.get(id);
    }

    /** Все id в порядке регистрации. */
    public static synchronized List<String> ids() {
        return Collections.unmodifiableList(new ArrayList<>(SCREENS.keySet()));
    }

    /** Фикстуры с максимально длинными строками (ru/uk). */
    public static boolean longStrings() {
        return longStrings;
    }

    public static void setLongStrings(boolean value) {
        longStrings = value;
    }

    /** Фикстуры с пустыми данными (пустые состояния экранов). */
    public static boolean emptyData() {
        return emptyData;
    }

    public static void setEmptyData(boolean value) {
        emptyData = value;
    }

    /**
     * Фикстуры с максимальным числом строк в каждом списке (свод, раздел 25 п. 3–4: «много»): старт —
     * {@code -Dpwp.uitest.maxRows=true}.
     */
    private static boolean maxRows = Boolean.getBoolean("pwp.uitest.maxRows");

    public static boolean maxRows() {
        return maxRows;
    }

    public static void setMaxRows(boolean value) {
        maxRows = value;
    }

    /** Сетка-наложение (свод UI_DESIGN_SYSTEM, раздел 20): старт — {@code -Dpwp.uitest.grid=true}. */
    private static boolean grid = Boolean.getBoolean("pwp.uitest.grid");

    /** Рисовать поверх экранов стенда сетку: колонки, поля 1,5 %, шаг 4, якоря ({@link UiGalleryGrid}). */
    public static boolean grid() {
        return grid;
    }

    public static void setGrid(boolean value) {
        grid = value;
    }

    public static String lastOpened() {
        return lastOpened;
    }

    /** Открыть экран стенда по id; false — нет такого id или фабрика упала (в логе). */
    public static boolean open(String id) {
        Supplier<Screen> factory;
        synchronized (UiGallery.class) {
            factory = SCREENS.get(id);
        }
        if (factory == null) {
            LOG.warn("[PWPUI] unknown id {}", id);
            return false;
        }
        Screen screen;
        try {
            screen = factory.get();
        } catch (RuntimeException e) {
            LOG.warn("[PWPUI] failed {}", id, e);
            return false;
        }
        lastOpened = id;
        openedFromGallery = null;
        Minecraft.getInstance().setScreen(screen);
        LOG.info("[PWPUI] opened {}", id);
        return true;
    }

    /** Экран, открытый кнопкой галереи: его закрытие (Esc) без мира возвращает в галерею, а не в главное меню. */
    private static Screen openedFromGallery;

    /** Открыть из галереи: по Esc — назад в галерею. */
    public static boolean openFromGallery(String id) {
        if (!open(id)) return false;
        openedFromGallery = Minecraft.getInstance().screen;
        return true;
    }

    /**
     * Экран стенда закрывается без мира (новый экран — null/главное меню): вернуть галерею. Подписка —
     * {@code CoreClientEvents}/{@link GalleryReturn}.
     */
    static Screen redirectOnClose(Screen current, Screen next) {
        if (openedFromGallery == null || current != openedFromGallery) return null;
        if (Minecraft.getInstance().level != null) return null;
        boolean toMenu = next == null
                || next instanceof net.minecraft.client.gui.screens.TitleScreen
                || next instanceof com.pwp.coreclient.gui.screens.PWPMainMenuScreen;
        if (!toMenu) return null;
        openedFromGallery = null;
        return new PWPUiGalleryScreen();
    }

    /** Возврат в галерею по Esc (только с включённым стендом). */
    @net.minecraftforge.fml.common.Mod.EventBusSubscriber(
            modid = "pwpcore",
            value = net.minecraftforge.api.distmarker.Dist.CLIENT)
    public static final class GalleryReturn {
        private GalleryReturn() {}

        @net.minecraftforge.eventbus.api.SubscribeEvent
        public static void onOpening(net.minecraftforge.client.event.ScreenEvent.Opening e) {
            if (!enabled()) return;
            Screen to = redirectOnClose(e.getCurrentScreen(), e.getNewScreen());
            if (to != null) e.setNewScreen(to);
        }
    }

    /** Открыть следующий после последнего открытого (по кругу); возвращает id или null. */
    public static String next() {
        List<String> ids = ids();
        if (ids.isEmpty()) return null;
        int i = lastOpened == null ? -1 : ids.indexOf(lastOpened);
        String id = ids.get((i + 1) % ids.size());
        return open(id) ? id : null;
    }

    private static boolean autoOpened;

    /**
     * Автоматика без мира: {@code -Dpwp.uitest.open=<id|gallery>} — один раз открыть экран при
     * первом показе главного меню (вызывает PWPMainMenuScreen).
     */
    public static void autoOpenOnce() {
        if (autoOpened || !enabled()) return;
        autoOpened = true;
        UiGalleryShooter.startIfRequested();
        String id = System.getProperty("pwp.uitest.open");
        if (id == null || id.isBlank()) return;
        Minecraft.getInstance().tell(() -> {
            if ("gallery".equals(id.trim())) openGallery();
            else open(id.trim());
        });
    }

    /** Открыть саму галерею. */
    public static void openGallery() {
        Minecraft.getInstance().setScreen(new PWPUiGalleryScreen());
        LOG.info("[PWPUI] opened gallery");
    }
}
