package ru.lavafrai.uncomplicatedfpv.client;

import com.atsuishio.superbwarfare.init.ModItems;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.NotNull;
import org.lwjgl.opengl.GL11;

/**
 * Взгляд через монитор SBW на любой дрон (свой или SBW). Перенесено из PWP ({@code pwp.drone.client}):
 * <ul>
 *   <li>ванильный HUD (хотбар, прицел, здоровье, броня, голод, воздух, опыт) скрыт — на мониторе он ни к чему
 *       (для дронов этого мода HUD и так режет {@code DroneHudVisibility});</li>
 *   <li>мод «[SW] Drone HUD++» гонит свой пост-шейдер в {@code RenderGuiEvent.Pre} и не чистит после него глубину
 *       и смешивание — OSD этого мода (GUI-оверлей поверх) отсекался тестом глубины целиком. После всех обработчиков
 *       возвращаем состояние GUI, как ванилла после пост-эффекта.</li>
 * </ul>
 * Проверка «смотрит в монитор» — по NBT предмета в руке, без поиска сущностей (PWP раньше перебирал все сущности
 * мира каждый кадр).
 */
@OnlyIn(Dist.CLIENT)
public final class MonitorViewHandler {
    private static Boolean droneHudMod;

    private MonitorViewHandler() {}

    /** Игрок смотрит через монитор SBW (монитор в руке, привязан, включён). */
    public static boolean isViewingMonitor() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        ItemStack stack = mc.player.getMainHandItem();
        if (!stack.is(ModItems.MONITOR.get())) return false;
        CompoundTag tag = stack.getTag();
        return tag != null && tag.getBoolean("Using") && tag.getBoolean("Linked");
    }

    private static boolean droneHudModLoaded() {
        if (droneHudMod == null) droneHudMod = ModList.get().isLoaded("superbwarfaredronehud");
        return droneHudMod;
    }

    /** Подписан с самым низким приоритетом: после пост-шейдера Drone HUD++. */
    public static void onGuiPreRestore(@NotNull RenderGuiEvent.Pre event) {
        if (!droneHudModLoaded() || !isViewingMonitor()) return;
        event.getGuiGraphics().flush();
        Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }

    public static void onOverlayPre(@NotNull RenderGuiOverlayEvent.Pre event) {
        String path = event.getOverlay().id().getPath();
        switch (path) {
            case "hotbar", "crosshair", "player_health", "armor_level", "food_level", "air_level", "experience_bar" -> {
                if (event.getOverlay().id().getNamespace().equals("minecraft") && isViewingMonitor())
                    event.setCanceled(true);
            }
            default -> {}
        }
    }
}
