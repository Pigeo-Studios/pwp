package com.pigeostudios.pwp.warfare.client.gui;

import com.pigeostudios.pwp.warfare.build.Structure;
import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.ClientPlacementHandler;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareRadialScreen;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.server.FcpEmplacements;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Стройка лидера отряда (этап 17c, как в Squad): рация → раздел (оборона, заграждения, установки, логистика)
 * → постройка. Пункты — из каталога {@link Structure} (одна таблица с сервером): цена, лимит у ФОБа, красная
 * подсветка, если у ближайшего своего ФОБа не хватает материалов (клик всё равно уходит — решает сервер).
 * Заменяет три прежние радиалки (оборона → стены, установки) с номерами построек прямо в коде.
 */
@OnlyIn(Dist.CLIENT)
public class BuildRadialScreen extends WarfareRadialScreen {
    private final Screen parent;
    private final Structure.Category category;

    public BuildRadialScreen(Screen parent, Structure.Category category) {
        super(Component.translatable("gui.pwpwarfare.radial.cat." + category.id()));
        this.parent = parent;
        this.category = category;
    }

    public static WarfareIcon icon(Structure.Category c) {
        return switch (c) {
            case DEFENSE -> WarfareIcon.WALL;
            case OBSTACLE -> WarfareIcon.WIRE;
            case EMPLACEMENT -> WarfareIcon.GUN;
            case LOGISTICS -> WarfareIcon.VEHICLE;
        };
    }

    private static WarfareIcon icon(Structure s) {
        // у каждой постройки свой силуэт: в колесе выбирают за долю секунды
        return switch (s) {
            case WALL_1X1 -> WarfareIcon.WALL_1X1;
            case WALL_2X2 -> WarfareIcon.WALL_2X2;
            case WALL_3X3 -> WarfareIcon.WALL_3X3;
            case EMBRASURE -> WarfareIcon.EMBRASURE;
            case BUNKER -> WarfareIcon.BUNKER;
            case WIRE -> WarfareIcon.WIRE;
            case WALL_WIRE -> WarfareIcon.WALL_WIRE;
            case MORTAR -> WarfareIcon.MORTAR;
            case TOW -> WarfareIcon.ATGM;
            case M2 -> WarfareIcon.M2;
            case AGS -> WarfareIcon.AGS;
            case REB -> WarfareIcon.REB;
            case REB_MINI -> WarfareIcon.REB_MINI;
            case DRONE_RELAY -> WarfareIcon.RADIO; // мачта связи; свой силуэт — генерацией по листу-образцу
            case FCP_AGS -> WarfareIcon.AGS;
            case FCP_ATGM -> WarfareIcon.ATGM;
            case FCP_MG -> WarfareIcon.M2;
            case HAB -> WarfareIcon.HAB;
            case VEHICLE_STATION -> WarfareIcon.VEHICLE_STATION;
        };
    }

    /** Цена для показа: из каталога или (РЭБ) из конфига. */
    static int cost(Structure s) {
        if (s.cost != Structure.CONFIG_COST) return s.cost;
        if (FcpEmplacements.of(s) != null) return FcpEmplacements.cost(s);
        if (s == Structure.DRONE_RELAY) return WarfareConfig.RELAY_BUILD_COST.get();
        return s == Structure.REB_MINI ? WarfareConfig.REB_MINI_BUILD_COST.get() : WarfareConfig.REB_BUILD_COST.get();
    }

    /** Материалы ближайшего своего ФОБа в радиусе стройки; -1 — ФОБа рядом нет (материалы не известны). */
    public static int nearFobMaterials() {
        WarfareWorldData.HubInfo h = nearFob();
        return h == null ? -1 : h.materials;
    }

    /** Ближайший свой ФОБ в радиусе стройки (null — нет). */
    public static WarfareWorldData.HubInfo nearFob() {
        var p = Minecraft.getInstance().player;
        if (p == null || p.getTeam() == null) return null;
        String team = p.getTeam().getName();
        double r2 = Math.pow(WarfareConfig.HUB_BUILD_RADIUS.get(), 2);
        WarfareWorldData.HubInfo best = null;
        double bestD = Double.MAX_VALUE;
        for (WarfareWorldData.HubInfo h : ClientData.clientHubs) {
            if (h.pos == null || !h.team.equalsIgnoreCase(team)) continue;
            double d = h.pos.distToCenterSqr(p.position());
            if (d <= r2 && d < bestD) {
                bestD = d;
                best = h;
            }
        }
        return best;
    }

    @Override
    protected List<Entry> entries() {
        int materials = nearFobMaterials();
        boolean creative = Minecraft.getInstance().player != null
                && Minecraft.getInstance().player.isCreative();
        List<Entry> out = new ArrayList<>();
        for (Structure s : Structure.of(category)) {
            // установки Frontline Combat Pack — только если мод стоит (иначе нечего строить)
            if (FcpEmplacements.of(s) != null && !FcpEmplacements.available()) continue;
            // старые M2 / АГС-30 / ТОУ заменены установками FCP
            if (FcpEmplacements.isReplaced(s)) continue;
            int c = cost(s);
            // спавн-бункер в малом режиме / без логистики не нужен (FobSpawn.needsHab) — сервер откажет, пункт серый
            WarfareWorldData.HubInfo fob = nearFob();
            if (s == Structure.HAB && fob != null && !fob.habNeeded && !creative) {
                out.add(Entry.of(Component.translatable("gui.pwpwarfare.radial.item." + s.id()), icon(s), () -> {
                            ClientPlacementHandler.startPlacing(s.wireId);
                            onClose();
                        })
                        .cost(Component.literal(Integer.toString(c)), WarfareIcon.HAMMER)
                        .description(Component.translatable("pwp_ui_game.radial.hab_not_needed"))
                        .warn(true));
                continue;
            }
            boolean shortage = !creative && materials >= 0 && materials < c;
            // как Squad G_0358: в центре цена со значком молотка (красная, если не хватает), сбоку — почему и лимит
            Component why = shortage
                    ? Component.translatable("pwp_ui_game.radial.need_build", c - materials)
                    : materials < 0 && !creative
                            ? Component.translatable("pwp_ui_game.radial.no_fob")
                            : s == Structure.HAB
                                    ? Component.translatable("pwp_ui_game.radial.desc.hab")
                                    : s == Structure.DRONE_RELAY
                                            ? Component.translatable("pwp_ui_game.radial.desc.drone_relay")
                                            : s.perFob > 0
                                                    ? Component.translatable("pwp_ui_game.radial.limit_fob", s.perFob)
                                                    : null;
            out.add(Entry.of(Component.translatable("gui.pwpwarfare.radial.item." + s.id()), icon(s), () -> {
                        ClientPlacementHandler.startPlacing(s.wireId);
                        onClose();
                    })
                    .cost(Component.literal(Integer.toString(c)), WarfareIcon.HAMMER)
                    .description(why)
                    .warn(shortage));
        }
        return out;
    }

    /** Запас ближайшего своего ФОБа над диском (Squad A_1850: патроны | стройка); не у ФОБа — нет фишек. */
    @Override
    protected List<Chip> supplyChips() {
        WarfareWorldData.HubInfo h = nearFob();
        if (h == null) return List.of();
        return List.of(
                new Chip(WarfareIcon.AMMO, h.ammo, 0, com.pigeostudios.pwp.warfare.client.gui.ui.WTheme.HUD_DANGER),
                new Chip(WarfareIcon.HAMMER, h.materials, 0, com.pwp.coreclient.gui.theme.PWPTheme.Colors.ACCENT));
    }

    @Override
    protected Component centerInfo() {
        int m = nearFobMaterials();
        return m < 0
                ? Component.translatable("gui.pwpwarfare.radial.no_fob")
                : Component.translatable("gui.pwpwarfare.radial.materials", m);
    }

    @Override
    protected boolean radioAnimations() {
        return true;
    }

    @Override
    protected boolean onBack() {
        Minecraft.getInstance().setScreen(parent);
        return true;
    }
}
