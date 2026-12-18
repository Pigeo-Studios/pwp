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
    // клавиши мода ищутся по имени один раз, и «нет такой» (мод не стоит) — тоже запоминается
    private static boolean changeSeatLooked;

    public static void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.player.getVehicle() instanceof VehicleEntity v)) {
            SEAT_FADE.update(Integer.MIN_VALUE, 0, 0, 0L);
            return;
        }
        if (com.pwp.coreclient.ui.hud.HudV2.on()) {
            renderV2(g, mc, v);
            return;
        }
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

    // ================================================================ HUD «как Squad» (этап 1.5, флаг HudV2)

    private static final String V2 = "gui.pwpwarfare.hudv2.";
    /** Список мест «по событию» (гаснет через 5 с), блок клавиш — всё время в машине. */
    private static final com.pwp.coreclient.ui.hud.SeatListFade SEAT_FADE =
            new com.pwp.coreclient.ui.hud.SeatListFade();
    /** Свой список мест справа (дубль списка SBW слева внизу); по умолчанию выключен ({@code -Dpwp.hud.v2.seats=true}). */
    private static final boolean SEAT_LIST = Boolean.getBoolean("pwp.hud.v2.seats");
    /** Мест в списке не больше (дальше — «ещё мест: N»). */
    private static final int SEAT_ROWS_MAX = 8;

    /**
     * Справа сверху (правый стек зон) блок клавиш техники «[клавиша] действие» — пересесть, меню техники, мотор FCP, — а
     * под ним список мест «[N] Водитель · ник» по событию (сел, пересел, кто-то сел или вышел), как у Squad
     * ({@code D_0358_driver_hud.jpg}, SQUAD_UI §13, §21). Подсказка у ФОБа для грузовика остаётся прежней плашкой.
     */
    private static void renderV2(GuiGraphics g, Minecraft mc, VehicleEntity v) {
        var font = PWPTheme.Fonts.display();
        var z = WHud.zones();
        var stack = vehicleStack();
        int max = v.getMaxPassengers();
        int mine = v.getSeatIndex(mc.player);
        int taken = v.getPassengers().size();
        long now = System.currentTimeMillis();
        SEAT_FADE.update(v.getId(), mine, taken, now);

        // блок клавиш
        java.util.List<com.pwp.coreclient.ui.hud.HudPrompt.Row> keys = new java.util.ArrayList<>(3);
        KeyMapping change = changeSeatKey(mc);
        if (change != null && max > 1 && taken < max)
            keys.add(com.pwp.coreclient.ui.hud.HudPrompt.Row.of(
                    com.pwp.coreclient.ui.KeyNames.of(change), Component.translatable(V2 + "vkey.seat")));
        keys.add(com.pwp.coreclient.ui.hud.HudPrompt.Row.of(
                com.pwp.coreclient.ui.KeyNames.of(ModKeyBindings.VEHICLE_MENU_KEY),
                Component.translatable(V2 + "vkey.menu")));
        if (v.getFirstPassenger() == mc.player
                && com.pigeostudios.pwp.warfare.vehicles.FcpEngine.state(v)
                        == com.pigeostudios.pwp.warfare.vehicles.FcpEngine.OFF) {
            KeyMapping engine = fcpEngineKey(mc);
            if (engine != null)
                keys.add(com.pwp.coreclient.ui.hud.HudPrompt.Row.of(
                        com.pwp.coreclient.ui.KeyNames.of(engine), Component.translatable(V2 + "vkey.engine")));
        }
        promptBlock(g, font, z, stack, keys, 1F);

        // места по событию — только по флагу: SBW сам рисует список мест слева внизу, второй список справа дублировал
        // его (проба 03.12); отключить список SBW без миксина нельзя, поэтому отключён свой
        float a = SEAT_FADE.alpha(now);
        if (SEAT_LIST && max > 1 && mine >= 0 && a > 0F) {
            String[] who = new String[max];
            for (var p : v.getPassengers()) {
                int i = v.getSeatIndex(p);
                if (i >= 0 && i < max) who[i] = p.getScoreboardName();
            }
            int shown = Math.min(max, SEAT_ROWS_MAX);
            java.util.List<com.pwp.coreclient.ui.hud.HudPrompt.Row> seats = new java.util.ArrayList<>(shown + 1);
            for (int i = 0; i < shown; i++) {
                Component seat = i == 0
                        ? Component.translatable(V2 + "seat.driver")
                        : Component.translatable(V2 + "seat.n", i + 1);
                Component name = who[i] == null ? Component.translatable(V2 + "seat.empty") : Component.literal(who[i]);
                // своё место — подсвечено, чужие занятые — серые (недоступны для пересадки)
                seats.add(new com.pwp.coreclient.ui.hud.HudPrompt.Row(
                        Component.literal(Integer.toString(i + 1)),
                        Component.translatable(V2 + "seat.row", seat, name),
                        who[i] == null || i == mine));
            }
            if (max > shown)
                seats.add(new com.pwp.coreclient.ui.hud.HudPrompt.Row(
                        Component.literal("…"), Component.translatable(V2 + "seat.more", max - shown), false));
            promptBlock(g, font, z, stack, seats, a);
        }
        fobHint(g, mc, v);
    }

    /**
     * Блок «[клавиша] действие» общим компонентом подсказки ({@link com.pwp.coreclient.ui.hud.HudPrompt#action}) в стеке,
     * прижатый к правому краю колонки; длинные строки — по ширине колонки (ник в списке мест режется многоточием только
     * как необязательный текст).
     */
    public static void promptBlock(
            GuiGraphics g,
            net.minecraft.client.gui.Font font,
            com.pwp.coreclient.ui.hud.HudZones z,
            com.pwp.coreclient.ui.hud.HudZones.Stack stack,
            java.util.List<com.pwp.coreclient.ui.hud.HudPrompt.Row> rows,
            float a) {
        if (rows.isEmpty()) return;
        float s = z.scale();
        // глагол клавиши — смысловой текст, без «…» (проба 03.12: «Пересесть (+ци…»): блок может выйти из колонки
        // влево, но не дальше зоны прицела
        int colW = (int) Math.floor(stack.area().w() / s);
        int gapU = z.u(com.pwp.coreclient.ui.hud.HudZones.GAP);
        int minX = z.crosshair().right() + gapU;
        // колонка начинается рядом с полосой компаса — не заходить и на неё
        if (stack.area().y() < z.topBand().bottom())
            minX = Math.max(minX, z.topBand().right() + gapU);
        int roomLeft = stack.area().right() - minX;
        int maxW = Math.max(colW, (int) Math.floor(roomLeft / s));
        int w = Math.min(maxW, com.pwp.coreclient.ui.hud.HudPrompt.actionWidth(font, null, rows));
        int rowH = com.pwp.coreclient.ui.hud.HudTheme.PROMPT_KEY + com.pwp.coreclient.ui.hud.HudTheme.PROMPT_ROW_GAP;
        // строк больше, чем места в колонке, — сколько влезет (у последней строки нет нижнего зазора)
        int space = (int) Math.floor(stack.remaining() / s) + com.pwp.coreclient.ui.hud.HudTheme.PROMPT_ROW_GAP;
        int fit = Math.min(rows.size(), Math.max(0, space / rowH));
        if (fit <= 0) return;
        java.util.List<com.pwp.coreclient.ui.hud.HudPrompt.Row> vis = fit < rows.size() ? rows.subList(0, fit) : rows;
        int h = com.pwp.coreclient.ui.hud.HudPrompt.actionHeight(font, null, vis.size(), -1F);
        int y = stack.next(z.u(h));
        if (y == com.pwp.coreclient.ui.hud.HudZones.Stack.NONE) return;
        // ники длиннее колонки — многоточием (необязательный текст, свод §24); клавиши и глаголы — целиком
        java.util.List<com.pwp.coreclient.ui.hud.HudPrompt.Row> drawn = new java.util.ArrayList<>(vis.size());
        for (var r : vis) {
            int room = w
                    - (com.pwp.coreclient.ui.hud.HudTheme.PROMPT_BAR_W
                            + 2 * com.pwp.coreclient.ui.hud.HudTheme.PROMPT_GAP
                            + com.pwp.coreclient.ui.hud.HudPrompt.keyWidth(font, r.key()));
            Component verb = font.width(r.verb()) > room
                    ? com.pwp.coreclient.ui.UIDraw.ellipsize(font, r.verb(), Math.max(0, room))
                    : r.verb();
            drawn.add(new com.pwp.coreclient.ui.hud.HudPrompt.Row(r.key(), verb, r.enabled()));
        }
        int x = Math.round(stack.area().right() - w * s);
        if (com.pwp.coreclient.ui.UIAudit.ON)
            com.pwp.coreclient.ui.UIAudit.box(
                    g, com.pwp.coreclient.ui.layout.LayoutAudit.Kind.CONTAINER, x, y, Math.round(w * s), z.u(h));
        com.pwp.coreclient.ui.hud.HudDraw.begin(g, x, y, s);
        com.pwp.coreclient.ui.hud.HudPrompt.action(g, font, 0, 0, null, drawn, -1F, a);
        com.pwp.coreclient.ui.hud.HudDraw.end(g);
    }

    /**
     * Плашки техники — в правой колонке HUD: справа снизу в машине свой HUD SBW (боекомплект, режим огня), наши плашки
     * его перекрывали и резались по ширине.
     */
    public static com.pwp.coreclient.ui.hud.HudZones.Stack vehicleStack() {
        return WHud.zones().right();
    }

    private static KeyMapping fcpEngine;
    private static boolean fcpEngineLooked;

    /** Клавиша FCP «Мотор» — ищется по имени один раз (FCP необязателен: null — мода нет). */
    private static KeyMapping fcpEngineKey(Minecraft mc) {
        if (!fcpEngineLooked) {
            fcpEngine = byName(mc, "key.fcp.engine_toggle");
            fcpEngineLooked = true;
        }
        return fcpEngine;
    }

    /**
     * Водителю машины с заглушённым мотором FCP — как его запустить: клавиша FCP (удерживать) или пункт меню техники.
     * Раньше подсказки не было, и машину «не заводили» (плейтест 29.11).
     */
    private static void engineHint(GuiGraphics g, Minecraft mc, VehicleEntity v) {
        if (v.getFirstPassenger() != mc.player) return;
        if (com.pigeostudios.pwp.warfare.vehicles.FcpEngine.state(v)
                != com.pigeostudios.pwp.warfare.vehicles.FcpEngine.OFF) return;
        KeyMapping engine = fcpEngineKey(mc);
        Component hold = engine != null ? com.pwp.coreclient.ui.KeyNames.of(engine) : Component.literal("?");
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
        String team = mc.player.getTeam() == null ? "" : mc.player.getTeam().getName();
        int tick = ClientData.clientTickCounter;
        if (!v.getUUID().equals(fobVehicle)
                || ClientData.clientVehicles != fobVehicles
                || ClientData.clientHubs != fobHubs
                || !team.equals(fobTeam)
                || tick - fobCheckedAt >= FOB_RECHECK_TICKS
                || tick < fobCheckedAt) {
            fobVehicle = v.getUUID();
            fobVehicles = ClientData.clientVehicles;
            fobHubs = ClientData.clientHubs;
            fobTeam = team;
            fobCheckedAt = tick;
            fobRec = null;
            fobNear = false;
            fobBuilt = false;
            for (var r : ClientData.clientVehicles) {
                if (v.getUUID().equals(r.uuid)) {
                    fobRec = r;
                    break;
                }
            }
            if (fobRec != null && fobRec.truck) {
                double r = com.pigeostudios.pwp.warfare.config.WarfareConfig.HUB_BUILD_RADIUS.get();
                // недостроенный ФОБ тоже: как в Squad, логистику выгружают у радио сразу (забрать — только с
                // достроенного)
                for (var h : ClientData.clientHubs) {
                    if (h.team.equalsIgnoreCase(team) && h.pos.distToCenterSqr(v.position()) <= r * r) {
                        fobNear = true;
                        fobBuilt |= h.constructed;
                    }
                }
            }
        }
        WarfareWorldData.VehicleRecord rec = fobRec;
        if (rec == null || !rec.truck || !fobNear) return;
        boolean built = fobBuilt;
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

    // подсказка у ФОБа: запись грузовика и «рядом свой ФОБ» — раз в FOB_RECHECK_TICKS по UUID машины (сразу — если
    // сервер прислал новые списки техники/ФОБов или сменилась команда)
    private static final int FOB_RECHECK_TICKS = 10;
    private static java.util.UUID fobVehicle;
    private static java.util.List<WarfareWorldData.VehicleRecord> fobVehicles;
    private static java.util.List<WarfareWorldData.HubInfo> fobHubs;
    private static String fobTeam;
    private static int fobCheckedAt;
    private static WarfareWorldData.VehicleRecord fobRec;
    private static boolean fobNear;
    private static boolean fobBuilt;

    private static KeyMapping byName(Minecraft mc, String name) {
        for (KeyMapping k : mc.options.keyMappings) if (name.equals(k.getName())) return k;
        return null;
    }

    /** Клавиша SBW «Сменить место (+Индекс)» — ищется по имени один раз (переназначаемая). */
    private static KeyMapping changeSeatKey(Minecraft mc) {
        if (!changeSeatLooked) {
            changeSeat = byName(mc, "key.superbwarfare.change_seat");
            changeSeatLooked = true;
        }
        return changeSeat;
    }
}
