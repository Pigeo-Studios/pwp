package com.pigeostudios.pwp.warfare.client.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.ClientStaging;
import com.pigeostudios.pwp.warfare.client.MatchNames;
import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketTeamSelect;
import com.pwp.coreclient.gui.screens.PWPRotatingBackground;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIBackdrop;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.UIType;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.coreclient.ui.layout.TeamSelectLayout;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

/**
 * Выбор команды «как Squad» (кадр {@code A_2535_team_select}, шаблон В свода): шапка «ВЫБОР КОМАНДЫ» слева и
 * «карта · режим» + таймер старта справа; две крупные карточки сторон — флаг, численность справа сверху, нижняя
 * полоса с названием и состоянием; внизу слева «Авто» (в меньшую команду), по центру подсказка или ошибка выбора,
 * справа «Дальше». Карточка выбирается щелчком, вступление — «Дальше», двойной щелчок или Enter. Сторона, где на
 * 2 игрока больше, недоступна — с причиной в карточке и в подсказке при наведении. Геометрия —
 * {@link TeamSelectLayout} (pwp-logic). Ответ сервера (TeamResult) откроет меню K или покажет ошибку здесь.
 */
public class TeamSelectionScreen extends Screen {

    private static final ResourceLocation FLAG_UKRAINE =
            new ResourceLocation("pwpwarfare", "textures/gui/flags/ukraine.png");
    private static final ResourceLocation FLAG_RUSSIA =
            new ResourceLocation("pwpwarfare", "textures/gui/flags/russia.png");
    private static final ResourceLocation FLAG_USA = new ResourceLocation("pwpwarfare", "textures/gui/flags/usa.png");
    private static final ResourceLocation FLAG_NATO = new ResourceLocation("pwpwarfare", "textures/gui/flags/nato.png");
    private static final ResourceLocation FLAG_BLUEFOR =
            new ResourceLocation("pwpwarfare", "textures/gui/flags/bluefor.png");
    private static final ResourceLocation FLAG_REDFOR =
            new ResourceLocation("pwpwarfare", "textures/gui/flags/redfor.png");
    private static final ResourceLocation FLAG_INSURGENCY =
            new ResourceLocation("pwpwarfare", "textures/gui/flags/insurgency.png");
    private static final ResourceLocation FLAG_PMC = new ResourceLocation("pwpwarfare", "textures/gui/flags/pmc.png");
    private static final ResourceLocation FLAG_GERMANY =
            new ResourceLocation("pwpwarfare", "textures/gui/flags/germany.png");
    private static final ResourceLocation FLAG_MILITIA =
            new ResourceLocation("pwpwarfare", "textures/gui/flags/militia.png");

    private static final String[] TEAMS = {"BLUE", "RED", "AUTO"};
    private static final long DOUBLE_CLICK_MS = 400L;

    /** Тест-стенд: клики не шлют пакетов. */
    private boolean preview;
    /** Ошибка последнего выбора (S2C TeamResult) — показывается в самом экране, а не в чате. */
    private Component error;

    private final UILayer layer = new UILayer();
    private final UITooltip.Hover cardTip = new UITooltip.Hover();
    private TeamSelectLayout.Result lay;
    private UIButton nextButton;
    private int titleScale = 1;
    private int selected = -1;
    private int lastClickIndex = -1;
    private long lastClickAt;

    public TeamSelectionScreen() {
        super(Component.translatable("gui.pwpwarfare.team_select.title"));
    }

    public TeamSelectionScreen preview() {
        this.preview = true;
        return this;
    }

    public void showError(Component c) {
        this.error = c;
    }

    /** Без команды экран не закрывается (Esc) — иначе тупик до следующего sync-пакета. */
    @Override
    public boolean shouldCloseOnEsc() {
        return ClientStaging.hasTeam();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static Component hint() {
        return Component.translatable(
                "gui.pwpwarfare.team_select.hint",
                com.pwp.coreclient.ui.KeyNames.of(
                        com.pigeostudios.pwp.warfare.client.ModKeyBindings.OPEN_SQUAD_MENU_KEY));
    }

    @Override
    protected void init() {
        layer.clear();
        Component title = UIType.caps(this.title);
        int lh = font.lineHeight;
        Component auto = Component.translatable("gui.pwpwarfare.team_select.auto");
        Component next = UIType.caps(Component.translatable("pwp_ui_game.team_select.next"));
        int autoW = font.width(auto) + Spacing.ICON_SIZE + 4 * Spacing.SM;
        int nextW = font.width(next) + Spacing.ICON_SIZE + 4 * Spacing.SM;
        int countW = font.width("99") + lh + 4;
        lay = TeamSelectLayout.compute(width, height, lh, 2 * lh, autoW, nextW, countW);
        // заголовок ×2, если влезает в свою половину шапки; иначе ×1 (на 854×480 при GUI 3)
        titleScale = font.width(title) * 2 <= lay.title().w() ? 2 : 1;

        UIButton autoButton =
                new UIButton(auto, () -> choose(2)).style(UIButton.Style.DARK).icon(UIIcon.CHECK);
        autoButton.tooltip(
                new UITooltip.Content(auto, List.of(Component.translatable("gui.pwpwarfare.team_select.auto_desc"))));
        autoButton.setBounds(lay.auto());
        nextButton = new UIButton(next, () -> {
                    if (selected >= 0) choose(selected);
                })
                .style(UIButton.Style.ACCENT)
                .icon(UIIcon.CHECK);
        nextButton.setBounds(lay.next());
        layer.add(autoButton);
        layer.add(nextButton);
        if (selected >= 0 && isTeamDisabled(selected)) selected = -1;
    }

    private static boolean isTeamDisabled(int index) {
        if (index == 2) return false; // АВТО — всегда в меньшую
        return index == 0
                ? ClientData.BLUE_PLAYER_COUNT >= ClientData.RED_PLAYER_COUNT + 2
                : ClientData.RED_PLAYER_COUNT >= ClientData.BLUE_PLAYER_COUNT + 2;
    }

    @Override
    public void renderBackground(GuiGraphics g) {
        if (Minecraft.getInstance().level != null) {
            // в игре: мир за атмосферным затемнением
            UIBackdrop.overlay(g, width, height, UIBackdrop.Shade.NONE);
        } else {
            PWPRotatingBackground.render(g, 0, 0, width, height);
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        // выбранная сторона стала переполненной (пришёл sync) — выбор снимается, причина видна в карточке
        if (selected >= 0 && isTeamDisabled(selected)) selected = -1;

        Rect t = lay.title();
        UIType.draw(
                g,
                font,
                UIType.caps(title),
                titleScale == 2 ? UIType.Role.TITLE : UIType.Role.BODY,
                t.x(),
                t.y() + (t.h() - font.lineHeight * titleScale) / 2,
                height,
                PWPTheme.Text.HEADING,
                1F);
        renderInfo(g);

        Object hovered = null;
        UITooltip.Content tip = null;
        for (int i = 0; i < 2; i++) {
            Rect c = lay.cards()[i];
            boolean disabled = isTeamDisabled(i);
            boolean hover = c.contains(mx, my);
            renderCard(g, i, hover, disabled);
            com.pwp.coreclient.ui.UIToast.avoid(c.outset(Spacing.XXS));
            if (hover) {
                hovered = TEAMS[i];
                tip = cardTip(i, disabled);
            }
        }

        // строка между кнопками: ошибка сервера (красным) или подсказка, до двух строк
        Rect m = lay.message();
        Component msg = error != null ? error : hint();
        List<FormattedCharSequence> lines = UIDraw.wrap(font, msg, m.w(), 2);
        int step = font.lineHeight + 1;
        int y = m.y() + (m.h() - (lines.size() * step - 1)) / 2;
        for (FormattedCharSequence line : lines) {
            UIDraw.text(
                    g,
                    font,
                    line,
                    m.centerX() - font.width(line) / 2,
                    y,
                    error != null ? PWPTheme.Text.DANGER : PWPTheme.Text.MUTED,
                    false);
            y += step;
        }
        // клавиши — одной строкой под кнопками, в нижнем поле экрана: «← → — выбор · Enter — подтвердить»
        int keysTop = lay.next().bottom();
        if (height - keysTop >= font.lineHeight + 1) {
            Component keys = UIDraw.ellipsize(
                    font,
                    Component.translatable(
                            "pwp_ui_game.team_select.keys",
                            com.pwp.coreclient.ui.KeyNames.of(
                                    com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(
                                            GLFW.GLFW_KEY_ENTER))),
                    Math.max(0, lay.next().right() - lay.auto().x()));
            int ky = keysTop + (height - keysTop - font.lineHeight) / 2 + 1;
            UIDraw.text(g, font, keys, width / 2 - font.width(keys) / 2, ky, PWPTheme.Text.CAPTION, false);
        }

        nextButton.setEnabled(selected >= 0);
        nextButton.tooltip(
                selected >= 0
                        ? new UITooltip.Content(
                                nextButton.label(),
                                List.of(Component.translatable(
                                        "pwp_ui_game.team_select.next_tip", teamName(selected == 0))))
                        : new UITooltip.Content(
                                nextButton.label(),
                                List.of(Component.translatable("pwp_ui_game.team_select.next_need"))));
        com.pwp.coreclient.ui.UIToast.avoid(lay.auto().outset(Spacing.XXS));
        com.pwp.coreclient.ui.UIToast.avoid(lay.next().outset(Spacing.XXS));
        layer.render(g, mx, my, pt, width, height);
        cardTip.render(g, hovered, tip, mx, my, width, height);
    }

    /** Справа в шапке: «карта · режим» и под ним — таймер старта (плашку ожидания HUD этот экран прячет). */
    private void renderInfo(GuiGraphics g) {
        Rect r = lay.info();
        Component mapMode = MatchNames.mapAndMode(ClientData.currentMapImage, ClientData.gameMode);
        Component shown = UIDraw.ellipsize(font, mapMode, r.w());
        UIDraw.text(g, font, shown, r.right() - font.width(shown), r.y(), PWPTheme.Text.MUTED, false);
        Component timer = null;
        if (ClientStaging.isCountdown()) timer = Component.translatable("gui.pwpwarfare.staging.bar_go");
        else if (ClientStaging.isWaiting())
            timer = Component.translatable(
                    "pwp_ui_game.team_select.starts_in", ClientStaging.mmss(ClientStaging.secondsLeft()));
        if (timer != null) {
            Component tShown = UIDraw.ellipsize(font, timer, r.w() - font.lineHeight - 3);
            int tx = r.right() - font.width(tShown);
            int ty = r.bottom() - font.lineHeight;
            WDraw.icon(g, WarfareIcon.CLOCK, tx - font.lineHeight - 3, ty - 1, font.lineHeight, PWPTheme.Text.MUTED);
            UIDraw.text(g, font, tShown, tx, ty, PWPTheme.Text.BODY, false);
        }
    }

    private void renderCard(GuiGraphics g, int i, boolean hover, boolean disabled) {
        boolean blue = i == 0;
        Rect c = lay.cards()[i];
        Rect strip = lay.strips()[i];
        boolean sel = selected == i;
        int dark = blue ? Colors.TEAM_BLUE_DARK : Colors.TEAM_RED_DARK;
        int teamColor = blue ? Colors.TEAM_BLUE : Colors.TEAM_RED;

        // фон: цвет стороны сверху в тёмный снизу (у Squad — арт фракции; у нас — флаг на подложке стороны)
        int top = disabled ? Colors.withAlpha(0x1A1A1A, 0xE0) : Colors.withAlpha(dark, hover || sel ? 0xF0 : 0xD8);
        UIDraw.gradientV(g, c, top, Colors.withAlpha(0x08090B, 0xE8));

        Rect art = Rect.of(c.x(), c.y(), c.w(), Math.max(0, strip.y() - c.y()));
        int fw = Math.min(art.w() * 11 / 20, (art.h() - 2 * font.lineHeight) * 16 / 9);
        fw = Math.max(16, fw);
        int fh = fw * 9 / 16;
        int fx = art.centerX() - fw / 2;
        int fy = art.centerY() - fh / 2;
        ResourceLocation flag = getFlagTexture(blue ? ClientData.BLUE_FACTION : ClientData.RED_FACTION);
        if (flag != null) {
            float a = disabled ? 0.3F : 1.0F;
            RenderSystem.setShaderColor(a, a, a, a);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            g.blit(flag, fx, fy, fw, fh, 0.0F, 0.0F, 80, 45, 80, 45);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        } else {
            UIDraw.rect(g, Rect.of(fx, fy, fw, fh), disabled ? Colors.SURFACE_DIM : dark);
            UIDraw.outline(g, Rect.of(fx, fy, fw, fh), Colors.withAlpha(teamColor, 0xA0));
        }

        // численность — справа сверху: «👤 12»
        Rect cnt = lay.counts()[i];
        int players = blue ? ClientData.BLUE_PLAYER_COUNT : ClientData.RED_PLAYER_COUNT;
        Component n = Component.literal(String.valueOf(players));
        int nx = cnt.right() - font.width(n);
        UIDraw.text(g, font, n, nx, cnt.y(), PWPTheme.Text.BODY, false);
        WDraw.icon(g, WarfareIcon.PERSON, nx - font.lineHeight - 2, cnt.y() - 1, font.lineHeight, PWPTheme.Text.MUTED);

        // нижняя полоса: название стороны слева, состояние справа (вступить / переполнена / выбрана)
        UIDraw.rect(g, strip, Colors.withAlpha(0x000000, 0xA0));
        UIDraw.hline(g, strip.x(), strip.right(), strip.y(), Colors.withAlpha(teamColor, disabled ? 0x60 : 0xFF));
        Component state;
        int stateColor;
        if (disabled) {
            state = Component.translatable("gui.pwpwarfare.team_select.too_many");
            stateColor = PWPTheme.Text.DANGER;
        } else if (sel) {
            state = UIType.caps(Component.translatable("pwp_ui_game.team_select.selected"));
            stateColor = Colors.TEXT_ACCENT;
        } else {
            state = Component.translatable("gui.pwpwarfare.team_select.join");
            stateColor = hover ? Colors.TEXT_PRIMARY : Colors.TEXT_ACCENT;
        }
        int pad = Spacing.SM;
        int ty = strip.y() + (strip.h() - (2 * font.lineHeight + 2)) / 2;
        int stateW = Math.min(font.width(state), strip.w() / 2 - pad);
        Component stateShown = UIDraw.ellipsize(font, state, stateW);
        int nameW = strip.w() - 3 * pad - font.width(stateShown);
        Component name = UIDraw.ellipsize(font, Component.literal(teamName(blue)), nameW);
        UIDraw.text(
                g,
                font,
                name,
                strip.x() + pad,
                ty,
                disabled ? Colors.TEXT_DIM : (blue ? Colors.TEAM_BLUE_TEXT : Colors.TEAM_RED_TEXT),
                false);
        Component players2 =
                UIDraw.ellipsize(font, Component.translatable("gui.pwpwarfare.team_select.players", players), nameW);
        UIDraw.text(
                g,
                font,
                players2,
                strip.x() + pad,
                ty + font.lineHeight + 2,
                disabled ? Colors.TEXT_DIM : Colors.TEXT_SECONDARY,
                false);
        UIDraw.text(
                g,
                font,
                stateShown,
                strip.right() - pad - font.width(stateShown),
                strip.y() + (strip.h() - font.lineHeight) / 2,
                stateColor,
                false);

        // рамка: выбранная — акцент 2 px (как жёлтая рамка Squad), наведение — светлее
        int border = sel
                ? Colors.TEXT_ACCENT
                : disabled
                        ? Colors.withAlpha(0xFFFFFF, 0x20)
                        : hover ? Colors.withAlpha(0xFFFFFF, 0xB0) : Colors.withAlpha(0xFFFFFF, 0x50);
        UIDraw.outline(g, c, border);
        if (sel) UIDraw.outline(g, c.inset(1), border);
    }

    private UITooltip.Content cardTip(int i, boolean disabled) {
        Component name = Component.literal(teamName(i == 0));
        if (disabled) {
            return new UITooltip.Content(
                    Component.translatable("gui.pwpwarfare.team_select.too_many"), List.of(fullWhy(i)));
        }
        return new UITooltip.Content(
                name, List.of(Component.translatable("pwp_ui_game.team_select.card_tip", "Enter")));
    }

    /**
     * Почему сторона закрыта — по фактическому счёту: правило то же, что у {@link #isTeamDisabled} (сторона уже
     * больше на 2 и более), в тексте — счёт сторон, а не «на 2 больше».
     */
    private static Component fullWhy(int i) {
        boolean blue = i == 0;
        int mine = blue ? ClientData.BLUE_PLAYER_COUNT : ClientData.RED_PLAYER_COUNT;
        int other = blue ? ClientData.RED_PLAYER_COUNT : ClientData.BLUE_PLAYER_COUNT;
        return Component.translatable(
                "pwp_ui_game.team_select.full_counts",
                Component.literal(teamName(blue)),
                mine,
                Component.literal(teamName(!blue)),
                other);
    }

    private static String teamName(boolean blue) {
        return blue
                ? formatFactionName(ClientData.BLUE_FACTION, ClientData.customBlueName)
                : formatFactionName(ClientData.RED_FACTION, ClientData.customRedName);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (layer.mouseClicked(mx, my, button)) return true;
        if (button == 0) {
            for (int i = 0; i < 2; i++) {
                if (!lay.cards()[i].contains(mx, my)) continue;
                if (isTeamDisabled(i)) {
                    // отказ — с причиной в строке подсказки (и в самой карточке)
                    error = fullWhy(i);
                    return true;
                }
                long now = System.currentTimeMillis();
                boolean dbl = lastClickIndex == i && now - lastClickAt <= DOUBLE_CLICK_MS;
                lastClickIndex = i;
                lastClickAt = now;
                selected = i;
                if (dbl) choose(i);
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        layer.mouseReleased(mx, my, button);
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && selected >= 0) {
            choose(selected);
            return true;
        }
        if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT) {
            int want = key == GLFW.GLFW_KEY_LEFT ? 0 : 1;
            if (!isTeamDisabled(want)) selected = want;
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    /** Отправить выбор. Экран не закрывается сам: ответ сервера (TeamResult) откроет меню K или покажет ошибку. */
    private void choose(int index) {
        if (isTeamDisabled(index)) return;
        onTeamSelected(index);
    }

    private static void onTeamSelected(int index) {
        String team = TEAMS[index];
        ClientData.teamSelectSent = true;
        ClientData.teamSelectSentTime = System.currentTimeMillis();
        if (Minecraft.getInstance().screen instanceof TeamSelectionScreen ts) {
            ts.error = null;
            if (ts.preview) {
                org.slf4j.LoggerFactory.getLogger(TeamSelectionScreen.class)
                        .info("[PWPUI] team_select: {} (preview — без пакета)", team);
                return;
            }
        }
        PacketHandler.INSTANCE.sendToServer(new PacketTeamSelect(team));
    }

    /**
     * Фракция из lang ({@code pwp_core.faction.<id>}: «ЧВК», «Россия»); сервер шлёт «своё имя» = id фракции заглавными —
     * его не показываем. Настоящее своё имя команды (без фракции, BLUEFOR из конфига) — как есть.
     */
    private static String formatFactionName(String faction, String customName) {
        boolean hasFaction = faction != null && !faction.isEmpty() && !faction.equals("none");
        if (customName != null && !customName.isEmpty() && !(hasFaction && customName.equalsIgnoreCase(faction))) {
            return customName;
        }
        return hasFaction
                ? com.pwp.coreclient.gui.screens.tabs.LobbyText.faction(faction).getString()
                : "";
    }

    private static ResourceLocation getFlagTexture(String faction) {
        if (faction != null && !faction.equals("none")) {
            switch (faction.toLowerCase()) {
                case "ukraine":
                    return FLAG_UKRAINE;
                case "russia":
                    return FLAG_RUSSIA;
                case "usa":
                    return FLAG_USA;
                case "bluefor":
                    return FLAG_BLUEFOR;
                case "redfor":
                    return FLAG_REDFOR;
                case "nato":
                    return FLAG_NATO;
                case "insurgency":
                    return FLAG_INSURGENCY;
                case "pmc":
                    return FLAG_PMC;
                case "germany":
                    return FLAG_GERMANY;
                case "militia":
                    return FLAG_MILITIA;
                default:
                    return null;
            }
        }
        return null;
    }
}
