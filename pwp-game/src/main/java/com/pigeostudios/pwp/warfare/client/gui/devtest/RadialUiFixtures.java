package com.pigeostudios.pwp.warfare.client.gui.devtest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.client.gui.TacticalRadialScreen;
import com.pigeostudios.pwp.warfare.client.gui.VehicleRadialScreen;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareRadialScreen;
import com.pigeostudios.pwp.warfare.match.TacticalRose;
import com.pwp.coreclient.gui.devtest.UiGallery;
import com.pwp.coreclient.gui.theme.PWPTheme;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * Фикстуры этапа 3 (радиальные «как Squad») для галереи {@code /pwpui} и {@code UiGalleryShooter}: тактика {@code Y}
 * по ролям, техника {@code J} грузовика (фишки запаса над диском), раздел построек с «назад» (G_0358) и ящик с пятью
 * действиями в шести слотах (D_1153). Экраны — в режиме превью: пакетов нет, папки открываются.
 *
 * <p>Регистрируется сама при {@link UiGallery#enabled()} (как {@code SquadUiFixtures}).
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class RadialUiFixtures {
    private RadialUiFixtures() {}

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent e) {
        if (UiGallery.enabled()) registerAll();
    }

    public static void registerAll() {
        // лидер-командир у машины — все 12 пунктов; лидер — 10 (как G_0252); звено; рядовой — сразу запросы
        UiGallery.register("warfare.radial.tactical.sl", () -> tactical(true, false, true, true));
        UiGallery.register("warfare.radial.tactical.sl_plain", () -> tactical(true, false, false, false));
        UiGallery.register("warfare.radial.tactical.ftl", () -> tactical(false, true, false, false));
        UiGallery.register("warfare.radial.tactical.rifleman", () -> tactical(false, false, false, false));
        UiGallery.register("warfare.radial.vehicle.truck", RadialUiFixtures::truck);
        // наведён первый пункт (как G_0358: «HAB» в центре и окошко справа) — снимок без мыши
        UiGallery.register(
                "warfare.radial.build_section",
                () -> new BuildSection().asPreview().previewHover(0));
        UiGallery.register("warfare.radial.crate", () -> new Crate().asPreview().previewHover(4));
    }

    private static boolean longs() {
        return UiGallery.longStrings();
    }

    private static WarfareRadialScreen tactical(boolean sl, boolean ftl, boolean cmd, boolean vehicle) {
        TacticalRose.Context c = new TacticalRose.Context(true, true, sl, ftl, cmd, vehicle);
        return new TacticalRadialScreen(BlockPos.ZERO, vehicle ? 1 : -1)
                .withContext(c)
                .asPreview();
    }

    /** Грузовик снабжения у ФОБа: снабжение на кольце, закрепление и админ — папками; запас — фишками над диском. */
    private static WarfareRadialScreen truck() {
        JsonObject s = new JsonObject();
        s.addProperty("entityId", 1);
        JsonArray actions = new JsonArray();
        for (String a : UiGallery.emptyData()
                ? new String[] {"enter"}
                : new String[] {
                    "rearm",
                    "roles",
                    "load_build",
                    "unload_build",
                    "unload_ammo",
                    "load_ammo",
                    "claim",
                    "lock",
                    "admin_return",
                    "admin_respawn"
                }) actions.add(a);
        s.add("actions", actions);
        s.add("requests", new JsonArray());
        s.addProperty("cap", 3000);
        s.addProperty("build", UiGallery.emptyData() ? 0 : 900);
        s.addProperty("ammo", UiGallery.emptyData() ? 0 : 1500);
        s.addProperty("mats", 400);
        s.addProperty("free", 3);
        return new VehicleRadialScreen(1).withState(s).asPreview();
    }

    private static Component lit(String ru) {
        return Component.literal(longs() ? "Тяжёлый крупнокалиберный пулемёт на станке с бронещитком" : ru);
    }

    /**
     * Раздел построек как G_0358: три постройки и «назад» в четырёх слотах; лимит под значком, цена с молотком в
     * центре, у недоступной — красная дуга и причина. Строки — литералы фикстуры (в игре — каталог построек).
     */
    static final class BuildSection extends WarfareRadialScreen {
        BuildSection() {
            super(Component.translatable("gui.pwpwarfare.radial.cat.logistics"));
        }

        @Override
        protected List<Entry> entries() {
            Runnable noop = () -> {};
            List<Entry> out = new ArrayList<>();
            out.add(Entry.of(lit("Хаб (точка возрождения)"), WarfareIcon.BUNKER, noop)
                    .badge(Component.literal("0/1"))
                    .cost(Component.literal("500"), WarfareIcon.HAMMER)
                    .description(Component.translatable("pwp_ui_radial.tactical.desc.rally")));
            out.add(Entry.of(lit("Ящик с боеприпасами"), WarfareIcon.CRATE, noop)
                    .badge(Component.literal("1/2"))
                    .cost(Component.literal("100"), WarfareIcon.HAMMER));
            if (!UiGallery.emptyData())
                out.add(Entry.of(lit("Станция техники"), WarfareIcon.VEHICLE_STATION, noop)
                        .badge(Component.literal("0/1"))
                        .cost(Component.literal("500"), WarfareIcon.HAMMER)
                        .reason(Component.translatable("pwp_ui_game.demo.radial.need")));
            return out;
        }

        @Override
        protected boolean hasBack() {
            return true;
        }

        @Override
        protected Component centerInfo() {
            return Component.translatable("pwp_ui_game.demo.radial.info");
        }
    }

    /** Ящик боеприпасов как D_1153: пять действий в шести слотах (пустой — слева сверху), запас — фишкой. */
    static final class Crate extends WarfareRadialScreen {
        Crate() {
            super(Component.translatable("gui.pwpwarfare.radial.crate_supply"));
        }

        @Override
        protected List<Entry> entries() {
            Runnable noop = () -> {};
            return List.of(
                    Entry.of(Component.translatable("gui.pwpwarfare.radial.item.resupply"), WarfareIcon.AMMO, noop)
                            .cost(Component.literal("60"), WarfareIcon.AMMO),
                    Entry.of(Component.translatable("gui.pwpwarfare.radial.item.change_role"), WarfareIcon.PERSON, noop)
                            .asFolder(),
                    Entry.of(Component.translatable("gui.pwpwarfare.radial.item.mortar"), WarfareIcon.MORTAR, noop)
                            .cost(Component.literal("300"), WarfareIcon.HAMMER),
                    Entry.of(Component.translatable("gui.pwpwarfare.radial.item.tow"), WarfareIcon.ATGM, noop)
                            .cost(Component.literal("600"), WarfareIcon.HAMMER)
                            .reason(Component.translatable("pwp_ui_game.demo.radial.need")),
                    Entry.of(Component.translatable("gui.pwpwarfare.radial.item.m2"), WarfareIcon.GUN, noop)
                            .cost(Component.literal("250"), WarfareIcon.HAMMER)
                            .accent(WTheme.STATUS_OK));
        }

        @Override
        protected List<Chip> supplyChips() {
            int v = UiGallery.emptyData() ? 0 : 1200;
            return List.of(
                    new Chip(WarfareIcon.AMMO, v, 4000, WTheme.HUD_DANGER),
                    new Chip(WarfareIcon.HAMMER, v / 2, 4000, PWPTheme.Colors.ACCENT));
        }
    }
}
