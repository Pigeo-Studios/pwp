package com.pwp.coreclient.hub;

import com.pwp.api.security.AccessLevel;
import com.pwp.coreclient.PlayerData;
import com.pwp.coreclient.admin.AdminPanel;
import com.pwp.coreclient.gui.StatsScreen;
import com.pwp.coreclient.gui.screens.PWPCommunityScreen;
import com.pwp.coreclient.gui.screens.PWPControlsScreen;
import com.pwp.coreclient.gui.screens.PWPHowToPlayScreen;
import com.pwp.coreclient.gui.screens.PWPShopScreen;
import com.pwp.coreclient.gui.screens.PWPUiSettingsScreen;
import com.pwp.coreclient.lobby.LobbyHud;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.cosmetics.gui.SkinInventoryScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Карточки «Меню PWP» от core (warfare добавляет свои — деплой, карта, редакторы контента). */
@OnlyIn(Dist.CLIENT)
public final class CoreHubEntries {
    private CoreHubEntries() {}

    private static boolean online() {
        Minecraft mc = Minecraft.getInstance();
        return mc.getConnection() != null && !mc.isLocalServer();
    }

    public static void register() {
        // ИГРА
        PwpHub.register(
                PwpHub.Section.PLAY,
                "lobby",
                10,
                UIIcon.SERVER,
                parent -> {
                    Minecraft.getInstance().setScreen(null);
                    LobbyHud.openLobby();
                    return null;
                },
                LobbyHud::isOnLobby,
                () -> LobbyHud.LOBBY_KEY);
        PwpHub.register(PwpHub.Section.PLAY, "howto", 90, UIIcon.INFO, PWPHowToPlayScreen::new, null, null);
        PwpHub.register(
                PwpHub.Section.COMMUNITY,
                "news",
                5,
                UIIcon.NEWS,
                com.pwp.coreclient.gui.screens.PWPNewsScreen::new,
                null,
                null);

        // ПРОФИЛЬ
        PwpHub.register(PwpHub.Section.PROFILE, "stats", 10, UIIcon.PROFILE, p -> new StatsScreen(), null, null);
        // Арсенал и Магазин — одна витрина: «Магазин» открывает её на вкладке «Купить»
        PwpHub.register(PwpHub.Section.PROFILE, "arsenal", 20, UIIcon.SPECIALIST, SkinInventoryScreen::new, null, null);
        // «Мой вид»: титул, нашивка, ранги ролей — отдельно от оружия (раньше вперемешку в Арсенале)
        PwpHub.register(PwpHub.Section.PROFILE, "looks", 12, UIIcon.PROFILE, SkinInventoryScreen::looks, null, null);
        PwpHub.register(
                PwpHub.Section.PROFILE, "shop", 30, UIIcon.COIN, PWPShopScreen::open, CoreHubEntries::online, null);
        // кейсы за Coins: шансы на экране, выпадение считает core (docs/SKINS_CASES_PLAN.md)
        PwpHub.register(
                PwpHub.Section.PROFILE,
                "cases",
                25,
                UIIcon.STAR,
                com.pwp.cosmetics.gui.CaseScreen::new,
                CoreHubEntries::online,
                null);
        // привязка Discord — действие: меню закрывается, чтобы код в чате было видно (раньше кнопка внизу «Сообщества»,
        // где чат закрыт самим экраном)
        PwpHub.register(
                PwpHub.Section.PROFILE,
                "discord",
                40,
                UIIcon.CHAT,
                p -> {
                    Minecraft mc = Minecraft.getInstance();
                    mc.setScreen(null);
                    if (mc.getConnection() != null) mc.getConnection().sendCommand("link");
                    return null;
                },
                CoreHubEntries::online,
                null);
        // этап 6 беты: уровень и задания недели
        PwpHub.register(
                PwpHub.Section.PROFILE,
                "quests",
                15,
                UIIcon.STAR,
                com.pwp.coreclient.gui.screens.PWPQuestsScreen::new,
                CoreHubEntries::online,
                null);

        // СООБЩЕСТВО
        PwpHub.register(
                PwpHub.Section.COMMUNITY,
                "community",
                10,
                UIIcon.WARNING,
                PWPCommunityScreen::new,
                CoreHubEntries::online,
                null);
        // этап 7 беты: «Баг или идея» — с координатами, картой, версиями и хвостом лога
        PwpHub.register(
                PwpHub.Section.COMMUNITY,
                "feedback",
                20,
                UIIcon.BUG,
                com.pwp.coreclient.gui.screens.PWPFeedbackScreen::new,
                CoreHubEntries::online,
                null);

        // НАСТРОЙКИ
        PwpHub.register(PwpHub.Section.SETTINGS, "ui", 10, UIIcon.SLIDERS, PWPUiSettingsScreen::new, null, null);
        PwpHub.register(PwpHub.Section.SETTINGS, "controls", 20, UIIcon.KEYBOARD, PWPControlsScreen::new, null, null);
        PwpHub.register(
                PwpHub.Section.SETTINGS,
                "options",
                30,
                UIIcon.SETTINGS,
                p -> new OptionsScreen(p, Minecraft.getInstance().options),
                null,
                null);
        PwpHub.register(
                PwpHub.Section.SETTINGS,
                "mods",
                40,
                UIIcon.MODS,
                net.minecraftforge.client.gui.ModListScreen::new,
                null,
                null);

        // АДМИН
        PwpHub.register(
                PwpHub.Section.ADMIN,
                "admin_panel",
                10,
                UIIcon.SERVER,
                p -> {
                    AdminPanel.open(p);
                    return null;
                },
                AdminPanel::hasAccess,
                () -> AdminPanel.ADMIN_KEY);
        PwpHub.register(
                PwpHub.Section.ADMIN,
                "map_editor",
                20,
                UIIcon.SETTINGS,
                p -> {
                    AdminPanel.openMapEditor(p);
                    return null;
                },
                () -> AdminPanel.level().atLeast(AccessLevel.ADMIN) && AdminPanel.mapEditorAvailable(),
                null);
        // этап 8 беты: каталог косметики с ценой в Coins и выдача (игроку, всем участникам беты); права — сервер
        PwpHub.register(
                PwpHub.Section.ADMIN,
                "cosmetics_admin",
                65,
                UIIcon.SPECIALIST,
                com.pwp.cosmetics.gui.CosmeticAdminScreen::new,
                () -> AdminPanel.level().atLeast(AccessLevel.ADMIN),
                null);
        // кейсы: содержимое из каталога списком, ступень и вес кнопками, проценты сразу (без ввода id)
        PwpHub.register(
                PwpHub.Section.ADMIN,
                "cases_admin",
                66,
                UIIcon.STAR,
                com.pwp.cosmetics.gui.CaseAdminScreen::new,
                () -> AdminPanel.level().atLeast(AccessLevel.ADMIN),
                null);
        // ОФОРМЛЕНИЕ ПЛИТОК (05.12): размер, обложка, «живая строка», место на «Главной»
        PwpHub.tile("lobby").size(HubBento.Size.WIDE).hero(() -> 50);
        PwpHub.tile("news").size(HubBento.Size.WIDE).home();
        PwpHub.tile("quests")
                .size(HubBento.Size.WIDE)
                .home()
                .cover(HubCovers.questBars(UIIcon.STAR))
                .live(() -> {
                    int[] d = HubCovers.questsDone();
                    return d == null ? null : Component.translatable("pwp_core.hub.quests.live", d[0], d[1]);
                });
        PwpHub.tile("arsenal")
                .size(HubBento.Size.WIDE)
                .home()
                .cover(HubCovers.spinningItem(UIIcon.SPECIALIST))
                .live(() -> {
                    long c = coins();
                    return c < 0 ? null : Component.translatable("pwp_core.hub.arsenal.live", c);
                });
        PwpHub.tile("stats").home().cover(HubCovers.bigNumber(CoreHubEntries::levelText, UIIcon.PROFILE));
        PwpHub.tile("community").size(HubBento.Size.WIDE);
        PwpHub.tile("ui").size(HubBento.Size.WIDE);
        PwpHub.tile("admin_panel").size(HubBento.Size.WIDE);
    }

    private static PlayerData.CachedProfile profile() {
        var p = Minecraft.getInstance().player;
        return p == null ? null : PlayerData.get(p.getUUID());
    }

    private static long coins() {
        PlayerData.CachedProfile cp = profile();
        return cp == null ? -1 : cp.getCoins();
    }

    /** Уровень для обложки «Статистики»: из заданий недели (свежее) или профиля. */
    private static String levelText() {
        var w = com.pwp.coreclient.progress.ProgressClient.weekly;
        if (w != null && w.has("level")) {
            var l = com.pwp.coreclient.progress.ProgressClient.level(w.getAsJsonObject("level"));
            if (l != null) return String.valueOf(l.level());
        }
        PlayerData.CachedProfile cp = profile();
        return cp == null ? null : String.valueOf(cp.getLevel());
    }
}
