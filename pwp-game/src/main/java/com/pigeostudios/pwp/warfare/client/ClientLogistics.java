package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pwp.coreclient.gui.theme.PWPTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Груз логистики в HUD: пока сидишь в грузовике, сервер раз в секунду присылает его запас и где он стоит
 * ({@code LogisticsService.Cargo}). Плашка «Стройка N · Патроны N» с полосой заполнения и подсказка, что делать:
 * у ФОБа — «J — выгрузить» (у недостроенного — и «достройте радио лопатой»), на мейне — «J — выбрать загрузку», в поле — «к своему ФОБу».
 */
@OnlyIn(Dist.CLIENT)
public final class ClientLogistics {
    private ClientLogistics() {}

    public static final int WHERE_FIELD = 0;
    public static final int WHERE_FOB = 1;
    public static final int WHERE_MAIN = 2;
    /** У своего недостроенного ФОБа: выгрузить можно, радио ещё достраивать лопатой. */
    public static final int WHERE_FOB_UNBUILT = 3;

    private static int entityId = -1;
    private static int build, ammo, cap, where;
    private static boolean busy;
    private static long receivedAt;

    public static void onCargo(int id, int b, int a, int c, int w, boolean working) {
        entityId = id;
        build = b;
        ammo = a;
        cap = c;
        where = w;
        busy = working;
        receivedAt = System.currentTimeMillis();
    }

    /** Выход с сервера: груз прошлого грузовика не показывать (id сущностей на новом сервере переиспользуются). */
    public static void clear() {
        entityId = -1;
        build = 0;
        ammo = 0;
        cap = 0;
        where = WHERE_FIELD;
        busy = false;
        receivedAt = 0L;
    }

    /** Плашки груза сейчас на экране (свежие данные этого грузовика) — своя подсказка у ФОБа уже есть. */
    public static boolean showing(Minecraft mc) {
        if (mc.player == null || System.currentTimeMillis() - receivedAt > 3000) return false;
        var root = mc.player.getRootVehicle();
        return root != mc.player && root.getId() == entityId;
    }

    /** Нарисовать плашки груза, если сидим в этом грузовике и данные свежие. */
    public static void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || System.currentTimeMillis() - receivedAt > 3000) return;
        var root = mc.player.getRootVehicle();
        if (root == mc.player || root.getId() != entityId) return;
        var font = PWPTheme.Fonts.display();
        var stack = ClientVehicleSeats.vehicleStack();
        boolean empty = build + ammo <= 0;
        WHud.stackPlate(
                g,
                font,
                stack,
                WarfareIcon.CRATE,
                Component.translatable("gui.pwpwarfare.hud.cargo.label"),
                Component.translatable("gui.pwpwarfare.hud.cargo.value", build, ammo)
                        .getString(),
                empty ? WTheme.HUD_DANGER : WTheme.HUD_VALUE,
                cap > 0 ? (build + ammo) / (float) cap : -1F,
                empty ? WTheme.HUD_DANGER : PWPTheme.Colors.ACCENT,
                1F);
        String hint = busy
                ? "busy"
                : switch (where) {
                    case WHERE_FOB -> "fob";
                    case WHERE_FOB_UNBUILT -> "fob_unbuilt";
                    case WHERE_MAIN -> "main";
                    default -> empty ? "empty" : "field";
                };
        WHud.hintPlate(
                g,
                font,
                stack,
                busy ? WarfareIcon.CLOCK : WarfareIcon.VEHICLE,
                Component.translatable(
                        "gui.pwpwarfare.hud.cargo.hint." + hint,
                        com.pwp.coreclient.ui.KeyNames.of(ModKeyBindings.VEHICLE_MENU_KEY)),
                (where == WHERE_FIELD || where == WHERE_FOB_UNBUILT) && !busy
                        ? PWPTheme.Colors.ACCENT
                        : WTheme.HUD_POSITIVE,
                1F);
    }
}
