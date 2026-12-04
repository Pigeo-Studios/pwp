package com.pwp.coreclient.ui.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.pwp.coreclient.settings.CoreUiSettings;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.opengl.GL11;

/**
 * Общая точка HUD матча для всех модов (этап 2): зоны текущего экрана с масштабом из настройки
 * {@link CoreUiSettings#HUD_SCALE} и сброс стеков/контекстного яруса раз в кадр.
 *
 * <p>Порядок кадра (Forge EVENT_BUS):
 *
 * <ol>
 *   <li>{@code RenderGuiEvent.Pre} HIGHEST — здесь {@link HudZones#beginFrame()};
 *   <li>{@code RenderGuiEvent.Pre} NORMAL — элементы контекстного яруса делают {@code offer}, баннер кровотечения
 *       pwp-medicine занимает верх левого стека (раньше всех боковых панелей);
 *   <li>{@code RenderGuiOverlayEvent.Post(CHAT_PANEL)}: HIGHEST — сброс глубины (HUD поверх чата), HIGH — HP/броня pwp-limits (низ стека
 *       низ-лево), NORMAL — warfare (БК, припасы, старые look-at резервируют ярус, стройка), LOW —
 *       канал дрона;
 *   <li>{@code RenderGuiEvent.Post} — пациент (pwp-medicine).
 * </ol>
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(
        modid = com.pwp.api.PwpCoreMod.MODID,
        value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Hud {
    private Hud() {}

    private static final HudZones.Cache ZONES = new HudZones.Cache();

    /** Зоны HUD текущего окна (пересчёт только при смене размера/guiScale/масштаба HUD). */
    public static HudZones zones() {
        Minecraft mc = Minecraft.getInstance();
        return zones(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
    }

    /** Зоны для заданного GUI-размера (превью HUD в тест-стенде). */
    public static HudZones zones(int guiW, int guiH) {
        return ZONES.get(guiW, guiH, CoreUiSettings.HUD_SCALE.get(), HudV2.on());
    }

    /** Множитель альфы подложек HUD-плашек (настройка «Фон HUD-плашек»). */
    public static float plateOpacity() {
        return CoreUiSettings.HUD_PLATE_OPACITY.get();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderGuiPre(RenderGuiEvent.Pre event) {
        zones().beginFrame();
    }

    /**
     * Ванильный чат рисует строки на z+50 с тестом глубины, а HUD PWP — после него на z=0: там, где фон
     * чата, плашки (подсказки над хотбаром, лента, HP) «обрезались». Раньше всех обработчиков
     * {@code Post(CHAT_PANEL)} сбрасываем глубину — HUD PWP ложится поверх чата.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onChatPost(RenderGuiOverlayEvent.Post event) {
        if (event.getOverlay() != VanillaGuiOverlay.CHAT_PANEL.type()) return;
        event.getGuiGraphics().flush();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    /**
     * Сколько GUI-пикселей от низа экрана занимает чужой блок низ-лево (места в технике у HUD SBW) — задаёт warfare
     * ({@code VehicleChatReserve}); 0 — ничего.
     */
    private static java.util.function.IntSupplier chatReserve = () -> 0;

    public static void setChatReserve(java.util.function.IntSupplier reserve) {
        chatReserve = reserve == null ? () -> 0 : reserve;
    }

    /**
     * Низ чата — над стеком HP/БК ({@link HudZones#chatBottom}), чтобы плашки не закрывали строку, и над чужим блоком
     * низ-лево (места в технике), если он есть.
     */
    @SubscribeEvent
    public static void onChatPosition(CustomizeGuiOverlayEvent.Chat event) {
        event.setPosY(zones().chatBottom(event.getPosY(), chatReserve.getAsInt()));
    }
}
