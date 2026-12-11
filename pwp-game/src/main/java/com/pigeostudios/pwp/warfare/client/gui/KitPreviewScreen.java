package com.pigeostudios.pwp.warfare.client.gui;

import com.pigeostudios.pwp.warfare.client.gui.deploy.DeployData;
import com.pigeostudios.pwp.warfare.client.gui.deploy.LoadoutPanel;
import com.pigeostudios.pwp.warfare.client.gui.deploy.PortraitRenderer;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIBackdrop;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.layout.DeployKitLayout;
import com.pwp.coreclient.ui.layout.DeployLayout;
import com.pwp.coreclient.ui.layout.GridGuide;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Предпросмотр кита — та же раскладка, что режим «снаряжение» экрана K (Squad J_0019): плоская колонка «СНАРЯЖЕНИЕ :
 * РОЛЬ», слева панель снаряжения ({@link LoadoutPanel}: основное оружие, запасное, особое, рюкзак, четыре строки цифр),
 * справа боец и подпись роли (значок, имя крупно, зелёная линия, описание). Кит берётся из {@link DeployData#kits} по
 * имени; нет там — собирается из списка предметов (хотбар 0 — основное, 1 — запасное, 2 — особое, остальное и рюкзак
 * 9–35 — рюкзак, 36–40 — броня). Кнопка «Назад» — справа внизу, на месте главной кнопки K.
 */
public class KitPreviewScreen extends Screen implements com.pwp.coreclient.ui.ScreenScale.Dense {
    private final Screen parent;
    private final String kitName;
    private final List<ItemStack> items;
    private final LoadoutPanel loadout = new LoadoutPanel();
    private final PortraitRenderer portrait = new PortraitRenderer();
    private final DeployData.KitRecord kit;
    private UIButton back;

    public KitPreviewScreen(Screen parent, String kitName, List<ItemStack> items) {
        super(Component.literal(DeployData.getDisplayName(kitName)));
        this.parent = parent;
        this.kitName = kitName == null ? "" : kitName;
        this.items = items == null ? List.of() : items;
        DeployData.KitRecord known = DeployData.kits.stream()
                .filter(k -> k.name().equals(this.kitName))
                .findFirst()
                .orElse(null);
        this.kit = known != null ? known : fromItems(this.kitName, this.items);
        loadout.fixedKit = this.kit;
        // как окно выбора варианта Squad (A_2149): у ствола с вариантами плитки открыты сразу
        for (var s : this.kit.loadout())
            if ("PRIMARY".equals(s.label()) && s.hasAlternatives()) loadout.openWindow("PRIMARY");
    }

    /** Окно плиток — слева от колонки снаряжения (у Squad — поверх колонок ролей и точек); тесно — поверх панели. */
    private Rect variantArea(Rect col, Rect body, Rect panel) {
        int m = GridGuide.margin(width);
        int w = col.x() - GridGuide.gap(width) - m;
        // окно ровно такой ширины, какую ему даст DeployKitLayout.variants: уже — оно выйдет за слева-область и закроет
        // шапку колонки снаряжения («ОСНОВНОЕ ОРУЖИЕ» под плитками), поэтому тесно — поверх панели
        int need = (int) Math.round(
                net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScaledWidth()
                        * com.pwp.coreclient.ui.layout.DeployKitLayout.VARIANT_WINDOW_W);
        if (w >= Math.max(120, need)) return Rect.of(m, body.y(), w, body.h());
        // поверх панели — под подписью слота («ОСНОВНОЕ ОРУЖИЕ» и имя ствола остаются видны)
        int skip = 2 * font.lineHeight + 6;
        return Rect.of(panel.x(), panel.y() + skip, panel.w(), Math.max(0, panel.h() - skip));
    }

    /** Кит из списка предметов инвентаря (как раньше раскладывался по ячейкам). */
    private static DeployData.KitRecord fromItems(String name, List<ItemStack> items) {
        List<DeployData.LoadoutSlot> slots = new ArrayList<>();
        String[] hot = {"PRIMARY", "SECONDARY", "SPECIAL"};
        for (int i = 0; i < hot.length; i++) {
            ItemStack st = item(items, i);
            if (!st.isEmpty()) slots.add(one(hot[i], st));
        }
        List<DeployData.LoadoutOption> pack = new ArrayList<>();
        for (int i = 3; i < 36; i++) {
            ItemStack st = item(items, i);
            if (!st.isEmpty())
                pack.add(new DeployData.LoadoutOption(
                        "pack" + i, st.getHoverName().getString(), st));
        }
        if (!pack.isEmpty()) slots.add(new DeployData.LoadoutSlot("BACKPACK", pack, 0));
        List<ItemStack> armor = new ArrayList<>();
        for (int i = 36; i < 41; i++) if (!item(items, i).isEmpty()) armor.add(item(items, i));
        return new DeployData.KitRecord(name, "", "", true, "", 0, 0, slots, armor);
    }

    private static DeployData.LoadoutSlot one(String label, ItemStack st) {
        return new DeployData.LoadoutSlot(
                label,
                List.of(new DeployData.LoadoutOption(label, st.getHoverName().getString(), st)),
                0);
    }

    private static ItemStack item(List<ItemStack> items, int i) {
        return i >= 0 && i < items.size() && items.get(i) != null ? items.get(i) : ItemStack.EMPTY;
    }

    @Override
    protected void init() {
        back = new UIButton(
                        Component.translatable("gui.pwpwarfare.kit_preview.back"), () -> minecraft.setScreen(parent))
                .icon(com.pwp.coreclient.ui.UIIcon.BACK)
                .style(UIButton.Style.ACTION);
    }

    /** Колонка снаряжения — как колонка карты K (52 % контента, от 14 % высоты до строки кнопки). */
    private Rect column() {
        var r = DeployLayout.compute(width, height, font.lineHeight * 2, 130, 60, 0, 1, false, true, false);
        Rect c = r.content();
        int w = r.mapColumn().w();
        return Rect.of(c.centerX() - w / 2, c.y(), w, c.h());
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        UIBackdrop.overlay(g, width, height, UIBackdrop.Shade.NONE);
        Rect col = column();
        Component caption = DeployScreen.loadoutCaption(font, kitName, col.w() - 8);
        com.pwp.coreclient.ui.UIFlatColumn.draw(g, font, col, caption, 1F);
        int gap = GridGuide.gap(width);
        Rect body = col.inset(4, DeployLayout.COLUMN_HEADER + 4, 4, 4);
        Rect[] lp = GridGuide.columns(body, gap, DeployLayout.LOADOUT_SHARE, 1 - DeployLayout.LOADOUT_SHARE);
        loadout.render(g, lp[0], mx, my, kit.name(), 1F);
        var p = DeployKitLayout.portrait(lp[1], font.lineHeight, font.lineHeight * PWPTheme.Text.SCALE_TITLE);
        portrait.render(g, p.figure(), mx, my, weapon(), kit.armor(), 1F);
        DeployScreen.renderRoleCaption(g, p, kit, kit.name(), 1F);
        loadout.renderWindow(g, variantArea(col, body, lp[0]), mx, my, kit.name(), 1F);
        int m = GridGuide.margin(width);
        int bw = Math.max(125, back.preferredWidth() + Spacing.LG);
        back.setBounds(Rect.of(width - m - bw, height - m - DeployLayout.BUTTON_H, bw, DeployLayout.BUTTON_H));
        back.render(g, mx, my, pt);
    }

    private ItemStack weapon() {
        for (var s : kit.loadout()) {
            if (!"PRIMARY".equals(s.label()) || s.options().isEmpty()) continue;
            int i = DeployData.getSelectedIndex(kit.name(), s.label());
            if (i < 0 || i >= s.options().size())
                i = Math.max(0, Math.min(s.options().size() - 1, s.defaultIndex()));
            return s.options().get(i).stack();
        }
        return ItemStack.EMPTY;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int btn) {
        if (back != null && back.mouseClicked(mx, my, btn)) return true;
        Rect col = column();
        Rect body = col.inset(4, DeployLayout.COLUMN_HEADER + 4, 4, 4);
        Rect[] lp = GridGuide.columns(
                body, GridGuide.gap(width), DeployLayout.LOADOUT_SHARE, 1 - DeployLayout.LOADOUT_SHARE);
        if (loadout.mouseClicked(mx, my, btn, lp[0], variantArea(col, body, lp[0]), kit.name())
                != LoadoutPanel.Click.NONE) return true;
        if (btn == 0 && portrait.startDrag(lp[1], mx, my)) return true;
        return super.mouseClicked(mx, my, btn);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int btn, double dx, double dy) {
        if (portrait.drag(dx)) return true;
        return super.mouseDragged(mx, my, btn, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int btn) {
        if (back != null) back.mouseReleased(mx, my, btn);
        portrait.stopDrag();
        return super.mouseReleased(mx, my, btn);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
