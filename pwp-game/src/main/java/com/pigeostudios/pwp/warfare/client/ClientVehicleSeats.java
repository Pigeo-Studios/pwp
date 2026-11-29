package com.pigeostudios.pwp.warfare.client;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pwp.coreclient.gui.theme.PWPTheme;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Места в технике, как в Squad (список мест у правого края): «Место N из M · занято K» и подсказка, как пересесть —
 * клавиша SBW «Сменить место» + номер места. Пересадку делает SBW; здесь только видно, куда и как.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientVehicleSeats {
    private ClientVehicleSeats() {}

    private static KeyMapping changeSeat;

    public static void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.player.getVehicle() instanceof VehicleEntity v)) return;
        int max = v.getMaxPassengers();
        if (max <= 1) return;
        int mine = v.getSeatIndex(mc.player);
        if (mine < 0) return;
        int taken = v.getPassengers().size();
        var font = PWPTheme.Fonts.display();
        var stack = WHud.zones().bottomRightStack();
        Component role = Component.translatable(
                mine == 0 ? "gui.pwpwarfare.hud.seat.driver" : "gui.pwpwarfare.hud.seat.passenger");
        WHud.stackPlate(
                g,
                font,
                stack,
                WarfareIcon.VEHICLE,
                Component.translatable("gui.pwpwarfare.hud.seat.label", mine + 1, max, role),
                Component.translatable("gui.pwpwarfare.hud.seat.taken", taken, max)
                        .getString(),
                taken >= max ? WTheme.HUD_DANGER : WTheme.HUD_VALUE,
                taken / (float) max,
                PWPTheme.Colors.ACCENT,
                1F);
        KeyMapping key = changeSeatKey(mc);
        if (key != null && taken < max) {
            WHud.stackPlate(
                    g,
                    font,
                    stack,
                    WarfareIcon.PERSON,
                    Component.translatable("gui.pwpwarfare.hud.seat.hint", com.pwp.coreclient.ui.KeyNames.of(key), max),
                    null,
                    WTheme.HUD_VALUE,
                    -1F,
                    WTheme.HUD_POSITIVE,
                    1F);
        }
    }

    /** Клавиша SBW «Сменить место (+Индекс)» — ищется по имени один раз (переназначаемая). */
    private static KeyMapping changeSeatKey(Minecraft mc) {
        if (changeSeat == null) {
            for (KeyMapping k : mc.options.keyMappings) {
                if ("key.superbwarfare.change_seat".equals(k.getName())) {
                    changeSeat = k;
                    break;
                }
            }
        }
        return changeSeat;
    }
}
