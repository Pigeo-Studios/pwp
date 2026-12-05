package com.pwp.coreclient;

import com.pwp.coreclient.network.PacketHandler;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Клиентская часть pwp-core (вызывается из {@link com.pwp.api.PwpCoreMod}). */
public class CoreClientMod {

    /** Неймспейс ассетов и канала (бывший modid; modid мода теперь {@code pwpcore}). */
    public static final String MODID = "pwp_core_client";

    private static final Logger log = LoggerFactory.getLogger(CoreClientMod.class);

    public CoreClientMod() {
        FMLJavaModLoadingContext.get().getModEventBus().addListener(this::commonSetup);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            ClientScreenHandler.init();
            // лобби: клавиша «Меню лобби», подсказка в HUD, тост при старте голосования
            com.pwp.coreclient.lobby.LobbyHud.init(
                    FMLJavaModLoadingContext.get().getModEventBus());
            // админ-панель: клавиша F6, состояние «я админ» (adminInfo), реестр вкладок
            com.pwp.coreclient.admin.AdminPanel.init(
                    FMLJavaModLoadingContext.get().getModEventBus());
            // настройки интерфейса: свои регистрируем сразу, файл читаем до открытия экранов
            // (настройки модов, зарегистрированные позже, подхватят значения из файла)
            com.pwp.coreclient.settings.CoreUiSettings.init();
            com.pwp.coreclient.settings.CoreUiSettings.SCREEN_SCALE.onChange(
                    com.pwp.coreclient.ui.ScreenScale::reapply);
            // «Доступность»: палитра для дальтоников и формы своих/врагов (docs/COLORBLIND.md)
            com.pwp.coreclient.gui.theme.TeamColors.init();
            // подсказки «что дальше» (этап 4): реестр + выключатель в «Интерфейсе», до загрузки файла настроек
            com.pwp.coreclient.hints.Hints.init(FMLJavaModLoadingContext.get().getModEventBus());
            com.pwp.coreclient.hints.CoreHints.register();
            // «Меню PWP» (этап 11): одно место для всех экранов
            com.pwp.coreclient.hub.CoreHubEntries.register();
            // обращения: тосты о новых и об ответах, данные экрана «Сообщество»
            com.pwp.coreclient.gui.screens.TicketNotices.init();
            // этапы 5–7 беты: кэш заданий/уровня, прогресс после матча, ответ «Баг или идея»
            com.pwp.coreclient.progress.ProgressClient.init();
            // правая колонка «Главной» лобби: уровень и задания недели (слот HomeTabRenderer.sideSlot)
            // сверху — блок «Пати» (docs/SOCIAL_PLAN.md §1.8), под ним прежняя карточка
            com.pwp.coreclient.social.ClientParty.init();
            com.pwp.coreclient.social.ClientClan.init();
            com.pwp.coreclient.social.ClientFriends.init();
            com.pwp.coreclient.social.ClientTournaments.init();
            com.pwp.coreclient.gui.screens.tabs.HomeTabRenderer.sideSlot = new com.pwp.coreclient.social.PartyHomeSlot(
                    com.pwp.coreclient.progress.LobbyProgressPanel.INSTANCE);
            com.pwp.coreclient.settings.UiSettingsFile.load();
            // тест-стенд UI (/pwpui): только -Dpwp.uitest=true или dev-окружение
            com.pwp.coreclient.gui.devtest.UiTestCommand.init();
        }
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            PacketHandler.register();
            // магазин за Coins (этап 8 ROADMAP): тип данных shop
            com.pwp.coreclient.network.data.ShopData.registerData();
            com.pwp.coreclient.network.data.ReportData.registerData();
            com.pwp.coreclient.network.data.NewsData.registerData();
            // этап 6 беты: задания недели (тип weeklyQuests)
            com.pwp.coreclient.network.data.ProgressData.registerData();
            // «Баг или идея»: свои сообщения игрока и очередь админа (типы myFeedback, adminFeedback)
            com.pwp.coreclient.network.data.FeedbackData.registerData();
            // этап 8 беты: Арсенал (тип arsenal) — своя и доступная косметика, «как получить»
            com.pwp.cosmetics.ArsenalData.registerData();
            com.pwp.cosmetics.CaseData.registerData();
            // праздничные события: магазин дня, рынок, дорожка (тип eventShop, docs/HOLIDAY_EVENTS_PLAN.md)
            com.pwp.cosmetics.EventData.registerData();
            com.pwp.coreclient.network.data.CaseAdmin.registerData();
            // пати лобби (docs/SOCIAL_PLAN.md §1): тип party
            com.pwp.coreclient.network.data.PartyData.registerData();
            com.pwp.coreclient.network.data.ClanData.registerData();
            com.pwp.coreclient.network.data.TournamentData.registerData();
            com.pwp.coreclient.network.data.FriendData.registerData();
            com.pwp.coreclient.network.data.SocialAdmin.registerData();
            com.pwp.coreclient.network.data.ClanAdmin.registerData();
        });
    }
}
