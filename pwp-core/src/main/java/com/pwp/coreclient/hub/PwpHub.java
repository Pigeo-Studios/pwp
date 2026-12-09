package com.pwp.coreclient.hub;

import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * «Меню PWP» — ОДНО место, откуда открывается всё (этап 11 ROADMAP). Раньше экраны жили по разным углам:
 * скины — только командой {@code /pwp inv}, редакторы китов/техники/скинов — особыми предметами из креатива,
 * статистика — командой, настройки — четырьмя кнопками паузы. Теперь каждый экран — карточка в своём
 * разделе; моды (warfare) добавляют свои карточки через {@link #register}. Карточка видна, только если
 * {@code visible} истинно (уровень доступа, лобби/матч, одиночка).
 *
 * <p>Правило: новый экран для игрока или админа — карточка здесь, а не новая кнопка паузы или предмет.
 */
@OnlyIn(Dist.CLIENT)
public final class PwpHub {

    /** Разделы по порядку на экране. */
    public enum Section {
        PLAY,
        PROFILE,
        COMMUNITY,
        SETTINGS,
        ADMIN;

        public String titleKey() {
            return "pwp_core.hub.section." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /**
     * Карточка. {@code open} получает экран хаба (родитель — чтобы «Назад» вела в меню) и возвращает экран
     * или null, если карточка — действие (закрыть меню и что-то сделать). {@code key} — клавиша-подсказка.
     */
    public record Entry(
            Section section,
            String id,
            int order,
            String titleKey,
            String descKey,
            UIIcon icon,
            Function<Screen, Screen> open,
            BooleanSupplier visible,
            Supplier<KeyMapping> key) {}

    private static final List<Entry> ENTRIES = new CopyOnWriteArrayList<>();

    private PwpHub() {}

    /** Добавить или заменить (по id) карточку. */
    public static void register(Entry e) {
        ENTRIES.removeIf(x -> x.id().equals(e.id()));
        ENTRIES.add(e);
    }

    /** Короткая форма: экран без клавиши, видна всегда, если {@code visible} null. */
    public static void register(
            Section section,
            String id,
            int order,
            UIIcon icon,
            Function<Screen, Screen> open,
            BooleanSupplier visible,
            Supplier<KeyMapping> key) {
        register(new Entry(
                section,
                id,
                order,
                "pwp_core.hub." + id + ".title",
                "pwp_core.hub." + id + ".desc",
                icon,
                open,
                visible == null ? () -> true : visible,
                key == null ? () -> null : key));
    }

    // ================================================================ оформление плиток (добавлено 05.12)

    /** Обложка плитки: рисует картинку в {@code r}; {@code hover} 0..1, {@code px/py} — параллакс −1..1. */
    @FunctionalInterface
    public interface Cover {
        void draw(GuiGraphics g, Rect r, float hover, float alpha, float px, float py);
    }

    /**
     * Как карточка выглядит плиткой: размер, «живая строка» вместо описания (задания 2/3, «убит — деплой»), обложка,
     * вес главной плитки (больше 0 — кандидат в большую плитку «сейчас» на «Главной») и место на «Главной».
     */
    public static final class Tile {
        HubBento.Size size = HubBento.Size.SMALL;
        Supplier<Component> live = () -> null;
        Cover cover;
        IntSupplier hero = () -> 0;
        boolean home;
        Supplier<Component> title;
        Supplier<Component> nowLabel;

        public Tile size(HubBento.Size s) {
            size = s;
            return this;
        }

        public Tile live(Supplier<Component> s) {
            live = s;
            return this;
        }

        public Tile cover(Cover c) {
            cover = c;
            return this;
        }

        public Tile hero(IntSupplier score) {
            hero = score;
            return this;
        }

        /** Показывать и на «Главной» (раздел PLAY там всегда). */
        public Tile home() {
            home = true;
            return this;
        }

        /** Заголовок плитки вместо {@code titleKey} карточки (живой: «Выбор карты · 0:45»); добавлено 09.12. */
        public Tile title(Supplier<Component> s) {
            title = s;
            return this;
        }

        /** Подпись «сейчас» у большой плитки вместо {@code pwp_core.hub.now} (лобби: «Бой начался»); добавлено 09.12. */
        public Tile nowLabel(Supplier<Component> s) {
            nowLabel = s;
            return this;
        }

        public HubBento.Size size() {
            return size;
        }

        /** Свой заголовок или null — тогда {@code titleKey} карточки. */
        public Component title() {
            if (title == null) return null;
            try {
                return title.get();
            } catch (RuntimeException e) {
                return null;
            }
        }

        /** Своя подпись «сейчас» или null — тогда {@code pwp_core.hub.now}. */
        public Component nowLabel() {
            if (nowLabel == null) return null;
            try {
                return nowLabel.get();
            } catch (RuntimeException e) {
                return null;
            }
        }

        public Component live() {
            try {
                return live.get();
            } catch (RuntimeException e) {
                return null;
            }
        }

        public Cover cover() {
            return cover;
        }

        public int heroScore() {
            try {
                return hero.getAsInt();
            } catch (RuntimeException e) {
                return 0;
            }
        }

        public boolean onHome() {
            return home;
        }
    }

    private static final Map<String, Tile> TILES = new ConcurrentHashMap<>();

    /** Оформление плитки по id карточки (создаётся при первом вызове). */
    public static Tile tile(String id) {
        return TILES.computeIfAbsent(id, k -> new Tile());
    }

    /** Все видимые карточки всех разделов по порядку разделов. */
    public static List<Entry> visibleAll() {
        List<Entry> out = new ArrayList<>();
        for (Section s : Section.values()) out.addAll(visible(s));
        return out;
    }

    /** Все карточки раздела без проверки видимости — только превью галереи (снимки всего меню без сервера). */
    public static List<Entry> all(Section s) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : ENTRIES) if (e.section() == s) out.add(e);
        out.sort(Comparator.comparingInt(Entry::order).thenComparing(Entry::id));
        return out;
    }

    /** Видимые карточки раздела по порядку. */
    public static List<Entry> visible(Section s) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : ENTRIES) {
            boolean show;
            try {
                show = e.section() == s && e.visible().getAsBoolean();
            } catch (RuntimeException ex) {
                show = false;
            }
            if (show) out.add(e);
        }
        out.sort(Comparator.comparingInt(Entry::order).thenComparing(Entry::id));
        return out;
    }
}
