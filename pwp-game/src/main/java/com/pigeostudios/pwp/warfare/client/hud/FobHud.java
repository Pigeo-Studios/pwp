package com.pigeostudios.pwp.warfare.client.hud;

import com.pigeostudios.pwp.warfare.client.gui.BuildRadialScreen;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pwp.coreclient.gui.theme.PWPTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.common.MinecraftForge;

/**
 * Плашки ФОБа в стеке низ-лево (как в Squad): пока игрок в радиусе стройки своего ФОБа — «Стройка N» (молоток;
 * красная — меньше цены самой дешёвой стены) и «Патроны N» (красная — меньше цены пополнения стрелка). Данные — те
 * же {@code clientHubs}, что у радиалки стройки ({@link BuildRadialScreen#nearFob}).
 */
@OnlyIn(Dist.CLIENT)
public final class FobHud {
    private static final Component BUILD = Component.translatable("gui.pwpwarfare.hud.fob_build");
    private static final Component AMMO = Component.translatable("gui.pwpwarfare.hud.fob_ammo");

    private FobHud() {}

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(FobHud::onHud);
    }

    private static void onHud(RenderGuiOverlayEvent.Post e) {
        if (!e.getOverlay().id().equals(VanillaGuiOverlay.CHAT_PANEL.id())) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator() || !WHud.hudVisible()) return;
        if (com.pwp.coreclient.lobby.LobbyHud.isOnLobby()) return;
        var hub = BuildRadialScreen.nearFob();
        if (hub == null) return;
        boolean lowAmmo = hub.ammo < com.pigeostudios.pwp.warfare.build.FobSupply.roleCost("Rifleman");
        boolean lowBuild = hub.materials < com.pigeostudios.pwp.warfare.build.Structure.WALL_1X1.cost;
        if (com.pwp.coreclient.ui.hud.HudV2.on()) {
            // HUD «как Squad» (этап 1.2): две фишки верх-лево (первыми в левом стеке), без плашек и подписей
            chips(
                    e.getGuiGraphics(),
                    PWPTheme.Fonts.display(),
                    WHud.zones(),
                    hub.ammo,
                    lowAmmo,
                    hub.materials,
                    lowBuild);
            return;
        }
        plate(e, WarfareIcon.AMMO, AMMO, hub.ammo, lowAmmo);
        plate(e, WarfareIcon.HAMMER, BUILD, hub.materials, lowBuild);
    }

    /** Самое широкое число фишки — место резервируется под него, соседи не прыгают при росте запаса. */
    private static final String CHIP_WIDEST = "99999";

    private static final int CHIP_H = 12;
    private static final int CHIP_PAD = 3;
    private static final int CHIP_ICON = 8;
    private static final int CHIP_GAP = 4;
    /** Красная фишка — патроны, жёлтая — стройка (Squad A_0450_fob_widget_zoom). */
    private static final int CHIP_AMMO = 0xFFC8473A;

    private static final int CHIP_BUILD = PWPTheme.Colors.ACCENT;

    /**
     * Фишки ФОБа «как в Squad»: [значок патронов] N  [значок стройки] M на подложке списка, в левом стеке зон (верх-лево,
     * не налезает на голосования и голос). Мало запаса — число красным. Возвращает ширину в GUI (0 — не влезло).
     */
    public static int chips(
            net.minecraft.client.gui.GuiGraphics g,
            net.minecraft.client.gui.Font font,
            com.pwp.coreclient.ui.hud.HudZones z,
            int ammo,
            boolean lowAmmo,
            int build,
            boolean lowBuild) {
        int numW = font.width(CHIP_WIDEST);
        int chipW = CHIP_PAD + CHIP_ICON + 2 + numW + CHIP_PAD;
        int w = 2 * chipW + CHIP_GAP;
        var st = z.left();
        float s = z.scale();
        if (Math.round(w * s) > st.area().w()) return 0;
        int y = st.next(z.u(CHIP_H));
        if (y == com.pwp.coreclient.ui.hud.HudZones.Stack.NONE) return 0;
        com.pwp.coreclient.ui.hud.HudDraw.begin(g, st.area().x(), y, s);
        chip(g, font, 0, chipW, WarfareIcon.AMMO, CHIP_AMMO, ammo, lowAmmo);
        chip(g, font, chipW + CHIP_GAP, chipW, WarfareIcon.HAMMER, CHIP_BUILD, build, lowBuild);
        com.pwp.coreclient.ui.hud.HudDraw.end(g);
        return Math.round(w * s);
    }

    private static void chip(
            net.minecraft.client.gui.GuiGraphics g,
            net.minecraft.client.gui.Font font,
            int x,
            int w,
            WarfareIcon icon,
            int color,
            int value,
            boolean low) {
        if (com.pwp.coreclient.ui.UIAudit.ON)
            com.pwp.coreclient.ui.UIAudit.box(
                    g, com.pwp.coreclient.ui.layout.LayoutAudit.Kind.CONTAINER, x, 0, w, CHIP_H);
        g.fill(x, 0, x + w, CHIP_H, com.pwp.coreclient.ui.hud.HudTheme.LIST_BG);
        g.fill(x, 0, x + 2, CHIP_H, color);
        WHud.icon(g, icon, x + CHIP_PAD, (CHIP_H - CHIP_ICON) / 2, CHIP_ICON, color);
        String v = String.valueOf(Math.max(0, value));
        WHud.text(
                g,
                font,
                v,
                x + CHIP_PAD + CHIP_ICON + 2,
                (CHIP_H - font.lineHeight) / 2 + 1,
                low ? WTheme.HUD_DANGER : PWPTheme.Text.BODY,
                true);
    }

    private static void plate(RenderGuiOverlayEvent.Post e, WarfareIcon icon, Component label, int value, boolean low) {
        WHud.stackPlate(
                e.getGuiGraphics(),
                PWPTheme.Fonts.display(),
                WHud.zones().bottomLeftStack(),
                icon,
                label,
                String.valueOf(value),
                low ? WTheme.HUD_DANGER : WTheme.HUD_VALUE,
                -1F,
                low ? WTheme.HUD_DANGER : PWPTheme.Colors.ACCENT,
                1F);
    }
}
