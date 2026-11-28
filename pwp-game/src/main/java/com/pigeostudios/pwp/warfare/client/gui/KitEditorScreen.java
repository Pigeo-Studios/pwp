package com.pigeostudios.pwp.warfare.client.gui;

import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.kit.KitAltSlots;
import com.pigeostudios.pwp.warfare.menu.KitEditorMenu;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketSaveFactionKit;
import com.pigeostudios.pwp.warfare.network.PacketSaveKit;
import com.pwp.api.util.Parse;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.layout.Align;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

/**
 * Редактор кита (контейнер). Слоты ставит {@link KitEditorMenu} — здесь только отрисовка вокруг
 * них в тактическом стиле (стеклянная панель, подложки слотов, метки категорий) и настройки кита.
 *
 * <p>Раскладка (координаты от угла панели, слоты — из меню): шапка 0..16, настройки 18..82
 * (имя/категория, описание, «только лидер» + скины, лимиты), кит 86..160 (рюкзак 9-35 + хотбар
 * 0-8, над 1–4 — назначение), броня 164, справа — варианты для деплоя по рядам «Ствол», «Вторичка»/«Спец»,
 * «Гранаты» ({@link KitAltSlots}: у слота своё назначение, метки ставятся при сохранении), инвентарь игрока
 * 180..254, легенда снизу.
 */
public class KitEditorScreen extends AbstractContainerScreen<KitEditorMenu> {

    private EditBox descBox, maxTeamBox, maxSquadBox, minPlayersBox;
    private boolean keepContainerOpen;
    private final UILayer layer = new UILayer();
    private UIButton leaderButton;

    private static final String[] ALT_CATS = {"PRIMARY", "SECONDARY", "THROWABLE", "SPECIAL", "BACKPACK"};
    private static final int[] TAG_COLORS = {
        WTheme.KIT_TAG_PRIMARY,
        WTheme.KIT_TAG_SECONDARY,
        WTheme.KIT_TAG_THROWABLE,
        WTheme.KIT_TAG_SPECIAL,
        WTheme.KIT_TAG_BACKPACK
    };

    // Строки настроек (y от верха панели)
    private static final int ROW_NAME = WTheme.CONTAINER_HEADER_H + Spacing.XS;
    private static final int ROW_DESC = ROW_NAME + WTheme.FIELD_H + Spacing.XXS;
    private static final int ROW_FLAGS = ROW_DESC + WTheme.FIELD_H + Spacing.XXS;
    private static final int ROW_LIMITS = ROW_FLAGS + WTheme.FIELD_H + Spacing.XXS;
    /** Правая колонка (варианты, подписи): от этого x до правого края панели. */
    private static final int RIGHT_COL_X = 172;

    public KitEditorScreen(KitEditorMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = WTheme.KIT_EDITOR_W;
        this.imageHeight = WTheme.KIT_EDITOR_H;
        this.inventoryLabelY = 1000;
        this.titleLabelY = 1000;
    }

    @Override
    public void removed() {
        if (!keepContainerOpen) super.removed();
    }

    @Override
    protected void init() {
        super.init();
        keepContainerOpen = false;
        layer.clear();
        int x = leftPos, y = topPos;
        int pad = Spacing.XS + Spacing.XXS;

        // Описание: подпись слева, поле до правого края
        int descX = x + pad + font.width(tr("description")) + Spacing.XS;
        descBox = field(descX, y + ROW_DESC, x + imageWidth - pad - descX, menu.description);

        // Лимиты: «подпись [поле]» подряд
        int cx = x + pad;
        cx += font.width(tr("limit_team")) + Spacing.XS;
        maxTeamBox = number(cx, y + ROW_LIMITS, menu.maxPerTeam);
        cx += WTheme.NUMBER_FIELD_W + Spacing.SM;
        cx += font.width(tr("limit_squad")) + Spacing.XS;
        maxSquadBox = number(cx, y + ROW_LIMITS, menu.maxPerSquad);
        cx += WTheme.NUMBER_FIELD_W + Spacing.SM;
        cx += font.width(tr("limit_min_players")) + Spacing.XS;
        minPlayersBox = number(cx, y + ROW_LIMITS, menu.minSquadPlayers);

        // Кнопки: сохранить (шапка), «только лидер» и скины (строка флагов)
        UIButton save = new UIButton(tr("save"), this::saveKit)
                .style(UIButton.Style.ACCENT)
                .icon(UIIcon.CHECK);
        int sw = save.preferredWidth();
        save.setBounds(
                x + imageWidth - Spacing.XXS - sw, y + Spacing.XXS / 2, sw, WTheme.CONTAINER_HEADER_H - Spacing.XXS);
        layer.add(save);

        leaderButton = new UIButton(leaderLabel(), () -> {
                    menu.isLeaderOnly = !menu.isLeaderOnly;
                    leaderButton.selected(menu.isLeaderOnly).label(leaderLabel());
                })
                .style(UIButton.Style.DARK)
                .selected(menu.isLeaderOnly);
        leaderButton.setBounds(x + pad, y + ROW_FLAGS, leaderButton.preferredWidth(), WTheme.SMALL_BUTTON_H);
        layer.add(leaderButton);

        UIButton skins = new UIButton(tr("skins"), () -> {
                    keepContainerOpen = true;
                    Minecraft.getInstance().setScreen(new KitSkinSelectScreen(menu, this));
                })
                .style(UIButton.Style.DARK);
        int kw = skins.preferredWidth();
        skins.setBounds(x + imageWidth - pad - kw, y + ROW_FLAGS, kw, WTheme.SMALL_BUTTON_H);
        layer.add(skins);
    }

    private EditBox field(int x, int y, int w, String value) {
        EditBox box = new EditBox(
                font,
                x + Spacing.XXS,
                y + (WTheme.FIELD_H - font.lineHeight) / 2 + 1,
                w - Spacing.XS,
                font.lineHeight,
                Component.empty());
        box.setBordered(false);
        box.setValue(value != null ? value : "");
        addRenderableWidget(box);
        return box;
    }

    private EditBox number(int x, int y, int value) {
        return field(x, y, WTheme.NUMBER_FIELD_W, String.valueOf(value));
    }

    /** Подложка поля = прямоугольник EditBox с полями (обратная к {@link #field}). */
    private static Rect fieldRect(EditBox box) {
        return Rect.of(
                box.getX() - Spacing.XXS,
                box.getY() - (WTheme.FIELD_H - box.getHeight()) / 2 - 1,
                box.getWidth() + Spacing.XS,
                WTheme.FIELD_H);
    }

    private Component leaderLabel() {
        return tr(menu.isLeaderOnly ? "leader_only" : "leader_only_off");
    }

    private static Component tr(String key) {
        return Component.translatable("gui.pwpwarfare.kit_editor." + key);
    }

    // ================================================================ рисование

    @Override
    public void render(GuiGraphics gui, int mx, int my, float pt) {
        renderBackground(gui);
        super.render(gui, mx, my, pt);

        // назначение слотов 1–4 хотбара (ствол, вторичка, гранаты, спец) — поверх предметов
        for (int si = 0; si < 4; si++) renderTag(gui, si);

        // Пометки пополнения / сохранения NBT
        for (Slot slot : menu.slots) {
            if (slot.container == menu.kitInventory) {
                int idx = slot.getContainerSlot();
                if (idx >= 0 && idx < 49) {
                    int sx = leftPos + slot.x, sy = topPos + slot.y;
                    if (menu.saveNbtFlags[idx])
                        gui.fill(sx, sy, sx + WTheme.ITEM_SIZE, sy + WTheme.ITEM_SIZE, WTheme.KIT_SAVE_NBT_VEIL);
                    else if (menu.resupplyFlags[idx])
                        gui.fill(sx, sy, sx + WTheme.ITEM_SIZE, sy + WTheme.ITEM_SIZE, WTheme.KIT_RESUPPLY_VEIL);
                }
            }
        }

        // замечания к вариантам: рамка у слота + строка над подсказкой внизу
        java.util.List<KitAltSlots.Issue> issues = KitAltSlots.issues(this::itemId, this::gunId);
        for (KitAltSlots.Issue is : issues) {
            Slot s = menu.slots.get(is.slot());
            UIDraw.outline(
                    gui,
                    Rect.of(leftPos + s.x - 1, topPos + s.y - 1, WTheme.SLOT_WELL, WTheme.SLOT_WELL),
                    WTheme.STATUS_WARN);
        }
        if (!issues.isEmpty()) {
            int lastY = topPos + menu.slots.get(menu.slots.size() - 1).y + WTheme.ITEM_SIZE + Spacing.XS;
            Component warn = Component.translatable(
                    "gui.pwpwarfare.kit_editor.issue." + issues.get(0).key());
            if (issues.size() > 1) warn = warn.copy().append(" (+" + (issues.size() - 1) + ")");
            int pad = Spacing.XS + Spacing.XXS;
            UIDraw.rect(
                    gui,
                    Rect.of(leftPos + pad, lastY, imageWidth - 2 * pad, font.lineHeight + Spacing.XXS),
                    WTheme.SLOT_TAG_BG);
            UIDraw.text(
                    gui,
                    font,
                    UIDraw.ellipsize(font, warn, imageWidth - 2 * pad - Spacing.XS),
                    leftPos + pad + Spacing.XXS,
                    lastY + 1,
                    WTheme.STATUS_WARN,
                    false);
        }

        // пустой слот варианта — подсказка, что сюда класть (у предмета её добавляет getTooltipFromContainerItem)
        if (hoveredSlot != null
                && hoveredSlot.container == menu.kitInventory
                && !hoveredSlot.hasItem()
                && KitAltSlots.category(hoveredSlot.getContainerSlot()) != null) {
            gui.renderComponentTooltip(font, altHelp(hoveredSlot.getContainerSlot()), mx, my);
        }
        renderTooltip(gui, mx, my);
    }

    /** id предмета в слоте кита ("" — пусто). */
    private String itemId(int slot) {
        var st = menu.kitInventory.getItem(slot);
        return st.isEmpty()
                ? ""
                : net.minecraftforge.registries.ForgeRegistries.ITEMS
                        .getKey(st.getItem())
                        .toString();
    }

    /** GunId ствола TaCZ в слоте кита ("" — не ствол). */
    private String gunId(int slot) {
        var tag = menu.kitInventory.getItem(slot).getTag();
        return tag != null && tag.contains("GunId") ? tag.getString("GunId") : "";
    }

    /** Строки подсказки слота варианта: что за ряд, что заменяет в деплое, что класть. */
    private java.util.List<Component> altHelp(int slot) {
        String cat = KitAltSlots.category(slot).toLowerCase();
        java.util.List<Component> lines = new java.util.ArrayList<>();
        lines.add(Component.translatable("gui.pwpwarfare.kit_editor.variants." + cat)
                .withStyle(st -> st.withColor(PWPTheme.Colors.ACCENT)));
        lines.add(Component.translatable(
                "gui.pwpwarfare.kit_editor.variant_help",
                Component.translatable(
                        "gui.pwpwarfare.kit_editor.slot." + KitAltSlots.baseSlot(KitAltSlots.category(slot)))));
        if (cat.equals("primary") || cat.equals("secondary")) {
            lines.add(Component.translatable("gui.pwpwarfare.kit_editor.variant_help_gun"));
        }
        return lines;
    }

    @Override
    protected java.util.List<Component> getTooltipFromContainerItem(net.minecraft.world.item.ItemStack stack) {
        java.util.List<Component> lines = new java.util.ArrayList<>(super.getTooltipFromContainerItem(stack));
        if (hoveredSlot != null
                && hoveredSlot.container == menu.kitInventory
                && KitAltSlots.category(hoveredSlot.getContainerSlot()) != null) {
            lines.addAll(altHelp(hoveredSlot.getContainerSlot()));
        }
        return lines;
    }

    @Override
    protected void renderBg(GuiGraphics gui, float pt, int mx, int my) {
        int x = leftPos, y = topPos;
        int pad = Spacing.XS + Spacing.XXS;
        Rect panel = Rect.of(x, y, imageWidth, imageHeight);
        UIDraw.glass(gui, panel, 1F, true);
        WDraw.header(
                gui,
                font,
                panel.top(WTheme.CONTAINER_HEADER_H),
                WarfareIcon.EDIT,
                Component.translatable("gui.pwpwarfare.kit_editor.title", menu.kitName),
                null,
                1F);

        // --- настройки
        Rect nameRow = Rect.of(x + pad, y + ROW_NAME, imageWidth - 2 * pad, WTheme.FIELD_H);
        int lw = WDraw.text(gui, font, tr("name"), nameRow, Align.START, PWPTheme.Text.MUTED, false, 1F);
        String cat = menu.category != null && !menu.category.isEmpty() ? menu.category : "INFANTRY";
        Component catPill = Component.translatable("gui.pwpwarfare.kit_editor.category", cat);
        int pw = WDraw.pillWidth(font, catPill);
        WDraw.pill(
                gui,
                font,
                nameRow.right() - pw,
                nameRow.y() + (nameRow.h() - WDraw.pillHeight(font)) / 2,
                catPill,
                PWPTheme.Text.ACCENT,
                1F);
        WDraw.text(
                gui,
                font,
                Component.literal(menu.kitName),
                Rect.of(nameRow.x() + lw + Spacing.XS, nameRow.y(), nameRow.w() - lw - pw - Spacing.SM, nameRow.h()),
                Align.START,
                PWPTheme.Colors.ACCENT,
                false,
                1F);

        labelLeftOf(gui, descBox, tr("description"));
        WDraw.field(gui, fieldRect(descBox), descBox.isFocused(), 1F);
        labelLeftOf(gui, maxTeamBox, tr("limit_team"));
        labelLeftOf(gui, maxSquadBox, tr("limit_squad"));
        labelLeftOf(gui, minPlayersBox, tr("limit_min_players"));
        for (EditBox b : new EditBox[] {maxTeamBox, maxSquadBox, minPlayersBox})
            WDraw.field(gui, fieldRect(b), b.isFocused(), 1F);

        // --- подложки всех слотов меню
        for (Slot s : menu.slots) {
            WDraw.well(gui, Rect.of(x + s.x - 1, y + s.y - 1, WTheme.SLOT_WELL, WTheme.SLOT_WELL), 1F);
        }

        // --- подписи групп
        Slot offhand = menu.slots.get(40);
        Rect armorRow = Rect.of(
                x + offhand.x + WTheme.SLOT_WELL + Spacing.XS,
                y + offhand.y,
                RIGHT_COL_X - offhand.x - WTheme.SLOT_WELL - Spacing.XS,
                WTheme.ITEM_SIZE);
        WDraw.section(gui, font, armorRow, tr("armor"), PWPTheme.Text.ACCENT, 1F);

        // варианты для деплоя: подпись ряда над его слотами, цвет — как у базового слота
        int altLeft = x + KitEditorMenu.ALT_COL_X;
        altCaption(gui, altLeft, KitEditorMenu.ALT_ROW_Y[0], "PRIMARY", imageWidth - KitEditorMenu.ALT_COL_X - pad);
        altCaption(gui, altLeft, KitEditorMenu.ALT_ROW_Y[1], "SECONDARY", 2 * KitEditorMenu.ALT_PITCH);
        altCaption(
                gui,
                x + KitEditorMenu.altX(47),
                KitEditorMenu.ALT_ROW_Y[1],
                "SPECIAL",
                imageWidth - KitEditorMenu.altX(47) - pad);
        altCaption(gui, altLeft, KitEditorMenu.ALT_ROW_Y[2], "THROWABLE", imageWidth - KitEditorMenu.ALT_COL_X - pad);
        UIDraw.vline(
                gui,
                altLeft - Spacing.XS,
                y + KitEditorMenu.ALT_ROW_Y[0] - WTheme.SLOT_TAG_H - 1,
                y + KitEditorMenu.ALT_ROW_Y[2] + WTheme.ITEM_SIZE,
                PWPTheme.Styles.Glass.HEADER_DIVIDER);

        Slot firstInv = menu.slots.get(49);
        Rect invRow =
                Rect.of(x + RIGHT_COL_X, y + firstInv.y, imageWidth - RIGHT_COL_X - pad, font.lineHeight + Spacing.XXS);
        WDraw.section(gui, font, invRow, Component.translatable("container.inventory"), PWPTheme.Text.MUTED, 1F);

        // --- подсказка и легенда (низ панели)
        int lastY = y + menu.slots.get(menu.slots.size() - 1).y + WTheme.ITEM_SIZE + Spacing.XS;
        Rect hint = Rect.of(x + pad, lastY, imageWidth - 2 * pad, font.lineHeight + Spacing.XXS);
        WDraw.text(gui, font, tr("hint"), hint, Align.START, PWPTheme.Text.CAPTION, false, 1F);
        Rect legend = hint.translate(0, hint.h());
        int lx = legend.x();
        lx += swatch(gui, lx, legend, WTheme.KIT_RESUPPLY_VEIL, tr("legend_resupply"), PWPTheme.Colors.SUCCESS_LIGHT);
        swatch(gui, lx + Spacing.SM, legend, WTheme.KIT_SAVE_NBT_VEIL, tr("legend_save_nbt"), PWPTheme.Colors.INFO);

        layer.render(gui, mx, my, pt, width, height);
    }

    /** Цветной квадратик + подпись; возвращает занятую ширину. */
    private int swatch(GuiGraphics gui, int x, Rect row, int veil, Component label, int color) {
        int s = WTheme.KIT_LEGEND_SWATCH;
        int sy = row.y() + (row.h() - s) / 2;
        gui.fill(x, sy, x + s, sy + s, veil);
        UIDraw.outline(gui, Rect.of(x, sy, s, s), color);
        int tx = x + s + Spacing.XS;
        int tw = WDraw.text(
                gui, font, label, Rect.of(tx, row.y(), row.right() - tx, row.h()), Align.START, color, false, 1F);
        return s + Spacing.XS + tw;
    }

    private void labelLeftOf(GuiGraphics gui, EditBox box, Component label) {
        Rect f = fieldRect(box);
        int w = font.width(label);
        WDraw.text(
                gui,
                font,
                label,
                Rect.of(f.x() - Spacing.XS - w, f.y(), w, f.h()),
                Align.START,
                PWPTheme.Text.MUTED,
                false,
                1F);
    }

    /** Назначение слота хотбара 0–3 (ствол/вторичка/гранаты/спец) — метка над слотом. */
    private void renderTag(GuiGraphics gui, int si) {
        Slot s = menu.slots.get(si);
        int sx = leftPos + s.x, sy = topPos + s.y;
        Component lbl = Component.translatable("gui.pwpwarfare.kit_editor.slot." + si);
        int color = TAG_COLORS[si];
        Rect r = Rect.of(sx - 1, sy - WTheme.SLOT_TAG_H, font.width(lbl) + Spacing.XS, WTheme.SLOT_TAG_H);
        UIDraw.rect(gui, r, WTheme.SLOT_TAG_BG);
        UIDraw.hline(gui, r.x(), r.right(), r.bottom() - 1, color);
        UIDraw.text(gui, font, lbl, r.x() + Spacing.XXS, r.y(), color, false);
    }

    /** Подпись ряда вариантов над слотами (верх слотов — {@code rowY} от верха панели). */
    private void altCaption(GuiGraphics gui, int x, int rowY, String cat, int w) {
        int idx = java.util.Arrays.asList(ALT_CATS).indexOf(cat);
        Component lbl = Component.translatable("gui.pwpwarfare.kit_editor.variants." + cat.toLowerCase());
        int color = TAG_COLORS[idx];
        int ty = topPos + rowY - WTheme.SLOT_TAG_H - 1;
        Component fit = UIDraw.ellipsize(font, lbl, w);
        UIDraw.text(gui, font, fit, x - 1, ty, color, false);
        UIDraw.hline(gui, x - 1, x - 1 + Math.min(w, font.width(fit)), ty + font.lineHeight - 1, color);
    }

    @Override
    protected void renderLabels(GuiGraphics gui, int mx, int my) {}

    // ================================================================ действия

    private void saveKit() {
        // метки вариантов — по назначению слота (KitAltSlots), не вручную
        KitAltSlots.applyMarkers(
                menu.slotSkins, s -> !menu.kitInventory.getItem(s).isEmpty());
        menu.maxPerTeam = Parse.intOr(maxTeamBox.getValue(), menu.maxPerTeam);
        menu.maxPerSquad = Parse.intOr(maxSquadBox.getValue(), menu.maxPerSquad);
        menu.minSquadPlayers = Parse.intOr(minPlayersBox.getValue(), menu.minSquadPlayers);
        menu.category = menu.category != null ? menu.category : "INFANTRY";
        menu.description = descBox.getValue();

        // Регулярные киты команд: faction = "BLUE"/"RED" (PacketOpenKitEditor).
        // Фракционные киты: faction = имя фракции ("usa" и т.п., PacketOpenFactionKitEditor).
        // Раньше ветвили по menu.team, который в faction-редакторе ВСЕГДА "BLUE"/"RED" —
        // PacketSaveFactionKit никогда не отправлялся, сохранение в БД не попадало.
        String faction = menu.faction;
        if (faction.equals("BLUE") || faction.equals("RED")) {
            PacketHandler.INSTANCE.sendToServer(new PacketSaveKit(
                    faction,
                    menu.kitName,
                    menu.category,
                    menu.description,
                    menu.isLeaderOnly,
                    menu.maxPerTeam,
                    menu.maxPerSquad,
                    menu.minSquadPlayers,
                    menu.resupplyFlags,
                    menu.saveNbtFlags,
                    menu.slotSkins));
        } else {
            PacketHandler.INSTANCE.sendToServer(new PacketSaveFactionKit(
                    faction,
                    menu.kitName,
                    menu.team,
                    menu.category,
                    menu.description,
                    menu.isLeaderOnly,
                    menu.maxPerTeam,
                    menu.maxPerSquad,
                    menu.minSquadPlayers,
                    menu.resupplyFlags,
                    menu.saveNbtFlags,
                    menu.slotSkins));
        }
        if (minecraft.player != null) {
            minecraft.player.displayClientMessage(tr("saved"), true);
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (layer.mouseClicked(mx, my, button)) return true;
        if (button == 2) {
            Slot slot = hoveredSlot;
            if (slot != null && slot.container == menu.kitInventory) {
                int idx = slot.getContainerSlot();
                if (idx >= 0 && idx < 49) {
                    if (hasShiftDown()) menu.saveNbtFlags[idx] = !menu.saveNbtFlags[idx];
                    else menu.resupplyFlags[idx] = !menu.resupplyFlags[idx];
                    return true;
                }
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        layer.mouseReleased(mx, my, button);
        return super.mouseReleased(mx, my, button);
    }
}
