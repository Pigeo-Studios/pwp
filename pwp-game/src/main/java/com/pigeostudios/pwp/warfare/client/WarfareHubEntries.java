package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.client.gui.DeployScreen;
import com.pigeostudios.pwp.warfare.client.gui.FactionSelectScreen;
import com.pigeostudios.pwp.warfare.client.gui.FactionVehicleSelectScreen;
import com.pigeostudios.pwp.warfare.client.gui.KitTeamSelectScreen;
import com.pigeostudios.pwp.warfare.client.gui.SkinListScreen;
import com.pigeostudios.pwp.warfare.client.gui.SquadMapScreen;
import com.pigeostudios.pwp.warfare.client.gui.TeamSelectionScreen;
import com.pwp.api.security.AccessLevel;
import com.pwp.coreclient.admin.AdminPanel;
import com.pwp.coreclient.hub.PwpHub;
import com.pwp.coreclient.lobby.LobbyHud;
import com.pwp.coreclient.ui.UIIcon;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Карточки warfare в «Меню PWP» (этап 11): деплой и карта — для матча; редакторы контента (киты фракций,
 * киты команд, техника фракций, каталог скинов) — раздел «Админ», ADMIN+. Раньше редакторы открывались только
 * особыми предметами из креатива — предметы остались, но искать их больше не нужно. Права проверяет сервер
 * в каждом пакете редакторов.
 */
@OnlyIn(Dist.CLIENT)
public final class WarfareHubEntries {
    private WarfareHubEntries() {}

    private static boolean inMatch() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.getConnection() != null && !LobbyHud.isOnLobby();
    }

    private static boolean admin() {
        return AdminPanel.level().atLeast(AccessLevel.ADMIN);
    }

    public static void register() {
        WarfareHubTiles.register();
        // «тихое стрельбище» (LobbyQuiet): на пехоте и танкодроме меню лобби само не всплывает
        LobbyHud.setRangeCheck(() -> {
            var p = Minecraft.getInstance().player;
            return p != null && com.pigeostudios.pwp.warfare.training.LobbyRange.quiet(p.getX(), p.getZ());
        });
        PwpHub.register(
                PwpHub.Section.PLAY,
                "deploy",
                20,
                UIIcon.DIRECT_COMBAT,
                p -> {
                    var mc = Minecraft.getInstance();
                    String team = mc.player != null && mc.player.getTeam() != null
                            ? mc.player.getTeam().getName()
                            : "";
                    boolean valid = team.equalsIgnoreCase("Blue") || team.equalsIgnoreCase("Red");
                    return valid ? new DeployScreen() : new TeamSelectionScreen();
                },
                WarfareHubEntries::inMatch,
                () -> ModKeyBindings.OPEN_SQUAD_MENU_KEY);
        PwpHub.register(
                PwpHub.Section.PLAY,
                "map",
                30,
                UIIcon.MAP,
                p -> new SquadMapScreen(p),
                WarfareHubEntries::inMatch,
                () -> ModKeyBindings.OPEN_MAP_KEY);
        // наша дивизия против вражеской (фича 8 AAS): и до старта боя, и в бою
        PwpHub.register(
                PwpHub.Section.PLAY,
                "divisions",
                35,
                UIIcon.SHIELD,
                p -> new com.pigeostudios.pwp.warfare.client.gui.DivisionMatchupScreen(p),
                WarfareHubEntries::inMatch,
                null);
        // справочник «Техника»: вся техника своей фракции — что это, кто водит, как чинить (docs/VEHICLE_GUIDE.md)
        PwpHub.register(
                PwpHub.Section.PLAY,
                // не "vehicles": так зовётся админ-карточка «Техника фракций» — PwpHub заменяет карточку по id
                "vehicle_guide",
                36,
                UIIcon.VEHICLE,
                p -> new com.pigeostudios.pwp.warfare.client.gui.VehicleGuideScreen(p),
                WarfareHubEntries::inMatch,
                null);
        // стрельбище в лобби: снаряжение любой роли любой фракции, бесконечные патроны (LobbyRangeService)
        PwpHub.register(
                PwpHub.Section.PLAY,
                "lobby_range",
                25,
                UIIcon.DIRECT_COMBAT,
                p -> new com.pigeostudios.pwp.warfare.client.gui.LobbyRangeScreen(p),
                LobbyHud::isOnLobby,
                null);
        // дуэли 1 на 1 в лобби: своя комната с настройками, приглашения, бой на своей арене (DuelService)
        PwpHub.register(
                PwpHub.Section.PLAY,
                "duels",
                26,
                UIIcon.STAR,
                p -> new com.pigeostudios.pwp.warfare.client.gui.DuelScreen(p),
                LobbyHud::isOnLobby,
                null);

        // наблюдение модератора: трассеры, камера за игроком (права проверяет сервер)
        PwpHub.register(
                PwpHub.Section.ADMIN,
                "observer",
                15,
                UIIcon.SPECIALIST,
                com.pigeostudios.pwp.warfare.client.observe.ObserverScreen::new,
                () -> inMatch() && AdminPanel.hasAccess(),
                () -> com.pigeostudios.pwp.warfare.client.observe.ObserverClient.MENU_KEY);
        // «Режиссёр»: съёмка роликов на ботах — киты, колонна техники, дубли, камера (права проверяет сервер)
        PwpHub.register(
                PwpHub.Section.ADMIN,
                "director",
                20,
                UIIcon.PLAY,
                com.pigeostudios.pwp.warfare.client.director.DirectorScreen::new,
                () -> inMatch() && admin(),
                () -> com.pigeostudios.pwp.warfare.client.director.DirectorClient.SCREEN_KEY);
        PwpHub.register(
                PwpHub.Section.ADMIN,
                "kits_faction",
                30,
                UIIcon.SUPPORT,
                p -> new FactionSelectScreen(p),
                WarfareHubEntries::admin,
                null);
        PwpHub.register(
                PwpHub.Section.ADMIN,
                "kits_team",
                40,
                UIIcon.SUPPORT,
                p -> new KitTeamSelectScreen(p),
                WarfareHubEntries::admin,
                null);
        PwpHub.register(
                PwpHub.Section.ADMIN,
                "vehicles",
                50,
                UIIcon.FIRE_SUPPORT,
                p -> new FactionVehicleSelectScreen(p),
                WarfareHubEntries::admin,
                null);
        PwpHub.register(
                PwpHub.Section.ADMIN,
                "skins_catalog",
                60,
                UIIcon.PROFILE,
                p -> new SkinListScreen(p),
                WarfareHubEntries::admin,
                null);
    }
}
