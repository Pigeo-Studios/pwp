package com.pigeostudios.pwp.warfare.client.hud;

import com.pigeostudios.pwp.warfare.client.ClientDuel;
import com.pigeostudios.pwp.warfare.client.ModKeyBindings;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.lobby.LobbyHud;
import com.pwp.coreclient.ui.KeyNames;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Карточка приглашения на дуэль в лобби: боевой HUD ({@code HudV2Events}, где живёт {@link RequestCardHud}) в лобби
 * выключен, поэтому тут — та же карточка «как в Squad» ({@link RequestCardHud#draw}) слева в середине, пока живо
 * приглашение ({@link ClientDuel}). Отвечают общие PageUp/PageDown ({@code ClientRequests}).
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class DuelHud {
    private DuelHud() {}

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onHud(RenderGuiOverlayEvent.Post e) {
        if (e.getOverlay() != VanillaGuiOverlay.CHAT_PANEL.type()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || mc.options.hideGui || !LobbyHud.isOnLobby()) return;
        ClientDuel.Pending d = ClientDuel.pending();
        if (d == null) return;
        var z = WHud.zones();
        RequestCardHud.draw(
                e.getGuiGraphics(),
                PWPTheme.Fonts.display(),
                z,
                z.left(),
                RequestCardHud.duelTitle(d),
                RequestCardHud.duelSub(d),
                KeyNames.of(ModKeyBindings.ART_CONFIRM_KEY),
                KeyNames.of(ModKeyBindings.ART_DENY_KEY));
    }
}
