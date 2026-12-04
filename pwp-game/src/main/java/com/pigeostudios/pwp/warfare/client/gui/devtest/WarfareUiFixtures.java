package com.pigeostudios.pwp.warfare.client.gui.devtest;

import com.pigeostudios.pwp.warfare.client.WarfareDeathScreen;
import com.pigeostudios.pwp.warfare.client.gui.DeployScreen;
import com.pigeostudios.pwp.warfare.client.gui.DownedScreen;
import com.pigeostudios.pwp.warfare.client.gui.HubRadialScreen;
import com.pigeostudios.pwp.warfare.client.gui.KitPreviewScreen;
import com.pigeostudios.pwp.warfare.client.gui.RadioRadialScreen;
import com.pigeostudios.pwp.warfare.client.gui.SquadMarkerRadialScreen;
import com.pigeostudios.pwp.warfare.client.gui.deploy.DeployData;
import com.pwp.coreclient.gui.devtest.UiGallery;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Фикстуры экранов pwp-warfare для тест-стенда UI ({@code /pwpui}, галерея core-client).
 * Только клиентские данные: экраны открываются в preview-режиме и НИЧЕГО не отправляют на
 * сервер. Переключатели галереи ({@link UiGallery#longStrings()}, {@link UiGallery#emptyData()})
 * читаются внутри фабрик — при каждом открытии.
 *
 * <p>Регистрация — {@link #registerAll()} из клиентской инициализации, только если
 * {@link UiGallery#enabled()}.
 */
@OnlyIn(Dist.CLIENT)
public final class WarfareUiFixtures {
    private WarfareUiFixtures() {}

    static final String LONG_RU =
            "Штурмовик-гранатомётчик тяжёлой огневой поддержки с расширенным боекомплектом и биноклем";
    static final String LONG_UK =
            "Штурмовик-гранатометник важкої вогневої підтримки з розширеним боєкомплектом і біноклем";

    static String name(String normal, int i) {
        return UiGallery.longStrings() ? (i % 2 == 0 ? LONG_RU : LONG_UK) + " " + normal : normal;
    }

    public static void registerAll() {
        UiGallery.register("warfare.deploy", () -> deploy(1, false));
        UiGallery.register("warfare.deploy.spawn_selected", () -> deploy(1, true));
        UiGallery.register("warfare.deploy.teams", () -> deploy(0, false));
        UiGallery.register("warfare.deploy.rules", () -> deploy(2, false));
        // этап 4: экран команды (3 карточки + АВТО) и он же с ошибкой «переполнена» от сервера
        UiGallery.register(
                "warfare.team_select",
                () -> new com.pigeostudios.pwp.warfare.client.gui.TeamSelectionScreen().preview());
        UiGallery.register("warfare.team_select.full", () -> {
            var s = new com.pigeostudios.pwp.warfare.client.gui.TeamSelectionScreen().preview();
            s.showError(net.minecraft.network.chat.Component.translatable("pwpwarfare.team.result.full"));
            return s;
        });
        UiGallery.register("warfare.kits.preview", WarfareUiFixtures::kitPreview);
        // смена роли у ящика (Squad J_0026): кольцо групп и кольцо ролей «огневой поддержки» с карточкой в центре
        UiGallery.register("warfare.role_change", () -> roleChange(null, 1));
        UiGallery.register(
                "warfare.role_change.group",
                () -> roleChange(com.pigeostudios.pwp.warfare.client.gui.deploy.DeployData.GROUP_FIRE, 2));
        UiGallery.register("warfare.radial.radio", () -> new RadioRadialScreen().asPreview());
        UiGallery.register(
                "warfare.radial.build.defense", () -> new com.pigeostudios.pwp.warfare.client.gui.BuildRadialScreen(
                                null, com.pigeostudios.pwp.warfare.build.Structure.Category.DEFENSE)
                        .asPreview());
        UiGallery.register(
                "warfare.radial.build.obstacle", () -> new com.pigeostudios.pwp.warfare.client.gui.BuildRadialScreen(
                                null, com.pigeostudios.pwp.warfare.build.Structure.Category.OBSTACLE)
                        .asPreview());
        UiGallery.register(
                "warfare.radial.build.emplacement", () -> new com.pigeostudios.pwp.warfare.client.gui.BuildRadialScreen(
                                null, com.pigeostudios.pwp.warfare.build.Structure.Category.EMPLACEMENT)
                        .asPreview());
        UiGallery.register(
                "warfare.radial.build.logistics", () -> new com.pigeostudios.pwp.warfare.client.gui.BuildRadialScreen(
                                null, com.pigeostudios.pwp.warfare.build.Structure.Category.LOGISTICS)
                        .asPreview());
        UiGallery.register(
                "warfare.radial.build.emplacement", () -> new com.pigeostudios.pwp.warfare.client.gui.BuildRadialScreen(
                                null, com.pigeostudios.pwp.warfare.build.Structure.Category.EMPLACEMENT)
                        .asPreview());
        UiGallery.register("warfare.radial.hub", () -> new HubRadialScreen(BlockPos.ZERO).asPreview());
        UiGallery.register("warfare.radial.markers", () -> new SquadMarkerRadialScreen(0, 0, null).asPreview());
        UiGallery.register("warfare.map_editor", WarfareUiFixtures::mapEditor);
        // низ HUD матча (хотбар, HP/броня, БК, припасы, контекстный ярус) на фикстурах
        UiGallery.register("hud", HudPreviewScreen::new);
        // экраны нока и смерти (превью: без пакетов, без перехода в деплой)
        UiGallery.register("warfare.downed", () -> DownedScreen.preview(60));
        UiGallery.register("warfare.downed.reviving", () -> DownedScreen.previewReviving(60, 45));
        UiGallery.register("warfare.death", WarfareDeathScreen::preview);
    }

    /** Редактор карты (этап 3) на фикстуре: два мейна, цепочка точек, слоты; «пустые данные» — пустая раскладка. */
    static net.minecraft.client.gui.screens.Screen mapEditor() {
        com.pigeostudios.pwp.warfare.layout.MapLayout l =
                com.pigeostudios.pwp.warfare.client.editor.MapEditorSession.emptyLayout();
        if (!UiGallery.emptyData()) {
            l = com.pigeostudios.pwp.warfare.layout.LayoutEdits.setMainCorner(
                    l,
                    com.pigeostudios.pwp.warfare.layout.Team.BLUE,
                    1,
                    new com.pigeostudios.pwp.warfare.layout.Pos(-1200, 60, -900));
            l = com.pigeostudios.pwp.warfare.layout.LayoutEdits.setMainCorner(
                    l,
                    com.pigeostudios.pwp.warfare.layout.Team.BLUE,
                    2,
                    new com.pigeostudios.pwp.warfare.layout.Pos(-1060, 120, -720));
            l = com.pigeostudios.pwp.warfare.layout.LayoutEdits.setMainCorner(
                    l,
                    com.pigeostudios.pwp.warfare.layout.Team.RED,
                    1,
                    new com.pigeostudios.pwp.warfare.layout.Pos(1060, 60, 720));
            l = com.pigeostudios.pwp.warfare.layout.LayoutEdits.setMainCorner(
                    l,
                    com.pigeostudios.pwp.warfare.layout.Team.RED,
                    2,
                    new com.pigeostudios.pwp.warfare.layout.Pos(1200, 120, 900));
            for (int i = 0; i < 5; i++) {
                int x = -800 + i * 400, z = -600 + i * 300;
                l = com.pigeostudios.pwp.warfare.layout.LayoutEdits.addPoint(
                        l,
                        name(i == 0 ? "Ферма" : "Точка " + (i + 1), i),
                        com.pigeostudios.pwp.warfare.layout.Box.of(x - 40, 50, z - 40, x + 40, 120, z + 40));
            }
            l = com.pigeostudios.pwp.warfare.layout.LayoutEdits.addSlot(
                    l,
                    com.pigeostudios.pwp.warfare.layout.Team.BLUE,
                    new com.pigeostudios.pwp.warfare.layout.Pos(-1100, 64, -800),
                    "TANK",
                    90f);
            l = com.pigeostudios.pwp.warfare.layout.LayoutEdits.addSlot(
                    l,
                    com.pigeostudios.pwp.warfare.layout.Team.RED,
                    new com.pigeostudios.pwp.warfare.layout.Pos(1100, 64, 800),
                    null,
                    -90f);
            l = com.pigeostudios.pwp.warfare.layout.LayoutEdits.setBorder(l, 0, 0, 2600);
        }
        com.pigeostudios.pwp.warfare.client.editor.MapEditorSession.setDraft(l);
        com.pigeostudios.pwp.warfare.client.editor.MapEditorSession.previewFlags(
                "takmachka",
                true,
                List.of(
                        new com.pigeostudios.pwp.warfare.client.editor.MapEditorSession.VersionRow(
                                3, "Owner", System.currentTimeMillis(), name("правка точки 3", 0)),
                        new com.pigeostudios.pwp.warfare.client.editor.MapEditorSession.VersionRow(
                                2, "Admin", System.currentTimeMillis() - 86_400_000L, "")));
        return new com.pigeostudios.pwp.warfare.client.editor.MapEditorScreen(
                null, com.pwp.coreclient.admin.AdminBackend.PREVIEW);
    }

    // ------------------------------------------------------------ киты

    private static KitPreviewScreen kitPreview() {
        List<ItemStack> items = new ArrayList<>();
        if (!UiGallery.emptyData()) {
            items.add(new ItemStack(Items.CROSSBOW));
            items.add(new ItemStack(Items.IRON_SWORD));
            items.add(new ItemStack(Items.SNOWBALL, 4));
            for (int i = 3; i < 36; i++) items.add(i % 4 == 0 ? new ItemStack(Items.BREAD, 8) : ItemStack.EMPTY);
            items.add(new ItemStack(Items.IRON_HELMET));
            items.add(new ItemStack(Items.IRON_CHESTPLATE));
        }
        // кит из данных деплоя (у ствола есть варианты — окно плиток, как A_2149); без данных — из списка предметов
        fillDeployData();
        String kitName = DeployData.kits.isEmpty()
                ? name("Rifleman", 0)
                : DeployData.kits.get(0).name();
        return new KitPreviewScreen(null, kitName, items);
    }

    /**
     * Смена роли у ящика: роли команды как пришлёт сервер (19 стандартных, у части — лимит), цена — из боеприпасов.
     * {@code group} — открытая группа (null — кольцо групп), {@code hover} — наведённый пункт.
     */
    private static com.pigeostudios.pwp.warfare.client.gui.RoleChangeScreen roleChange(String group, int hover) {
        var list = new ArrayList<com.pigeostudios.pwp.warfare.network.PacketOpenPlayerKitMenu.KitDTO>();
        if (!UiGallery.emptyData()) {
            String[][] kits = {
                {"Rifleman", "DIRECT_COMBAT"}, {"Assault", "DIRECT_COMBAT"}, {"Officer", "SUPPORT"},
                {"Medic", "SUPPORT"}, {"Grenadier", "FIRE_SUPPORT"}, {"LAT", "FIRE_SUPPORT"},
                {"HAT", "SPECIALIST"}, {"LMG", "DIRECT_COMBAT"}, {"HMG", "SPECIALIST"},
                {"Marksman", "FIRE_SUPPORT"}, {"Sniper", "SPECIALIST"}, {"Sapper", "SPECIALIST"},
                {"Scout", "SUPPORT"}, {"Anti_air", "SUPPORT"}, {"Drone Operator", "SUPPORT"},
                {"Mechanic", "SUPPORT"}, {"Mechanic Officer", "SUPPORT"}, {"Pilot", "SUPPORT"},
                {"Pilot Officer", "SUPPORT"}
            };
            for (int i = 0; i < kits.length; i++) {
                List<ItemStack> items = new ArrayList<>();
                items.add(new ItemStack(Items.CROSSBOW));
                items.add(new ItemStack(Items.IRON_SWORD));
                items.add(new ItemStack(Items.SNOWBALL, 2));
                items.add(new ItemStack(Items.FIRE_CHARGE));
                items.add(new ItemStack(Items.BREAD, 4));
                items.add(new ItemStack(Items.SPYGLASS));
                boolean avail = i % 4 != 3;
                list.add(new com.pigeostudios.pwp.warfare.network.PacketOpenPlayerKitMenu.KitDTO(
                        kits[i][0],
                        kits[i][1],
                        name("Основной стрелок отряда: держит сектор и прикрывает пулемётчика.", i),
                        avail,
                        avail ? "" : name("Лимит роли в команде исчерпан (3/3)", i),
                        false,
                        items));
            }
        }
        com.pigeostudios.pwp.warfare.client.ClientData.availableKits = list;
        return new com.pigeostudios.pwp.warfare.client.gui.RoleChangeScreen(
                        com.pigeostudios.pwp.warfare.build.RoleSource.Kind.AMMO_CRATE, true)
                .asPreview(group, hover);
    }

    // ------------------------------------------------------------ деплой

    private static DeployScreen deploy(int tab, boolean spawnSelected) {
        fillDeployData();
        String kit = DeployData.kits.isEmpty() ? "" : DeployData.kits.get(0).name();
        String spawn = spawnSelected && !DeployData.spawns.isEmpty()
                ? DeployData.spawns.get(0).id()
                : null;
        // свой отряд раскрыт (как у Squad: состав с ролями под строкой отряда)
        DeployScreen s = new DeployScreen(true).previewState(tab, kit, spawn).previewExpand(1);
        if (!UiGallery.emptyData()) s.previewDivision("ukraine", "mechanized", name("Механизированная бригада", 0));
        else s.previewDivision(null, null, null);
        return s;
    }

    /** «Я» в фикстуре деплоя — рядовой отряда 1. */
    static final String ME = "PWP_Tester";

    /**
     * Отряды «полного матча» (как кадр Squad A_0820): 7 отрядов, командирский первым, два с замком, один полный, свой
     * — раскрыт; у бойцов — роли (значки в составе). Пишет и {@code DeployData.squads}, и превью списка отрядов.
     */
    private static void fillSquads() {
        var squads = new ArrayList<com.pigeostudios.pwp.warfare.world.WarfareWorldData.Squad>();
        com.pigeostudios.pwp.warfare.client.ClientData.playerKits.clear();
        String[] roles = {
            "Officer", "Rifleman", "Medic", "Machine Gunner", "LAT", "Grenadier", "Sapper", "Marksman", "HAT"
        };
        Object[][] data = {
            {0, "Командование", "Hanzo_Style", false, 1},
            {1, "Штурм", "Sgt_Boris", false, 6},
            {2, "Броня", "TankDriver77", true, 3},
            {3, "Логистика", "Truck_Kirill", false, 2},
            {4, "Миномёт", "Mortar_Max", true, 4},
            {5, "Разведка", "Ghost_Eye", false, 9},
            {6, "Пехота", "Alasady381", false, 5},
        };
        for (int i = 0; i < data.length; i++) {
            Object[] d = data[i];
            int id = (int) d[0];
            String leader = (String) d[2];
            var sq = new com.pigeostudios.pwp.warfare.world.WarfareWorldData.Squad(
                    id, name((String) d[1], i), "BLUE", leader, "minecraft:overworld");
            sq.isLocked = (boolean) d[3];
            int count = (int) d[4];
            sq.members.add(leader);
            for (int k = 1; k < count; k++) {
                String nick = id == 1 && k == 1
                        ? ME
                        : (UiGallery.longStrings() ? "VeryLongNickname" + id + k : "Боец_" + id + k);
                sq.members.add(nick);
            }
            if (id == 1) {
                // звено Браво в своём отряде: лидер звена и боец (цвет звена в составе)
                sq.bravoLeader = sq.members.get(3);
                sq.bravoMembers.add(sq.members.get(3));
                sq.bravoMembers.add(sq.members.get(4));
            }
            for (int k = 0; k < sq.members.size(); k++)
                com.pigeostudios.pwp.warfare.client.ClientData.playerKits.put(
                        sq.members.get(k), roles[k % roles.length]);
            squads.add(sq);
            DeployData.squads.add(new DeployData.SquadRecord(
                    sq.id,
                    sq.name,
                    sq.leader,
                    new ArrayList<>(sq.members),
                    sq.isLocked,
                    sq.bravoLeader,
                    sq.charlieLeader,
                    new ArrayList<>(sq.bravoMembers),
                    new ArrayList<>(sq.charlieMembers)));
        }
        com.pigeostudios.pwp.warfare.client.gui.ui.SquadList.previewSquads = squads;
        com.pigeostudios.pwp.warfare.client.gui.ui.SquadList.previewMe = ME;
        com.pigeostudios.pwp.warfare.client.gui.ui.SquadList.previewCmdId = 0;
    }

    private static DeployData.LoadoutSlot slot(String label, ItemStack... options) {
        List<DeployData.LoadoutOption> list = new ArrayList<>();
        for (int i = 0; i < options.length; i++) {
            list.add(new DeployData.LoadoutOption(
                    label + i, name(options[i].getHoverName().getString(), i), options[i]));
        }
        return new DeployData.LoadoutSlot(label, list, 0);
    }

    private static DeployData.KitRecord kit(
            String name, String category, boolean avail, String reason, int count, int max) {
        return new DeployData.KitRecord(
                name,
                category,
                name("Основной стрелок отряда: держит сектор, прикрывает пулемётчика, несёт запасные магазины.", 1),
                avail,
                reason,
                count,
                max,
                List.of(
                        slot("PRIMARY", new ItemStack(Items.CROSSBOW), new ItemStack(Items.BOW)),
                        slot("SECONDARY", new ItemStack(Items.IRON_SWORD)),
                        slot("THROWABLE", new ItemStack(Items.SNOWBALL, 2), new ItemStack(Items.EGG, 3)),
                        slot("SPECIAL", new ItemStack(Items.FIRE_CHARGE)),
                        slot(
                                "BACKPACK",
                                new ItemStack(Items.BREAD, 4),
                                new ItemStack(Items.ARROW, 32),
                                new ItemStack(Items.SPYGLASS),
                                new ItemStack(Items.SHEARS))),
                List.of(new ItemStack(Items.IRON_HELMET), new ItemStack(Items.IRON_CHESTPLATE)));
    }

    private static void fillDeployData() {
        DeployData.kits.clear();
        DeployData.spawns.clear();
        DeployData.squads.clear();
        DeployData.mapName = UiGallery.longStrings() ? LONG_RU : "TAKMACHKA";
        DeployData.deployTimer = 20;
        // шапка K: свой флаг и тикеты по центру, справа — имя дивизии (как A_0820 / J_0019)
        DeployData.blueFaction = UiGallery.emptyData() ? "none" : "ukraine";
        DeployData.redFaction = UiGallery.emptyData() ? "none" : "russia";
        DeployData.blueTickets = 412;
        com.pigeostudios.pwp.warfare.client.gui.ui.SquadList.previewSquads = new ArrayList<>();
        com.pigeostudios.pwp.warfare.client.gui.ui.SquadList.previewMe = ME;
        com.pigeostudios.pwp.warfare.client.gui.ui.SquadList.previewCmdId = -1;
        if (UiGallery.emptyData()) return;
        fillSquads();
        // все 19 стандартных ролей в порядке и с категориями maps/kits (как пришлёт сервер): сетка K раскладывает их
        // по четырём рядам Squad сама (DeployData.groupOf)
        String[][] kits = {
            {"Rifleman", "DIRECT_COMBAT"}, {"Assault", "DIRECT_COMBAT"}, {"Officer", "SUPPORT"},
            {"Medic", "SUPPORT"}, {"Grenadier", "FIRE_SUPPORT"}, {"LAT", "FIRE_SUPPORT"},
            {"HAT", "SPECIALIST"}, {"LMG", "DIRECT_COMBAT"}, {"HMG", "SPECIALIST"},
            {"Marksman", "FIRE_SUPPORT"}, {"Sniper", "SPECIALIST"}, {"Sapper", "SPECIALIST"},
            {"Scout", "SUPPORT"}, {"Anti_air", "SUPPORT"}, {"Drone Operator", "SUPPORT"},
            {"Mechanic", "SUPPORT"}, {"Mechanic Officer", "SUPPORT"}, {"Pilot", "SUPPORT"},
            {"Pilot Officer", "SUPPORT"}
        };
        for (int i = 0; i < kits.length; i++) {
            boolean avail = i % 4 != 3;
            String reason = avail ? "" : name("Лимит роли в команде исчерпан (3/3)", i);
            DeployData.kits.add(kit(kits[i][0], kits[i][1], avail, reason, i % 4, i % 3 == 0 ? 0 : 3));
        }
        DeployData.spawns.add(new DeployData.SpawnPoint(
                "MAIN", name("Основа", 0), new BlockPos(0, 64, 0), DeployData.SpawnStatus.SAFE, 0, 412));
        DeployData.spawns.add(new DeployData.SpawnPoint(
                "RALLY", name("Ралли", 1), new BlockPos(120, 64, -40), DeployData.SpawnStatus.BLOCKED, 0, 96));
        DeployData.spawns.add(new DeployData.SpawnPoint(
                "HUB:300:64:300",
                name("FOB 1", 2),
                new BlockPos(300, 64, 300),
                DeployData.SpawnStatus.SAFE,
                1800,
                230));
        DeployData.spawns.add(new DeployData.SpawnPoint(
                "HUB:-200:64:500",
                name("FOB 2", 3),
                new BlockPos(-200, 64, 500),
                DeployData.SpawnStatus.COOLDOWN,
                40,
                1250));
    }
}
