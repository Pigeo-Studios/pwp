package com.pigeostudios.pwp.warfare.client;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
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
        engineHint(g, mc, v);
        fobHint(g, mc, v);
        int max = v.getMaxPassengers();
        if (max <= 1) return;
        int mine = v.getSeatIndex(mc.player);
        if (mine < 0) return;
        int taken = v.getPassengers().size();
        var font = PWPTheme.Fonts.display();
        var stack = vehicleStack();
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
            WHud.hintPlate(
                    g,
                    font,
                    stack,
                    WarfareIcon.PERSON,
                    Component.translatable("gui.pwpwarfare.hud.seat.hint", com.pwp.coreclient.ui.KeyNames.of(key), max),
                    WTheme.HUD_POSITIVE,
                    1F);
        }
    }

    /**
     * Плашки техники — в правой колонке HUD: справа снизу в машине свой HUD SBW (боекомплект, режим огня), наши плашки
     * его перекрывали и резались по ширине.
     */
    public static com.pwp.coreclient.ui.hud.HudZones.Stack vehicleStack() {
        return WHud.zones().right();
    }

    private static KeyMapping fcpEngine;

    /**
     * Водителю машины с заглушённым мотором FCP — как его запустить: клавиша FCP (удерживать) или пункт меню техники.
     * Раньше подсказки не было, и машину «не заводили» (плейтест 29.11).
     */
    private static void engineHint(GuiGraphics g, Minecraft mc, VehicleEntity v) {
        if (v.getFirstPassenger() != mc.player) return;
        if (com.pigeostudios.pwp.warfare.vehicles.FcpEngine.state(v)
                != com.pigeostudios.pwp.warfare.vehicles.FcpEngine.OFF) return;
        if (fcpEngine == null) fcpEngine = byName(mc, "key.fcp.engine_toggle");
        Component hold = fcpEngine != null ? com.pwp.coreclient.ui.KeyNames.of(fcpEngine) : Component.literal("?");
        WHud.hintPlate(
                g,
                PWPTheme.Fonts.display(),
                vehicleStack(),
                WarfareIcon.VEHICLE,
                Component.translatable(
                        "gui.pwpwarfare.hud.engine.hint",
                        com.pwp.coreclient.ui.KeyNames.of(ModKeyBindings.VEHICLE_MENU_KEY),
                        hold),
                WTheme.STATUS_WARN,
                1F);
    }

    /**
     * В грузовике логистики у своего ФОБа — как перекинуть запас: меню техники J (выгрузить стройку/патроны или
     * забрать с ФОБа). Раньше перекидку у ФОБа не находили (плейтест 29.11).
     */
    private static void fobHint(GuiGraphics g, Minecraft mc, VehicleEntity v) {
        if (ClientLogistics.showing(mc)) return; // плашки груза уже подсказывают, что делать у ФОБа
        WarfareWorldData.VehicleRecord rec = null;
        for (var r : ClientData.clientVehicles) {
            if (v.getUUID().equals(r.uuid)) {
                rec = r;
                break;
            }
        }
        if (rec == null || !rec.truck) return;
        String team = mc.player.getTeam() == null ? "" : mc.player.getTeam().getName();
        double r = com.pigeostudios.pwp.warfare.config.WarfareConfig.HUB_BUILD_RADIUS.get();
        // недостроенный ФОБ тоже: как в Squad, логистику выгружают у радио сразу (забрать — только с достроенного)
        boolean near = false;
        boolean built = false;
        for (var h : ClientData.clientHubs) {
            if (h.team.equalsIgnoreCase(team) && h.pos.distToCenterSqr(v.position()) <= r * r) {
                near = true;
                built |= h.constructed;
            }
        }
        if (!near) return;
        WHud.hintPlate(
                g,
                PWPTheme.Fonts.display(),
                vehicleStack(),
                WarfareIcon.CRATE,
                Component.translatable(
                        built ? "gui.pwpwarfare.hud.truck.fob_hint" : "gui.pwpwarfare.hud.truck.fob_hint_unbuilt",
                        com.pwp.coreclient.ui.KeyNames.of(ModKeyBindings.VEHICLE_MENU_KEY),
                        rec.cargoBuild,
                        rec.cargoAmmo),
                WTheme.HUD_POSITIVE,
                1F);
    }

    private static KeyMapping byName(Minecraft mc, String name) {
        for (KeyMapping k : mc.options.keyMappings) if (name.equals(k.getName())) return k;
        return null;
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
