package ru.lavafrai.uncomplicatedfpv.client;

import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.client.overlay.DroneHudVisibility;
import ru.lavafrai.uncomplicatedfpv.client.overlay.FeedLossEffect;
import ru.lavafrai.uncomplicatedfpv.client.overlay.RebSignalVisualization;
import ru.lavafrai.uncomplicatedfpv.client.sound.AddonDroneExteriorSoundHandler;
import ru.lavafrai.uncomplicatedfpv.client.sound.ShahedSoundHandler;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;

/** Все подписки клиента в одном месте; класс грузится только на клиенте (через {@code DistExecutor}). */
public final class ClientBootstrap {
    private ClientBootstrap() {}

    public static void init(@NotNull IEventBus modBus) {
        // Рендеры, оверлеи, шейдеры — ClientSetup (@EventBusSubscriber, подписывает Forge; второй раз = краш
        // «Overlay already registered»)
        MinecraftForge.EVENT_BUS.addListener(DroneHudVisibility::onKeyInput);
        MinecraftForge.EVENT_BUS.addListener(DroneHudVisibility::onRenderGuiOverlayPre);
        MinecraftForge.EVENT_BUS.addListener(DroneHudVisibility::onRenderHand);
        MinecraftForge.EVENT_BUS.addListener(DroneHudVisibility::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(RebSignalVisualization.INSTANCE::registerCommands);
        MinecraftForge.EVENT_BUS.addListener(RebSignalVisualization.INSTANCE::onRenderLevelStage);
        // последним: вход, отменённый чужим слушателем, в список не попадает
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, ClientDroneIndex::onJoin);
        MinecraftForge.EVENT_BUS.addListener(ClientDroneIndex::onLeave);
        MinecraftForge.EVENT_BUS.addListener(ClientDroneIndex::onLoggingOut);
        MinecraftForge.EVENT_BUS.addListener(AddonDroneExteriorSoundHandler::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(ShahedSoundHandler::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(DroneEffects::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(FeedLossEffect::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(MonitorViewHandler::onOverlayPre);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, MonitorViewHandler::onGuiPreRestore);
        MinecraftForge.EVENT_BUS.addListener(
                EventPriority.HIGHEST,
                true,
                InputEvent.MouseButton.Pre.class,
                DroneInputHandler.INSTANCE::onMouseButtonPressed);
        // Не здесь: при сборке мода класс дрона ещё не грузить — статика SBW DroneEntity берёт объекты реестров
        // SBW (сериализаторы данных), которых до регистрации нет (краш 30.11.2026). В client setup реестры готовы.
        modBus.addListener((FMLClientSetupEvent event) -> event.enqueueWork(AddonDroneEntity::initClientAudio));
    }
}
