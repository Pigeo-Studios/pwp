package com.pigeostudios.pwp.drone.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public class FPVRenderHandler {

    /**
     * Помехи FPV — на картинку мира до HUD (как ванильный пост-эффект): в {@code Post} шейдер ложился поверх
     * всего HUD, в том числе HUD дрона SBW, и затирал его шумом.
     */
    /**
     * Мод «[SW] Drone HUD++» (superbwarfaredronehud) рисует и свой аналоговый шейдер, и OSD дрона. Наш шейдер —
     * старая копия его же; второй пост-проход за кадр ломал его HUD. С этим модом наш шейдер не включается.
     */
    private static Boolean droneHudMod;

    private static boolean droneHudModLoaded() {
        if (droneHudMod == null) droneHudMod = ModList.get().isLoaded("superbwarfaredronehud");
        return droneHudMod;
    }

    @SubscribeEvent
    public static void onGuiPre(RenderGuiEvent.Pre event) {
        if (!FPVState.isInFPV() || droneHudModLoaded()) {
            FPVShaderHandler.reset();
            return;
        }

        FPVShaderHandler.loadIfNeeded();

        Entity drone = FPVState.getLinkedDrone();
        float dist;

        if (drone != null && drone.isAlive()) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                dist = (float) mc.player.distanceTo(drone);
            } else {
                dist = 999f;
            }
        } else {
            dist = 999f;
        }

        FPVShaderHandler.renderWithDist(event.getPartialTick(), dist);
    }

    @SubscribeEvent
    public static void onOverlayPre(RenderGuiOverlayEvent.Pre event) {
        if (!FPVState.isInFPV()) return;

        VanillaGuiOverlay overlay =
                switch (event.getOverlay().id().getPath()) {
                    case "hotbar" -> VanillaGuiOverlay.HOTBAR;
                    case "crosshair" -> VanillaGuiOverlay.CROSSHAIR;
                    case "player_health" -> VanillaGuiOverlay.PLAYER_HEALTH;
                    case "armor_level" -> VanillaGuiOverlay.ARMOR_LEVEL;
                    case "food_level" -> VanillaGuiOverlay.FOOD_LEVEL;
                    case "air_level" -> VanillaGuiOverlay.AIR_LEVEL;
                    case "experience_bar" -> VanillaGuiOverlay.EXPERIENCE_BAR;
                    default -> null;
                };

        if (overlay != null) {
            event.setCanceled(true);
        }
    }
}
