package com.pigeostudios.pwp.warfare.client.gui.deploy;

import com.pigeostudios.pwp.warfare.client.gui.ui.AnimMap;
import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.kit.LoadoutVariant;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.layout.Align;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Снаряжение выбранного кита, как экран роли в Squad: слоты (СТВОЛ/ВТОРИЧКА/ГРАНАТЫ/СПЕЦ) плашкой «ствол · вариант»,
 * под слотом с вариантами — всегда видимая строка кнопок «Мушка / Коллиматор / Оптика» (иконка + подпись), выбранная
 * подсвечена; узко — кнопки столбиком. Рюкзак — рядом иконок, внизу — описание роли. Раньше варианты прятались в
 * выпадающий список, который раскрывался при наведении (панель прыгала) или кликом по плашке.
 *
 * <p>Раскладка — одна функция {@link #layout}, общая для рисования и клика.
 */
@OnlyIn(Dist.CLIENT)
public class LoadoutPanel {
    private record Alt(int index, Rect rect) {}

    private record SlotRow(DeployData.LoadoutSlot slot, Rect label, Rect bar, List<Alt> alts, boolean column) {}

    /** Минимальная ширина кнопки варианта в строке; уже — кнопки столбиком. */
    private static final int CHIP_MIN_W = 52;

    private record Layout(DeployData.KitRecord kit, Rect title, List<SlotRow> rows, Rect description) {}

    private final AnimMap hover = new AnimMap();

    private static Optional<DeployData.KitRecord> kit(String name) {
        return DeployData.kits.stream().filter(k -> k.name().equals(name)).findFirst();
    }

    static Component slotLabel(String label) {
        return switch (label) {
            case "PRIMARY", "SECONDARY", "THROWABLE", "SPECIAL", "BACKPACK" -> Component.translatable(
                    "gui.pwpwarfare.deploy.slot." + label.toLowerCase());
            default -> Component.literal(label);
        };
    }

    private Layout layout(Rect area, String selectedKit) {
        var ko = kit(selectedKit);
        if (ko.isEmpty()) return null;
        DeployData.KitRecord kit = ko.get();
        Rect title = area.top(WTheme.SLOT_BAR_H + Spacing.XXS);
        int y = title.bottom() + Spacing.XS;
        List<SlotRow> rows = new ArrayList<>();
        for (DeployData.LoadoutSlot slot : kit.loadout()) {
            if (y + WTheme.SLOT_LABEL_H + WTheme.SLOT_BAR_H > area.bottom()) break;
            Rect label = Rect.of(area.x(), y, area.w(), WTheme.SLOT_LABEL_H);
            Rect bar = Rect.of(area.x(), label.bottom(), area.w(), WTheme.SLOT_BAR_H);
            y = bar.bottom() + WTheme.SLOT_GAP;
            boolean pack = slot.label().equals("BACKPACK");
            boolean hasAlt = !pack && slot.hasAlternatives();
            List<Alt> alts = new ArrayList<>();
            boolean column = false;
            if (hasAlt) {
                int n = slot.options().size();
                int gap = Spacing.XXS;
                int chipW = (area.w() - gap * (n - 1)) / n;
                column = chipW < CHIP_MIN_W;
                int ay = bar.bottom() + 1;
                if (column) {
                    for (int i = 0; i < n; i++) {
                        alts.add(new Alt(
                                i, Rect.of(area.x() + Spacing.SM, ay, area.w() - Spacing.SM, WTheme.SLOT_ALT_H)));
                        ay += WTheme.SLOT_ALT_H + 1;
                    }
                } else {
                    for (int i = 0; i < n; i++) {
                        int cx = area.x() + i * (chipW + gap);
                        int w = i == n - 1 ? area.right() - cx : chipW;
                        alts.add(new Alt(i, Rect.of(cx, ay, w, WTheme.SLOT_ALT_H)));
                    }
                    ay += WTheme.SLOT_ALT_H + 1;
                }
                y = ay + WTheme.SLOT_GAP;
            }
            rows.add(new SlotRow(slot, label, bar, alts, column));
        }
        Rect desc = Rect.of(area.x(), y + Spacing.XS, area.w(), Math.max(0, area.bottom() - y - Spacing.XS));
        return new Layout(kit, title, rows, desc);
    }

    public void render(GuiGraphics g, Rect area, int mx, int my, String selectedKit, float o) {
        Font font = Minecraft.getInstance().font;
        Layout l = layout(area, selectedKit);
        if (l == null) {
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
        DeployData.KitRecord kit = l.kit();
        boolean avail = kit.available();
        // шапка кита
        Rect t = l.title();
        WDraw.well(g, t, o);
        UIDraw.accentBar(
                g,
                t.x(),
                t.y(),
                t.h(),
                Spacing.ACCENT_BAR_SELECTED,
                UIDraw.fade(avail ? Colors.ACCENT : WTheme.STATUS_BAD, o));
        Component state = avail
                ? Component.translatable("gui.pwpwarfare.deploy.loadout.title")
                : Component.translatable("gui.pwpwarfare.deploy.loadout.unavailable");
        int sw = WDraw.pillWidth(font, state);
        boolean pill = t.w() > sw + Spacing.XXL * 2;
        if (pill)
            WDraw.pill(
                    g,
                    font,
                    t.right() - sw - Spacing.XS,
                    t.centerY() - WDraw.pillHeight(font) / 2,
                    state,
                    avail ? PWPTheme.Text.MUTED : WTheme.STATUS_BAD,
                    o);
        WDraw.text(
                g,
                font,
                Component.literal(DeployData.getDisplayName(kit.name())),
                t.inset(Spacing.SM, 0, pill ? sw + Spacing.SM * 2 : Spacing.XS, 0),
                Align.START,
                avail ? PWPTheme.Colors.TEXT_ACCENT : WTheme.STATUS_BAD,
                true,
                o);

        for (SlotRow row : l.rows()) renderSlot(g, font, kit, row, mx, my, o);

        Rect d = l.description();
        if (d.h() > font.lineHeight * 2
                && kit.description() != null
                && !kit.description().isEmpty()) {
            UIDraw.hline(g, d.x(), d.right(), d.y(), UIDraw.fade(PWPTheme.Styles.Glass.BORDER, o * 0.5F));
            WDraw.paragraph(
                    g,
                    font,
                    Component.literal(kit.description()),
                    d.inset(Spacing.XXS, Spacing.XS, Spacing.XXS, 0),
                    PWPTheme.Spacing.REASON_LINES_MAX,
                    PWPTheme.Text.MUTED,
                    o);
        }
    }

    private void renderSlot(GuiGraphics g, Font font, DeployData.KitRecord kit, SlotRow row, int mx, int my, float o) {
        DeployData.LoadoutSlot slot = row.slot();
        String key = kit.name() + ":" + slot.label();
        WDraw.text(
                g,
                font,
                slotLabel(slot.label()),
                row.label().inset(Spacing.XXS, 0, 0, 0),
                Align.START,
                PWPTheme.Text.CAPTION,
                false,
                o);
        Rect bar = row.bar();
        if (slot.label().equals("BACKPACK")) {
            WDraw.well(g, bar, o);
            int ix = bar.x() + Spacing.XXS;
            int iy = bar.centerY() - WTheme.ITEM_SIZE / 2;
            for (var opt : slot.options()) {
                if (ix + WTheme.ITEM_SIZE > bar.right() - Spacing.XXS) break;
                g.renderFakeItem(opt.stack(), ix, iy);
                g.renderItemDecorations(font, opt.stack(), ix, iy);
                ix += WTheme.ITEM_SIZE + Spacing.XXS;
            }
            return;
        }
        boolean hasAlt = slot.hasAlternatives();
        int sel = selected(kit, slot);
        DeployData.LoadoutOption opt = slot.options().get(sel);
        WDraw.tile(g, bar, 0F, 0F, 1F, o);
        int iy = bar.centerY() - WTheme.ITEM_SIZE / 2;
        g.renderFakeItem(opt.stack(), bar.x() + Spacing.XS + Spacing.ACCENT_BAR, iy);
        int right = bar.right() - Spacing.XS;
        int count = opt.stack().getCount();
        if (count > 0 && (slot.label().equals("PRIMARY") || slot.label().equals("SECONDARY"))) {
            Component c = Component.literal("×" + count);
            int cw = font.width(c);
            UIDraw.text(
                    g,
                    font,
                    c,
                    right - cw,
                    bar.centerY() - font.lineHeight / 2 + 1,
                    UIDraw.fade(PWPTheme.Colors.TEXT_ACCENT, o),
                    false);
            right -= cw + Spacing.XS;
        }
        int tx = bar.x() + Spacing.XS + Spacing.ACCENT_BAR + WTheme.ITEM_SIZE + Spacing.XS;
        WDraw.text(
                g,
                font,
                barLabel(slot, opt),
                Rect.of(tx, bar.y(), right - tx, bar.h()),
                Align.START,
                PWPTheme.Text.BODY,
                false,
                o);

        for (Alt alt : row.alts()) {
            Rect r = alt.rect();
            boolean isSel = alt.index() == sel;
            float ah = hover.get(key + "#" + alt.index(), r.contains(mx, my));
            WDraw.tile(g, r, ah, isSel ? 1F : 0F, 1F, o);
            if (isSel) {
                UIDraw.accentBarH(g, r.x(), r.bottom() - 1, r.w(), 1, UIDraw.fade(Colors.ACCENT, o));
            }
            DeployData.LoadoutOption ao = slot.options().get(alt.index());
            Component label = variantLabel(ao);
            int iconW = WTheme.ITEM_SIZE + Spacing.XXS;
            // иконка — если влезает вместе с подписью (в узкой кнопке строки — только подпись)
            boolean icon = row.column() || r.w() >= iconW + font.width(label) + 2 * Spacing.XS;
            int atx = r.x() + Spacing.XS;
            if (icon) {
                g.renderFakeItem(ao.stack(), atx - Spacing.XXS, r.centerY() - WTheme.ITEM_SIZE / 2);
                atx += iconW;
            }
            WDraw.text(
                    g,
                    font,
                    label,
                    Rect.of(atx, r.y(), r.right() - atx - Spacing.XXS, r.h()),
                    row.column() || icon ? Align.START : Align.CENTER,
                    isSel ? PWPTheme.Colors.TEXT_ACCENT : PWPTheme.Text.BODY,
                    false,
                    o);
        }
    }

    /** id обвеса в слоте ствола TaCZ ({@code AttachmentSCOPE}/{@code AttachmentMUZZLE}) или null. */
    private static String attachment(net.minecraft.world.item.ItemStack st, String nbt) {
        var tag = st.getTag();
        if (tag == null || !tag.contains(nbt)) return null;
        var att = tag.getCompound(nbt).getCompound("tag");
        return att.contains("AttachmentId") ? att.getString("AttachmentId") : null;
    }

    /**
     * Подпись варианта ствола, как в Squad: «Мушка / Коллиматор / Оптика / Глушитель» ({@link LoadoutVariant});
     * не распознали — имя предмета. Раньше варианты были подписаны вразнобой: «G36-C», «G36K (Red Dot)», «G36K (Optic)».
     */
    static Component variantLabel(DeployData.LoadoutOption opt) {
        var kind = LoadoutVariant.of(
                opt.name(), attachment(opt.stack(), "AttachmentSCOPE"), attachment(opt.stack(), "AttachmentMUZZLE"));
        String key = LoadoutVariant.langKey(kind);
        return key == null ? Component.literal(opt.name()) : Component.translatable(key);
    }

    /** Плашка слота с вариантами: «ствол · вариант» (имя без приписки), без вариантов — имя предмета. */
    static Component barLabel(DeployData.LoadoutSlot slot, DeployData.LoadoutOption opt) {
        if (!slot.hasAlternatives()) return Component.literal(opt.name());
        // одно имя ствола на все варианты — берём у первого с припиской, иначе у самого предмета
        String base = LoadoutVariant.baseName(opt.name());
        for (var o : slot.options()) {
            if (!o.name().equals(LoadoutVariant.baseName(o.name()))) {
                base = LoadoutVariant.baseName(o.name());
                break;
            }
        }
        return Component.literal(base + "  · ").append(variantLabel(opt));
    }

    private static int selected(DeployData.KitRecord kit, DeployData.LoadoutSlot slot) {
        int sel = DeployData.getSelectedIndex(kit.name(), slot.label());
        if (sel < 0 || sel >= slot.options().size()) sel = slot.defaultIndex();
        return Math.max(0, Math.min(slot.options().size() - 1, sel));
    }

    /** Клик по кнопке варианта — выбор; true — выбор сменился (экран шлёт его серверу). */
    public boolean mouseClicked(double mx, double my, int btn, Rect area, String selectedKit) {
        if (btn != 0) return false;
        Layout l = layout(area, selectedKit);
        if (l == null) return false;
        String kitName = l.kit().name();
        for (SlotRow row : l.rows()) {
            for (Alt alt : row.alts()) {
                if (alt.rect().contains(mx, my)) {
                    if (DeployData.getSelectedIndex(kitName, row.slot().label()) == alt.index()) return false;
                    DeployData.setSelectedIndex(kitName, row.slot().label(), alt.index());
                    return true;
                }
            }
        }
        return false;
    }
}
