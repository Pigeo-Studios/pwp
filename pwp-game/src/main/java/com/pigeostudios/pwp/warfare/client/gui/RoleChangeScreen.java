package com.pigeostudios.pwp.warfare.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.pigeostudios.pwp.warfare.build.FobSupply;
import com.pigeostudios.pwp.warfare.build.RoleSource;
import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.gui.deploy.DeployData;
import com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText;
import com.pigeostudios.pwp.warfare.client.gui.deploy.RoleGrid;
import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.network.KitReasonText;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketOpenPlayerKitMenu;
import com.pigeostudios.pwp.warfare.network.PacketRequestKitMenu;
import com.pigeostudios.pwp.warfare.server.RoleChangeService;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.HoldToSelect;
import com.pwp.coreclient.ui.KeyNames;
import com.pwp.coreclient.ui.UIAnim;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.layout.RadialMenuLayout;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.coreclient.ui.layout.RoleCardFit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

/**
 * Смена роли живым — у ФОБа, ящика боеприпасов или техники — радиалкой, как в Squad (SQUAD_KIT_MENU.md §5, кадры
 * J_0024_crate_radial_sequence и J_0026_role_change_radial): кольцо групп ролей (жёлтые значки-папки, те же четыре
 * ряда, что на K — {@link DeployData#groupOf}), клик по группе — кольцо её ролей (значки ролей) с «назад» слева сверху,
 * в центре — карточка наведённой роли: значок, название, ствол (силуэт и имя), ряд снаряжения и цена в боеприпасах
 * (или причина отказа красным). Подробности (полная цена, описание) — подсказкой сбоку. Раньше — сплошная сетка
 * одинаковых карточек со значком «человек» («роли — монолит», владелец 03.12).
 *
 * <p>Кольцо, слоты и подсказка — та же геометрия, что у общих радиалок ({@link RadialMenuLayout}); сам общий
 * {@code WarfareRadialScreen} не подходит: у него значки только {@link WarfareIcon}, а здесь — текстуры ролей и
 * предметы в центре. Цена — полная цена роли (сервер возьмёт разницу с остатком снаряжения, дешевле — вернёт). Список —
 * ответ {@code PacketRequestKitMenu}, решение — {@link RoleChangeService}.
 */
@OnlyIn(Dist.CLIENT)
public class RoleChangeScreen extends Screen {
    private static final int ARC_STEPS = 32;
    /** Ширина подсказки сбоку. */
    private static final int HINT_W = 190;
    /** Значков снаряжения в карточке (Squad — ряд из пяти). */
    private static final int GEAR_MAX = 5;
    /** Строк названия роли в карточке. */
    private static final int NAME_LINES = 2;
    /** Подложка значка-«назад»: жёлтый круг с тёмной стрелкой (Squad J_0026). */
    private static final int BACK_BG = Colors.ACCENT;

    private static final int BACK_ICON = 0xFF1A1916;
    /** Полоса цены внизу карточки (Squad: чёрная полоса со значком патронов). */
    private static final int COST_BAR = 0xE60A0908;

    private final RoleSource.Kind source;
    private final boolean paid;
    private final UIAnim open = new UIAnim(0F, PWPTheme.Animations.DURATION_FAST, UIAnim.EASE_OUT_CUBIC);
    private final Map<String, Boolean> iconExists = new HashMap<>();
    /** Открытая группа (null — кольцо групп). */
    private String group;
    /** Тест-стенд: без пакетов, клики по ролям ничего не шлют. */
    private boolean preview;
    /** Тест-стенд: пункт, наведённый «как будто мышью», пока мышь не двигали. */
    private int previewHover = -1;
    /** Первый показ уже был (анимация открытия и запрос ролей). */
    private boolean shown;

    /** @param paid источник платит боеприпасами (ФОБ, ящик, машина с запасом) — в карточке цена роли */
    public RoleChangeScreen(RoleSource.Kind source, boolean paid) {
        super(Component.translatable("gui.pwpwarfare.role_change.title"));
        this.source = source;
        this.paid = paid;
    }

    /**
     * Тест-стенд UI: без пакетов; {@code group} — открыть группу (null — кольцо групп), {@code hover} — наведённый
     * пункт.
     */
    public RoleChangeScreen asPreview(String group, int hover) {
        this.preview = true;
        this.group = group;
        this.previewHover = hover;
        return this;
    }

    @Override
    protected void init() {
        super.init();
        // init зовётся и на ресайз: анимация открытия и запрос ролей — только при первом показе
        if (shown) return;
        shown = true;
        open.snap(0F);
        open.to(1F);
        if (!preview) PacketHandler.INSTANCE.sendToServer(new PacketRequestKitMenu());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ================================================================ данные

    /** Роль в кольце: кит с сервера и почему её сейчас не взять (null — можно). */
    private record Role(PacketOpenPlayerKitMenu.KitDTO kit, Component reason) {}

    /** Группы в порядке рядов K, в группе — роли лидера первыми. */
    private Map<String, List<Role>> groups() {
        Map<String, List<Role>> raw = new LinkedHashMap<>();
        for (PacketOpenPlayerKitMenu.KitDTO k : ClientData.availableKits) {
            if (k == null || k.name == null || "Unassigned".equals(k.name)) continue;
            Component reason = null;
            if (!RoleSource.allows(source, k.name)) reason = Component.translatable("pwpwarfare.msg.role.crew_only");
            else if (!k.available) reason = KitReasonText.of(k.reason == null ? "" : k.reason);
            raw.computeIfAbsent(DeployData.groupOf(k.name, k.category), g -> new ArrayList<>())
                    .add(new Role(k, reason));
        }
        List<Map.Entry<String, List<Role>>> order = new ArrayList<>(raw.entrySet());
        order.sort(java.util.Comparator.comparingInt(e -> DeployData.groupRank(e.getKey())));
        Map<String, List<Role>> out = new LinkedHashMap<>();
        for (var e : order) {
            List<Role> list = new ArrayList<>(e.getValue());
            list.sort(java.util.Comparator.comparingInt(r -> DeployData.isLeaderRole(r.kit().name) ? 0 : 1));
            out.put(e.getKey(), list);
        }
        return out;
    }

    /** Текущий уровень: открытая группа или единственная (тогда кольцо групп пропускается). */
    private String level(Map<String, List<Role>> gs) {
        if (group != null && gs.containsKey(group)) return group;
        return gs.size() == 1 ? gs.keySet().iterator().next() : null;
    }

    /** «Назад» есть только внутри группы, если групп несколько. */
    private boolean backVisible(Map<String, List<Role>> gs) {
        return level(gs) != null && gs.size() > 1;
    }

    private RadialMenuLayout.Ring ring(Map<String, List<Role>> gs) {
        String lv = level(gs);
        int items = lv == null ? gs.size() : gs.get(lv).size();
        return RadialMenuLayout.ring(width, height, items, backVisible(gs));
    }

    private int slotUnder(RadialMenuLayout.Ring ring, double mx, double my) {
        if (HoldToSelect.outsideRing(Math.hypot(mx - ring.cx(), my - ring.cy()), ring.r1())) return -1;
        return RadialMenuLayout.slotAt(ring, mx, my, false);
    }

    // ================================================================ рисование

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        float a = open.value();
        Map<String, List<Role>> gs = groups();
        RadialMenuLayout.Ring ring = ring(gs);
        String lv = level(gs);
        int cx = ring.cx(), cy = ring.cy();
        float r1 = ring.r1() * (0.9F + 0.1F * a);
        float r0 = ring.r0();
        arc(g, cx, cy, 0, r1, 0, 360, UIDraw.fade(Styles.Radial.DISC, a));
        if (gs.isEmpty()) {
            Component wait = Component.translatable("pwp_ui_game.role_change.loading");
            int wx = cx - font.width(wait) / 2;
            UIDraw.text(g, font, wait, wx, cy - font.lineHeight / 2, UIDraw.fade(Colors.TEXT_PRIMARY, a), true);
            return;
        }
        int hovSlot = slotUnder(ring, mx, my);
        if (previewHover >= 0 && ring.slotOf(previewHover) >= 0) hovSlot = ring.slotOf(previewHover);
        int hovItem = ring.itemAt(hovSlot);
        List<String> keys = new ArrayList<>(gs.keySet());
        List<Role> roles = lv == null ? List.of() : gs.get(lv);
        String current = ClientData.myCurrentKit;

        // наведённый сектор — светлая заливка до внешнего края
        if (hovSlot >= 0 && hovItem != RadialMenuLayout.EMPTY) {
            double a0 = ring.start(hovSlot);
            int fill = UIDraw.fade(Styles.Radial.SECTOR_SELECTED, a);
            arc(g, cx, cy, r0, r1 + RadialMenuLayout.GROW, a0, a0 + ring.step(), fill);
        }
        // волосяные линии и белое кольцо: у недоступной роли — красная дуга, у текущей — жёлтая
        int ringW = RadialMenuLayout.ringWidth(r0);
        double step = ring.step();
        double sepDeg = Math.toDegrees(0.5 / Math.max(1.0, ring.mid()));
        double gap = RadialMenuLayout.ringGapDeg(r0, step);
        for (int s = 0; s < ring.slots(); s++) {
            double b = ring.start(s);
            arc(g, cx, cy, r0, r1, b - sepDeg, b + sepDeg, UIDraw.fade(Styles.Radial.DISC_SEPARATOR, a));
            int item = ring.itemAt(s);
            int c = Styles.Radial.INNER_RING;
            int w = ringW;
            if (lv != null && item >= 0) {
                Role r = roles.get(item);
                if (r.reason() != null) {
                    c = WTheme.STATUS_BAD;
                    w = ringW + 1;
                } else if (r.kit().name.equals(current)) {
                    c = Colors.ACCENT;
                    w = ringW + 1;
                }
            } else if (lv == null && item >= 0 && current != null && containsKit(gs.get(keys.get(item)), current)) {
                c = Colors.ACCENT;
            }
            arc(g, cx, cy, r0 - w, r0, b + gap / 2, b + step - gap / 2, UIDraw.fade(c, a));
        }
        // значки секторов
        int is = ring.icon();
        for (int s = 0; s < ring.slots(); s++) {
            int item = ring.itemAt(s);
            int[] p = ring.iconAt(s);
            if (item == RadialMenuLayout.BACK) {
                drawBack(g, p[0], p[1], is, s == hovSlot, a);
            } else if (item >= 0 && lv == null) {
                // группа — жёлтый значок-папка (как ряд-заголовок на K)
                int col = UIDraw.fade(Colors.ACCENT, a);
                WDraw.icon(g, RoleGrid.groupIcon(keys.get(item)), p[0] - is / 2, p[1] - is / 2, is, col);
                drawFolderBadge(g, p[0] - is / 2 - 2, p[1] - is / 2 - 1, a);
            } else if (item >= 0) {
                Role r = roles.get(item);
                int tint = r.reason() != null ? Styles.Radial.ICON_DISABLED : Styles.Radial.ICON;
                drawRoleIcon(g, r.kit().name, lv, p[0] - is / 2, p[1] - is / 2, is, UIDraw.fade(tint, a));
            }
        }
        // центр и подсказка сбоку
        float textR = RadialMenuLayout.textRadius(ring);
        if (lv == null) {
            String gk = hovItem >= 0 ? keys.get(hovItem) : null;
            Component main = gk != null ? RoleGrid.groupName(gk) : title;
            Component info = gk != null
                    ? Component.translatable(
                            "pwp_ui_game.role_change.roles_count", gs.get(gk).size())
                    : currentLine(current);
            drawCenterText(g, cx, cy, textR, main, info, a);
        } else {
            Role shown = hovItem >= 0 ? roles.get(hovItem) : findRole(roles, current);
            if (hovItem == RadialMenuLayout.BACK) {
                drawCenterText(g, cx, cy, textR, Component.translatable("pwp_ui_radial.back"), null, a);
            } else if (shown != null) {
                drawCard(g, ring, shown, lv, textR, a);
                if (hovItem >= 0) drawHint(g, ring, shown, a);
            } else {
                drawCenterText(g, cx, cy, textR, RoleGrid.groupName(lv), currentLine(current), a);
            }
        }
        drawKeys(g, ring, backVisible(gs), a);
    }

    private static boolean containsKit(List<Role> list, String kit) {
        return findRole(list, kit) != null;
    }

    private static Role findRole(List<Role> list, String kit) {
        if (list == null || kit == null) return null;
        for (Role r : list) if (r.kit().name.equals(kit)) return r;
        return null;
    }

    /** «Текущая роль: …» или null. */
    private static Component currentLine(String current) {
        if (current == null || current.isEmpty() || "Unassigned".equals(current)) return null;
        return Component.translatable("pwp_ui_game.role_change.current", DeployData.getDisplayName(current));
    }

    /** Две строки по центру круга (×1, перенос по словам); вторая не влезла — не рисуется. */
    private void drawCenterText(GuiGraphics g, int cx, int cy, float textR, Component main, Component info, float a) {
        int lineH = font.lineHeight + 1;
        int maxW = (int) Math.floor(textR * 2 * 0.86F);
        List<String> mainL = DeployText.lines(font, main, maxW, 3);
        List<String> infoL = info == null ? List.of() : DeployText.lines(font, info, maxW, 2);
        int[] h = {mainL.size() * lineH, infoL.size() * lineH};
        int[] w = {maxWidth(mainL), maxWidth(infoL)};
        boolean[] keep = RoleCardFit.choose(cy, textR, 2, h, w, new int[] {1});
        var st = RadialMenuLayout.centerStack(cy, textR, 2, RoleCardFit.masked(h, keep), RoleCardFit.masked(w, keep));
        drawLines(g, mainL, cx, st.tops()[0], Styles.Radial.TEXT, true, a);
        if (keep[1]) drawLines(g, infoL, cx, st.tops()[1], Styles.Radial.HINT_COST, false, a);
    }

    /**
     * Карточка роли в центре (Squad J_0026): значок роли, название, силуэт ствола, имя ствола, ряд снаряжения, полоса
     * цены или причина отказа. Не влезает — убираются снаряжение, значок, имя ствола, силуэт (в этом порядке).
     */
    private void drawCard(GuiGraphics g, RadialMenuLayout.Ring ring, Role role, String lv, float textR, float a) {
        int cx = ring.cx(), cy = ring.cy();
        int lineH = font.lineHeight + 1;
        int maxW = (int) Math.floor(textR * 2 * 0.86F);
        PacketOpenPlayerKitMenu.KitDTO k = role.kit();
        ItemStack gun = k.items != null && !k.items.isEmpty() ? k.items.get(0) : ItemStack.EMPTY;
        List<ItemStack> gear = new ArrayList<>();
        if (k.items != null)
            for (int i = 1; i < Math.min(9, k.items.size()) && gear.size() < GEAR_MAX; i++) {
                ItemStack it = k.items.get(i);
                if (it != null && !it.isEmpty()) gear.add(it);
            }
        int roleIcon = ring.icon();
        Component name = Component.literal(DeployData.getDisplayName(k.name));
        List<String> nameL = DeployText.lines(font, name, maxW, NAME_LINES);
        int gunH = textR >= 60 ? 32 : 16;
        int gunW = gunH * 2;
        List<String> gunL = gun.isEmpty() ? List.of() : DeployText.lines(font, gun.getHoverName(), maxW, 1);
        int gearIcon = 12;
        int gearW = gear.isEmpty() ? 0 : gear.size() * gearIcon + (gear.size() - 1) * 2;
        Component bottom = role.reason() != null ? role.reason() : costText(k.name);
        List<String> bottomL =
                role.reason() != null ? DeployText.lines(font, bottom, maxW, 2) : List.of(bottom.getString());
        int costIcon = role.reason() == null && paid ? font.lineHeight : 0;
        int bottomW = maxWidth(bottomL) + (costIcon > 0 ? costIcon + 2 : 0) + 2 * Spacing.XS;
        int bottomH = bottomL.size() * lineH + 2;
        // 0 значок, 1 название, 2 силуэт, 3 имя ствола, 4 снаряжение, 5 цена/причина
        int[] h = {
            roleIcon,
            nameL.size() * lineH,
            gun.isEmpty() ? 0 : gunH,
            gunL.size() * lineH,
            gear.isEmpty() ? 0 : gearIcon,
            bottomH
        };
        int[] w = {roleIcon, maxWidth(nameL), gun.isEmpty() ? 0 : gunW, maxWidth(gunL), gearW, bottomW};
        boolean[] keep = RoleCardFit.choose(cy, textR, 2, h, w, new int[] {4, 0, 3, 2});
        int[] top = RadialMenuLayout.centerStack(cy, textR, 2, RoleCardFit.masked(h, keep), RoleCardFit.masked(w, keep))
                .tops();
        boolean bad = role.reason() != null;
        if (keep[0]) {
            int tint = bad ? Styles.Radial.ICON_DISABLED : Styles.Radial.ICON;
            drawRoleIcon(g, k.name, lv, cx - roleIcon / 2, top[0], roleIcon, UIDraw.fade(tint, a));
        }
        if (keep[1]) drawLines(g, nameL, cx, top[1], bad ? Styles.Radial.TEXT_DISABLED : Styles.Radial.TEXT, true, a);
        if (keep[2]) DeployText.item(g, gun, cx - gunW / 2, top[2], gunW, gunH);
        if (keep[3]) drawLines(g, gunL, cx, top[3], Styles.Radial.HINT_TEXT, false, a);
        if (keep[4]) {
            int x = cx - gearW / 2;
            for (ItemStack it : gear) {
                DeployText.item(g, it, x, top[4], gearIcon, gearIcon);
                x += gearIcon + 2;
            }
        }
        if (keep[5]) {
            Rect bar = Rect.of(cx - bottomW / 2, top[5], bottomW, bottomH);
            UIDraw.rect(g, bar, UIDraw.fade(COST_BAR, a));
            int tx = bar.x() + Spacing.XS;
            if (costIcon > 0) {
                WDraw.icon(g, WarfareIcon.AMMO, tx, bar.y() + 1, costIcon, UIDraw.fade(Colors.ACCENT, a));
                tx += costIcon + 2;
            }
            int color = bad ? WTheme.STATUS_BAD : Styles.Radial.TEXT;
            int ty = bar.y() + 1;
            for (String l : bottomL) {
                int lw = font.width(l);
                int lx = costIcon > 0 ? tx : cx - lw / 2;
                UIDraw.text(g, font, Component.literal(l), lx, ty, UIDraw.fade(color, a), false);
                ty += lineH;
            }
        }
    }

    /** Цена роли в центре: число боеприпасов (у источника без оплаты — «Бесплатно»). */
    private Component costText(String kit) {
        return paid
                ? Component.literal(String.valueOf(FobSupply.roleCost(kit)))
                : Component.translatable("gui.pwpwarfare.role_change.free");
    }

    /** Подсказка сбоку: название, цена с пояснением, причина, описание роли (Squad — карточка; у нас — ещё и текст). */
    private void drawHint(GuiGraphics g, RadialMenuLayout.Ring ring, Role role, float a) {
        int w = RadialMenuLayout.hintWidth(ring, width, HINT_W);
        int textW = w - 2 * Spacing.SM;
        if (textW <= 0) return;
        PacketOpenPlayerKitMenu.KitDTO k = role.kit();
        int lineH = font.lineHeight + 1;
        Component name = Component.literal(DeployData.getDisplayName(k.name));
        List<String> titleL = DeployText.lines(font, name, textW, 0);
        Component cost = paid
                ? Component.translatable("gui.pwpwarfare.role_change.cost", FobSupply.roleCost(k.name))
                : Component.translatable("gui.pwpwarfare.role_change.free");
        List<String> costL = DeployText.lines(font, cost, textW, 0);
        List<String> reasonL = role.reason() == null ? List.of() : DeployText.lines(font, role.reason(), textW, 0);
        ItemStack gun = k.items != null && !k.items.isEmpty() ? k.items.get(0) : ItemStack.EMPTY;
        Component gunLine =
                gun.isEmpty() ? null : Component.translatable("gui.pwpwarfare.deploy.roles.weapon", gun.getHoverName());
        List<String> gunL = gunLine == null ? List.of() : DeployText.lines(font, gunLine, textW, 0);
        Component what = RoleGrid.whatYouDo(k.name);
        String descText = what != null ? what.getString() : k.description == null ? "" : k.description;
        List<String> descL =
                descText.isEmpty() ? List.of() : DeployText.lines(font, Component.literal(descText), textW, 0);
        int h = 2 * Spacing.XS + titleL.size() * lineH;
        for (List<String> b : List.of(costL, reasonL, gunL, descL))
            if (!b.isEmpty()) h += Spacing.XXS + b.size() * lineH;
        int keysTop = RadialMenuLayout.keysTop(width, height);
        Rect r = RadialMenuLayout.hint(ring, width, height, w, h, keysTop);
        UIDraw.rect(g, r, UIDraw.fade(Styles.Radial.HINT_BG, a));
        UIDraw.accentBar(
                g,
                r.x(),
                r.y(),
                r.h(),
                Spacing.ACCENT_BAR,
                UIDraw.fade(role.reason() != null ? WTheme.STATUS_BAD : Colors.ACCENT, a));
        int x = r.x() + Spacing.SM;
        int y = r.y() + Spacing.XS;
        y = leftLines(g, titleL, x, y, Styles.Radial.HINT_TITLE, true, a);
        if (!costL.isEmpty()) y = leftLines(g, costL, x, y + Spacing.XXS, Styles.Radial.HINT_COST, false, a);
        if (!reasonL.isEmpty()) y = leftLines(g, reasonL, x, y + Spacing.XXS, WTheme.STATUS_BAD, false, a);
        if (!gunL.isEmpty()) y = leftLines(g, gunL, x, y + Spacing.XXS, Styles.Radial.HINT_TEXT, false, a);
        if (!descL.isEmpty()) leftLines(g, descL, x, y + Spacing.XXS, Styles.Radial.HINT_TEXT, false, a);
    }

    /** Значок роли: текстура кита ({@code textures/gui/kits/<роль>.png}); нет — значок группы. */
    private void drawRoleIcon(GuiGraphics g, String kit, String grp, int x, int y, int size, int color) {
        ResourceLocation tex = kitIcon(kit);
        if (tex != null) {
            UIDraw.blitTinted(g, color, () -> g.blit(tex, x, y, 0, 0, size, size, size, size));
            return;
        }
        UIIcon gi = UIIcon.forRoleCategory(grp);
        if (gi != null) UIDraw.icon(g, gi, x, y, size, color);
        else WDraw.icon(g, WarfareIcon.PERSON, x, y, size, color);
    }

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

    /** «Назад»: жёлтый круг с тёмной стрелкой (Squad J_0026). */
    private void drawBack(GuiGraphics g, int x, int y, int icon, boolean hov, float a) {
        int r = Math.max(WTheme.RADIAL2_BACK_R, icon / 2 + 1);
        arc(g, x, y, 0, r + (hov ? 1 : 0), 0, 360, UIDraw.fade(BACK_BG, a));
        int is = Math.max(WTheme.RADIAL2_BACK_ICON, r);
        UIDraw.icon(g, UIIcon.BACK, x - is / 2, y - is / 2, is, UIDraw.fade(BACK_ICON, a));
    }

    /** Бейдж «папка» у значка группы (как у общих радиалок). */
    private static void drawFolderBadge(GuiGraphics g, int x, int y, float a) {
        int c = UIDraw.fade(Styles.Radial.FOLDER, a);
        int w = WTheme.RADIAL2_FOLDER_W, hh = WTheme.RADIAL2_FOLDER_H;
        g.fill(x - 1, y, x + w + 1, y + hh + 2, UIDraw.fade(Styles.Radial.HOLD_TRACK, a));
        g.fill(x, y + 1, x + 3, y + 2, c);
        g.fill(x, y + 2, x + w, y + 1 + hh, c);
    }

    /** Клавиши внизу: «ЛКМ — выбрать» и, внутри группы, «ПКМ — назад» (если влезают под диском). */
    private void drawKeys(GuiGraphics g, RadialMenuLayout.Ring ring, boolean back, float a) {
        if (!RadialMenuLayout.keysFit(ring, width, height)) return;
        Component select = Component.translatable(
                "pwp_ui_game.radial.select",
                KeyNames.of(InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_LEFT)));
        Component backC = back
                ? Component.translatable(
                        "pwp_ui_game.radial.back",
                        KeyNames.of(InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_RIGHT)))
                : null;
        String sep = "   ";
        int parts = RadialMenuLayout.keysParts(
                width, font.width(select), backC == null ? 0 : font.width(backC), font.width(sep));
        if (parts == 0) return;
        Component line =
                parts == 2 ? Component.empty().append(select).append(sep).append(backC) : select;
        int y = RadialMenuLayout.keysTop(width, height);
        UIDraw.text(g, font, line, ring.cx() - font.width(line) / 2, y, UIDraw.fade(PWPTheme.Text.MUTED, a), true);
    }

    private int maxWidth(List<String> lines) {
        int w = 0;
        for (String l : lines) w = Math.max(w, font.width(l));
        return w;
    }

    /** Строки по центру {@code cx} сверху вниз от {@code top}. */
    private void drawLines(GuiGraphics g, List<String> lines, int cx, int top, int color, boolean shadow, float a) {
        int y = top;
        for (String l : lines) {
            UIDraw.text(g, font, Component.literal(l), cx - font.width(l) / 2, y, UIDraw.fade(color, a), shadow);
            y += font.lineHeight + 1;
        }
    }

    private int leftLines(GuiGraphics g, List<String> lines, int x, int y, int color, boolean shadow, float a) {
        for (String l : lines) {
            UIDraw.text(g, font, Component.literal(l), x, y, UIDraw.fade(color, a), shadow);
            y += font.lineHeight + 1;
        }
        return y;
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
    public void mouseMoved(double mx, double my) {
        previewHover = -1;
        super.mouseMoved(mx, my);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        Map<String, List<Role>> gs = groups();
        if (button == 1) {
            if (!goBack(gs)) onClose();
            return true;
        }
        if (button != 0) return super.mouseClicked(mx, my, button);
        if (gs.isEmpty()) {
            onClose();
            return true;
        }
        RadialMenuLayout.Ring ring = ring(gs);
        int slot = slotUnder(ring, mx, my);
        int item = ring.itemAt(slot);
        if (slot < 0) {
            // клик мимо кольца — закрыть (как в Squad); в центр — ничего
            if (Math.hypot(mx - ring.cx(), my - ring.cy()) > ring.r0()) onClose();
            return true;
        }
        if (item == RadialMenuLayout.BACK) {
            goBack(gs);
            return true;
        }
        if (item < 0) return true; // пустой слот
        String lv = level(gs);
        if (lv == null) {
            group = new ArrayList<>(gs.keySet()).get(item);
            return true;
        }
        Role r = gs.get(lv).get(item);
        // недоступная роль: клик поглощается, причина — красным в центре и в подсказке
        if (r.reason() != null || preview) return true;
        PacketHandler.INSTANCE.sendToServer(new RoleChangeService.Change(r.kit().name));
        onClose();
        return true;
    }

    private boolean goBack(Map<String, List<Role>> gs) {
        if (group != null && gs.size() > 1) {
            group = null;
            return true;
        }
        return false;
    }

    /** {@code Esc} — назад к группам, если открыта группа; иначе закрыть. */
    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE && goBack(groups())) return true;
        return super.keyPressed(key, scan, mods);
    }
}
