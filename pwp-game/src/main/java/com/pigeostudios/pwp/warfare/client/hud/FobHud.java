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
        plate(e, WarfareIcon.AMMO, AMMO, hub.ammo, lowAmmo);
        boolean lowBuild = hub.materials < com.pigeostudios.pwp.warfare.build.Structure.WALL_1X1.cost;
        plate(e, WarfareIcon.HAMMER, BUILD, hub.materials, lowBuild);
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
