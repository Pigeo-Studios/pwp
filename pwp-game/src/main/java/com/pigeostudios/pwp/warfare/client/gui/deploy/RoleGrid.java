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

    private record Section(String category, Rect title) {}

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

    private static Map<String, List<DeployData.KitRecord>> categories() {
        Map<String, List<DeployData.KitRecord>> cats = new LinkedHashMap<>();
        for (DeployData.KitRecord k : DeployData.kits) {
            cats.computeIfAbsent(k.category(), c -> new ArrayList<>()).add(k);
        }
        return cats;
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
            return com.pigeostudios.pwp.warfare.network.KitReasonText.withHint(k.reason());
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

    private Layout layout(Rect area, Font font) {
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
        for (Section s : l.sections()) {
            if (s.title().bottom() < area.y() || s.title().y() > area.bottom()) continue;
            UIIcon ci = UIIcon.forRoleCategory(s.category());
            int color = ci != null ? ci.roleColor() : Colors.ACCENT;
            Rect row = s.title();
            int tx = row.x();
            if (ci != null) {
                UIDraw.icon(
                        g, ci, tx, row.y() + (row.h() - WTheme.ICON_ROW) / 2, WTheme.ICON_ROW, UIDraw.fade(color, o));
                tx += WTheme.ICON_ROW + Spacing.XS;
            }
            WDraw.section(
                    g,
                    font,
                    Rect.of(tx, row.y(), row.right() - tx, row.h()),
                    Component.literal(DeployData.getDisplayName(s.category())),
                    color,
                    o);
        }
        String hov = null;
        DeployData.KitRecord hovKit = null;
        boolean inside = area.contains(mx, my);
        for (Cell c : l.cells()) {
            Rect r = c.rect();
            if (r.bottom() < area.y() || r.y() > area.bottom()) continue;
            boolean h = inside && r.contains(mx, my);
            if (h) {
                hov = c.kit().name();
                hovKit = c.kit();
            }
            renderCell(g, font, r, c.kit(), selectedKit, h, o);
        }
        g.disableScissor();
        WDraw.scrollbar(g, area, l.contentH(), scroll.offset(), o);

        if (hov == null || !hov.equals(hoveredKit)) hoverSince = System.currentTimeMillis();
        hoveredKit = hov;
        if (hovKit != null && System.currentTimeMillis() - hoverSince >= UITooltip.delayMs()) {
            List<Component> lines = new ArrayList<>();
            if (!hovKit.available() && !hovKit.reason().isEmpty()) {
                lines.add(com.pigeostudios.pwp.warfare.network.KitReasonText.of(hovKit.reason())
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

    private void renderCell(
            GuiGraphics g, Font font, Rect r, DeployData.KitRecord kit, String sel, boolean hovered, float o) {
        boolean avail = kit.available();
        float h = hover.get(kit.name(), hovered && avail);
        float s = select.get(kit.name(), sel.equals(kit.name()));
        WDraw.tile(g, r, h, s, avail ? 1F : 0F, o);

        UIIcon ci = UIIcon.forRoleCategory(kit.category());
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
}
