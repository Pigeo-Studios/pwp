package com.pwp.coreclient.hub;

import com.pwp.api.security.StaffPerm;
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
        PwpHub.register(PwpHub.Section.PROFILE, "stats", 10, UIIcon.PROFILE, p -> new StatsScreen(p), null, null);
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
        // праздничные события: валюта, магазин дня (как в Valorant), дорожка, задания (docs/HOLIDAY_EVENTS_PLAN.md);
        // без события карточки нет — как «Магазин» и «Кейсы» вне сети (раньше открывался пустой экран «события нет»)
        PwpHub.register(
                PwpHub.Section.PROFILE,
                "event",
                14,
                UIIcon.STAR,
                com.pwp.cosmetics.gui.EventScreen::new,
                () -> online() && com.pwp.cosmetics.gui.EventScreen.hubVisible(),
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
        // «Сообщество» одним окном (docs/CLAN_PARTY_STYLE_PLAN.md §3.1): «Главная» — все люди списком и карточка
        // выбранного; плитки друзей, пати, клана и турниров открывают свой раздел того же окна
        PwpHub.register(
                PwpHub.Section.COMMUNITY,
                "social",
                1,
                UIIcon.PROFILE,
                com.pwp.coreclient.social.SocialHubScreen::new,
                CoreHubEntries::online,
                null);
        // друзья (docs/SOCIAL_PLAN.md §6.2): кто в сети и где, личные сообщения, позвать в пати, «к другу» в матч
        PwpHub.register(
                PwpHub.Section.COMMUNITY,
                "friends",
                2,
                UIIcon.CHAT,
                p -> com.pwp.coreclient.social.SocialHub.open(com.pwp.coreclient.social.SocialHub.Section.FRIENDS, p),
                CoreHubEntries::online,
                null);
        // пати (docs/SOCIAL_PLAN.md §1): собрать друзей в лобби и идти вместе в матч, команду и отряд
        PwpHub.register(
                PwpHub.Section.COMMUNITY,
                "party",
                3,
                UIIcon.PROFILE,
                p -> com.pwp.coreclient.social.SocialHub.open(com.pwp.coreclient.social.SocialHub.Section.PARTY, p),
                CoreHubEntries::online,
                null);
        // кланы (docs/SOCIAL_PLAN.md §2): тег у ника, состав, чат клана, рейтинг сезона
        PwpHub.register(
                PwpHub.Section.COMMUNITY,
                "clan",
                4,
                UIIcon.SHIELD,
                p -> com.pwp.coreclient.social.SocialHub.open(com.pwp.coreclient.social.SocialHub.Section.CLAN, p),
                CoreHubEntries::online,
                null);
        // турниры (docs/SOCIAL_PLAN.md §3): сетка, заявка клана или сборной, «В бой», судья
        PwpHub.register(
                PwpHub.Section.COMMUNITY,
                "tournaments",
                5,
                UIIcon.STAR,
                p -> com.pwp.coreclient.social.SocialHub.open(
                        com.pwp.coreclient.social.SocialHub.Section.TOURNAMENTS, p),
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
        // «Цвета и дальтонизм» (docs/COLORBLIND.md): режим цветового зрения с предпросмотром
        PwpHub.register(
                PwpHub.Section.SETTINGS,
                "colors",
                15,
                UIIcon.SHAPE_DIAMOND,
                com.pwp.coreclient.gui.screens.ColorVisionScreen::new,
                null,
                null);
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
                // content.maps (MapEditorPackets) + раздел «Карта» сервера
                AdminPanel::mapEditorAvailable,
                null);
        // этап 8 беты: каталог косметики с ценой в Coins и выдача (игроку, всем участникам беты); права — сервер
        // (CosmeticAdmin: «Сохранить» — catalog.edit, «Выдать» — grant.cosmetic)
        PwpHub.register(
                PwpHub.Section.ADMIN,
                "cosmetics_admin",
                65,
                UIIcon.SPECIALIST,
                com.pwp.cosmetics.gui.CosmeticAdminScreen::new,
                () -> AdminPanel.can(StaffPerm.CATALOG_EDIT) || AdminPanel.can(StaffPerm.GRANT_COSMETIC),
                null);
        // настройки сообщества (docs/SOCIAL_PLAN.md §6.6): пати, кланы, друзья, Discord — значения в core для всех
        // серверов
        PwpHub.register(
                PwpHub.Section.ADMIN,
                "social_cfg",
                67,
                UIIcon.SLIDERS,
                com.pwp.coreclient.social.SocialConfigScreen::new,
                () -> AdminPanel.can(StaffPerm.SOCIAL_CONFIG),
                null);
        // модерация кланов (docs/CLAN_ROLES_PLAN.md §3): clans.moderate, кнопки сверх уровня серые с подсказкой
        PwpHub.register(
                PwpHub.Section.ADMIN,
                "clan_admin",
                68,
                UIIcon.SHIELD,
                com.pwp.coreclient.social.ClanAdminScreen::new,
                () -> AdminPanel.can(StaffPerm.CLANS_MODERATE),
                null);
        // кейсы: содержимое из каталога списком, ступень и вес кнопками, проценты сразу (без ввода id)
        PwpHub.register(
                PwpHub.Section.ADMIN,
                "cases_admin",
                66,
                UIIcon.STAR,
                com.pwp.cosmetics.gui.CaseAdminScreen::new,
                () -> AdminPanel.can(StaffPerm.CATALOG_EDIT),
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
