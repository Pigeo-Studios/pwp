package com.pwp.coreclient.gui.screens;

import com.mojang.blaze3d.systems.RenderSystem;
import com.pwp.api.progress.LevelCurve;
import com.pwp.coreclient.PlayerData;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.hub.HubBento;
import com.pwp.coreclient.hub.HubTile;
import com.pwp.coreclient.hub.PwpHub;
import com.pwp.coreclient.progress.ProgressClient;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIMath;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.UISound;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * «Меню PWP» (переделка 05.12, docs/ui-mocks/hub.md): слева — разделы (Главная, Профиль, Сообщество, Настройки,
 * Админ), в середине — плитки разного размера с обложками и «живой строкой», справа — твой солдат в текущем снаряжении
 * (поворачивается за мышью), сверху справа — ник, уровень с полосой XP и Coins. На «Главной» большая плитка «сейчас» —
 * то, что нужно в этот момент (мёртвому — деплой, в лобби — вход в матч), вес даёт {@code PwpHub.tile(id).hero}.
 * Печать с клавиатуры — поиск по всем карточкам (Enter открывает первую, Esc сначала чистит поиск). Тест-стенд:
 * {@code /pwpui open core.hub}.
 */
@OnlyIn(Dist.CLIENT)
public class PWPHubScreen extends Screen {
    private static final Logger LOG = LoggerFactory.getLogger(PWPHubScreen.class);
    /** Минимальная ширина обычной плитки и предел колонок. */
    private static final int TILE_MIN_W = 104;

    private static final int MAX_COLS = 4;
    /** Шаг координатной сетки фона (как на тактической карте). */
    private static final int GRID_STEP = 48;

    /** Раздел левой колонки: «Главная» — подборка, остальные — разделы реестра. */
    private enum Page {
        HOME(null, UIIcon.PLAY, "pwp_core.hub.page.home"),
        PROFILE(PwpHub.Section.PROFILE, UIIcon.PROFILE, PwpHub.Section.PROFILE.titleKey()),
        COMMUNITY(PwpHub.Section.COMMUNITY, UIIcon.CHAT, PwpHub.Section.COMMUNITY.titleKey()),
        SETTINGS(PwpHub.Section.SETTINGS, UIIcon.SETTINGS, PwpHub.Section.SETTINGS.titleKey()),
        ADMIN(PwpHub.Section.ADMIN, UIIcon.SERVER, PwpHub.Section.ADMIN.titleKey());

        final PwpHub.Section section;
        final UIIcon icon;
        final String titleKey;

        Page(PwpHub.Section section, UIIcon icon, String titleKey) {
            this.section = section;
            this.icon = icon;
            this.titleKey = titleKey;
        }
    }

    /** Последний открытый раздел — меню открывается там же (Главная — при первом открытии). */
    private static Page lastPage = Page.HOME;

    private final Screen parent;
    private final boolean preview;
    private final UILayer layer = new UILayer();
    private final UIScrollArea scroll = new UIScrollArea();
    private final List<HubTile> tiles = new ArrayList<>();
    private Page page = lastPage;
    private String query = "";
    private Rect gridArea = Rect.of(0, 0, 0, 0);
    private Rect soldierArea = Rect.of(0, 0, 0, 0);
    private Rect railArea = Rect.of(0, 0, 0, 0);
    private long tilesSince;
    private boolean opened;

    public PWPHubScreen(Screen parent) {
        this(parent, false);
    }

    private PWPHubScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_core.hub.title"));
        this.parent = parent;
        this.preview = preview;
    }

    public static PWPHubScreen preview() {
        return new PWPHubScreen(null, true);
    }

    /** Превью раздела ({@code admin}, {@code settings}…) или поиска — снимки галереи. */
    public static PWPHubScreen preview(String page, String query) {
        PWPHubScreen s = new PWPHubScreen(null, true);
        for (Page p : Page.values()) if (p.name().equalsIgnoreCase(page)) s.page = p;
        s.query = query == null ? "" : query;
        return s;
    }

    @Override
    protected void init() {
        if (!opened) {
            opened = true;
            UISound.open();
            if (!preview && ProgressClient.weeklyState != ProgressClient.State.OK) ProgressClient.requestWeekly();
        }
        if (page != Page.HOME && pageEntries(page).isEmpty()) page = Page.HOME;
        layer.clear();
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d) + Spacing.SM;
        Rect body = Rect.of(m, top, width - 2 * m, height - top - PWPChrome.footerHeight(d) - Spacing.SM);

        // колонка разделов — по самому длинному названию (значок + текст + число), не уже 96 и не шире четверти
        Font font = PWPTheme.Fonts.display();
        int labelW = 0;
        for (Page p : Page.values()) labelW = Math.max(labelW, font.width(Component.translatable(p.titleKey)));
        int railW =
                Math.max(96, Math.min(body.w() / 4, labelW + Spacing.ICON_SIZE + 3 * Spacing.SM + font.width("00")));
        railArea = Rect.of(body.x(), body.y(), railW, body.h());
        boolean soldier = Minecraft.getInstance().player != null && body.w() - railW >= 3 * TILE_MIN_W + 96;
        int soldierW = soldier ? Math.max(84, Math.min(150, body.w() / 5)) : 0;
        soldierArea = soldier ? Rect.of(body.right() - soldierW, body.y(), soldierW, body.h()) : Rect.of(0, 0, 0, 0);
        int gx = railArea.right() + Spacing.MD;
        int gr = soldier ? soldierArea.x() - Spacing.MD : body.right();
        gridArea = Rect.of(gx, body.y(), Math.max(1, gr - gx), body.h());

        buildRail();
        scroll.setBounds(gridArea);
        layer.add(scroll);
        buildTiles();
    }

    // ================================================================ разделы и плитки

    private List<PwpHub.Entry> pageEntries(Page p) {
        if (p.section != null) return entries(p.section);
        List<PwpHub.Entry> out = new ArrayList<>();
        PwpHub.Entry hero = heroEntry();
        if (hero != null) out.add(hero);
        for (PwpHub.Entry e : entries(PwpHub.Section.PLAY)) if (e != hero) out.add(e);
        for (PwpHub.Entry e : entriesAll()) {
            if (e != hero
                    && e.section() != PwpHub.Section.PLAY
                    && PwpHub.tile(e.id()).onHome()) out.add(e);
        }
        return out;
    }

    /** Карточки раздела: видимые; в превью галереи — все (снимки полного меню без сервера). */
    private List<PwpHub.Entry> entries(PwpHub.Section s) {
        return preview ? PwpHub.all(s) : PwpHub.visible(s);
    }

    private List<PwpHub.Entry> entriesAll() {
        List<PwpHub.Entry> out = new ArrayList<>();
        for (PwpHub.Section s : PwpHub.Section.values()) out.addAll(entries(s));
        return out;
    }

    /** Большая плитка «сейчас»: видимая карточка с наибольшим весом (больше 0). */
    private PwpHub.Entry heroEntry() {
        PwpHub.Entry best = null;
        int bestScore = 0;
        for (PwpHub.Entry e : entriesAll()) {
            // превью: «сейчас» — деплой, как у убитого в бою
            int s = preview
                    ? ("deploy".equals(e.id()) ? 1 : 0)
                    : PwpHub.tile(e.id()).heroScore();
            if (s > bestScore) {
                best = e;
                bestScore = s;
            }
        }
        return best;
    }

    private void buildRail() {
        int rowH = Spacing.BUTTON_HEIGHT;
        int y = railArea.y();
        for (Page p : Page.values()) {
            int count = p == Page.HOME ? 0 : pageEntries(p).size();
            if (p != Page.HOME && count == 0) continue;
            Page target = p;
            var item = new com.pwp.coreclient.hub.HubRailItem(
                    p.icon,
                    Component.translatable(p.titleKey),
                    count,
                    () -> page == target && query.isEmpty(),
                    () -> select(target));
            item.setBounds(Rect.of(railArea.x(), y, railArea.w(), rowH));
            layer.add(item);
            y += rowH + 2;
        }
    }

    private void select(Page p) {
        boolean changed = page != p || !query.isEmpty();
        page = p;
        lastPage = p;
        query = "";
        if (changed) buildTiles();
    }

    private void buildTiles() {
        scroll.clear();
        tiles.clear();
        boolean searching = !query.isEmpty();
        List<PwpHub.Entry> list = new ArrayList<>();
        if (searching) {
            for (PwpHub.Entry e : entriesAll()) {
                String t = Component.translatable(e.titleKey()).getString();
                String dsc = Component.translatable(e.descKey()).getString();
                if (HubBento.matches(query, t, dsc, e.id())) list.add(e);
            }
        } else {
            list.addAll(pageEntries(page));
        }
        PwpHub.Entry hero = !searching && page == Page.HOME ? heroEntry() : null;
        List<HubBento.Size> sizes = new ArrayList<>();
        for (PwpHub.Entry e : list) {
            HubBento.Size s = PwpHub.tile(e.id()).size();
            if (e == hero) s = HubBento.Size.HERO;
            else if (s == HubBento.Size.HERO || searching) s = HubBento.Size.WIDE;
            sizes.add(s);
        }
        int gap = Spacing.SM;
        int cols = Math.max(1, Math.min(MAX_COLS, (gridArea.w() + gap) / (TILE_MIN_W + gap)));
        int cellW = (gridArea.w() - (cols - 1) * gap) / cols;
        int cellH = Math.max(52, Math.min(72, cellW * 11 / 20));
        List<HubBento.Cell> cells = HubBento.pack(sizes, cols);
        int rows = HubBento.rows(cells);
        int contentH = rows * cellH + Math.max(0, rows - 1) * gap;
        if (contentH > gridArea.h()) {
            // не влезает — место под полосу прокрутки
            int w = scroll.contentWidth(contentH);
            cellW = (w - (cols - 1) * gap) / cols;
        }
        for (int i = 0; i < list.size(); i++) {
            PwpHub.Entry e = list.get(i);
            HubBento.Cell c = cells.get(i);
            Rect r = Rect.of(
                    c.col() * (cellW + gap),
                    c.row() * (cellH + gap),
                    c.w() * cellW + (c.w() - 1) * gap,
                    c.h() * cellH + (c.h() - 1) * gap);
            HubTile tile = new HubTile(e, PwpHub.tile(e.id()), e == hero, () -> open(e));
            KeyMapping k = e.key().get();
            if (k != null && !k.isUnbound()) tile.badge(com.pwp.coreclient.ui.KeyNames.of(k));
            tile.setAppearance(0F, 0, 0);
            scroll.place(tile, r);
            tiles.add(tile);
        }
        // прокрутка кончается на границе ряда плиток, а не посреди плитки
        int[] bottoms = new int[rows];
        for (int r = 0; r < rows; r++) bottoms[r] = (r + 1) * cellH + r * gap;
        int snapped = com.pwp.coreclient.ui.layout.ViewportFit.snapHeight(bottoms, 0, gridArea.h());
        scroll.setBounds(Rect.of(gridArea.x(), gridArea.y(), gridArea.w(), snapped));
        tilesSince = Util.getMillis();
    }

    private void open(PwpHub.Entry e) {
        if (preview) {
            LOG.info("[PWPUI] hub: {} (preview — не открываю)", e.id());
            return;
        }
        Screen next;
        try {
            next = e.open().apply(this);
        } catch (RuntimeException ex) {
            LOG.warn("Меню PWP: карточка {} не открылась", e.id(), ex);
            return;
        }
        if (next != null) Minecraft.getInstance().setScreen(next);
    }

    // ================================================================ рисование

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PWPPauseScreen.renderMenuBackground(g, width, height);
        float px = Math.max(-1F, Math.min(1F, (mouseX - width / 2F) / Math.max(1F, width / 2F)));
        float py = Math.max(-1F, Math.min(1F, (mouseY - height / 2F) / Math.max(1F, height / 2F)));
        tacticalGrid(g, px, py);
        Font font = PWPTheme.Fonts.display();
        Fit.Density d = PWPChrome.density(width, height);
        Rect bar = PWPChrome.topBar(g, font, width, d, 1F, null);
        profileStrip(g, font, bar);
        if (soldierArea.w() > 0) soldier(g, font, mouseX, mouseY);

        long t = Util.getMillis() - tilesSince;
        for (int i = 0; i < tiles.size(); i++) {
            HubTile tile = tiles.get(i);
            float p = UIMath.stagger(t, i, 0, PWPTheme.Animations.STAGGER_FAST, PWPTheme.Animations.ENTER);
            tile.setAppearance(p, 0, Math.round((1F - p) * PWPTheme.Animations.ENTER_SLIDE));
            tile.parallax(px, py);
        }
        layer.render(g, mouseX, mouseY, partialTick, width, height);
        if (tiles.isEmpty()) {
            UIDraw.emptyState(
                    g,
                    font,
                    gridArea,
                    UIIcon.INFO,
                    Component.translatable("pwp_core.hub.search.empty", query),
                    Component.translatable("pwp_core.hub.search.empty.hint"),
                    1F);
        }
        Component left = query.isEmpty()
                ? Component.translatable("pwp_core.hub.footer.type")
                : Component.translatable("pwp_core.hub.footer.search", query + "_");
        PWPChrome.footer(g, font, width, height, d, left, Component.translatable("pwp_core.hub.footer.esc"));
    }

    /** Еле заметная координатная сетка, как на тактической карте; сдвигается за мышью (глубина). */
    private void tacticalGrid(GuiGraphics g, float px, float py) {
        if (!com.pwp.coreclient.settings.CoreUiSettings.BACKDROP_FX.get()) return;
        int ox = Math.round(-px * 6F);
        int oy = Math.round(-py * 4F);
        int line = 0x0CFFFFFF;
        for (int x = Math.floorMod(ox, GRID_STEP); x < width; x += GRID_STEP) UIDraw.vline(g, x, 0, height, line);
        for (int y = Math.floorMod(oy, GRID_STEP); y < height; y += GRID_STEP) UIDraw.hline(g, 0, width, y, line);
    }

    /** Ник, уровень с полосой XP и Coins — справа в верхней полосе. */
    private void profileStrip(GuiGraphics g, Font font, Rect bar) {
        Minecraft mc = Minecraft.getInstance();
        String name = mc.getUser().getName();
        LevelCurve.Level lvl = null;
        long coins = -1;
        if (ProgressClient.weekly != null && ProgressClient.weekly.has("level")) {
            lvl = ProgressClient.level(ProgressClient.weekly.getAsJsonObject("level"));
        }
        if (mc.player != null) {
            PlayerData.CachedProfile cp = PlayerData.get(mc.player.getUUID());
            if (cp != null) {
                if (lvl == null) lvl = new LevelCurve.Level(cp.getLevel(), 0);
                coins = cp.getCoins();
            }
        }
        if (preview) {
            lvl = new LevelCurve.Level(14, 9200);
            coins = 1240;
        }
        int m = PWPChrome.margin(width);
        int x = width - m;
        int ty = bar.y() + (bar.h() - font.lineHeight) / 2 + 1;
        if (coins >= 0) {
            Component c = Component.literal(String.format("%,d", coins).replace(',', ' '));
            x -= font.width(c);
            UIDraw.text(g, font, c, x, ty, PWPTheme.Text.HEADING, true);
            x -= Spacing.ICON_SIZE + 2;
            UIDraw.icon(g, UIIcon.COIN, x, ty - 4, Spacing.ICON_SIZE, Colors.ACCENT);
            x -= Spacing.LG;
        }
        if (lvl != null) {
            int bw = 44;
            x -= bw;
            UIDraw.rect(g, Rect.of(x, ty + 2, bw, 3), 0x40FFFFFF);
            UIDraw.rect(g, Rect.of(x, ty + 2, Math.round(bw * lvl.fraction()), 3), Colors.ACCENT);
            Component lv = Component.translatable("pwp_core.hub.level", lvl.level());
            x -= font.width(lv) + Spacing.XS;
            UIDraw.text(g, font, lv, x, ty, PWPTheme.Text.ACCENT, true);
            x -= Spacing.SM;
        }
        Component n = Component.literal(name);
        x -= font.width(n);
        UIDraw.text(g, font, n, x, ty, PWPTheme.Text.HEADING, true);
    }

    /** Твой солдат как есть (снаряжение, ствол, скин), смотрит на курсор; под ним — ник. */
    private void soldier(GuiGraphics g, Font font, int mouseX, int mouseY) {
        var p = Minecraft.getInstance().player;
        if (p == null) return;
        Rect a = soldierArea;
        int scale = Math.max(30, Math.min(a.w() / 2, (a.h() - 3 * font.lineHeight) * 10 / 23));
        int footX = a.x() + a.w() / 2;
        int footY = a.y() + Math.round(scale * 2.05F) + Spacing.SM;
        // пятно света под ногами
        UIDraw.rect(g, Rect.of(footX - scale / 2, footY, scale, 1), 0x33EBCB35);
        UIDraw.rect(g, Rect.of(footX - scale / 3, footY + 1, scale * 2 / 3, 1), 0x1AEBCB35);
        InventoryScreen.renderEntityInInventoryFollowsMouse(
                g, footX, footY, scale, footX - mouseX, footY - Math.round(scale * 1.6F) - mouseY, p);
        RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        Component n = UIDraw.ellipsize(font, p.getName(), a.w());
        UIDraw.centered(g, font, n, footX, footY + Spacing.SM + font.lineHeight / 2, PWPTheme.Text.HEADING);
    }

    // ================================================================ ввод

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (Character.isLetterOrDigit(c) || (c == ' ' && !query.isEmpty())) {
            if (query.length() < 24) {
                query += c;
                buildTiles();
            }
            return true;
        }
        return super.charTyped(c, modifiers);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE && !query.isEmpty()) {
            query = "";
            UISound.back();
            buildTiles();
            return true;
        }
        if (key == GLFW.GLFW_KEY_BACKSPACE && !query.isEmpty()) {
            query = query.substring(0, query.length() - 1);
            buildTiles();
            return true;
        }
        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && !tiles.isEmpty()) {
            UISound.click();
            open(tiles.get(0).entry());
            return true;
        }
        if (layer.keyPressed(key, scan, mods)) return true;
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (layer.mouseClicked(mx, my, button)) return true;
        return super.mouseClicked(mx, my, button);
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
    public boolean isPauseScreen() {
        return parent == null || parent.isPauseScreen();
    }

    @Override
    public void onClose() {
        UISound.back();
        Minecraft.getInstance().setScreen(parent);
    }
}
