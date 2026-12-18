package ru.lavafrai.uncomplicatedfpv.client.overlay;

import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.event.InputEvent.Key;
import net.minecraftforge.client.event.RenderGuiOverlayEvent.Pre;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.event.TickEvent.ClientTickEvent;
import net.minecraftforge.event.TickEvent.Phase;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.UncomplicatedFpv;

public final class DroneHudVisibility {
    @NotNull
    public static final DroneHudVisibility INSTANCE = new DroneHudVisibility();

    @NotNull
    private static final ResourceLocation DRONE_HUD = UncomplicatedFpv.Companion.id("uncomplicatedfpv_drone_hud");

    @NotNull
    private static final ResourceLocation MAVIC_HUD = UncomplicatedFpv.Companion.id("uncomplicatedfpv_mavic_hud");

    @NotNull
    private static final ResourceLocation FEED_LOSS = UncomplicatedFpv.Companion.id("uncomplicatedfpv_feed_loss");

    private static long lastHideGuiToggleTick = Long.MIN_VALUE;
    private static boolean f1HandledUntilRelease;
    private static boolean droneHudOnly;

    private DroneHudVisibility() {}

    public static final boolean getDroneHudOnly() {
        return droneHudOnly;
    }

    public static final void afterHideGuiToggled(@NotNull Minecraft mc, @NotNull String _source) {
        long toggleTick = mc.level != null ? mc.level.getGameTime() : Long.MIN_VALUE;
        if (toggleTick != lastHideGuiToggleTick) {
            lastHideGuiToggleTick = toggleTick;
            DroneOverlayContext context = DroneOverlayContext.Companion.current(mc);
            if (context == null) {
                droneHudOnly = false;
            } else if (droneHudOnly) {
                droneHudOnly = false;
                mc.options.hideGui = false;
            } else {
                if (mc.options.hideGui) {
                    droneHudOnly = true;
                    mc.options.hideGui = false;
                }
            }
        }
    }

    public static final boolean isControllingAddonDrone(@NotNull Minecraft mc) {
        return DroneOverlayContext.Companion.current(mc) != null;
    }

    public static final void onKeyInput(@NotNull Key event) {
        if (event.getKey() == 290) {
            if (event.getAction() == 0) {
                f1HandledUntilRelease = false;
            } else if (event.getAction() == 1 && !f1HandledUntilRelease) {
                f1HandledUntilRelease = true;
                Minecraft var10000 = Minecraft.getInstance();
                afterHideGuiToggled(var10000, "InputEvent.Key");
            }
        }
    }

    public static final void onRenderGuiOverlayPre(@NotNull Pre event) {
        ResourceLocation overlayId = event.getOverlay().id();
        boolean controllingDrone = isControllingAddonDrone(Minecraft.getInstance());
        if (controllingDrone) {
            DroneHudVisibility var10000 = INSTANCE;
            if (!var10000.isAddonDroneOverlay(overlayId)) {
                event.setCanceled(true);
                return;
            }
        }

        if (droneHudOnly) {
            DroneHudVisibility var3 = INSTANCE;
            if (!var3.isAddonDroneOverlay(overlayId)) {
                event.setCanceled(true);
            }
        }
    }

    public static final void onRenderHand(@NotNull RenderHandEvent event) {
        if (droneHudOnly && isControllingAddonDrone(Minecraft.getInstance())) {
            event.setCanceled(true);
        }
    }

    public static final void onClientTick(@NotNull ClientTickEvent event) {
        if (event.phase == Phase.END) {
            Minecraft mc = Minecraft.getInstance();
            boolean controllingDrone = isControllingAddonDrone(mc);
            if (!droneHudOnly && controllingDrone && mc.options.hideGui) {
                droneHudOnly = true;
                mc.options.hideGui = false;
            } else if (droneHudOnly) {
                if (controllingDrone) {
                    mc.options.hideGui = false;
                } else {
                    droneHudOnly = false;
                    mc.options.hideGui = true;
                }
            }
        }
    }

    private final boolean isAddonDroneOverlay(ResourceLocation id) {
        return Objects.equals(id, DRONE_HUD) || Objects.equals(id, MAVIC_HUD) || Objects.equals(id, FEED_LOSS);
    }
}
