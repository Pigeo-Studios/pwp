package com.pigeostudios.pwp.warfare.client.gui.deploy;

import com.pigeostudios.pwp.warfare.client.gui.ui.AnimMap;
import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.kit.LoadoutVariant;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.layout.DeployKitLayout;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Панель снаряжения, как у Squad (SQUAD_KIT_MENU.md §2, кадр J_0019): «ОСНОВНОЕ ОРУЖИЕ», полное имя ствола с обвесами
 * через « + », крупный силуэт; «ЗАПАСНОЕ» и «ОСОБОЕ» — два блока в строку; «РЮКЗАК» — значки без рамок (гранаты, бинты
 * и прочее); внизу — имя ствола и четыре строки цифр ({@link GunStats}). Раскладка — {@link DeployKitLayout#loadout}.
 *
 * <p>Варианты ствола — по клику на блок: окно плиток в 2 колонки поверх колонки ролей и точек
 * ({@link DeployKitLayout#variants}): имя в две строки, силуэт, ёмкость магазина в углу; выбранная подсвечена. Выбрал —
 * окно закрывается. Раньше — ряд кнопок «Мушка / Коллиматор / Оптика» под слотом.
 */
@OnlyIn(Dist.CLIENT)
public class LoadoutPanel {
    private final AnimMap hover = new AnimMap();
    /** Открытое окно вариантов: метка слота (PRIMARY/SECONDARY/…) или null. */
    private String openSlot;
    /** Наведённый блок и с какого момента (подсказка после задержки UITooltip). */
    private String hoverKey;

    private long hoverSince;

    /** Кит, которого нет в {@link DeployData#kits} (предпросмотр кита из списка предметов), или null. */
    public DeployData.KitRecord fixedKit;

    private Optional<DeployData.KitRecord> kit(String name) {
        if (fixedKit != null && fixedKit.name().equals(name)) return Optional.of(fixedKit);
        return DeployData.kits.stream().filter(k -> k.name().equals(name)).findFirst();
    }

    /** Окно вариантов открыто — экран отдаёт ему клики первым. */
    public boolean windowOpen() {
        return openSlot != null;
    }

    public void closeWindow() {
        openSlot = null;
    }

    /** Открыть окно вариантов слота (предпросмотр кита открывает его сразу, как окно выбора Squad A_2149). */
    public void openWindow(String slotLabel) {
        openSlot = slotLabel;
    }

    private static DeployData.LoadoutSlot slot(DeployData.KitRecord kit, String label) {
        for (var s : kit.loadout()) if (s.label().equals(label)) return s;
        return null;
    }

    /** Предмет рюкзака и слот, к которому он относится (у гранат с вариантами — клик открывает окно). */
    private record PackItem(ItemStack stack, DeployData.LoadoutSlot slot) {}

    /** Рюкзак как у Squad: выбранные гранаты и всё из BACKPACK, плюс слоты без своего блока. */
    private static List<PackItem> packItems(DeployData.KitRecord kit) {
        List<PackItem> out = new ArrayList<>();
        for (var s : kit.loadout()) {
            switch (s.label()) {
                case "PRIMARY", "SECONDARY", "SPECIAL" -> {}
                case "BACKPACK" -> {
                    for (var o : s.options()) out.add(new PackItem(o.stack(), null));
                }
                default -> {
                    if (!s.options().isEmpty())
                        out.add(new PackItem(s.options().get(selected(kit, s)).stack(), s));
                }
            }
        }
        return out;
    }

    private static ItemStack selectedStack(DeployData.KitRecord kit, DeployData.LoadoutSlot s) {
        return s == null || s.options().isEmpty()
                ? ItemStack.EMPTY
                : s.options().get(selected(kit, s)).stack();
    }

    public void render(GuiGraphics g, Rect area, int mx, int my, String selectedKit, float o) {
        Font font = Minecraft.getInstance().font;
        var ko = kit(selectedKit);
        if (ko.isEmpty()) {
            WDraw.emptyState(
                    g,
                    font,
                    area,
                    WarfareIcon.BACKPACK,
                    Component.translatable("gui.pwpwarfare.deploy.loadout.none"),
                    Component.translatable("gui.pwpwarfare.deploy.loadout.none_hint"),
                    o);
            return;
        }
        DeployData.KitRecord kit = ko.get();
        List<PackItem> pack = packItems(kit);
        var l = DeployKitLayout.loadout(area, font.lineHeight, pack.size());
        boolean windowOn = openSlot != null;
        String hov = null;
        ItemStack hovStack = ItemStack.EMPTY;

        // ОСНОВНОЕ ОРУЖИЕ: подпись, полное имя, силуэт
        var primary = slot(kit, "PRIMARY");
        label(g, font, l.primaryLabel(), "pwp_ui_game.deploy.slot.primary", o);
        ItemStack gun = selectedStack(kit, primary);
        if (!gun.isEmpty()) {
            DeployText.wrap(
                    g,
                    font,
                    fullName(gun),
                    l.primaryName().inset(0, 1, 0, 0),
                    UIDraw.fade(PWPTheme.Text.BODY, o),
                    false,
                    false,
                    false);
        }
        if (box(g, font, l.primaryBox(), kit, primary, mx, my, windowOn, o)) {
            hov = "PRIMARY";
            hovStack = gun;
        }

        // ЗАПАСНОЕ · ОСОБОЕ
        var side = slot(kit, "SECONDARY");
        var special = slot(kit, "SPECIAL");
        label(g, font, l.sideLabel(), "pwp_ui_game.deploy.slot.side", o);
        label(g, font, l.specialLabel(), "pwp_ui_game.deploy.slot.special", o);
        if (box(g, font, l.sideBox(), kit, side, mx, my, windowOn, o)) {
            hov = "SECONDARY";
            hovStack = selectedStack(kit, side);
        }
        if (box(g, font, l.specialBox(), kit, special, mx, my, windowOn, o)) {
            hov = "SPECIAL";
            hovStack = selectedStack(kit, special);
        }

        // РЮКЗАК — значки без рамок
        label(g, font, l.packLabel(), "pwp_ui_game.deploy.slot.backpack", o);
        for (int i = 0; i < l.packCells().size(); i++) {
            Rect c = l.packCells().get(i);
            PackItem it = pack.get(i);
            boolean over = !windowOn && c.contains(mx, my);
            if (over) UIDraw.rect(g, c, UIDraw.fade(PWPTheme.Styles.Cell.BG_HOVER, o));
            int ix = c.x() + (c.w() - 16) / 2, iy = c.y() + (c.h() - 16) / 2;
            g.renderFakeItem(it.stack(), ix, iy);
            g.renderItemDecorations(font, it.stack(), ix, iy);
            if (over) {
                hov = "pack" + i;
                hovStack = it.stack();
            }
        }
        if (pack.size() > l.packCells().size()) {
            // не влезло (минимальное окно) — число скрытых, а не обрезанный ряд
            Component more = Component.translatable(
                    "pwp_ui_game.deploy.pack.more", pack.size() - l.packCells().size());
            DeployText.fitRight(
                    g,
                    font,
                    more,
                    l.packLabel().right(),
                    l.packLabel().y() + 1,
                    l.packLabel().w() / 2,
                    UIDraw.fade(PWPTheme.Text.MUTED, o));
        }

        // сведения о стволе: черта, имя, четыре строки цифр
        if (!l.statRows().isEmpty() && !gun.isEmpty()) {
            Rect rule = l.statsRule();
            UIDraw.hline(g, rule.x(), rule.right(), rule.y(), UIDraw.fade(PWPTheme.Styles.Glass.BORDER, o * 0.6F));
            DeployText.fit(
                    g,
                    font,
                    Component.literal(LoadoutVariant.baseName(gun.getHoverName().getString())),
                    l.statsTitle().x(),
                    l.statsTitle().y() + 1,
                    l.statsTitle().w(),
                    UIDraw.fade(PWPTheme.Text.HEADING, o),
                    false);
            List<Component> stats = GunStats.lines(gun);
            for (int i = 0; i < l.statRows().size() && i < stats.size(); i++) {
                Rect r = l.statRows().get(i);
                DeployText.fit(
                        g, font, stats.get(i), r.x(), r.y() + 1, r.w(), UIDraw.fade(PWPTheme.Text.MUTED, o), false);
            }
        }

        // подсказка предмета под курсором (имя и обвесы; у слота с вариантами — «нажмите — варианты»)
        if (hov == null || !hov.equals(hoverKey)) hoverSince = System.currentTimeMillis();
        hoverKey = hov;
        if (!hovStack.isEmpty() && System.currentTimeMillis() - hoverSince >= UITooltip.delayMs()) {
            List<Component> lines = attachmentLines(hovStack);
            DeployData.LoadoutSlot hs = hov == null ? null : slot(kit, hov);
            if (hs != null && hs.hasAlternatives()) {
                lines.add(Component.translatable(
                                "pwp_ui_game.deploy.variants.open", hs.options().size())
                        .withStyle(st -> st.withColor(Colors.TEXT_ACCENT)));
            }
            var mc = Minecraft.getInstance();
            UITooltip.render(
                    g,
                    new UITooltip.Content(hovStack.getHoverName(), lines),
                    mx,
                    my,
                    mc.getWindow().getGuiScaledWidth(),
                    mc.getWindow().getGuiScaledHeight(),
                    o);
        }
    }

    private static void label(GuiGraphics g, Font font, Rect r, String key, float o) {
        if (r.h() <= 0) return;
        DeployText.fit(
                g,
                font,
                com.pwp.coreclient.ui.UIType.caps(Component.translatable(key)),
                r.x(),
                r.y() + 1,
                r.w(),
                UIDraw.fade(PWPTheme.Text.HEADING, o),
                false);
    }

    /**
     * Блок предмета: фон чуть светлее панели, силуэт во весь блок; у слота с вариантами — их число в углу. Пустой слот
     * (у роли нет запасного) — пустой блок, как у Squad. Возвращает «под курсором».
     */
    private boolean box(
            GuiGraphics g,
            Font font,
            Rect r,
            DeployData.KitRecord kit,
            DeployData.LoadoutSlot s,
            int mx,
            int my,
            boolean windowOn,
            float o) {
        if (r.h() <= 0) return false;
        boolean over = !windowOn && r.contains(mx, my);
        boolean alt = s != null && s.hasAlternatives();
        float h = hover.get(kit.name() + ":" + (s == null ? r.toString() : s.label()), over && alt);
        UIDraw.rect(g, r, UIDraw.fade(PWPTheme.Styles.Cell.BG, o));
        if (h > 0.01F) UIDraw.rect(g, r, UIDraw.fade(PWPTheme.Styles.Cell.BG_HOVER, o * h));
        if (s != null && openSlot != null && openSlot.equals(s.label()))
            UIDraw.outline(g, r, UIDraw.fade(Colors.ACCENT, o));
        ItemStack st = selectedStack(kit, s);
        if (!st.isEmpty()) DeployText.item(g, st, r.x() + 2, r.y() + 2, r.w() - 4, r.h() - 4);
        if (alt) {
            Component n = Component.literal(String.valueOf(s.options().size()));
            int nw = font.width(n);
            UIDraw.text(
                    g,
                    font,
                    n,
                    r.right() - nw - 3,
                    r.bottom() - font.lineHeight - 1,
                    UIDraw.fade(Colors.TEXT_ACCENT, o),
                    true);
        }
        return over && !st.isEmpty();
    }

    /**
     * Окно вариантов поверх колонки ролей и точек (рисовать последним). {@code over} — левый верх и предел высоты.
     */
    public void renderWindow(GuiGraphics g, Rect over, int mx, int my, String selectedKit, float o) {
        if (openSlot == null) return;
        var ko = kit(selectedKit);
        DeployData.LoadoutSlot s = ko.map(k -> slot(k, openSlot)).orElse(null);
        if (s == null || !s.hasAlternatives()) {
            openSlot = null;
            return;
        }
        DeployData.KitRecord kit = ko.get();
        Font font = Minecraft.getInstance().font;
        var mc = Minecraft.getInstance();
        var v = DeployKitLayout.variants(
                over,
                mc.getWindow().getGuiScaledWidth(),
                mc.getWindow().getGuiScaledHeight(),
                s.options().size(),
                font.lineHeight);
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        UIDraw.rect(g, v.window(), UIDraw.fade(PWPTheme.Styles.Tooltip.BG, o));
        UIDraw.outline(g, v.window(), UIDraw.fade(PWPTheme.Styles.Glass.BORDER, o));
        int sel = selected(kit, s);
        for (int i = 0; i < v.tiles().size(); i++) {
            Rect t = v.tiles().get(i);
            var opt = s.options().get(i);
            boolean isSel = i == sel;
            float h = hover.get("tile" + i, t.contains(mx, my));
            UIDraw.rect(g, t, UIDraw.fade(WTILE_BG, o));
            if (h > 0.01F) UIDraw.rect(g, t, UIDraw.fade(PWPTheme.Styles.Cell.BG_HOVER, o * h));
            if (isSel) UIDraw.outline(g, t, UIDraw.fade(Colors.ACCENT, o));
            // имя — до двух строк сверху слева (ствол + обвесы)
            DeployText.wrap(
                    g,
                    font,
                    fullName(opt.stack()),
                    Rect.of(t.x() + 3, t.y() + 3, t.w() - 6, 2 * font.lineHeight + 1),
                    UIDraw.fade(isSel ? Colors.TEXT_ACCENT : PWPTheme.Text.BODY, o),
                    false,
                    false,
                    false);
            int top = t.y() + 3 + 2 * (font.lineHeight + 1);
            DeployText.item(g, opt.stack(), t.x() + 2, top, t.w() - 4, t.bottom() - top - 2);
            int mag = GunStats.magazine(opt.stack());
            if (mag > 0) {
                Component n = Component.literal(String.valueOf(mag));
                UIDraw.text(
                        g,
                        font,
                        n,
                        t.right() - font.width(n) - 3,
                        t.bottom() - font.lineHeight - 1,
                        UIDraw.fade(PWPTheme.Text.MUTED, o),
                        false);
            }
        }
        g.pose().popPose();
    }

    /** Плитка варианта — тёмно-синяя, как «можно взять» у Squad. */
    private static final int WTILE_BG = 0xCC1B2A44;

    /** Полное имя ствола как у Squad: имя + обвесы через « + » (прицел, дульное, рукоять, приклад, фонарь). */
    static Component fullName(ItemStack stack) {
        Component name =
                Component.literal(LoadoutVariant.baseName(stack.getHoverName().getString()));
        var out = name.copy();
        for (String nbt : new String[] {
            "AttachmentSCOPE", "AttachmentMUZZLE", "AttachmentGRIP", "AttachmentSTOCK", "AttachmentLASER"
        }) {
            Component a = attachmentName(stack, nbt);
            if (a != null) out.append(" + ").append(a);
        }
        return out;
    }

    private static List<Component> attachmentLines(ItemStack stack) {
        List<Component> lines = new ArrayList<>();
        String[][] parts = {
            {"AttachmentSCOPE", "scope"},
            {"AttachmentMUZZLE", "muzzle"},
            {"AttachmentGRIP", "grip"},
            {"AttachmentSTOCK", "stock"},
            {"AttachmentLASER", "laser"}
        };
        for (String[] p : parts) {
            Component name = attachmentName(stack, p[0]);
            if (name != null) lines.add(Component.translatable("gui.pwpwarfare.deploy.variant.tip." + p[1], name));
        }
        if (lines.isEmpty() && stack.getTag() != null && stack.getTag().contains("GunId"))
            lines.add(Component.translatable("gui.pwpwarfare.deploy.variant.tip.no_attachments"));
        return lines;
    }

    /** Имя обвеса TaCZ в слоте ствола (предмет обвеса из NBT ствола, имя — от самого мода) или null. */
    private static Component attachmentName(ItemStack gun, String nbt) {
        var tag = gun.getTag();
        if (tag == null || !tag.contains(nbt)) return null;
        var att = ItemStack.of(tag.getCompound(nbt));
        return att.isEmpty() ? null : att.getHoverName();
    }

    private static int selected(DeployData.KitRecord kit, DeployData.LoadoutSlot slot) {
        int sel = DeployData.getSelectedIndex(kit.name(), slot.label());
        if (sel < 0 || sel >= slot.options().size()) sel = slot.defaultIndex();
        return Math.max(0, Math.min(slot.options().size() - 1, sel));
    }

    /** Итог клика по панели/окну. */
    public enum Click {
        /** Мимо панели и окна. */
        NONE,
        /** Поглощён (открыли/закрыли окно). */
        CONSUMED,
        /** Выбран другой вариант — экран шлёт выбор серверу. */
        CHANGED
    }

    /**
     * Клик: окно открыто — плитка выбирает вариант и закрывает окно, клик мимо окна только закрывает его; окно закрыто —
     * клик по блоку слота с вариантами открывает окно.
     */
    public Click mouseClicked(double mx, double my, int btn, Rect area, Rect over, String selectedKit) {
        var ko = kit(selectedKit);
        if (ko.isEmpty()) {
            openSlot = null;
            return Click.NONE;
        }
        DeployData.KitRecord kit = ko.get();
        Font font = Minecraft.getInstance().font;
        if (openSlot != null) {
            DeployData.LoadoutSlot s = slot(kit, openSlot);
            if (s != null && btn == 0) {
                var mc = Minecraft.getInstance();
                var v = DeployKitLayout.variants(
                        over,
                        mc.getWindow().getGuiScaledWidth(),
                        mc.getWindow().getGuiScaledHeight(),
                        s.options().size(),
                        font.lineHeight);
                for (int i = 0; i < v.tiles().size(); i++) {
                    if (!v.tiles().get(i).contains(mx, my)) continue;
                    openSlot = null;
                    if (selected(kit, s) == i) return Click.CONSUMED;
                    DeployData.setSelectedIndex(kit.name(), s.label(), i);
                    return Click.CHANGED;
                }
                if (v.window().contains(mx, my)) return Click.CONSUMED;
            }
            openSlot = null;
            return Click.CONSUMED;
        }
        if (btn != 0 || !area.contains(mx, my)) return Click.NONE;
        List<PackItem> pack = packItems(kit);
        var l = DeployKitLayout.loadout(area, font.lineHeight, pack.size());
        String[] labels = {"PRIMARY", "SECONDARY", "SPECIAL"};
        Rect[] boxes = {l.primaryBox(), l.sideBox(), l.specialBox()};
        for (int i = 0; i < labels.length; i++) {
            DeployData.LoadoutSlot s = slot(kit, labels[i]);
            if (s != null && s.hasAlternatives() && boxes[i].contains(mx, my)) {
                openSlot = s.label();
                return Click.CONSUMED;
            }
        }
        for (int i = 0; i < l.packCells().size(); i++) {
            DeployData.LoadoutSlot s = pack.get(i).slot();
            if (s != null && s.hasAlternatives() && l.packCells().get(i).contains(mx, my)) {
                openSlot = s.label();
                return Click.CONSUMED;
            }
        }
        return Click.CONSUMED;
    }
}
