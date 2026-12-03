package com.pigeostudios.pwp.warfare.client.gui.map;

import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.WarfareUiSettings;
import com.pigeostudios.pwp.warfare.client.gui.SquadMapRenderer;
import com.pigeostudios.pwp.warfare.client.gui.SquadUIHelper;
import com.pigeostudios.pwp.warfare.client.gui.deploy.TeamRoster;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.layout.MapScreenLayout;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Быстрая карта (держать {@code CapsLock}) по Squad (UI-25, UI_DIFF F2): панель справа прежнего размера
 * ({@link MapScreenLayout#quickPanel} — её читают HUD и превью), сверху строка «позиция · тикеты · время», ниже карта
 * на всю панель без рамки и розы, шкала из трёх отрезков. Масштаб — не мельче «вся карта в панели»: раньше при зуме
 * {@code ClientData.mapScale} зона матча занимала ≈23 × 41 % экрана внутри панели 42 × 76 % (тёмные поля).
 *
 * <p><b>Подключение</b> (файл {@code WarfareOverlay} правит другая работа — здесь не тронут): в {@code renderSideMap}
 * вместо заливки, {@code renderMinimapStatus} и {@code HUD_SIDE_MAP.init/render} — вызов
 * {@code QuickMapHud.render(gui, mc, screenWidth, screenHeight, partialTick, ClientData.mapTransition)} при
 * {@link MapChrome#V2}; {@code sideMapX/Y/Width/Height} менять не нужно (панель та же).
 */
@OnlyIn(Dist.CLIENT)
public final class QuickMapHud {
    private QuickMapHud() {}

    private static SquadMapRenderer renderer;

    /** Панель (та же формула, что {@code WarfareOverlay.sideMap*}). */
    public static Rect panel(int sw, int sh) {
        return MapScreenLayout.quickPanel(sw, sh, setting(sw, sh));
    }

    private static float setting() {
        return WarfareUiSettings.SIDE_MAP_SIZE.get();
    }

    /**
     * Размер панели: настройка игрока, но низ панели не ниже верха блока оружия TaCZ справа внизу
     * ({@link com.pwp.coreclient.ui.hud.HudZones#GUN_HUD_H}): низ карты ложился на «001 0180» (проба 03.12). Панель по
     * центру по высоте, поэтому ужимается симметрично; не мельче {@link #MIN_SETTING}.
     */
    static float setting(int sw, int sh) {
        float st = setting();
        int limit = sh - com.pwp.coreclient.ui.hud.HudZones.GUN_HUD_H - com.pwp.coreclient.ui.hud.HudZones.GAP;
        while (st > MIN_SETTING && MapScreenLayout.quickPanel(sw, sh, st).bottom() > limit) st -= 0.02F;
        return Math.max(Math.min(MIN_SETTING, setting()), st);
    }

    /** Нижняя граница ужатия панели под блок оружия (доля настройки «Размер боковой карты»). */
    private static final float MIN_SETTING = 0.4F;

    /** Раскладка панели при шрифте {@code font}. */
    public static MapScreenLayout.Quick layout(Font font, int sw, int sh, String tickets, boolean flag) {
        int lh = font.lineHeight;
        int rowH = MapScreenLayout.rowHeight(lh);
        return MapScreenLayout.quick(
                sw,
                sh,
                setting(sw, sh),
                lh,
                MapChrome.positionW(font),
                MapChrome.positionShortW(font),
                MapChrome.ticketsW(font, rowH, flag, tickets),
                MapChrome.clockW(font),
                new MapScreenLayout.OverlayNeeds(
                        SquadMapRenderer.gridTopH(font),
                        SquadMapRenderer.gridLeftW(font),
                        0,
                        SquadMapRenderer.scaleBlockW(font),
                        0,
                        0,
                        0,
                        0,
                        0));
    }

    /**
     * Нарисовать быструю карту.
     *
     * @param transition 0 — спрятана за правым краем, 1 — на месте (анимация выезда, {@code ClientData.mapTransition})
     */
    public static void render(GuiGraphics g, Minecraft mc, int sw, int sh, float pt, float transition) {
        if (mc.player == null || transition <= 0.001F) return;
        Font font = mc.font;
        boolean blue = SquadUIHelper.getPlayerTeam().toUpperCase().contains("BLUE");
        String tickets = com.pigeostudios.pwp.warfare.match.TeamVisibility.ticketsText(
                blue ? ClientData.BLUE_TICKETS : ClientData.RED_TICKETS);
        ResourceLocation flag = TeamRoster.flag(blue ? ClientData.BLUE_FACTION : ClientData.RED_FACTION);
        MapScreenLayout.Quick q = layout(font, sw, sh, tickets, flag != null);
        int hiddenDx = sw + 20 - q.panel().x();
        q = q.translate(Math.round((1F - Math.min(1F, transition)) * hiddenDx), 0);

        // настройка «Фон боковой карты» — множитель альфы подложки (как раньше)
        UIDraw.rect(g, q.panel(), UIDraw.fade(0xAA000000, WarfareUiSettings.SIDE_MAP_BG.get()));

        String kp = com.pigeostudios.pwp.warfare.map.MapGrid.kpKeypad(
                mc.player.getX(),
                mc.player.getZ(),
                ClientData.mapCenterX,
                ClientData.mapCenterZ,
                ClientData.mapSizeBlocks);
        boolean full = q.info().position().w() >= MapChrome.positionW(font);
        long elapsed =
                ClientData.matchStartTime > 0 ? (System.currentTimeMillis() - ClientData.matchStartTime) / 1000 : 0;
        MapChrome.Info info = new MapChrome.Info(
                full ? MapChrome.position(kp) : Component.literal(kp),
                null,
                flag,
                tickets,
                blue ? WTheme.TEAM_BLUE : WTheme.TEAM_RED,
                Component.literal(String.format("%d:%02d", elapsed / 60, elapsed % 60)));
        MapChrome.infoRow(g, font, q.info(), info, java.util.List.of(), -1, -1);

        if (renderer == null) {
            renderer = new SquadMapRenderer();
            renderer.squadChrome = true;
        }
        Rect m = q.map();
        renderer.init(m.x(), m.y(), m.w(), m.h());
        renderer.overlay = q.overlay();
        // не мельче «вся зона в панели»: дальше зум только оставлял тёмные поля; вписанная — по центру зоны
        double fit = ClientData.mapSizeBlocks > 0 && m.w() > 0 ? ClientData.mapSizeBlocks / (double) m.w() : 0;
        if (fit > 0 && ClientData.mapScale >= fit) {
            renderer.localScale = fit;
            renderer.centerOn(mc.player, ClientData.mapCenterX, ClientData.mapCenterZ);
        } else {
            renderer.localScale = ClientData.mapScale;
            renderer.centerOnPlayer();
        }
        renderer.render(g, -1, -1, pt);
    }
}
