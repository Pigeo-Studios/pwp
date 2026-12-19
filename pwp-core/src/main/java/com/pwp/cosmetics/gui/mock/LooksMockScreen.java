package com.pwp.cosmetics.gui.mock;

import com.pwp.coreclient.cosmetics.CatalogQuery;
import com.pwp.coreclient.gui.screens.PWPChrome;
import com.pwp.coreclient.gui.screens.PWPRotatingBackground;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIBackdrop;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.UISegmented;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.cosmetics.gui.SkinInventoryScreen;
import com.pwp.cosmetics.gui.SkinInventoryScreen.Item;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Основа трёх макетов «Мой вид»: данные в памяти, слой виджетов, список по темам в прокрутке, панель выбранного с
 * «Надеть»/«Снять» и ★, общий ввод. Вариант решает раскладку ({@link #layout}) и что рисовать вокруг. Сети нет.
 */
@OnlyIn(Dist.CLIENT)
abstract class LooksMockScreen extends Screen {
    protected final LooksMockData d = LooksMockData.load();
    protected final UILayer layer = new UILayer();
    protected final UIScrollArea list = new UIScrollArea();
    protected final UITextField search =
            new UITextField(Component.translatable("pwp_cosmetics.query.search"), 32).responder(this::onSearch);
    protected Rect listR = Rect.of(0, 0, 0, 0);
    protected Rect panelR = listR;
    /** Низ текста панели (над кнопками). */
    protected int panelBottom;

    protected Fit.Density density = Fit.Density.NORMAL;

    protected LooksMockScreen() {
        super(Component.translatable("pwp_cosmetics.looks.title"));
    }

    @Override
    protected void init() {
        relayout();
    }

    protected final void relayout() {
        layer.clear();
        list.clear();
        Font font = LooksMockUi.font();
        density = PWPChrome.density(width, height);
        boolean compact = density == Fit.Density.COMPACT;
        int m = PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(density) + (compact ? Spacing.XS : Spacing.SM);
        int bottom = height - PWPChrome.footerHeight(density) - (compact ? Spacing.XS : Spacing.SM);
        if (!search.value().equals(d.search)) search.value(d.search);
        layout(font, Rect.of(m, top, width - 2 * m, bottom - top));
    }

    /** Раскладка варианта: виджеты в {@link #layer}, {@link #listR}/{@link #panelR}, список и кнопки панели. */
    protected abstract void layout(Font font, Rect area);

    /** Под виджетами: фоны блоков варианта. */
    protected void drawBack(GuiGraphics g, Font font) {}

    /** Нижняя полоса (C рисует в ней «Сейчас на вас»). */
    protected void drawFooter(GuiGraphics g, Font font) {
        PWPChrome.footer(
                g,
                font,
                width,
                height,
                density,
                LooksMockUi.t("footer", "Титул и нашивка видны в табло, чате и над головой"),
                null);
    }

    protected int chipH() {
        return density.pick(Spacing.LOBBY_TAB_H, Spacing.LOBBY_TAB_H, Spacing.LOBBY_TAB_H_LARGE);
    }

    protected int buttonH() {
        return density == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
    }

    // ---------------------------------------------------------------- общие виджеты

    /** Вкладки верхнего уровня «Титулы 12/61 | Нашивки 7/33». */
    protected UISegmented tabs() {
        return new UISegmented(
                List.of(d.tabLabel(LooksMockData.TITLE), d.tabLabel(LooksMockData.PATCH)),
                () -> LooksMockData.PATCH.equals(d.slot) ? 1 : 0,
                i -> setSlot(i == 1 ? LooksMockData.PATCH : LooksMockData.TITLE));
    }

    /** «Все | Есть | Почти | Нет». */
    protected UISegmented haveSeg() {
        List<Component> labels = new ArrayList<>();
        for (CatalogQuery.Have h : CatalogQuery.Have.values())
            labels.add(Component.translatable("pwp_cosmetics.query.have." + h.name()));
        return new UISegmented(labels, () -> d.have.ordinal(), i -> {
            d.have = CatalogQuery.Have.values()[i];
            relayout();
        });
    }

    /** ★ — только избранное. */
    protected UIButton favFilter() {
        UIButton b = new UIButton(Component.literal("★"), () -> {
                    d.favOnly = !d.favOnly;
                    relayout();
                })
                .style(UIButton.Style.DARK)
                .selected(d.favOnly);
        b.tooltip(UITooltip.Content.of(Component.translatable("pwp_cosmetics.query.favorites")));
        return b;
    }

    protected void setSlot(String s) {
        d.setSlot(s);
        relayout();
    }

    protected void select(Item it) {
        d.selected = it.id();
        relayout();
    }

    private void onSearch(String text) {
        if (CatalogQuery.norm(text).equals(CatalogQuery.norm(d.search))) return;
        d.search = text;
        relayout();
    }

    /** Виджеты в ряд с переносом (ничего не режется); занятая высота. */
    protected int flow(List<UIWidget> ws, List<Integer> widths, Rect row) {
        int x = 0;
        int line = 0;
        for (int i = 0; i < ws.size(); i++) {
            int w = Math.min(row.w(), widths.get(i));
            if (x > 0 && x + w > row.w()) {
                line++;
                x = 0;
            }
            ws.get(i).setBounds(Rect.of(row.x() + x, row.y() + line * (row.h() + Spacing.XS), w, row.h()));
            layer.add(ws.get(i));
            x += w + Spacing.XS;
        }
        return (line + 1) * row.h() + line * Spacing.XS;
    }

    /** Список слева, панель справа (ширина панели — как у живого экрана). */
    protected void split(Rect body) {
        int panelW = body.w() < 360 ? body.w() * 45 / 100 : Math.max(160, Math.min(240, body.w() * 36 / 100));
        Rect[] s = Flow.row(body, Spacing.SM, Flow.Justify.START, Flow.flex(1), panelW);
        listR = s[0];
        panelR = s[1];
    }

    // ---------------------------------------------------------------- список по темам

    private record Cell(Rect r, Item item, LooksMockData.Group group) {}

    /**
     * Список текущей вкладки: заголовки тем (если {@code headers}), титулы — строками или плашками сетки
     * ({@code plates}), нашивки — квадратами. {@code onlyTheme} — одна тема (вариант B).
     */
    protected void fillList(boolean plates, String onlyTheme, boolean headers) {
        list.setBounds(listR);
        layer.add(list);
        List<LooksMockData.Group> gs = d.groups(d.slot, onlyTheme);
        List<Cell> cells = cells(gs, listR.w(), plates, headers);
        int h = cells.isEmpty() ? 0 : cells.get(cells.size() - 1).r().bottom();
        int w = list.contentWidth(h);
        if (w != listR.w()) cells = cells(gs, w, plates, headers);
        for (Cell c : cells) {
            if (c.item() == null) {
                list.place(new LooksMockUi.GroupHeader(c.group()), c.r());
                continue;
            }
            Item it = c.item();
            UIWidget wdg = LooksMockData.PATCH.equals(it.slot())
                    ? new LooksMockUi.PatchTile(d, it, () -> select(it))
                    : new LooksMockUi.TitleRow(d, it, plates, () -> select(it));
            list.place(wdg, c.r());
        }
    }

    private List<Cell> cells(List<LooksMockData.Group> gs, int w, boolean plates, boolean headers) {
        Font font = LooksMockUi.font();
        int lh = font.lineHeight;
        boolean patches = LooksMockData.PATCH.equals(d.slot);
        int gap = Spacing.XS;
        List<Cell> out = new ArrayList<>();
        int y = 0;
        for (LooksMockData.Group g : gs) {
            if (headers) {
                int hh = Math.max(lh + 6, 20);
                out.add(new Cell(Rect.of(0, y, w, hh), null, g));
                y += hh + Spacing.XXS;
            }
            List<Item> items = g.items();
            if (patches || plates) {
                int cellW;
                int cellH;
                int cols;
                if (patches) {
                    int side = density == Fit.Density.COMPACT ? 34 : 40;
                    cols = Math.max(1, (w + gap) / (side + gap));
                    cellW = side;
                    cellH = side;
                } else {
                    cols = Math.max(1, Math.min(4, (w + gap) / (120 + gap)));
                    cellW = (w - (cols - 1) * gap) / cols;
                    cellH = lh + 11;
                }
                for (int i = 0; i < items.size(); i++) {
                    int col = i % cols;
                    int row = i / cols;
                    out.add(new Cell(
                            Rect.of(col * (cellW + gap), y + row * (cellH + gap), cellW, cellH), items.get(i), g));
                }
                int rows = (items.size() + cols - 1) / cols;
                y += rows * (cellH + gap) - gap;
            } else {
                int rowH = lh + 7;
                for (Item it : items) {
                    out.add(new Cell(Rect.of(0, y, w, rowH), it, g));
                    y += rowH + 1;
                }
                y -= 1;
            }
            y += Spacing.SM;
        }
        return out;
    }

    // ---------------------------------------------------------------- панель

    /** Кнопки панели: главная («Надеть»/«Снять», у закрытого — неактивная с причиной) и ★. */
    protected void placePanelButtons() {
        Rect in = panelR.inset(Spacing.SM);
        int btnH = buttonH();
        Item sel = d.selection();
        if (sel == null) {
            panelBottom = in.bottom();
            return;
        }
        int by = in.bottom() - btnH;
        panelBottom = by - Spacing.SM;
        boolean star = d.fav.contains(sel.id());
        UIButton fav = new UIButton(Component.literal(star ? "★" : "☆"), () -> {
                    if (!d.fav.remove(sel.id())) d.fav.add(sel.id());
                    relayout();
                })
                .style(UIButton.Style.DARK)
                .selected(star);
        fav.tooltip(UITooltip.Content.of(
                Component.translatable(star ? "pwp_cosmetics.query.unstar" : "pwp_cosmetics.query.star")));
        layer.add(fav).setBounds(Rect.of(in.right() - btnH, by, btnH, btnH));
        Rect mainR = Rect.of(in.x(), by, in.w() - btnH - Spacing.XS, btnH);
        UIButton main;
        if (!sel.owned()) {
            main = new UIButton(Component.translatable("pwp_cosmetics.arsenal.locked"), () -> {})
                    .style(UIButton.Style.GHOST);
            main.setEnabled(false);
            main.tooltip(UITooltip.Content.of(SkinInventoryScreen.how(sel)));
        } else if (d.equipped(sel)) {
            main = new UIButton(Component.translatable("pwp_cosmetics.arsenal.unequip"), () -> {
                        d.toggle(sel);
                        relayout();
                    })
                    .style(UIButton.Style.DARK)
                    .icon(UIIcon.CLOSE);
        } else {
            main = new UIButton(Component.translatable("pwp_cosmetics.arsenal.equip"), () -> {
                        d.toggle(sel);
                        relayout();
                    })
                    .style(UIButton.Style.ACCENT)
                    .icon(UIIcon.CHECK);
        }
        layer.add(main).setBounds(mainR);
    }

    // ---------------------------------------------------------------- рисование

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        if (Minecraft.getInstance().level != null) UIBackdrop.overlay(g, width, height, UIBackdrop.Shade.NONE);
        else PWPRotatingBackground.render(g, 0, 0, width, height);
        Font font = LooksMockUi.font();
        PWPChrome.topBar(g, font, width, density, 1F, this.title);
        drawBack(g, font);
        UIDraw.glass(g, panelR, 1F, false);
        LooksMockUi.panel(g, font, panelR.inset(Spacing.SM), d, panelBottom);
        layer.render(g, mx, my, pt, width, height);
        if (d.items(d.slot).isEmpty()) {
            UIDraw.emptyState(
                    g,
                    font,
                    listR,
                    UIIcon.PROFILE,
                    Component.translatable("pwp_cosmetics.arsenal.empty"),
                    Component.translatable("pwp_cosmetics.arsenal.empty_hint"),
                    1F);
        } else if (list.children().isEmpty()) {
            UIDraw.emptyState(
                    g,
                    font,
                    listR,
                    UIIcon.INFO,
                    Component.translatable("pwp_cosmetics.query.nothing"),
                    LooksMockUi.t("nothing_hint", "Сбросьте поиск или фильтр «Есть / Почти / Нет»"),
                    1F);
        }
        drawFooter(g, font);
    }

    // ---------------------------------------------------------------- ввод (как у живого экрана)

    @Override
    public void tick() {
        super.tick();
        UITextField.tickFocused();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (layer.mouseClicked(mx, my, button)) return true;
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Esc — до делегирования в поле: сначала снимает фокус с поиска, потом закрывает экран
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            if (layer.keyPressed(keyCode, scanCode, modifiers)) return true;
            if (UITextField.hasFocus()) {
                UITextField.clearFocus();
                return true;
            }
            onClose();
            return true;
        }
        if (UITextField.hasFocus() && UITextField.keyPressedFocused(keyCode, scanCode, modifiers)) return true;
        if (layer.keyPressed(keyCode, scanCode, modifiers)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return UITextField.charTypedFocused(c, modifiers) || super.charTyped(c, modifiers);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        layer.mouseReleased(mx, my, button);
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (layer.mouseScrolled(mx, my, delta)) return true;
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public void removed() {
        super.removed();
        UITextField.clearFocus();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
