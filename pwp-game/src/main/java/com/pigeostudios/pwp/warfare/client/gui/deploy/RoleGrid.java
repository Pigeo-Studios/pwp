package com.pigeostudios.pwp.warfare.client.gui.deploy;

import com.pigeostudios.pwp.warfare.client.gui.ui.AnimMap;
import com.pigeostudios.pwp.warfare.client.gui.ui.Scroll;
import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.coreclient.ui.layout.RoleGridLayout;
import com.pwp.coreclient.ui.layout.ViewportFit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Список ролей деплоя (как в Squad): секции по категориям (иконка и цвет категории), строка роли — иконка
 * кита, название, занятость «N/M» справа и, у недоступной, причина второй строкой (замок). Лимиты/доступность — как пришли с сервера
 * ({@link DeployData.KitRecord#available()} / {@code reason()}), сама сетка ничего не считает.
 * Причина недоступности и описание роли — в тултипе.
 *
 * <p>Раскладка считается одной функцией {@link #layout} и для рисования, и для клика.
 */
@OnlyIn(Dist.CLIENT)
public class RoleGrid {
    /** Ячейка/заголовок секции в координатах экрана (с учётом прокрутки). */
    private record Cell(DeployData.KitRecord kit, Rect rect) {}

    /** Заголовок группы; {@code sepY} — строка разделителя под группой в виде «сетка значков» (-1 — нет). */
    private record Section(String category, Rect title, int sepY) {
        Section(String category, Rect title) {
            this(category, title, -1);
        }
    }

    private record Layout(List<Section> sections, List<Cell> cells, int contentH) {}

    private final Scroll scroll = new Scroll();
    private final AnimMap hover = new AnimMap();
    private final AnimMap select = new AnimMap(PWPTheme.Animations.DURATION_NORMAL);
    private final Map<String, Boolean> iconExists = new HashMap<>();
    private String hoveredKit;
    private long hoverSince;
    /** Рекомендованная роль (RoleAdvice с сервера), пока у игрока нет своей; null — нет. */
    public String recommended;

    /** Строк подписи под именем роли: причина + подсказка целиком и при GUI 4 (колонка ~110 px — 4–5 строк). */
    private static final int MAX_SUB_LINES = 5;

    public void scroll(double delta) {
        scroll.wheel(delta);
    }

    /**
     * Роли по группам-рядам Squad ({@link DeployData#groupOf}): ряды в порядке {@link DeployData#GROUP_ORDER}, в ряду
     * роли лидера первыми (как SL у Squad), прочие — в порядке с сервера.
     */
    private static Map<String, List<DeployData.KitRecord>> categories() {
        Map<String, List<DeployData.KitRecord>> cats = new LinkedHashMap<>();
        for (DeployData.KitRecord k : DeployData.kits) {
            cats.computeIfAbsent(DeployData.groupOf(k.name(), k.category()), c -> new ArrayList<>())
                    .add(k);
        }
        List<Map.Entry<String, List<DeployData.KitRecord>>> order = new ArrayList<>(cats.entrySet());
        order.sort(java.util.Comparator.comparingInt(e -> DeployData.groupRank(e.getKey())));
        Map<String, List<DeployData.KitRecord>> out = new LinkedHashMap<>();
        for (var e : order) {
            List<DeployData.KitRecord> list = new ArrayList<>(e.getValue());
            list.sort(java.util.Comparator.comparingInt(k -> DeployData.isLeaderRole(k.name()) ? 0 : 1));
            out.put(e.getKey(), list);
        }
        return out;
    }

    /** Имя группы ролей игроку ({@code pwp_ui_game.roles.group.<id>}; нет ключа — имя кита/категории). */
    public static Component groupName(String group) {
        String key = "pwp_ui_game.roles.group." + group.toLowerCase(java.util.Locale.ROOT);
        return net.minecraft.client.resources.language.I18n.exists(key)
                ? Component.translatable(key)
                : Component.literal(DeployData.getDisplayName(group));
    }

    /** Ширина подписи под именем роли в строке шириной {@code rowW} (иконка слева, поля). */
    private static int subWidth(int rowW) {
        return Math.max(0, rowW - (Spacing.XXS + Spacing.XS + Spacing.ICON_SIZE + Spacing.XS) - Spacing.XS);
    }

    /** Фраза «что делаешь» стандартной роли ({@code gui.pwpwarfare.role.<id>.what}; вариант «X (…)» — по X); null. */
    public static Component whatYouDo(String kitName) {
        String base = kitName.contains(" (") ? kitName.substring(0, kitName.indexOf(" (")) : kitName;
        String key = "gui.pwpwarfare.role." + DeployData.kitIconFileName(base) + ".what";
        return net.minecraft.client.resources.language.I18n.exists(key) ? Component.translatable(key) : null;
    }

    /** Подпись под именем роли: причина с подсказкой (недоступна), «рекомендуем» или «что делаешь»; цвет — в [0]. */
    private Component subText(DeployData.KitRecord k, int[] color) {
        if (!k.available() && !k.reason().isEmpty()) {
            color[0] = WTheme.STATUS_BAD;
            // в строке — только причина (коротко); что с ней делать — один раз, в подсказке по наведению (свод,
            // принцип 11). Живая игра 02.12: причина с подсказкой в каждой строке давала 2–3 строки на роль
            return com.pigeostudios.pwp.warfare.network.KitReasonText.of(k.reason());
        }
        Component what = whatYouDo(k.name());
        if (k.available() && k.name().equals(recommended)) {
            color[0] = Colors.TEXT_ACCENT;
            return what != null
                    ? Component.translatable("gui.pwpwarfare.deploy.roles.recommended_what", what)
                    : Component.translatable("gui.pwpwarfare.deploy.roles.recommended");
        }
        if (DeployData.isLeaderRole(k.name())) {
            color[0] = Colors.TEXT_ACCENT;
            return what != null ? what : Component.translatable("gui.pwpwarfare.deploy.roles.leader_needed");
        }
        color[0] = PWPTheme.Text.MUTED;
        return what;
    }

    /** Строки подписи с переносом (без троеточия, пока влезает в {@link #MAX_SUB_LINES}). */
    private List<String> subLines(Font font, DeployData.KitRecord k, int rowW, int[] color) {
        Component sub = subText(k, color);
        if (sub == null) return List.of();
        return com.pwp.coreclient.ui.layout.TextFit.wrap(sub.getString(), subWidth(rowW), MAX_SUB_LINES, font::width);
    }

    /** Высота строки роли: имя + строки подписи (причина недоступности с подсказкой, «что делаешь»). */
    private int rowH(Font font, DeployData.KitRecord k, int rowW) {
        int lines = 1 + subLines(font, k, rowW, new int[1]).size();
        int text = lines * font.lineHeight + (lines - 1);
        return Math.max(Spacing.ICON_SIZE, text) + 2 * Spacing.XXS + 1;
    }

    /**
     * Вид «сетка значков» как у Squad (ROLE SELECT, A_0820): ряд на группу — жёлтый значок-заголовок группы слева,
     * дальше роли с воздухом между ними, между группами — тонкая линия ({@link RoleGridLayout}); имя и «N/M» — в
     * подсказке по наведению. Иначе — прежние строки с описанием.
     */
    public boolean icons;

    /** Высота экрана (GUI-пиксели экрана K): от неё размер значков сетки ({@link RoleGridLayout#metrics}). */
    public int screenH = 540;

    /** Размеры сетки, подобранные {@link #fitGrid}; null — по высоте экрана. */
    private RoleGridLayout.Metrics fitted;

    private RoleGridLayout.Metrics gridMetrics() {
        return fitted != null ? fitted : RoleGridLayout.metrics(screenH);
    }

    private static int[] groupSizes(Map<String, List<DeployData.KitRecord>> cats) {
        int[] sizes = new int[cats.size()];
        int i = 0;
        for (List<DeployData.KitRecord> l : cats.values()) sizes[i++] = l.size();
        return sizes;
    }

    /** Высота сетки значков в ширине {@code w} (для раскладки колонки ролей). */
    public int iconGridHeight(int w) {
        return RoleGridLayout.height(Math.max(0, w - WTheme.SCROLLBAR_W), groupSizes(categories()), gridMetrics());
    }

    /**
     * Подобрать размеры сетки так, чтобы все группы влезли в {@code w × maxH} без прокрутки ({@link
     * RoleGridLayout#fit}); сначала крупно в {@code preferredH}, иначе ужать до {@code maxH}. Возвращает высоту
     * сетки. Размеры держатся до следующего вызова.
     */
    public int fitGrid(int w, int preferredH, int maxH) {
        int gw = Math.max(0, w - WTheme.SCROLLBAR_W);
        int[] sizes = groupSizes(categories());
        fitted = RoleGridLayout.fit(gw, preferredH, maxH, sizes, screenH);
        return RoleGridLayout.height(gw, sizes, fitted);
    }

    private Layout iconLayout(Rect area) {
        Map<String, List<DeployData.KitRecord>> cats = categories();
        List<String> keys = new ArrayList<>(cats.keySet());
        List<List<DeployData.KitRecord>> lists = new ArrayList<>(cats.values());
        int[] sizes = new int[lists.size()];
        for (int i = 0; i < sizes.length; i++) sizes[i] = lists.get(i).size();
        RoleGridLayout.Result r = RoleGridLayout.compute(
                area.x(), area.y() - scroll.offset(), area.w() - WTheme.SCROLLBAR_W, sizes, gridMetrics());
        List<Section> sections = new ArrayList<>();
        for (RoleGridLayout.Group gr : r.groups())
            sections.add(new Section(keys.get(gr.index()), gr.header(), gr.separatorY()));
        List<Cell> cells = new ArrayList<>();
        for (RoleGridLayout.Cell c : r.cells())
            cells.add(new Cell(lists.get(c.group()).get(c.index()), c.rect()));
        return new Layout(sections, cells, r.contentH());
    }

    /** Размер значка роли в виде «сетка значков». */
    private int iconSize() {
        return gridMetrics().icon();
    }

    private Layout layout(Rect area, Font font) {
        if (icons) return iconLayout(area);
        int gap = Spacing.XXS;
        int w = area.w() - WTheme.SCROLLBAR_W - gap;
        int titleH = font.lineHeight + Spacing.XXS;
        List<Section> sections = new ArrayList<>();
        List<Cell> cells = new ArrayList<>();
        int y = area.y() - scroll.offset();
        int top = y;
        for (var e : categories().entrySet()) {
            sections.add(new Section(e.getKey(), Rect.of(area.x(), y, w, titleH)));
            y += titleH + Spacing.XXS;
            for (DeployData.KitRecord k : e.getValue()) {
                int h = rowH(font, k, w);
                cells.add(new Cell(k, Rect.of(area.x(), y, w, h)));
                y += h + gap;
            }
            y += Spacing.XS;
        }
        return new Layout(sections, cells, Math.max(0, y - top - Spacing.XS));
    }

    public void render(GuiGraphics g, Rect area, int mx, int my, String selectedKit, float o) {
        Font font = Minecraft.getInstance().font;
        if (DeployData.kits.isEmpty()) {
            WDraw.emptyState(
                    g,
                    font,
                    area,
                    WarfareIcon.PERSON,
                    Component.translatable("gui.pwpwarfare.deploy.roles.empty"),
                    Component.translatable("gui.pwpwarfare.deploy.roles.empty_hint"),
                    o);
            return;
        }
        Layout l = layout(area, font);
        scroll.clamp(l.contentH(), area.h());
        g.enableScissor(area.x(), area.y(), area.right(), area.bottom());
        // только целиком видимые строки: срезанная посреди строка (нижняя «Марксман» под шапкой «Снаряжение», живая
        // игра 02.12) не рисуется — её видно после прокрутки (ViewportFit, свод раздел 24 п. 6)
        String hovGroup = null;
        boolean inArea = area.contains(mx, my);
        for (Section s : l.sections()) {
            if (icons && s.sepY() >= area.y() && s.sepY() < area.bottom()) {
                // тонкая линия между группами во всю ширину сетки (Squad A_0820)
                g.fill(
                        area.x(),
                        s.sepY(),
                        area.right() - WTheme.SCROLLBAR_W,
                        s.sepY() + 1,
                        UIDraw.fade(Colors.BORDER_LIGHT, o));
            }
            if (!ViewportFit.fullyInside(s.title().y(), s.title().bottom(), area.y(), area.bottom())) continue;
            UIIcon ci = UIIcon.forRoleCategory(s.category());
            int color = ci != null ? ci.roleColor() : Colors.ACCENT;
            Rect row = s.title();
            if (icons) {
                renderGroupHeader(g, row, s.category(), o);
                if (inArea && row.contains(mx, my)) hovGroup = s.category();
                continue;
            }
            int tx = row.x();
            if (ci != null) {
                UIDraw.icon(
                        g, ci, tx, row.y() + (row.h() - WTheme.ICON_ROW) / 2, WTheme.ICON_ROW, UIDraw.fade(color, o));
                tx += WTheme.ICON_ROW + Spacing.XS;
            }
            WDraw.section(g, font, Rect.of(tx, row.y(), row.right() - tx, row.h()), groupName(s.category()), color, o);
        }
        String hov = null;
        DeployData.KitRecord hovKit = null;
        boolean inside = area.contains(mx, my);
        for (Cell c : l.cells()) {
            Rect r = c.rect();
            if (!ViewportFit.fullyInside(r.y(), r.bottom(), area.y(), area.bottom())) continue;
            boolean h = inside && r.contains(mx, my);
            if (h) {
                hov = c.kit().name();
                hovKit = c.kit();
            }
            renderCell(g, font, r, c.kit(), selectedKit, h, o);
        }
        g.disableScissor();
        WDraw.scrollbar(g, area, l.contentH(), scroll.offset(), o);

        String hovKey = hov != null ? hov : hovGroup != null ? "group:" + hovGroup : null;
        if (hovKey == null || !hovKey.equals(hoveredKit)) hoverSince = System.currentTimeMillis();
        hoveredKit = hovKey;
        boolean tipReady = System.currentTimeMillis() - hoverSince >= UITooltip.delayMs();
        var mcw = Minecraft.getInstance().getWindow();
        if (icons && hovGroup != null && hovKit == null && tipReady) {
            // заголовок ряда не кликается — подсказка только с именем группы
            UITooltip.render(
                    g,
                    new UITooltip.Content(groupName(hovGroup), List.of()),
                    mx,
                    my,
                    mcw.getGuiScaledWidth(),
                    mcw.getGuiScaledHeight(),
                    o);
            return;
        }
        if (icons && hovKit != null && tipReady) {
            // как у Squad: «НАЗВАНИЕ N/M»; у недоступной — причина с подсказкой «что сделать»
            String title = DeployData.getDisplayName(hovKit.name());
            if (hovKit.maxInTeam() > 0) title += "  " + hovKit.inTeamCount() + "/" + hovKit.maxInTeam();
            List<Component> tip = new ArrayList<>();
            if (!hovKit.available() && !hovKit.reason().isEmpty()) {
                tip.add(com.pigeostudios.pwp.warfare.network.KitReasonText.withHint(hovKit.reason())
                        .copy()
                        .withStyle(s -> s.withColor(WTheme.STATUS_BAD)));
            }
            UITooltip.render(
                    g,
                    new UITooltip.Content(Component.literal(title), tip),
                    mx,
                    my,
                    mcw.getGuiScaledWidth(),
                    mcw.getGuiScaledHeight(),
                    o);
            return;
        }
        if (hovKit != null && tipReady) {
            List<Component> lines = new ArrayList<>();
            if (!hovKit.available() && !hovKit.reason().isEmpty()) {
                lines.add(com.pigeostudios.pwp.warfare.network.KitReasonText.withHint(hovKit.reason())
                        .copy()
                        .withStyle(s -> s.withColor(WTheme.STATUS_BAD)));
            }
            if (DeployData.isLeaderRole(hovKit.name())) {
                lines.add(Component.translatable("gui.pwpwarfare.deploy.roles.leader_needed")
                        .withStyle(s -> s.withColor(Colors.TEXT_ACCENT)));
            }
            Component what = whatYouDo(hovKit.name());
            if (what != null) lines.add(what);
            // чем стреляешь: основное оружие роли (первый вариант слота PRIMARY)
            for (DeployData.LoadoutSlot slot : hovKit.loadout()) {
                if ("PRIMARY".equals(slot.label()) && !slot.options().isEmpty()) {
                    var st = slot.getSelected().stack();
                    Component gun =
                            st.isEmpty() ? Component.literal(slot.getSelected().name()) : st.getHoverName();
                    lines.add(Component.translatable("gui.pwpwarfare.deploy.roles.weapon", gun)
                            .withStyle(s -> s.withColor(PWPTheme.Text.MUTED)));
                    break;
                }
            }
            if (hovKit.maxInTeam() > 0) {
                lines.add(Component.translatable(
                        "gui.pwpwarfare.deploy.roles.occupancy", hovKit.inTeamCount(), hovKit.maxInTeam()));
            }
            if (hovKit.description() != null && !hovKit.description().isEmpty()) {
                lines.add(Component.literal(hovKit.description()));
            }
            var mc = Minecraft.getInstance();
            UITooltip.render(
                    g,
                    new UITooltip.Content(Component.literal(DeployData.getDisplayName(hovKit.name())), lines),
                    mx,
                    my,
                    mc.getWindow().getGuiScaledWidth(),
                    mc.getWindow().getGuiScaledHeight(),
                    o);
        }
    }

    /**
     * Значок-заголовок ряда (Squad A_0820: жёлтый знак группы в начале ряда): залитый жёлтый шестиугольник с
     * прорезью-символом группы ({@link #groupIcon}) — значки ролей контурные и белые, выбранная роль — жёлтый
     * квадрат, так что заголовок не похож ни на роль, ни на выбор (живая игра 03.12: жёлтый крест категории рядом с
     * крестом медика читался как «два медика»). Не кликается.
     */
    private void renderGroupHeader(GuiGraphics g, Rect r, String group, float o) {
        int is = iconSize();
        int ix = r.x() + (r.w() - is) / 2;
        int iy = r.y() + (r.h() - is) / 2;
        WDraw.icon(g, groupIcon(group), ix, iy, is, UIDraw.fade(Colors.ACCENT, o));
    }

    /** Знак-заголовок группы ролей (атлас warfare, {@code generate_warfare_ui_textures.py}). */
    public static WarfareIcon groupIcon(String group) {
        if (group == null) return WarfareIcon.GROUP_DIRECT;
        return switch (group) {
            case DeployData.GROUP_COMMAND -> WarfareIcon.GROUP_COMMAND;
            case DeployData.GROUP_FIRE -> WarfareIcon.GROUP_FIRE;
            case DeployData.GROUP_SPECIALIST -> WarfareIcon.GROUP_SPECIALIST;
            default -> WarfareIcon.GROUP_DIRECT;
        };
    }

    /**
     * Квадрат роли (свод, раздел 6 и 21; Squad A_0820): обычная — без подложки, только белый значок (воздух между
     * значками); выбрана — жёлтая заливка и тёмный значок; недоступна или лимит — красная подложка; наведение —
     * светлее; рекомендованная — рамка 1 px акцентом. Имя, «N/M» и причина — в подсказке.
     */
    private void renderIconCell(GuiGraphics g, Rect r, DeployData.KitRecord kit, String sel, boolean hovered, float o) {
        boolean avail = kit.available();
        boolean full = kit.maxInTeam() > 0 && kit.inTeamCount() >= kit.maxInTeam();
        float h = hover.get(kit.name(), hovered);
        boolean selected = sel.equals(kit.name());
        if (selected) UIDraw.rect(g, r, UIDraw.fade(com.pwp.coreclient.gui.theme.PWPTheme.Styles.Cell.SELECTED_BG, o));
        else if (!avail || full)
            UIDraw.rect(g, r, UIDraw.fade(com.pwp.coreclient.gui.theme.PWPTheme.Styles.Cell.LIMIT_BG, o));
        if (!selected && h > 0.01F)
            UIDraw.rect(g, r, UIDraw.fade(com.pwp.coreclient.gui.theme.PWPTheme.Styles.Cell.BG_HOVER, o * h));
        if (!selected && avail && kit.name().equals(recommended))
            UIDraw.outline(g, r, UIDraw.fade(PWPTheme.Colors.ACCENT, o));
        int is = iconSize();
        int ix = r.x() + (r.w() - is) / 2;
        int iy = r.y() + (r.h() - is) / 2;
        int tint = selected
                ? com.pwp.coreclient.gui.theme.PWPTheme.Styles.Cell.SELECTED_ICON
                : avail
                        ? com.pwp.coreclient.gui.theme.PWPTheme.Styles.Cell.ICON
                        : com.pwp.coreclient.gui.theme.PWPTheme.Styles.Cell.ICON_DISABLED;
        ResourceLocation tex = kitIcon(kit.name());
        UIIcon ci = UIIcon.forRoleCategory(DeployData.groupOf(kit.name(), kit.category()));
        if (tex != null) {
            UIDraw.blitTinted(g, UIDraw.fade(tint, o), () -> g.blit(tex, ix, iy, 0, 0, is, is, is, is));
        } else if (ci != null) {
            UIDraw.icon(g, ci, ix, iy, is, UIDraw.fade(tint, o));
        }
    }

    private void renderCell(
            GuiGraphics g, Font font, Rect r, DeployData.KitRecord kit, String sel, boolean hovered, float o) {
        if (icons) {
            renderIconCell(g, r, kit, sel, hovered, o);
            return;
        }
        boolean avail = kit.available();
        float h = hover.get(kit.name(), hovered && avail);
        float s = select.get(kit.name(), sel.equals(kit.name()));
        WDraw.tile(g, r, h, s, avail ? 1F : 0F, o);

        UIIcon ci = UIIcon.forRoleCategory(DeployData.groupOf(kit.name(), kit.category()));
        int catColor = ci != null ? ci.roleColor() : Colors.ACCENT;
        // цветная полоса категории слева
        UIDraw.rect(g, Rect.of(r.x(), r.y() + 1, Spacing.XXS, r.h() - 2), UIDraw.fade(catColor, o));

        int is = Spacing.ICON_SIZE;
        int ix = r.x() + Spacing.XXS + Spacing.XS;
        int iy = r.y() + (r.h() - is) / 2;
        ResourceLocation tex = kitIcon(kit.name());
        if (!avail) {
            WDraw.icon(g, WarfareIcon.LOCK, ix, iy, is, UIDraw.fade(WTheme.STATUS_BAD, o));
        } else if (tex != null) {
            UIDraw.blitTinted(g, UIDraw.fade(0xFFFFFFFF, o), () -> g.blit(tex, ix, iy, 0, 0, is, is, is, is));
        } else if (ci != null) {
            UIDraw.icon(g, ci, ix, iy, is, UIDraw.fade(catColor, o));
        }

        // справа — занятость «N/M» (красным, если мест нет)
        int right = r.right() - Spacing.XS;
        if (kit.maxInTeam() > 0) {
            boolean full = kit.inTeamCount() >= kit.maxInTeam();
            String cnt = kit.inTeamCount() + "/" + kit.maxInTeam();
            int cw = font.width(cnt);
            UIDraw.text(
                    g,
                    font,
                    Component.literal(cnt),
                    right - cw,
                    r.y() + Spacing.XXS + 1,
                    UIDraw.fade(full ? WTheme.STATUS_BAD : PWPTheme.Text.MUTED, o),
                    false);
            right -= cw + Spacing.XS;
        }
        int tx = ix + is + Spacing.XS;
        int tw = Math.max(0, right - tx);
        int tint = avail ? Colors.lerp(PWPTheme.Text.BODY, PWPTheme.Colors.TEXT_ACCENT, s) : Colors.TEXT_DIM;
        String name =
                com.pwp.coreclient.ui.layout.TextFit.ellipsize(DeployData.getDisplayName(kit.name()), tw, font::width);
        UIDraw.text(g, font, Component.literal(name), tx, r.y() + Spacing.XXS + 1, UIDraw.fade(tint, o), false);

        // подпись с переносом строк: причина недоступности целиком с подсказкой «что сделать» (GUI 4 — тоже)
        int[] subColor = {PWPTheme.Text.MUTED};
        int ly = r.y() + Spacing.XXS + 2 + font.lineHeight;
        for (String line : subLines(font, kit, r.w(), subColor)) {
            UIDraw.text(g, font, Component.literal(line), tx, ly, UIDraw.fade(subColor[0], o), false);
            ly += font.lineHeight + 1;
        }
    }

    /** Текстура иконки кита, если она есть в ресурсах (иначе — иконка категории). */
    private ResourceLocation kitIcon(String kitName) {
        String file = DeployData.kitIconFileName(kitName);
        ResourceLocation rl = ResourceLocation.tryBuild("pwpwarfare", "textures/gui/kits/" + file + ".png");
        if (rl == null) return null;
        boolean ok = iconExists.computeIfAbsent(file, f -> Minecraft.getInstance()
                .getResourceManager()
                .getResource(rl)
                .isPresent());
        return ok ? rl : null;
    }

    /**
     * Клик по ячейке. Возвращает имя доступного кита, "" — недоступный кит (как раньше), null —
     * мимо ячеек. Ячейка должна быть видна целиком.
     */
    public String mouseClicked(double mx, double my, int btn, Rect area) {
        if (btn != 0 || !area.contains(mx, my)) return null;
        Layout l = layout(area, Minecraft.getInstance().font);
        for (Cell c : l.cells()) {
            Rect r = c.rect();
            if (r.y() < area.y() || r.bottom() > area.bottom()) continue;
            if (r.contains(mx, my)) {
                if (c.kit().available()) {
                    return c.kit().name();
                }
                return "";
            }
        }
        return null;
    }

    /**
     * Роль под кликом — и доступная, и недоступная (Squad: красную роль можно открыть для просмотра, KM §4 п.5);
     * null — мимо ячеек. Ячейка должна быть видна целиком.
     */
    public DeployData.KitRecord kitAt(double mx, double my, int btn, Rect area) {
        if (btn != 0 || !area.contains(mx, my)) return null;
        Layout l = layout(area, Minecraft.getInstance().font);
        for (Cell c : l.cells()) {
            Rect r = c.rect();
            if (r.y() < area.y() || r.bottom() > area.bottom()) continue;
            if (r.contains(mx, my)) return c.kit();
        }
        return null;
    }
}
