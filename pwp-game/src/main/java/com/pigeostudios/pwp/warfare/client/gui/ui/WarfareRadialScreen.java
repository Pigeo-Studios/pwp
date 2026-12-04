package com.pigeostudios.pwp.warfare.client.gui.ui;

import com.mojang.blaze3d.platform.InputConstants;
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
import com.pwp.coreclient.ui.HoldToSelect;
import com.pwp.coreclient.ui.KeyNames;
import com.pwp.coreclient.ui.UIAnim;
import com.pwp.coreclient.ui.UIAudit;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.layout.LayoutAudit;
import com.pwp.coreclient.ui.layout.RadialCenterText;
import com.pwp.coreclient.ui.layout.RadialLayout;
import com.pwp.coreclient.ui.layout.RadialMenuLayout;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.coreclient.ui.layout.TextFit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

/**
 * Общая база всех радиальных меню warfare (тактика {@code Y}, рация и стройка, снабжение ФОБа/ящика, мешок, смена
 * роли, техника {@code J}, приказы). Наследник отдаёт только СПИСОК пунктов ({@link #entries()}, пересобирается каждый
 * кадр — кулдауны и запасы живые); раскладка, hit-test, папки, анимации и рисование — здесь.
 *
 * <p><b>Раскладка «как Squad»</b> (этап 3, шаблон Ж; раскладка — {@link RadialMenuLayout} в pwp-logic с тестом; кадры
 * G_0252_sl_radial_root, G_0358_build_radial, D_1153_ammo_crate_radial, A_1850_vehicle_radial):
 *
 * <ul>
 *   <li>один тёмный полупрозрачный диск Ø 50 % высоты, белое кольцо по внутреннему краю Ø 28 % с разрывами на
 *       границах секторов; мир не затемняется;
 *   <li><b>граница секторов — на 12 часах</b>, число слотов чётное и не меньше четырёх (ящик: 5 действий в 6 слотах),
 *       пункты по часовой с 12 часов, пустые слоты — слева сверху;
 *   <li>в секторах — <b>только значки</b> (и мелкий лимит «0/2» под значком — {@link Entry#badge}); подписей нет;
 *   <li>центр: название наведённого пункта, под ним <b>цена со значком</b> ({@link Entry#cost}) крупнее названия или
 *       <b>причина отказа красным</b> ({@link Entry#reason}); не влезло — в подсказку сбоку;
 *   <li>заблокированное действие — <b>красная дуга на внутреннем кольце</b> своего сектора, значок не заливается;
 *   <li>подсказка сбоку (справа от диска): имя, цена, причина, описание ({@link Entry#description});
 *   <li>папка — жёлтый бейдж на значке; внутри — «назад» белым кругом в последнем слоте (слева сверху); папку можно
 *       отдать прямо пунктом ({@link Entry#children}) — база сама ведёт уровни, «назад», {@code Esc} и ПКМ;
 *   <li>запас машины/ФОБа — фишки над диском ({@link #supplyChips()}), как у Squad над кольцом грузовика.
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
public abstract class WarfareRadialScreen extends Screen {
    private static final int ARC_STEPS = 32;
    /**
     * Цена в центре — ×2 от прочего текста, при тесноте ×1,5 (Squad G_0358: «500» ≈ 24 px при подписях ≈ 12 px на
     * 1080p); название — ×1,5, при тесноте ×1. Масштабы — до целого пикселя окна ({@link RadialCenterText#crisp}).
     */
    private static final float COST_SCALE = 2F;

    private static final float COST_SCALE_MID = 1.5F;
    private static final float NAME_SCALE = 1.5F;
    /**
     * Окошко сбоку: шире прежних 150 и заголовок с ценой ×1,5 (slot4: окошко вдвое мельче Squad G_0358, где оно ≈ ¼
     * диска по ширине и заголовок крупнее описания).
     */
    private static final int HINT_W = 190;

    private static final float HINT_TITLE_SCALE = 1.5F;
    /** Строки названия и причины в центре. */
    private static final int NAME_LINES = 2;

    private static final int REASON_LINES = 2;
    /** Красная дуга блока — на столько толще белого кольца. */
    private static final int BLOCK_RING_EXTRA = 1;

    /**
     * Необязательные поля пункта (этап 3): лимит под значком, цена и причина для центра, описание для подсказки сбоку,
     * подуровень. Все — null по умолчанию.
     *
     * @param badge короткий счётчик под значком в секторе («0/2», «0/∞»)
     * @param cost цена или значение для центра (крупно, со значком {@code costIcon})
     * @param costIcon значок цены (молоток — стройка, патроны) или null
     * @param reason почему сейчас нельзя (красным в центре, красная дуга сектора)
     * @param description что даёт пункт — строка подсказки сбоку
     * @param children пункты подуровня: клик открывает их в этом же меню, «назад» возвращает
     */
    public record Extra(
            Component badge,
            Component cost,
            WarfareIcon costIcon,
            Component reason,
            Component description,
            Supplier<List<Entry>> children) {
        static final Extra NONE = new Extra(null, null, null, null, null, null);

        Extra withChildren(Supplier<List<Entry>> c) {
            return new Extra(badge, cost, costIcon, reason, description, c);
        }
    }

    /**
     * Пункт радиалки.
     *
     * @param detail вторая строка (стоимость, кулдаун) или null — прежнее поле; новые меню — {@link #cost}/{@link
     *     #reason}
     * @param accent цвет акцента пункта (черта подсказки, прогресс удержания)
     * @param warn действие сейчас заблокировано (кулдаун/нет материалов), но клик проходит — сервер ответит причиной
     * @param action действие; null — пункт выключен (клик поглощается, меню не закрывается)
     * @param hold пункт «удерживать» (запуск мотора и т.п.): кольцо прогресса, отпустил — отмена; null — обычный клик
     * @param folder пункт открывает подуровень (вид «папка», как у Squad)
     * @param extra необязательные поля этапа 3
     */
    public record Entry(
            Component label,
            WarfareIcon icon,
            Component detail,
            int accent,
            boolean warn,
            Runnable action,
            Hold hold,
            boolean folder,
            Extra extra) {
        public Entry {
            if (extra == null) extra = Extra.NONE;
        }

        public Entry(
                Component label,
                WarfareIcon icon,
                Component detail,
                int accent,
                boolean warn,
                Runnable action,
                Hold hold,
                boolean folder) {
            this(label, icon, detail, accent, warn, action, hold, folder, Extra.NONE);
        }

        public Entry(
                Component label,
                WarfareIcon icon,
                Component detail,
                int accent,
                boolean warn,
                Runnable action,
                Hold hold) {
            this(label, icon, detail, accent, warn, action, hold, false, Extra.NONE);
        }

        public Entry(Component label, WarfareIcon icon, Component detail, int accent, boolean warn, Runnable action) {
            this(label, icon, detail, accent, warn, action, null, false, Extra.NONE);
        }

        public static Entry of(Component label, WarfareIcon icon, Runnable action) {
            return new Entry(label, icon, null, Colors.ACCENT, false, action);
        }

        /** Пункт с удержанием ЛКМ (см. {@link Hold}). */
        public static Entry hold(Component label, WarfareIcon icon, Hold hold) {
            return new Entry(label, icon, null, Colors.ACCENT, false, null, hold);
        }

        /** Папка: клик открывает {@code children} в этом же меню (вид «папка», «назад» — слева сверху). */
        public static Entry folder(Component label, WarfareIcon icon, Supplier<List<Entry>> children) {
            return new Entry(
                    label, icon, null, Colors.ACCENT, false, null, null, true, Extra.NONE.withChildren(children));
        }

        /** Выключенный пункт с причиной (значок приглушён, причина в центре). */
        public static Entry disabled(Component label, WarfareIcon icon, Component reason) {
            return new Entry(label, icon, null, Colors.ACCENT, false, null).reason(reason);
        }

        public Entry detail(Component d) {
            return new Entry(label, icon, d, accent, warn, action, hold, folder, extra);
        }

        public Entry accent(int c) {
            return new Entry(label, icon, detail, c, warn, action, hold, folder, extra);
        }

        public Entry warn(boolean w) {
            return new Entry(label, icon, detail, accent, w, action, hold, folder, extra);
        }

        /** Пункт открывает подуровень — на значке бейдж «папка». */
        public Entry asFolder() {
            return new Entry(label, icon, detail, accent, warn, action, hold, true, extra);
        }

        /** Счётчик под значком («0/2»): построено/лимит, как у Squad. */
        public Entry badge(Component b) {
            return with(new Extra(b, extra.cost, extra.costIcon, extra.reason, extra.description, extra.children));
        }

        /** Цена для центра (крупно) со значком ресурса. */
        public Entry cost(Component c, WarfareIcon costIcon) {
            return with(new Extra(extra.badge, c, costIcon, extra.reason, extra.description, extra.children));
        }

        /** Причина «сейчас нельзя»: красная дуга сектора и красный текст в центре. null — снять. */
        public Entry reason(Component r) {
            return with(new Extra(extra.badge, extra.cost, extra.costIcon, r, extra.description, extra.children));
        }

        /** Описание для подсказки сбоку («что это даёт»). */
        public Entry description(Component d) {
            return with(new Extra(extra.badge, extra.cost, extra.costIcon, extra.reason, d, extra.children));
        }

        /** Подуровень в этом же меню. */
        public Entry children(Supplier<List<Entry>> c) {
            return new Entry(label, icon, detail, accent, warn, action, hold, true, extra.withChildren(c));
        }

        private Entry with(Extra e) {
            return new Entry(label, icon, detail, accent, warn, action, hold, folder, e);
        }

        public boolean enabled() {
            return action != null || hold != null || extra.children != null;
        }

        /** Действие сейчас заблокировано (красная дуга). */
        public boolean blocked() {
            return warn || extra.reason != null;
        }

        /** Причина для центра: явная или прежняя {@code detail} у заблокированного/выключенного пункта. */
        public Component reasonLine() {
            if (extra.reason != null) return extra.reason;
            return (warn || !enabled()) && detail != null ? detail : null;
        }

        /** Цена/значение для центра: явная или прежняя {@code detail} у доступного пункта. */
        public Component costLine() {
            if (extra.cost != null) return extra.cost;
            return reasonLine() == null ? detail : null;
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

    /**
     * Фишка запаса над диском (Squad A_1850: «патроны 1 500 | стройка 900» и тонкая полоса).
     *
     * @param max полная вместимость (полоса), 0 — без полосы
     */
    public record Chip(WarfareIcon icon, int value, int max, int color) {}

    private final UIAnim open = new UIAnim(0F, PWPTheme.Animations.DURATION_FAST, UIAnim.EASE_OUT_CUBIC);
    private final List<UIAnim> hover = new ArrayList<>();
    private final UIAnim centerHover = new UIAnim(0F, PWPTheme.Animations.DURATION_FAST, UIAnim.EASE_OUT_CUBIC);
    /** Открытые папки ({@link Entry#children}), верхняя — текущий уровень. */
    private final Deque<Entry> path = new ArrayDeque<>();
    /** Переход в другую радиалку — не проигрывать анимацию «закрыть» рации. */
    private boolean switching;
    /** Тест-стенд: клики по пунктам ничего не выполняют (никаких пакетов); папки открываются. */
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

    /** Тест-стенд: клики не выполняют действий (наследник не шлёт пакеты). */
    protected boolean isPreview() {
        return preview;
    }

    /** Пункты по часовой стрелке от 12 часов. */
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

    /** Фишки запаса над диском (машина, ФОБ, ящик); пусто — нет. */
    protected List<Chip> supplyChips() {
        return List.of();
    }

    /**
     * Подписи под значками в секторах. У Squad их нет (SQUAD_UI.md §18: «в секторах только значки»); вернуть true —
     * короткая подпись встаёт под значок, если целиком влезает в сектор.
     */
    protected boolean sectorCaptions() {
        return false;
    }

    /** Правый клик (по умолчанию — ничего, как у радиалок без родителя). */
    protected boolean onBack() {
        return false;
    }

    /** У меню есть родитель (ПКМ — назад): слот «назад» слева сверху и подсказка «ПКМ — назад». */
    protected boolean hasBack() {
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

    /** Открыть папку в этом меню (как клик по пункту с {@link Entry#children}). */
    protected void openFolder(Entry folder) {
        if (folder.extra().children() == null) return;
        cancelHold();
        path.push(folder);
        hover.clear();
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

    // ================================================================ уровни

    /** Пункты текущего уровня: корень или открытая папка. */
    private List<Entry> current() {
        Entry top = path.peek();
        if (top == null) return entries();
        List<Entry> c = top.extra().children().get();
        return c == null ? List.of() : c;
    }

    private boolean backVisible() {
        return !path.isEmpty() || hasBack();
    }

    private boolean goBack() {
        if (!path.isEmpty()) {
            cancelHold();
            path.pop();
            hover.clear();
            return true;
        }
        return onBack();
    }

    private Component levelTitle() {
        Entry top = path.peek();
        return top != null ? top.label() : centerText();
    }

    // ================================================================ геометрия

    private RadialMenuLayout.Ring ring(int items) {
        return RadialMenuLayout.ring(width, height, items, backVisible());
    }

    /**
     * Слот под курсором: сектор выбирается направлением (как раньше), но далеко за кольцом ({@link
     * HoldToSelect#outsideRing}) — «мимо»: -1, наведения нет, клик закрывает меню.
     */
    private int slotUnder(RadialMenuLayout.Ring ring, double mx, double my) {
        if (HoldToSelect.outsideRing(Math.hypot(mx - ring.cx(), my - ring.cy()), ring.r1())) return -1;
        return RadialMenuLayout.slotAt(ring, mx, my, centerAction() != null);
    }

    // ================================================================ держи → наведи → отпусти (Squad)

    /** Клавиша, которой открыли меню (null — открыто не клавишей: мышью, из другого меню, превью). */
    private KeyMapping openKey;
    /** Когда нажали клавишу меню (мс, настенное). */
    private long openedAt;
    /** Меню открыто коротким нажатием: остаётся на экране, повторная клавиша закрывает. */
    private boolean openedByTap;
    /** Последняя позиция курсора в координатах экрана (для отпускания клавиши без движения мыши). */
    private double lastMx = -1, lastMy = -1;

    /**
     * Меню открыто клавишей {@code key} (Y — тактическое, J — техника): отпускание после удержания выбирает сектор под
     * курсором ({@link HoldToSelect}), короткое нажатие оставляет меню для кликов, повторное нажатие закрывает.
     */
    public WarfareRadialScreen openedBy(KeyMapping key) {
        this.openKey = key;
        this.openedAt = System.currentTimeMillis();
        this.openedByTap = false;
        return this;
    }

    /** Когда меню закрыли повторной клавишей: то же нажатие (Forge шлёт его и в игровые обработчики) не открывает снова. */
    private static long closedByKeyAt;

    /** Радиалку только что закрыли повторной клавишей (≤ 250 мс назад). */
    public static boolean justClosedByKey() {
        return System.currentTimeMillis() - closedByKeyAt <= 250L;
    }

    private boolean isOpenKey(int key, int scan) {
        return openKey != null && openKey.matches(key, scan);
    }

    @Override
    public boolean keyReleased(int key, int scan, int mods) {
        if (isOpenKey(key, scan) && !openedByTap) {
            List<Entry> list = current();
            RadialMenuLayout.Ring ring = ring(list.size());
            double mx = lastMx >= 0 ? lastMx : ring.cx(), my = lastMy >= 0 ? lastMy : ring.cy();
            int item = ring.itemAt(slotUnder(ring, mx, my));
            // удержание: пункт с удержанием ЛКМ (мотор) или папка — не «выбор отпусканием»: меню остаётся для кликов
            Entry e = item >= 0 ? list.get(item) : null;
            boolean selectable = e != null
                    && e.hold() == null
                    && (e.action() != null || e.extra().children() != null);
            switch (HoldToSelect.onRelease(System.currentTimeMillis() - openedAt, selectable)) {
                case KEEP_OPEN -> openedByTap = true;
                case SELECT -> {
                    if (e.extra().children() != null) {
                        openFolder(e);
                        openedByTap = true;
                    } else if (!preview) {
                        e.action().run();
                        // пункт, который сам не открыл другой экран, закрывает меню (как отпускание в Squad)
                        if (Minecraft.getInstance().screen == this) onClose();
                    }
                }
                case CLOSE -> onClose();
            }
            return true;
        }
        return super.keyReleased(key, scan, mods);
    }

    // ================================================================ рисование

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        List<Entry> list = current();
        RadialMenuLayout.Ring ring = ring(list.size());
        int slots = ring.slots();
        while (hover.size() < slots)
            hover.add(new UIAnim(0F, PWPTheme.Animations.DURATION_FAST, UIAnim.EASE_OUT_CUBIC));
        float a = open.value();
        if (preview) drawPreviewWorld(g);
        lastMx = mx;
        lastMy = my;
        int hovSlot = slotUnder(ring, mx, my);
        if (preview && previewHoverItem >= 0 && path.isEmpty() && ring.slotOf(previewHoverItem) >= 0)
            hovSlot = ring.slotOf(previewHoverItem);
        int hovItem = ring.itemAt(hovSlot);
        boolean centerHot = hovSlot < 0 && centerAction() != null && inCenter(ring, mx, my);
        float r1 = ring.r1() * (0.9F + 0.1F * a);
        float r0 = ring.r0();

        // мир вокруг не затемняется (шаблон Ж): один тёмный полупрозрачный диск
        arc(g, ring.cx(), ring.cy(), 0, r1, 0, 360, UIDraw.fade(Styles.Radial.DISC, a));
        for (int s = 0; s < slots; s++) {
            int item = ring.itemAt(s);
            boolean live = item == RadialMenuLayout.BACK
                    || (item >= 0 && list.get(item).enabled());
            float h = hover.get(s)
                    .to(s == hovSlot && item != RadialMenuLayout.EMPTY ? 1F : 0F)
                    .value();
            double a0 = ring.start(s), a1 = a0 + ring.step();
            if (h > 0.01F) {
                // наведение — серый сектор до внешнего края (у выключенного — едва заметно, клик поглощается)
                int fill = live ? Styles.Radial.SECTOR_SELECTED : Styles.Radial.SECTOR_DISABLED;
                float grow = live ? r1 + h * RadialMenuLayout.GROW : r1;
                arc(g, ring.cx(), ring.cy(), r0, grow, a0, a1, UIDraw.fade(fill, a * h * (live ? 1F : 0.5F)));
            }
            if (item >= 0 && list.get(item).hold() != null && item == holding) {
                // прогресс удержания — полоса по внешнему краю сектора
                Entry e = list.get(item);
                float p = Math.max(0F, Math.min(1F, e.hold().progress()));
                float ro = r1 + h * RadialMenuLayout.GROW + 1;
                arc(
                        g,
                        ring.cx(),
                        ring.cy(),
                        ro,
                        ro + WTheme.RADIAL_HOLD_W,
                        a0,
                        a1,
                        UIDraw.fade(Styles.Radial.HOLD_TRACK, a));
                if (p > 0F)
                    arc(
                            g,
                            ring.cx(),
                            ring.cy(),
                            ro,
                            ro + WTheme.RADIAL_HOLD_W,
                            a0,
                            a0 + (a1 - a0) * p,
                            UIDraw.fade(e.accent(), a));
            }
        }
        drawSeparatorsAndRing(g, ring, list, r0, r1, a);
        for (int s = 0; s < slots; s++) {
            int item = ring.itemAt(s);
            if (item == RadialMenuLayout.BACK) drawBackSlot(g, ring, s, s == hovSlot, a);
            else if (item >= 0) drawSector(g, ring, s, list.get(item), a);
        }
        if (UIAudit.ON) UIAudit.meaning(true);
        Entry hovered = hovItem >= 0 ? list.get(hovItem) : null;
        boolean needHint = drawCenter(g, ring, hovered, hovItem == RadialMenuLayout.BACK, centerHot, a);
        // окошко сбоку (Squad G_0358: «HAB (Spawn Bunker) · 500 · описание»): у пункта с ценой, лимитом или описанием —
        // всегда; у прочих — только если что-то не влезло в центр
        if (hovered != null
                && (needHint
                        || hovered.extra().cost() != null
                        || hovered.extra().badge() != null
                        || hovered.reasonLine() != null)) drawHint(g, ring, hovered, a);
        drawChips(g, ring, a);
        if (UIAudit.ON) UIAudit.meaning(false);
        drawKeys(g, ring, a);
        tickHold(list, hovItem);
    }

    // условная сцена тест-стенда: тёплые приглушённые цвета летнего поля (как кадры Squad), без текста
    private static final int PREVIEW_SKY_TOP = 0xFF6F8CA6;
    private static final int PREVIEW_SKY_HAZE = 0xFFB9C3C4;
    private static final int PREVIEW_HILLS = 0xFF6E7A6A;
    private static final int PREVIEW_TREES = 0xFF2F3D2C;
    private static final int PREVIEW_GROUND_NEAR_HORIZON = 0xFF8C8458;
    private static final int PREVIEW_GROUND = 0xFF5E5536;
    private static final int PREVIEW_FENCE = 0xFF3E3428;

    /** Тест-стенд: пункт, наведённый «как будто мышью», пока мышь не двигали (снимок показывает центр и окошко). */
    private int previewHoverItem = -1;

    /** Тест-стенд: показать пункт {@code item} наведённым (центр — имя и цена, сбоку — окошко). */
    public WarfareRadialScreen previewHover(int item) {
        this.previewHoverItem = item;
        return this;
    }

    @Override
    public void mouseMoved(double mx, double my) {
        previewHoverItem = -1;
        // позиция для «держи → наведи → отпусти» (отпускание клавиши без движения мыши)
        lastMx = mx;
        lastMy = my;
        super.mouseMoved(mx, my);
    }

    /**
     * Тест-стенд: вместо мира — условная сцена (небо, дымка, холмы, земля), без текста. В игре радиалку рисуют поверх
     * мира, а без подложки в галерее кадры копились (полупрозрачный диск становился непрозрачным, строки клавиш
     * разных кадров ложились друг на друга — slot3 02.12).
     */
    private void drawPreviewWorld(GuiGraphics g) {
        int w = width, h = height;
        int horizon = (int) (h * 0.55);
        g.fillGradient(0, 0, w, horizon, PREVIEW_SKY_TOP, PREVIEW_SKY_HAZE);
        g.fillGradient(0, horizon, w, h, PREVIEW_GROUND_NEAR_HORIZON, PREVIEW_GROUND);
        // дальние холмы и лес — ступенчатые силуэты (детерминированно от ширины, без случайностей)
        int step = Math.max(2, w / 160);
        for (int x = 0; x < w; x += step) {
            double t = x / (double) Math.max(1, w);
            int hill = (int) (h * (0.035 + 0.025 * Math.sin(t * 9.0) + 0.015 * Math.sin(t * 23.0 + 1.3)));
            g.fill(x, horizon - hill, Math.min(w, x + step), horizon, PREVIEW_HILLS);
            int tree = ((x * 7919) % 97) < 30 ? (int) (h * (0.03 + ((x * 31) % 17) / 400.0)) : 0;
            if (tree > 0) g.fill(x, horizon - hill - tree, Math.min(w, x + step), horizon - hill, PREVIEW_TREES);
        }
        // ближний забор (как сцена G_0358) — тёмные столбы и две жерди по нижней трети
        int fy = (int) (h * 0.68);
        for (int x = w / 12; x < w; x += Math.max(8, w / 9)) g.fill(x, fy, x + Math.max(2, w / 200), h, PREVIEW_FENCE);
        g.fill(0, fy + h / 20, w, fy + h / 20 + Math.max(1, h / 120), PREVIEW_FENCE);
        g.fill(0, fy + h / 7, w, fy + h / 7 + Math.max(1, h / 120), PREVIEW_FENCE);
    }

    private boolean inCenter(RadialMenuLayout.Ring r, double mx, double my) {
        return Math.hypot(mx - r.cx(), my - r.cy()) < r.r0();
    }

    /** Волосяные линии между секторами и белое кольцо по внутреннему краю; блок — красная дуга своего сектора. */
    private void drawSeparatorsAndRing(
            GuiGraphics g, RadialMenuLayout.Ring ring, List<Entry> list, float r0, float r1, float a) {
        // белое кольцо Squad составное: дуга на каждый слот, на границах — явные зазоры (G_0358, A_1850)
        int ringW = RadialMenuLayout.ringWidth(r0);
        int n = ring.slots();
        if (n <= 1) {
            arc(g, ring.cx(), ring.cy(), r0 - ringW, r0, 0, 360, UIDraw.fade(Styles.Radial.INNER_RING, a));
            return;
        }
        double step = ring.step();
        double sepDeg = Math.toDegrees(0.5 / Math.max(1.0, ring.mid())); // ~1 px на среднем радиусе
        double gap = RadialMenuLayout.ringGapDeg(r0, step);
        for (int s = 0; s < n; s++) {
            double b = ring.start(s);
            arc(g, ring.cx(), ring.cy(), r0, r1, b - sepDeg, b + sepDeg, UIDraw.fade(Styles.Radial.DISC_SEPARATOR, a));
            int item = ring.itemAt(s);
            boolean blocked = item >= 0 && list.get(item).blocked();
            int c = blocked ? WTheme.STATUS_BAD : Styles.Radial.INNER_RING;
            int w = blocked ? ringW + BLOCK_RING_EXTRA : ringW;
            arc(g, ring.cx(), ring.cy(), r0 - w, r0, b + gap / 2, b + step - gap / 2, UIDraw.fade(c, a));
        }
    }

    /** Значок сектора (+ бейдж «папка», + счётчик «0/2» под значком). Названия и цены в секторе нет — они в центре. */
    private void drawSector(GuiGraphics g, RadialMenuLayout.Ring ring, int slot, Entry e, float a) {
        int[] c = ring.iconAt(slot);
        int is = ring.icon();
        float thick = ring.thickness();
        float minScale = minScale();
        int iconColor = !e.enabled() ? Styles.Radial.ICON_DISABLED : Styles.Radial.ICON;
        if (e.icon() == null) {
            drawSectorLabel(g, ring, slot, e, a);
            return;
        }
        // под значком — счётчик (Squad «0/2») или, если меню просит подписи, короткое имя (только целиком)
        Component under = e.extra().badge();
        float underScale = minScale;
        if (under == null && sectorCaptions()) {
            String label = e.label().getString();
            int blockH = is + 1 + font.lineHeight;
            int room = RadialLayout.labelWidthAt(ring.mid(), ring.step(), thick, ring.center(slot), blockH);
            if (blockH <= thick - 2 * WTheme.RADIAL2_RING_W && font.width(label) <= room) {
                under = e.label();
                underScale = 1F;
            }
        }
        int underH = under == null ? 0 : Math.round(font.lineHeight * underScale) + 1;
        if (is + underH > thick - 2 * WTheme.RADIAL2_RING_W) {
            under = null; // не влезает в толщину кольца — только значок (счётчик есть в подсказке)
            underH = 0;
        }
        int y = c[1] - (is + underH) / 2;
        WDraw.icon(g, e.icon(), c[0] - is / 2, y, is, UIDraw.fade(iconColor, a));
        if (e.folder()) drawFolderBadge(g, c[0] - is / 2 - 2, y - 1, a);
        if (under != null) {
            int tc = !e.enabled() ? Styles.Radial.TEXT_DISABLED : Styles.Radial.CAPTION;
            drawScaled(g, under, c[0], y + is + 1, underScale, tc, a);
        }
    }

    /** Пункт без значка — короткая подпись в секторе (мельче при нужде, слово не рвётся); не влезла — только в центре. */
    private void drawSectorLabel(GuiGraphics g, RadialMenuLayout.Ring ring, int slot, Entry e, float a) {
        int[] c = ring.iconAt(slot);
        float mid = ring.mid();
        int chord = (int) Math.floor(2 * mid * Math.sin(Math.toRadians(Math.min(ring.step(), 179) / 2)) * 0.8);
        RadialCenterText.Fit fit = RadialCenterText.fitMin(
                e.label().getString(),
                Math.min(ring.thickness(), chord) / 2F + 2,
                font.lineHeight + 1,
                2,
                font::width,
                minScale());
        int color = !e.enabled() ? Styles.Radial.TEXT_DISABLED : Styles.Radial.TEXT;
        if (fit != null) drawLines(g, fit, c[0], c[1], color, a);
    }

    /** «Назад»: белый круг со стрелкой на месте значка последнего слота (слева сверху, G_0358). */
    private void drawBackSlot(GuiGraphics g, RadialMenuLayout.Ring ring, int slot, boolean hov, float a) {
        int[] c = ring.iconAt(slot);
        int r = Math.max(WTheme.RADIAL2_BACK_R, ring.icon() / 2 + 1);
        arc(g, c[0], c[1], 0, r, 0, 360, UIDraw.fade(hov ? Styles.Radial.BACK_BG_HOVER : Styles.Radial.BACK_BG, a));
        int is = Math.max(WTheme.RADIAL2_BACK_ICON, r);
        UIDraw.icon(
                g,
                com.pwp.coreclient.ui.UIIcon.BACK,
                c[0] - is / 2,
                c[1] - is / 2,
                is,
                UIDraw.fade(Styles.Radial.BACK_ICON, a));
    }

    /** Бейдж «папка» (жёлтая папка у значка подуровня, как у Squad). */
    private static void drawFolderBadge(GuiGraphics g, int x, int y, float a) {
        int c = UIDraw.fade(Styles.Radial.FOLDER, a);
        int w = WTheme.RADIAL2_FOLDER_W, hh = WTheme.RADIAL2_FOLDER_H;
        g.fill(x - 1, y, x + w + 1, y + hh + 2, UIDraw.fade(Styles.Radial.FOLDER_SHADOW, a)); // подложка-тень
        g.fill(x, y + 1, x + 3, y + 2, c); // ушко
        g.fill(x, y + 2, x + w, y + 1 + hh, c);
    }

    /** Наименьший масштаб текста: ×1 при GUI 2 (свод, раздел 24 п. 10). */
    private static float minScale() {
        return RadialCenterText.minScaleFor(Minecraft.getInstance().getWindow().getGuiScale());
    }

    /**
     * Центр: название наведённого пункта, под ним цена со значком (крупнее) или причина отказа (красным). Не наведено
     * — заголовок уровня и инфо. Возвращает true, если наведённому пункту нужна подсказка сбоку (что-то не влезло или
     * есть описание).
     */
    private boolean drawCenter(
            GuiGraphics g, RadialMenuLayout.Ring ring, Entry e, boolean backHovered, boolean centerHot, float a) {
        float ch = centerHover.to(centerHot ? 1F : 0F).value();
        float cr = ring.r0() - RadialMenuLayout.ringWidth(ring.r0()) - 1;
        int cx = ring.cx(), cy = ring.cy();
        if (ch > 0.01F) arc(g, cx, cy, 0, cr, 0, 360, UIDraw.fade(Styles.Radial.SECTOR_SELECTED, a * ch));
        if (activeHold != null && holding >= 0) {
            // прогресс удержания — серое кольцо внутри белого (A_1850), цветом пункта
            float p = Math.max(0F, Math.min(1F, activeHold.progress()));
            float w = WTheme.RADIAL_HOLD_W + 1;
            arc(g, cx, cy, cr - w - 1, cr - 1, 0, 360, UIDraw.fade(Styles.Radial.HOLD_TRACK_CENTER, a));
            if (p > 0F) arc(g, cx, cy, cr - w - 1, cr - 1, 0, 360.0 * p, UIDraw.fade(Colors.ACCENT, a));
        }
        int lineH = font.lineHeight + 1;
        float textR = RadialMenuLayout.textRadius(ring);
        float minScale = minScale();
        double gui = guiScale();
        float nameBig = RadialCenterText.crisp(NAME_SCALE, gui);

        if (e == null) {
            Component main = backHovered ? Component.translatable("pwp_ui_radial.back") : levelTitle();
            Component info = backHovered ? null : centerInfo();
            int maxLines = info != null ? NAME_LINES : 3;
            RadialCenterText.Fit fit =
                    RadialCenterText.fitAt(main.getString(), textR, lineH, maxLines, font::width, nameBig);
            if (fit == null)
                fit = RadialCenterText.fitMin(main.getString(), textR, lineH, maxLines, font::width, minScale);
            if (fit == null) {
                // заголовок не встаёт в круг без мелкого шрифта (TINY_TEXT slot4): целиком плашкой под диском
                Component plate = info == null
                        ? main
                        : Component.empty().append(main).append(" · ").append(info);
                drawPlateBelow(g, ring, plate, a);
                return false;
            }
            int mainH = Math.round(fit.lines().size() * lineH * fit.scale());
            boolean infoFits = info != null
                    && RadialMenuLayout.centerStack(
                                    cy, textR, 1, new int[] {mainH, lineH}, new int[] {fitWidth(fit), font.width(info)})
                            .fits();
            RadialMenuLayout.Stack st =
                    RadialMenuLayout.centerStack(cy, textR, 1, new int[] {mainH, infoFits ? lineH : 0}, new int[] {
                        fitWidth(fit), infoFits ? font.width(info) : 0
                    });
            drawLines(g, fit, cx, st.tops()[0] + mainH / 2, Styles.Radial.TEXT, a);
            if (infoFits) drawScaled(g, info, cx, st.tops()[1], 1F, Styles.Radial.HINT_COST, a);
            else if (info != null) drawPlateBelow(g, ring, info, a);
            return false;
        }

        Component name = e.label();
        Component reason = e.reasonLine();
        Component cost = reason == null ? e.costLine() : null;
        int nameColor = e.enabled() ? Styles.Radial.TEXT : Styles.Radial.TEXT_DISABLED;
        boolean needHint = e.extra().description() != null;

        // второй блок: причина (красным, до двух строк) или цена (крупно, со значком)
        RadialCenterText.Fit reasonFit = null;
        int costW = 0;
        if (reason != null) {
            reasonFit = RadialCenterText.fitMin(reason.getString(), textR, lineH, REASON_LINES, font::width, minScale);
            if (reasonFit == null) needHint = true;
        } else if (cost != null) {
            costW = (e.extra().costIcon() != null ? font.lineHeight + 2 : 0) + font.width(cost);
        }
        // крупнее — лучше (Squad: имя и цена в центре ×1,5–×2 от прочего текста): пары «цена × имя» от крупной к
        // мелкой, первая вписанная в круг стопка
        float[] nameScales = nameBig > 1F ? new float[] {nameBig, 1F} : new float[] {1F};
        float[] costScales = costW > 0
                ? new float[] {RadialCenterText.crisp(COST_SCALE, gui), RadialCenterText.crisp(COST_SCALE_MID, gui), 1F}
                : new float[] {1F};
        boolean wantSub = reasonFit != null || costW > 0;
        RadialCenterText.Fit fit = null;
        RadialMenuLayout.Stack st = null;
        int nameH = 0, subH = 0;
        float costScale = 0F;
        search:
        for (float cs : costScales) {
            for (float ns : nameScales) {
                RadialCenterText.Fit f = ns > 1F
                        ? RadialCenterText.fitAt(name.getString(), textR, lineH, NAME_LINES, font::width, ns)
                        : RadialCenterText.fitMin(name.getString(), textR, lineH, NAME_LINES, font::width, minScale);
                if (f == null) continue;
                int nh = Math.round(f.lines().size() * lineH * f.scale());
                int sh = 0, sw = 0;
                if (reasonFit != null) {
                    sh = Math.round(reasonFit.lines().size() * lineH * reasonFit.scale());
                    sw = fitWidth(reasonFit);
                } else if (costW > 0) {
                    sh = Math.round(font.lineHeight * cs) + 1;
                    sw = Math.round(costW * cs);
                }
                RadialMenuLayout.Stack s2 =
                        RadialMenuLayout.centerStack(cy, textR, 2, new int[] {nh, sh}, new int[] {fitWidth(f), sw});
                if (!s2.fits()) continue;
                fit = f;
                st = s2;
                nameH = nh;
                subH = sh;
                costScale = cs;
                break search;
            }
        }
        if (fit == null) {
            // вместе не встали — в центре только имя, цена/причина — в подсказке сбоку
            if (wantSub) needHint = true;
            subH = 0;
            fit = RadialCenterText.fitAt(name.getString(), textR, lineH, 3, font::width, nameBig);
            if (fit == null) fit = RadialCenterText.fitMin(name.getString(), textR, lineH, 3, font::width, minScale);
            nameH = fit == null ? 0 : Math.round(fit.lines().size() * lineH * fit.scale());
            st = RadialMenuLayout.centerStack(
                    cy, textR, 2, new int[] {nameH, 0}, new int[] {fit == null ? 0 : fitWidth(fit), 0});
        }
        if (fit == null) needHint = true;
        else drawLines(g, fit, cx, st.tops()[0] + nameH / 2, nameColor, a);
        if (subH > 0 && reasonFit != null) {
            drawLines(g, reasonFit, cx, st.tops()[1] + subH / 2, WTheme.STATUS_BAD, a);
        } else if (subH > 0 && cost != null) {
            drawCost(g, cost, e.extra().costIcon(), cx, st.tops()[1], costScale, e.blocked(), a);
        }
        return needHint;
    }

    private static double guiScale() {
        return Minecraft.getInstance().getWindow().getGuiScale();
    }

    private int fitWidth(RadialCenterText.Fit fit) {
        int w = 0;
        for (String l : fit.lines()) w = Math.max(w, font.width(l));
        return Math.round(w * fit.scale());
    }

    /** Цена в центре: значок ресурса и число, крупнее названия (Squad G_0358: молоток и «500»). */
    private void drawCost(
            GuiGraphics g, Component cost, WarfareIcon icon, int cx, int top, float s, boolean bad, float a) {
        int iconW = icon != null ? font.lineHeight + 2 : 0;
        int total = Math.round((iconW + font.width(cost)) * s);
        int x = cx - total / 2;
        if (icon != null) {
            int is = Math.round(font.lineHeight * s);
            WDraw.icon(g, icon, x, top, is, UIDraw.fade(Styles.Radial.FOLDER, a));
            x += Math.round(iconW * s);
        }
        int color = bad ? WTheme.STATUS_BAD : Styles.Radial.TEXT;
        g.pose().pushPose();
        g.pose().translate(x, top, 0);
        g.pose().scale(s, s, 1F);
        UIDraw.text(g, font, cost, 0, 0, UIDraw.fade(color, a), true);
        g.pose().popPose();
    }

    /** Строки {@link RadialCenterText.Fit} по центру точки (cx, cy). */
    private void drawLines(GuiGraphics g, RadialCenterText.Fit fit, int cx, int cy, int color, float a) {
        int lineH = font.lineHeight + 1;
        float s = fit.scale();
        int total = Math.round(fit.lines().size() * lineH * s);
        float y = cy - total / 2F;
        for (String line : fit.lines()) {
            drawScaled(g, Component.literal(line), cx, Math.round(y), s, color, a);
            y += lineH * s;
        }
    }

    /** Строка по центру {@code cx}, верх — {@code top}, масштаб {@code s}. */
    private void drawScaled(GuiGraphics g, Component c, int cx, int top, float s, int color, float a) {
        if (s >= 0.999F) {
            UIDraw.text(g, font, c, cx - font.width(c) / 2, top, UIDraw.fade(color, a), true);
            return;
        }
        g.pose().pushPose();
        g.pose().translate(cx - font.width(c) * s / 2F, top, 0);
        g.pose().scale(s, s, 1F);
        UIDraw.text(g, font, c, 0, 0, UIDraw.fade(color, a), true);
        g.pose().popPose();
    }

    /**
     * Подсказка сбоку (Squad G_0358: «HAB (Spawn Bunker) · 500 · описание»): полное имя, цена, причина целиком,
     * описание. Место — {@link RadialMenuLayout#hint}: справа, иначе под диском; целиком на экране, выше строки клавиш.
     */
    private void drawHint(GuiGraphics g, RadialMenuLayout.Ring ring, Entry e, float a) {
        int w = RadialMenuLayout.hintWidth(ring, width, HINT_W);
        int textW = w - 2 * Spacing.SM;
        Component cost = e.reasonLine() == null ? e.costLine() : null;
        Component reason = e.reasonLine();
        Component desc = e.extra().description();
        Component costText = cost != null ? cost : e.extra().badge();
        int lineH = font.lineHeight + 1;
        int bottomLimit = Math.min(height - RadialMenuLayout.edge(width), RadialMenuLayout.keysTop(width, height) - 2);
        int room = bottomLimit - RadialMenuLayout.edge(width);
        // заголовок и цена крупнее описания (Squad G_0358: «HAB (Spawn Bunker)» и «500» заметно крупнее строки
        // описания); не влезает по высоте или слово шире строки — ×1
        float big = RadialCenterText.crisp(HINT_TITLE_SCALE, guiScale());
        HintText t = null;
        for (float s : big > 1F ? new float[] {big, 1F} : new float[] {1F}) {
            t = hintText(e.label(), costText, reason, desc, textW, s, lineH);
            if (s <= 1F || (t.fits() && t.h() <= room)) break;
        }
        int h = t.h;
        Rect r = RadialMenuLayout.hint(ring, width, height, w, h, RadialMenuLayout.keysTop(width, height));
        reserveBottom(r);
        if (UIAudit.ON) UIAudit.box(g, LayoutAudit.Kind.CONTAINER, r.x(), r.y(), r.w(), r.h());
        UIDraw.rect(g, r, UIDraw.fade(Styles.Radial.HINT_BG, a));
        UIDraw.accentBar(
                g,
                r.x(),
                r.y(),
                r.h(),
                Spacing.ACCENT_BAR,
                UIDraw.fade(e.blocked() ? WTheme.STATUS_BAD : e.accent(), a));
        int ty = r.y() + Spacing.XS;
        int x = r.x() + Spacing.SM;
        int titleColor = e.enabled() ? Styles.Radial.HINT_TITLE : Styles.Radial.TEXT_DISABLED;
        ty = linesScaled(g, t.title, x, ty, t.scale, titleColor, true, a);
        if (!t.cost.isEmpty())
            ty = linesScaled(g, t.cost, x, ty + Spacing.XXS, t.scale, Styles.Radial.HINT_COST, false, a);
        if (!t.reason.isEmpty()) ty = lines(g, t.reason, x, ty + Spacing.XXS, WTheme.STATUS_BAD, false, a);
        if (!t.desc.isEmpty()) lines(g, t.desc, x, ty + Spacing.XXS, Styles.Radial.HINT_TEXT, false, a);
    }

    /** Строки окошка сбоку при масштабе заголовка и цены {@code scale}. */
    private record HintText(
            List<String> title,
            List<String> cost,
            List<String> reason,
            List<String> desc,
            float scale,
            int h,
            boolean fits) {}

    private HintText hintText(
            Component title, Component cost, Component reason, Component desc, int textW, float s, int lineH) {
        int bigW = (int) Math.floor(textW / s);
        boolean fits = RadialCenterText.longestWord(title.getString(), font::width) <= bigW
                && (cost == null || RadialCenterText.longestWord(cost.getString(), font::width) <= bigW);
        List<String> titleL = TextFit.wrap(title.getString(), bigW, 0, font::width);
        List<String> costL = cost == null ? List.of() : TextFit.wrap(cost.getString(), bigW, 0, font::width);
        List<String> reasonL = reason == null ? List.of() : TextFit.wrap(reason.getString(), textW, 0, font::width);
        List<String> descL = desc == null ? List.of() : TextFit.wrap(desc.getString(), textW, 0, font::width);
        int bigLine = Math.round(lineH * s);
        int h = 2 * Spacing.XS + titleL.size() * bigLine;
        if (!costL.isEmpty()) h += Spacing.XXS + costL.size() * bigLine;
        for (List<String> block : List.of(reasonL, descL))
            if (!block.isEmpty()) h += Spacing.XXS + block.size() * lineH;
        return new HintText(titleL, costL, reasonL, descL, s, h, fits);
    }

    private int linesScaled(GuiGraphics g, List<String> ls, int x, int y, float s, int color, boolean shadow, float a) {
        if (s <= 1F) return lines(g, ls, x, y, color, shadow, a);
        int step = Math.round((font.lineHeight + 1) * s);
        for (String l : ls) {
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            g.pose().scale(s, s, 1F);
            UIDraw.text(g, font, Component.literal(l), 0, 0, UIDraw.fade(color, a), shadow);
            g.pose().popPose();
            y += step;
        }
        return y;
    }

    private int lines(GuiGraphics g, List<String> ls, int x, int y, int color, boolean shadow, float a) {
        for (String l : ls) {
            UIDraw.text(g, font, Component.literal(l), x, y, UIDraw.fade(color, a), shadow);
            y += font.lineHeight + 1;
        }
        return y;
    }

    /** Фишки запаса над диском (A_1850): значок и число каждой, под каждой — тонкая полоса заполнения. */
    private void drawChips(GuiGraphics g, RadialMenuLayout.Ring ring, float a) {
        List<Chip> chips = supplyChips();
        if (chips == null || chips.isEmpty()) return;
        int icon = font.lineHeight;
        int gapIn = 2, gapBetween = Spacing.SM;
        int[] cw = new int[chips.size()];
        int total = 2 * Spacing.XS;
        for (int i = 0; i < chips.size(); i++) {
            cw[i] = icon + gapIn + font.width(String.valueOf(chips.get(i).value()));
            total += cw[i] + (i > 0 ? gapBetween : 0);
        }
        int h = Spacing.XS + font.lineHeight + 2 + 2 + Spacing.XXS;
        Rect r = RadialMenuLayout.chips(ring, width, total, h);
        UIDraw.rect(g, r, UIDraw.fade(Styles.Radial.HINT_BG, a));
        int x = r.x() + Spacing.XS;
        int y = r.y() + Spacing.XS;
        for (int i = 0; i < chips.size(); i++) {
            Chip c = chips.get(i);
            WDraw.icon(g, c.icon(), x, y, icon, UIDraw.fade(c.color(), a));
            UIDraw.text(
                    g,
                    font,
                    Component.literal(String.valueOf(c.value())),
                    x + icon + gapIn,
                    y,
                    UIDraw.fade(Styles.Radial.TEXT, a),
                    true);
            int barY = y + font.lineHeight + 2;
            g.fill(x, barY, x + cw[i], barY + 2, UIDraw.fade(Styles.Radial.HOLD_TRACK, a));
            if (c.max() > 0) {
                int fill = (int) Math.round(cw[i] * Math.max(0, Math.min(1.0, c.value() / (double) c.max())));
                if (fill > 0) g.fill(x, barY, x + fill, barY + 2, UIDraw.fade(c.color(), a));
            }
            x += cw[i] + gapBetween;
        }
    }

    /** Длинная строка центра (не наведено) — плашкой под диском, целиком. */
    private void drawPlateBelow(GuiGraphics g, RadialMenuLayout.Ring ring, Component text, float a) {
        int maxW = Math.min(width - 2 * Spacing.SM, (int) (ring.r1() * 2F));
        List<String> lines = TextFit.wrap(text.getString(), maxW - 2 * Spacing.SM, 0, font::width);
        int w = 0;
        for (String l : lines) w = Math.max(w, font.width(l));
        w += 2 * Spacing.SM;
        int h = lines.size() * (font.lineHeight + 1) + 2 * Spacing.XS;
        int keysTop = RadialMenuLayout.keysTop(width, height);
        int top = (int) (ring.cy() + ring.r1() + RadialMenuLayout.GROW + Spacing.SM);
        if (top + h > keysTop - Spacing.XS) top = Math.max(Spacing.XS, keysTop - Spacing.XS - h);
        Rect r = Rect.of(ring.cx() - w / 2, top, w, h);
        reserveBottom(r);
        UIDraw.rect(g, r, UIDraw.fade(Styles.Radial.HINT_BG, a));
        int y = r.y() + Spacing.XS;
        for (String l : lines) {
            drawScaled(g, Component.literal(l), ring.cx(), y, 1F, Styles.Radial.HINT_COST, a);
            y += font.lineHeight + 1;
        }
    }

    /** Клавиши внизу: «ЛКМ — выбрать» и, если есть куда вернуться, «ПКМ — назад». */
    private void drawKeys(GuiGraphics g, RadialMenuLayout.Ring ring, float a) {
        Component select = Component.translatable(
                "pwp_ui_game.radial.select",
                KeyNames.of(InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_LEFT)));
        Component back = backVisible()
                ? Component.translatable(
                        "pwp_ui_game.radial.back",
                        KeyNames.of(InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_RIGHT)))
                : null;
        String sep = "   ";
        // одна строка: обе подписи, если влезают между полями экрана; нет — только «выбрать» (назад — значком на диске)
        int parts = RadialMenuLayout.keysParts(
                width, font.width(select), back == null ? 0 : font.width(back), font.width(sep));
        Component line =
                parts == 2 ? Component.empty().append(select).append(sep).append(back) : select;
        int y = RadialMenuLayout.keysTop(width, height);
        boolean blocked = bottomTaken > y;
        bottomTaken = Integer.MIN_VALUE;
        if (parts == 0 || !RadialMenuLayout.keysFit(ring, width, height) || blocked) return; // диск и подсказка важнее
        UIDraw.text(g, font, line, ring.cx() - font.width(line) / 2, y, UIDraw.fade(PWPTheme.Text.MUTED, a), true);
    }

    /** Низ самой нижней подсказки/плашки этого кадра (строка клавиш рисуется только ниже неё). */
    private int bottomTaken = Integer.MIN_VALUE;

    private void reserveBottom(Rect r) {
        bottomTaken = Math.max(bottomTaken, r.bottom());
    }

    /** Удержание: курсор ушёл с пункта — отмена; действие закончилось — сброс. */
    private void tickHold(List<Entry> list, int hovItem) {
        if (activeHold == null) return;
        if (activeHold.done()) {
            activeHold = null;
            holding = -1;
            return;
        }
        if (hovItem != holding || holding >= list.size() || list.get(holding).hold() == null) cancelHold();
    }

    private void cancelHold() {
        if (activeHold != null) activeHold.cancel();
        activeHold = null;
        holding = -1;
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
            List<Entry> list = current();
            RadialMenuLayout.Ring ring = ring(list.size());
            int slot = slotUnder(ring, mx, my);
            int item = ring.itemAt(slot);
            // клик мимо кольца (далеко за краем) или в пустой центр — закрыть без действия, как в Squad
            if (slot < 0 && !(centerAction() != null && inCenter(ring, mx, my)) && item != RadialMenuLayout.BACK) {
                onClose();
                return true;
            }
            if (item == RadialMenuLayout.BACK) {
                goBack();
                return true;
            }
            if (slot < 0 && centerAction() != null && inCenter(ring, mx, my)) {
                if (!preview) centerAction().run();
                return true;
            }
            if (item >= 0) {
                Entry e = list.get(item);
                if (e.extra().children() != null) {
                    openFolder(e); // папки открываются и в превью — пакетов нет
                } else if (preview) {
                    return true;
                } else if (e.hold() != null) {
                    cancelHold();
                    holding = item;
                    activeHold = e.hold();
                    activeHold.start();
                } else if (e.action() != null) e.action().run();
                return true;
            }
            if (slot >= 0) return true; // пустой слот — клик поглощается
        }
        if (button == 1 && goBack()) return true;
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

    /** {@code Esc} — назад, если есть куда (UI_SPEC: «Esc/ПКМ — назад»), иначе закрыть. */
    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE && goBack()) return true;
        // меню, открытое коротким нажатием, закрывается той же клавишей (Squad); автоповтор удержания не в счёт —
        // пока клавишу держат, openedByTap ещё false
        if (isOpenKey(key, scan) && HoldToSelect.closesOnRepress(openedByTap)) {
            closedByKeyAt = System.currentTimeMillis();
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void removed() {
        cancelHold();
        super.removed();
    }
}
