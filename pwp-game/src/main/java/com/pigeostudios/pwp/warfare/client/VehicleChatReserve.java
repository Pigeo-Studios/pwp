package com.pigeostudios.pwp.warfare.client;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pwp.coreclient.ui.hud.Hud;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * Чат над списком мест техники SBW (живая игра 02.12: строка чата «… теперь сидит на …» ложилась на места [2]–[4] слева
 * внизу). Список мест и полосы скорости рисует сам SBW, мы его не двигаем — поднимаем низ чата ({@link Hud#setChatReserve},
 * {@code HudZones.chatBottom(requested, reserve)}).
 *
 * <p>Высота блока SBW — оценка по кадру 32_vehicle_hud_driver_seat (GUI 3, окно 2401×1350): строка места ≈ 8 GUI-px,
 * под местами две полосы (скорость, мотор/клавиша); берём строку шрифта (9) с запасом. Проверка — пересъёмка того же
 * кадра: низ чата выше строки «[1]».
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class VehicleChatReserve {
    private VehicleChatReserve() {}

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent e) {
        Hud.setChatReserve(VehicleChatReserve::reserve);
    }

    /** GUI-пикселей от низа экрана под блок мест SBW, если игрок в технике; иначе 0. */
    static int reserve() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.player.getVehicle() instanceof VehicleEntity v)) return 0;
        int seats = Math.max(1, Math.min(WTheme.SBW_SEATS_MAX_ROWS, v.getMaxPassengers()));
        return (seats + WTheme.SBW_SEATS_EXTRA_ROWS) * WTheme.SBW_SEATS_ROW_H + WTheme.SBW_SEATS_PAD;
    }
}
