package ru.lavafrai.uncomplicatedfpv.client;

import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider.Context;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent.RegisterRenderers;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.client.overlay.DroneDigitalNoiseRenderer;
import ru.lavafrai.uncomplicatedfpv.client.overlay.DroneHudOverlay;
import ru.lavafrai.uncomplicatedfpv.client.overlay.FeedLossEffect;
import ru.lavafrai.uncomplicatedfpv.client.overlay.MavicHudOverlay;
import ru.lavafrai.uncomplicatedfpv.client.renderer.AddonDroneRenderer;
import ru.lavafrai.uncomplicatedfpv.client.renderer.DroneRelayRenderer;
import ru.lavafrai.uncomplicatedfpv.client.renderer.RebMiniRenderer;
import ru.lavafrai.uncomplicatedfpv.client.renderer.RebRenderer;
import ru.lavafrai.uncomplicatedfpv.client.renderer.Shahed136Renderer;
import ru.lavafrai.uncomplicatedfpv.registry.ModEntityTypes;

@EventBusSubscriber(
        value = {Dist.CLIENT},
        modid = "uncomplicatedfpv",
        bus = Bus.MOD)
public final class ClientSetup {
    @NotNull
    public static final ClientSetup INSTANCE = new ClientSetup();

    private ClientSetup() {}

    @SubscribeEvent
    public static final void registerRenderers(@NotNull RegisterRenderers event) {
        event.registerEntityRenderer(
                ModEntityTypes.MAVIC_DRONE_WITH_DROP.get(), ClientSetup::registerRenderers$lambda$0);
        event.registerEntityRenderer(ModEntityTypes.MAVIC_DRONE_NO_DROP.get(), ClientSetup::registerRenderers$lambda$1);
        event.registerEntityRenderer(ModEntityTypes.FPV_DRONE.get(), ClientSetup::registerRenderers$lambda$2);
        event.registerEntityRenderer(ModEntityTypes.REB.get(), RebRenderer::new);
        event.registerEntityRenderer(ModEntityTypes.REB_MINI.get(), RebMiniRenderer::new);
        event.registerEntityRenderer(ModEntityTypes.SHAHED136.get(), Shahed136Renderer::new);
        event.registerEntityRenderer(ModEntityTypes.DRONE_RELAY.get(), DroneRelayRenderer::new);
    }

    @SubscribeEvent
    public static final void registerGuiOverlays(@NotNull RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("uncomplicatedfpv_drone_hud", new DroneHudOverlay());
        event.registerAboveAll("uncomplicatedfpv_mavic_hud", new MavicHudOverlay());
        // после OSD: обрыв картинки рисуется поверх всего (PWP)
        event.registerAboveAll("uncomplicatedfpv_feed_loss", FeedLossEffect.INSTANCE);
    }

    @SubscribeEvent
    public static final void registerShaders(@NotNull RegisterShadersEvent event) {
        DroneDigitalNoiseRenderer.INSTANCE.registerShader(event);
    }

    private static final EntityRenderer registerRenderers$lambda$0(Context it) {
        return new AddonDroneRenderer<>(it);
    }

    private static final EntityRenderer registerRenderers$lambda$1(Context it) {
        return new AddonDroneRenderer<>(it);
    }

    private static final EntityRenderer registerRenderers$lambda$2(Context it) {
        return new AddonDroneRenderer<>(it);
    }
}
