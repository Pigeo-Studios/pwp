package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.match.TeamVisibility;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.Team;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.server.ServerLifecycleHooks;

// Центральный регистратор сетевых пакетов мода
// Содержит канал связи и методы отправки данных всем клиентам
public class PacketHandler {
    /**
     * Версия протокола канала. Поднимать при любом изменении состава/порядка регистраций.
     * 2 — удалён PacketApiAction (выдача любого скина по запросу клиента).
     * 3 — этап 2: запросы данных — единая система core-client (удалены PacketRequestData/
     * PacketSendData), действия отряда — по пакету на действие (network/squad).
     * 4 — PacketRespawnRequest/PacketSelectKit переведены на сеть v2 (старые регистрации удалены,
     * новые — в конце списка).
     */
    // 23 — в TeamResult секунды кулдауна смены команды (причина с секундами в меню K)
    // 24 — прикапывание мин (MineBurialService)
    // 25 — наблюдение модератора (ObserverPackets)
    // 27 — раненый видит подъём, голосование за дивизию, строка командира
    // 28 — «Режиссёр»: съёмка на ботах (DirectorPackets)
    // 29 (05.12.2026) — слой матча: небо клиенту и ПНВ (LayerSkyService)
    // 30 (05.12.2026) — «Стрельбище»: заезд по трассе и трасса водителю (RangePackets)
    // 31 (06.12.2026) — метки карты: ростер со снимком + разность позиций, id техники в SyncGameData (MapSyncService)
    // 32 (07.12.2026) — стрельбище в лобби: взять/сдать снаряжение (LobbyRangePackets)
    // 33 (07.12.2026) — имена техники на карте: id сущности и подпись пула в PacketSyncSpawners (VehicleNames)
    // 34 (11.12.2026) — спавн-бункер ФОБа: HAB и причина «спавна нет» у ФОБа в SyncGameData (FobSpawn)
    // 35 (13.12.2026) — дуэли в лобби: вызов, ответ, очередь, сдача и вызов вызванному (DuelPackets)
    private static final String PROTOCOL_VERSION = "35";

    public static final SimpleChannel INSTANCE = NetworkRegistry.newSimpleChannel(
            new ResourceLocation("pwpwarfare:main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals);

    // Регистрирует все пакеты мода с их кодеками и обработчиками.
    // Старые registerMessage — всегда с направлением (Optional.of(NetworkDirection…)): Forge проверяет его ДО decode, а
    // без него клиент слал серверу «серверный» пакет и сервер разбирал его (new String[длина от клиента] — гигабайты,
    // кэши клиента на сервере без чистки; проверка безопасности 13.12). Без направления — только пакеты, что ходят в
    // обе
    // стороны (PacketRemoveMarker, PacketRemovePath: в них только UUID).
    public static void register() {
        // дорогие пакеты (рассылают отряды, голосования, метки всей команде; правки китов) — 4 в секунду на игрока
        com.pwp.api.net.PacketFloodGuard.markCostly(
                com.pigeostudios.pwp.warfare.squad.SquadPackets.class,
                com.pigeostudios.pwp.warfare.staging.StagingPackets.QuickJoinSquad.class,
                com.pigeostudios.pwp.warfare.server.VehiclePadService.Reserve.class,
                com.pigeostudios.pwp.warfare.server.DivisionVoteService.Vote.class,
                // голосование за старт из F6 — рассылает состояние матча всем
                com.pigeostudios.pwp.warfare.admin.MatchAdminPackets.StartVote.class,
                PacketVoteAction.class,
                PacketCMDVote.class,
                PacketTeamSelect.class,
                PacketRequestCMD.class,
                PacketRadioAction.class,
                PacketPlaceMarker.class,
                PacketPlaceMapMarker.class,
                PacketPlacePath.class,
                PacketSquadMarker.class,
                PacketDebugFill.class,
                PacketSaveKit.class,
                PacketSaveFactionKit.class,
                PacketSaveFactionVehicle.class,
                PacketPasteKit.class,
                PacketPasteTeam.class);
        int id = 0;
        INSTANCE.registerMessage(
                id++,
                PacketSyncGameData.class,
                PacketSyncGameData::encode,
                PacketSyncGameData::decode,
                PacketSyncGameData::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketSyncPoint.class,
                PacketSyncPoint::encode,
                PacketSyncPoint::decode,
                PacketSyncPoint::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketDebugFill.class,
                PacketDebugFill::encode,
                PacketDebugFill::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketDebugFill::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketApplyMarker.class,
                PacketApplyMarker::encode,
                PacketApplyMarker::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketApplyMarker::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketSpawnGhost.class,
                PacketSpawnGhost::encode,
                PacketSpawnGhost::decode,
                PacketSpawnGhost::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketBuildRequest.class,
                PacketBuildRequest::encode,
                PacketBuildRequest::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketBuildRequest::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketToggleAim.class,
                PacketToggleAim::encode,
                PacketToggleAim::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketToggleAim::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketVehicleShoot.class,
                PacketVehicleShoot::encode,
                PacketVehicleShoot::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketVehicleShoot::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketRequestAmmo.class,
                PacketRequestAmmo::encode,
                PacketRequestAmmo::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketRequestAmmo::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketUpdateSpawner.class,
                PacketUpdateSpawner::encode,
                PacketUpdateSpawner::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketUpdateSpawner::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketRecoil.class,
                PacketRecoil::encode,
                PacketRecoil::decode,
                PacketRecoil::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketSyncSquads.class,
                PacketSyncSquads::encode,
                PacketSyncSquads::new,
                PacketSyncSquads::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketTeamSelect.class,
                PacketTeamSelect::encode,
                PacketTeamSelect::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketTeamSelect::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketSquadChat.class,
                PacketSquadChat::encode,
                PacketSquadChat::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketSquadChat::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketSyncMapPlayers.class,
                PacketSyncMapPlayers::encode,
                PacketSyncMapPlayers::decode,
                PacketSyncMapPlayers::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketOpenKitEditor.class,
                PacketOpenKitEditor::encode,
                PacketOpenKitEditor::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketOpenKitEditor::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketSaveKit.class,
                PacketSaveKit::encode,
                PacketSaveKit::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketSaveKit::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketRequestKitMenu.class,
                PacketRequestKitMenu::encode,
                PacketRequestKitMenu::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketRequestKitMenu::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketOpenPlayerKitMenu.class,
                PacketOpenPlayerKitMenu::encode,
                PacketOpenPlayerKitMenu::decode,
                PacketOpenPlayerKitMenu::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketRequestCrateAmmo.class,
                PacketRequestCrateAmmo::encode,
                PacketRequestCrateAmmo::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketRequestCrateAmmo::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketRequestKitData.class,
                PacketRequestKitData::encode,
                PacketRequestKitData::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketRequestKitData::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketSendKitData.class,
                PacketSendKitData::encode,
                PacketSendKitData::decode,
                PacketSendKitData::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketPasteKit.class,
                PacketPasteKit::encode,
                PacketPasteKit::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketPasteKit::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketPasteTeam.class,
                PacketPasteTeam::encode,
                PacketPasteTeam::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketPasteTeam::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketDownedAction.class,
                PacketDownedAction::encode,
                PacketDownedAction::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketDownedAction::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketSyncDownedState.class,
                PacketSyncDownedState::encode,
                PacketSyncDownedState::decode,
                PacketSyncDownedState::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketSquadMarker.class,
                PacketSquadMarker::encode,
                PacketSquadMarker::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketSquadMarker::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketPlaceMapMarker.class,
                PacketPlaceMapMarker::encode,
                PacketPlaceMapMarker::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketPlaceMapMarker::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketRadioAction.class,
                PacketRadioAction::encode,
                PacketRadioAction::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketRadioAction::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketVoteAction.class,
                PacketVoteAction::encode,
                PacketVoteAction::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketVoteAction::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketCaptureNotification.class,
                PacketCaptureNotification::encode,
                PacketCaptureNotification::decode,
                PacketCaptureNotification::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketPlacePing.class,
                PacketPlacePing::encode,
                PacketPlacePing::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketPlacePing::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketRequestCMD.class,
                PacketRequestCMD::encode,
                PacketRequestCMD::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketRequestCMD::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketCMDVote.class,
                PacketCMDVote::encode,
                PacketCMDVote::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketCMDVote::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketConfirmArtStrike.class,
                PacketConfirmArtStrike::encode,
                PacketConfirmArtStrike::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketConfirmArtStrike::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketSyncMyKit.class,
                PacketSyncMyKit::encode,
                PacketSyncMyKit::decode,
                PacketSyncMyKit::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketOpenFactionKitEditor.class,
                PacketOpenFactionKitEditor::encode,
                PacketOpenFactionKitEditor::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketOpenFactionKitEditor::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketSaveFactionKit.class,
                PacketSaveFactionKit::encode,
                PacketSaveFactionKit::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketSaveFactionKit::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketSaveFactionVehicle.class,
                PacketSaveFactionVehicle::encode,
                PacketSaveFactionVehicle::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketSaveFactionVehicle::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketVoiceActivity.class,
                PacketVoiceActivity::encode,
                PacketVoiceActivity::decode,
                PacketVoiceActivity::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketRadioVoiceActivity.class,
                PacketRadioVoiceActivity::encode,
                PacketRadioVoiceActivity::decode,
                PacketRadioVoiceActivity::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketVoiceChannelState.class,
                PacketVoiceChannelState::encode,
                PacketVoiceChannelState::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketVoiceChannelState::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketOpenVictoryScreen.class,
                PacketOpenVictoryScreen::encode,
                PacketOpenVictoryScreen::decode,
                PacketOpenVictoryScreen::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketOpenSkinInventory.class,
                PacketOpenSkinInventory::encode,
                PacketOpenSkinInventory::decode,
                PacketOpenSkinInventory::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketSyncPlayerSkin.class,
                PacketSyncPlayerSkin::encode,
                PacketSyncPlayerSkin::decode,
                PacketSyncPlayerSkin::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketVehicleDriveRequest.class,
                PacketVehicleDriveRequest::encode,
                PacketVehicleDriveRequest::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketVehicleDriveRequest::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketVehicleDriveAnswer.class,
                PacketVehicleDriveAnswer::encode,
                PacketVehicleDriveAnswer::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketVehicleDriveAnswer::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketPlaceMarker.class,
                PacketPlaceMarker::encode,
                PacketPlaceMarker::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketPlaceMarker::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketSyncMarker.class,
                PacketSyncMarker::encode,
                PacketSyncMarker::decode,
                PacketSyncMarker::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketRemoveMarker.class,
                PacketRemoveMarker::encode,
                PacketRemoveMarker::decode,
                PacketRemoveMarker::handle);
        INSTANCE.registerMessage(
                id++,
                PacketSyncSpawners.class,
                PacketSyncSpawners::encode,
                PacketSyncSpawners::decode,
                PacketSyncSpawners::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketPlacePath.class,
                PacketPlacePath::encode,
                PacketPlacePath::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketPlacePath::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        INSTANCE.registerMessage(
                id++,
                PacketSyncPath.class,
                PacketSyncPath::encode,
                PacketSyncPath::decode,
                PacketSyncPath::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketRemovePath.class,
                PacketRemovePath::encode,
                PacketRemovePath::decode,
                PacketRemovePath::handle);
        INSTANCE.registerMessage(
                id++,
                PacketMainZoneState.class,
                PacketMainZoneState::encode,
                PacketMainZoneState::decode,
                PacketMainZoneState::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        INSTANCE.registerMessage(
                id++,
                PacketNotification.class,
                PacketNotification::encode,
                PacketNotification::decode,
                PacketNotification::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        // Регистрируется ПОСЛЕДНИМ, чтобы не сдвигать индексы существующих пакетов
        // (клиенты со старым jar остаются совместимы до обновления).
        INSTANCE.registerMessage(
                id++,
                PacketVehicleStatus.class,
                PacketVehicleStatus::encode,
                PacketVehicleStatus::decode,
                PacketVehicleStatus::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        // Тоже в конец: деплой дронов (сервер -> клиент).
        INSTANCE.registerMessage(
                id++,
                PacketDroneDeployState.class,
                PacketDroneDeployState::encode,
                PacketDroneDeployState::decode,
                PacketDroneDeployState::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        // Сеть v2 (record-DTO, проверка на сервере). Новые пакеты — только в конец.
        com.pwp.api.net.Net.Registrar v2 = new com.pwp.api.net.Net.Registrar(INSTANCE, id);
        com.pigeostudios.pwp.warfare.squad.SquadPackets.register(v2);
        v2.c2s(PacketRespawnRequest.class, PacketRespawnRequest::encode, PacketRespawnRequest::decode)
                .c2s(PacketSelectKit.class, PacketSelectKit::encode, PacketSelectKit::decode);
        // этап 2: админ-панель, вкладка «Матч» (только в конец)
        com.pigeostudios.pwp.warfare.admin.MatchAdminPackets.register(v2);
        // этап 3: редактор карты (только в конец)
        com.pigeostudios.pwp.warfare.admin.MapEditorPackets.register(v2);
        // этап 4: стейджинг — состояние ожидания, ответ выбора команды, «взять снаряжение», быстрый отряд
        com.pigeostudios.pwp.warfare.staging.StagingPackets.register(v2);
        // награды за матч на экран победы (только в конец)
        com.pigeostudios.pwp.warfare.stats.RewardPackets.register(v2);
        // 19.11.2026 (протокол 7): админ-панель — действия над игроком, матч (рестарт/победа/перезагрузка)
        com.pigeostudios.pwp.warfare.admin.PlayerAdminPackets.register(v2);
        com.pigeostudios.pwp.warfare.admin.MatchAdminPackets.registerV7(v2);
        // 8 (25.11.2026): дивизия команды в админ-панели
        com.pigeostudios.pwp.warfare.admin.MatchAdminPackets.registerV8(v2);
        // 8 (25.11.2026, pwp-game): лимиты (бывший канал pwplimit:network) — в конец
        id = com.pigeostudios.pwp.limit.network.NetworkHandler.register(INSTANCE, v2.nextId());
        // 9 (26.11.2026): редактор дивизий в F6 — в самый конец
        id = com.pigeostudios.pwp.warfare.admin.DivisionAdmin.register(INSTANCE, id);
        // 9 (26.11.2026): способности командира
        id = com.pigeostudios.pwp.warfare.server.CommanderAbilities.register(INSTANCE, id);
        // 10 (26.11.2026): радиальное меню техники (этап 17a) — в конец
        id = com.pigeostudios.pwp.warfare.server.VehicleActionService.register(INSTANCE, id);
        // 11 (26.11.2026): тактическая радиалка — метка врага и запросы отряду (этап 17d)
        id = com.pigeostudios.pwp.warfare.server.TacticalActions.register(INSTANCE, id);
        // 12 (26.11.2026): ЛКМ лопатой — разобрать свою / подкопать вражескую постройку
        id = com.pigeostudios.pwp.warfare.server.ShovelService.register(INSTANCE, id);
        // 12: админ-панель — из отряда / распустить отряд / высадить из техники (аудит 10)
        id = com.pigeostudios.pwp.warfare.admin.PlayerAdminPackets.registerV12(INSTANCE, id);
        id = com.pigeostudios.pwp.warfare.admin.MatchAdminPackets.registerV12(INSTANCE, id);
        // 14 (28.11.2026): мешок с патронами — круговое меню «Пополнить / Забрать»
        id = com.pigeostudios.pwp.warfare.server.AmmoBagService.register(INSTANCE, id);
        // 15 (28.11.2026): смена роли живым у ФОБа / ящика боеприпасов / техники
        id = com.pigeostudios.pwp.warfare.server.RoleChangeService.register(INSTANCE, id);
        // 17 (29.11.2026): груз логистики в HUD сидящим в грузовике
        id = com.pigeostudios.pwp.warfare.server.LogisticsService.register(INSTANCE, id);
        // 19 (29.11.2026): резерв слота площадки за отрядом (ПКМ по площадке на карте) + номер отряда в синхронизации
        id = com.pigeostudios.pwp.warfare.server.VehiclePadService.register(INSTANCE, id);
        // 19: админ-телепорт с тактической карты (ПКМ → «Телепорт сюда»)
        id = com.pigeostudios.pwp.warfare.admin.MapTeleport.register(INSTANCE, id);
        // 20 (29.11.2026): ЛКМ лопатой по установке-сущности (миномёт, ПТРК, РЭБ, пулемёты) — разбор/подкоп
        id = com.pigeostudios.pwp.warfare.server.Emplacements.register(INSTANCE, id);
        // 20: админ — прогрузить всю карту (чанки зоны и тайлы)
        id = com.pigeostudios.pwp.warfare.admin.MatchAdminPackets.registerV20(INSTANCE, id);
        // 21 (30.11.2026): «+XP · причина» на событие матча (этап 4 «Честный вклад»)
        id = com.pigeostudios.pwp.warfare.stats.RewardPackets.registerV21(INSTANCE, id);
        // 22 (30.11.2026, этап 10 беты): «чем убит» жертве; приглашение в отряд (лидер → игрок, ответ)
        id = com.pigeostudios.pwp.warfare.server.DeathInfoService.register(INSTANCE, id);
        id = com.pigeostudios.pwp.warfare.squad.SquadInviteService.register(INSTANCE, id);
        // болванчики: вкладка «Боты» админ-панели (только C2S, старым клиентам не мешает)
        id = com.pigeostudios.pwp.warfare.bots.BotPackets.register(INSTANCE, id);
        // 24: удержание ПКМ лопатой по мине — прикопать; клиентам — «эта мина прикопана»
        id = com.pigeostudios.pwp.warfare.server.MineBurialService.register(INSTANCE, id);
        // 25 (30.11.2026): наблюдение модератора — подписка, камера, кадр игроков, пути пуль
        id = com.pigeostudios.pwp.warfare.observe.ObserverPackets.register(INSTANCE, id);
        // 26 (30.11.2026): заставка старта боя (кто против кого, дивизии, режим и карта)
        id = com.pigeostudios.pwp.warfare.server.MatchIntroService.register(INSTANCE, id);
        // 26: перетаскивание раненого — «тащишь / тебя тащат»
        id = com.pigeostudios.pwp.warfare.server.DragService.register(INSTANCE, id);
        // 26: артналёт с формой (круг / прямоугольник)
        id = com.pigeostudios.pwp.warfare.server.CommanderAbilities.registerV26(INSTANCE, id);
        // 27 (01.12.2026): раненый видит, кто и на сколько его поднимает
        id = com.pigeostudios.pwp.warfare.server.ReviveFeedback.register(INSTANCE, id);
        // 27: голосование команды за дивизию — приглашение и голос
        id = com.pigeostudios.pwp.warfare.server.DivisionVoteService.register(INSTANCE, id);
        // строка командира: сложить полномочия / снять кандидатуру (только C2S, старым клиентам не мешает)
        id = com.pigeostudios.pwp.warfare.squad.CommanderOfficeService.register(INSTANCE, id);
        // 28 (04.12.2026): «Режиссёр» — киты, экипажи, колонна, дубль, сцены, погода, поза камеры (только C2S, ADMIN)
        id = com.pigeostudios.pwp.warfare.director.DirectorPackets.register(INSTANCE, id);
        // 29 (05.12.2026): слой матча — время/погода/туман клиенту, клавиша ПНВ (docs/LAYERS_PLAN.md)
        id = com.pigeostudios.pwp.warfare.server.LayerSkyService.register(INSTANCE, id);
        // 30 (05.12.2026): «Стрельбище» — заезд по трассе и ворота водителю
        id = com.pigeostudios.pwp.warfare.server.RangePackets.register(INSTANCE, id);
        // 31 (06.12.2026): разность позиций меток карты (игроки и техника)
        id = com.pigeostudios.pwp.warfare.server.MapSyncService.register(INSTANCE, id);
        // 32 (07.12.2026): стрельбище в лобби — взять снаряжение роли, сдать (только C2S)
        id = com.pigeostudios.pwp.warfare.server.LobbyRangePackets.register(INSTANCE, id);
        // 10.12.2026: прямая рация командира отряда (нампад) — только C2S
        id = DirectVoicePacket.register(INSTANCE, id);
        // 35 (13.12.2026): дуэли 1 на 1 в комнатках лобби (DuelService)
        id = com.pigeostudios.pwp.warfare.server.DuelPackets.register(INSTANCE, id);
        // 18.12.2026: F6 — голосование за старт кнопкой, снять голосовой мут (только C2S, старым клиентам не мешает)
        id = com.pigeostudios.pwp.warfare.admin.MatchAdminPackets.registerTail(INSTANCE, id);
        // 19.12.2026: раскладка мишеней танкодрома лобби (только C2S, старым клиентам не мешает)
        id = com.pigeostudios.pwp.warfare.server.LobbyRangePackets.registerTail(INSTANCE, id);
    }

    private static String getFactionName(String currentFaction, boolean isBlue) {
        if (currentFaction != null
                && !currentFaction.equals("none")
                && !currentFaction.equals("bluefor")
                && !currentFaction.equals("redfor")) {
            return currentFaction.toUpperCase();
        } else {
            return isBlue
                    ? (String) WarfareConfig.BLUE_TEAM_CUSTOM_NAME.get()
                    : (String) WarfareConfig.RED_TEAM_CUSTOM_NAME.get();
        }
    }

    /**
     * Ник → кит для зрителя {@code viewer}: только своя команда (и игроки без команды), наблюдателю — все. Клиент
     * читает карту для своих отрядов (K, HUD отряда) и запасного скина; скин врага в поле зрения приходит отдельно —
     * {@link #broadcastPlayerSkin} по трекингу.
     */
    private static Map<String, String> getPlayerKitsMap(String viewer) {
        Map<String, String> pKits = new HashMap<>();
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (!TeamVisibility.visible(p.getTeam() != null ? p.getTeam().getName() : null, viewer)) continue;
                String current = WarfareData.of(p).getString(WarfareKeys.CURRENT_KIT);
                String pending = WarfareData.of(p).getString(WarfareKeys.PENDING_KIT);
                String displayKit = !pending.isEmpty() ? pending : current;
                pKits.put(
                        p.getScoreboardName(),
                        displayKit != null && !displayKit.isEmpty() && !displayKit.equals("Unassigned")
                                ? displayKit
                                : "Unassigned");
            }
        }

        return pKits;
    }

    /**
     * SyncGameData всем игрокам измерения: склеивается до конца тика (один пакет на измерение за тик), флаги
     * убыли и ралли — текущие ({@code events.MatchSyncBatch}).
     */
    public static void sendToAllClients(ServerLevel level, WarfareWorldData data) {
        com.pigeostudios.pwp.warfare.events.MatchSyncBatch.request(level, data);
    }

    // ------------------------------------------------------------ рассылка по командам (как в Squad)
    // Врагу не уходят ФОБы/хабы, маркеры, техника, станции, отряды и запросы арты (TeamVisibility).
    // На рассылку — не больше 3 сборок/кодирований пакета (BLUE, RED, наблюдатели/без команды),
    // готовый vanilla-пакет переиспользуется для всех игроков ключа (как PacketDistributor.ALL).

    /** Ключ видимости игрока: креатив/спектатор — наблюдатель (видит всё), иначе по scoreboard-команде. */
    public static String viewerKey(ServerPlayer p) {
        String team = p.getTeam() != null ? p.getTeam().getName() : null;
        // видеть всё — только модератор-наблюдатель (этап 12): наказанный спектатор видит свою команду
        return TeamVisibility.viewerKey(
                team,
                p.isSpectator() || p.isCreative(),
                com.pwp.api.security.PwpPermissions.has(p, com.pwp.api.security.StaffPerm.OBSERVE));
    }

    /**
     * Строка в чат только команде {@code team} и модераторам-наблюдателям (как в Squad: о своих потерях — ФОБ,
     * ралли, тикеты, отряд — враг не узнаёт). Команда пустая/нейтральная — всем. Пишется и в консоль сервера.
     */
    public static void tellTeam(MinecraftServer server, String team, net.minecraft.network.chat.Component msg) {
        if (server == null || msg == null || com.pwp.api.bot.Bots.quiet()) return;
        server.sendSystemMessage(msg);
        for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) {
            if (p.connection != null && TeamVisibility.visible(team, viewerKey(p))) p.sendSystemMessage(msg);
        }
    }

    /** SyncGameData — каждому игроку версия его команды. */
    public static void sendSync(
            Collection<ServerPlayer> targets,
            WarfareWorldData data,
            boolean blueBleed,
            boolean redBleed,
            boolean bBlocked,
            boolean rBlocked) {
        for (ServerPlayer p : targets) syncedAs.put(p.getUUID(), viewerKey(p));
        sendByViewer(targets, key -> createSyncPacket(data, blueBleed, redBleed, bBlocked, rBlocked, key));
    }

    /** Ключ видимости, с которым игроку в последний раз уходил SyncGameData (вышедшего забывает {@link #forget}). */
    private static final Map<UUID, String> syncedAs = new HashMap<>();

    /** Игрок вышел — забыть его ключ видимости (иначе карта растёт с каждым новым игроком за жизнь сервера). */
    public static void forget(UUID player) {
        syncedAs.remove(player);
    }

    /**
     * Сменил ли кто-то команду или режим наблюдателя после последней синхронизации: пакет шлётся только при
     * изменениях матча, а в нём лишь свои тикеты и метки — без досылки игрок остался бы со старыми.
     */
    public static boolean viewersChanged(Collection<ServerPlayer> players) {
        for (ServerPlayer p : players) {
            if (!viewerKey(p).equals(syncedAs.get(p.getUUID()))) return true;
        }
        return false;
    }

    /** Отряды — только своей команды (наблюдателю — все). */
    public static void syncSquads(Collection<ServerPlayer> targets, List<WarfareWorldData.Squad> squads) {
        sendByViewer(targets, key -> new PacketSyncSquads(visibleTo(squads, s -> s.team, key)));
    }

    /** Отряды всем игрокам сервера (каждому — своей команды). */
    public static void syncSquadsAll(List<WarfareWorldData.Squad> squads) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) syncSquads(server.getPlayerList().getPlayers(), squads);
    }

    /** Площадки/спавнеры техники с таймерами — только своей команды (наблюдателю — все), как в Squad. */
    public static void syncSpawners(Collection<ServerPlayer> targets, List<WarfareWorldData.SpawnerInfo> spawners) {
        sendSpawners(targets, spawners, false);
    }

    /**
     * То же, но игроку — только если его видимый список изменился с прошлой отправки (раньше — всем раз в секунду
     * без проверки). Новый игрок, респавн с новым id, смена команды — получают сразу.
     */
    public static void syncSpawnersIfChanged(
            Collection<ServerPlayer> targets, List<WarfareWorldData.SpawnerInfo> spawners) {
        sendSpawners(targets, spawners, true);
    }

    /** Байты видимого списка спавнеров, ушедшие игроку последними; слабые ключи — как LAST_POINT_SYNC. */
    private static final Map<ServerPlayer, byte[]> spawnersSent = new java.util.WeakHashMap<>();

    private static void sendSpawners(
            Collection<ServerPlayer> targets, List<WarfareWorldData.SpawnerInfo> spawners, boolean onlyChanged) {
        List<WarfareWorldData.SpawnerInfo> copy = new ArrayList<>(spawners);
        // на ключ видимости — одна сборка: содержимое (для сравнения) и готовый vanilla-пакет
        Map<String, byte[]> bytesByKey = new HashMap<>();
        Map<String, Packet<?>> packetByKey = new HashMap<>();
        for (ServerPlayer p : targets) {
            if (p.connection == null) continue;
            String key = viewerKey(p);
            byte[] now = bytesByKey.computeIfAbsent(key, k -> spawnerBytes(visibleTo(copy, s -> s.team, k)));
            if (onlyChanged && java.util.Arrays.equals(now, spawnersSent.get(p))) continue;
            Packet<?> vp = packetByKey.computeIfAbsent(
                    key,
                    k -> INSTANCE.toVanillaPacket(
                            new PacketSyncSpawners(visibleTo(copy, s -> s.team, k)), NetworkDirection.PLAY_TO_CLIENT));
            p.connection.send(vp);
            spawnersSent.put(p, now);
        }
    }

    private static byte[] spawnerBytes(List<WarfareWorldData.SpawnerInfo> visible) {
        net.minecraft.network.FriendlyByteBuf buf =
                new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            PacketSyncSpawners.encode(new PacketSyncSpawners(visible), buf);
            byte[] out = new byte[buf.readableBytes()];
            buf.readBytes(out);
            return out;
        } finally {
            buf.release();
        }
    }

    public static void syncSquadsTo(ServerPlayer player, List<WarfareWorldData.Squad> squads) {
        if (player != null) syncSquads(List.of(player), squads);
    }

    /**
     * Состояние нока: своей команде и наблюдателям — всегда (компас медика, раненые на HUD),
     * врагам — только тем, кто видит сущность (поза лежащего); при входе в обзор досылает
     * {@code DownedHandler.onStartTracking}.
     */
    public static void syncDowned(ServerPlayer subject, boolean downed) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || subject == null) return;
        PacketSyncDownedState msg = new PacketSyncDownedState(subject.getId(), downed);
        Packet<?> vp = INSTANCE.toVanillaPacket(msg, NetworkDirection.PLAY_TO_CLIENT);
        String team = subject.getTeam() != null ? subject.getTeam().getName() : null;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.connection != null && (p == subject || TeamVisibility.visible(team, viewerKey(p)))) {
                p.connection.send(vp);
            }
        }
        // враги рядом: повтор своим (они тоже трекают) безвреден — состояние идемпотентно
        INSTANCE.send(PacketDistributor.TRACKING_ENTITY.with(() -> subject), msg);
    }

    private static void sendByViewer(Collection<ServerPlayer> targets, Function<String, Object> build) {
        Map<String, Packet<?>> byKey = new HashMap<>();
        for (ServerPlayer p : targets) {
            if (p.connection == null) continue;
            Packet<?> vp = byKey.computeIfAbsent(
                    viewerKey(p), key -> INSTANCE.toVanillaPacket(build.apply(key), NetworkDirection.PLAY_TO_CLIENT));
            p.connection.send(vp);
        }
    }

    private static <T> List<T> visibleTo(List<T> list, Function<T, String> teamOf, String key) {
        if (list == null) return new ArrayList<>();
        if (TeamVisibility.ALL.equals(key)) return list;
        List<T> out = new ArrayList<>(list.size());
        for (T t : list) {
            if (TeamVisibility.visible(teamOf.apply(t), key)) out.add(t);
        }
        return out;
    }

    /**
     * Скин бойца (фракция + кит → текстура): своей команде и наблюдателю — всегда, врагу — только тем, кто его сейчас
     * видит (трекинг); вошедшему в обзор позже досылает {@code VisibilityEvents.onStartTracking}. Раньше уходил всем —
     * кит каждого врага в любой точке карты.
     */
    public static void broadcastPlayerSkin(ServerPlayer targetPlayer) {
        PacketSyncPlayerSkin packet = playerSkin(targetPlayer);
        if (packet == null) return;
        MinecraftServer server = targetPlayer.server;
        String team = targetPlayer.getTeam() != null ? targetPlayer.getTeam().getName() : null;
        Packet<?> vp = INSTANCE.toVanillaPacket(packet, NetworkDirection.PLAY_TO_CLIENT);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.connection != null && (p == targetPlayer || TeamVisibility.visible(team, viewerKey(p)))) {
                p.connection.send(vp);
            }
        }
        // враги в обзоре: повтор своим (они тоже трекают) безвреден — скин идемпотентен
        INSTANCE.send(PacketDistributor.TRACKING_ENTITY.with(() -> targetPlayer), packet);
    }

    /** Скин {@code target} одному игроку (вошёл в обзор). */
    public static void sendPlayerSkin(ServerPlayer target, ServerPlayer to) {
        PacketSyncPlayerSkin packet = playerSkin(target);
        if (packet != null && to.connection != null) INSTANCE.send(PacketDistributor.PLAYER.with(() -> to), packet);
    }

    private static PacketSyncPlayerSkin playerSkin(ServerPlayer targetPlayer) {
        if (targetPlayer == null) return null;
        UUID uuid = targetPlayer.getUUID();
        String faction = "none";
        Team team = targetPlayer.getTeam();
        if (team != null) {
            String tName = team.getName();
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                for (ServerLevel level : server.getAllLevels()) {
                    WarfareWorldData data = WarfareWorldData.get(level);
                    if (tName.equalsIgnoreCase("Blue")) {
                        faction = data.match.blueFaction;
                        break;
                    } else if (tName.equalsIgnoreCase("Red")) {
                        faction = data.match.redFaction;
                        break;
                    }
                }
            }
        }
        String kit = WarfareData.of(targetPlayer).getString(WarfareKeys.CURRENT_KIT);
        if (kit.isEmpty()) kit = "Unassigned";
        return new PacketSyncPlayerSkin(uuid, faction, kit);
    }

    private static PacketSyncGameData createSyncPacket(
            WarfareWorldData data,
            boolean blueBleed,
            boolean redBleed,
            boolean bBlocked,
            boolean rBlocked,
            String viewer) {
        // запрос арты чужой команды врагу не показываем
        var blueArt = TeamVisibility.visible("BLUE", viewer) ? data.match.artRequest("BLUE") : null;
        var redArt = TeamVisibility.visible("RED", viewer) ? data.match.artRequest("RED") : null;
        boolean hasBlue = !data.structures.blueRallies.isEmpty();
        boolean hasRed = !data.structures.redRallies.isEmpty();
        String bName = getFactionName(data.match.blueFaction, true);
        String rName = getFactionName(data.match.redFaction, false);
        int blueCount = 0, redCount = 0;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                String t = p.getTeam() != null ? p.getTeam().getName() : "";
                if (t.equalsIgnoreCase("Blue")) blueCount++;
                else if (t.equalsIgnoreCase("Red")) redCount++;
            }
        }
        return new PacketSyncGameData(
                // тикеты врага — разведданные: клиенту уходят только свои (наблюдателю — обе команды)
                TeamVisibility.tickets("BLUE", data.match.blueTickets, viewer),
                TeamVisibility.tickets("RED", data.match.redTickets, viewer),
                blueCount,
                redCount,
                // ралли есть/заблокировано, убыль тикетов — только своей команде (врагу — «нет»)
                TeamVisibility.teamValue("BLUE", hasBlue, false, viewer),
                TeamVisibility.teamValue("RED", hasRed, false, viewer),
                TeamVisibility.teamValue("BLUE", blueBleed, false, viewer),
                TeamVisibility.teamValue("RED", redBleed, false, viewer),
                data.match.respawnTimer,
                TeamVisibility.teamValue("BLUE", bBlocked, false, viewer),
                TeamVisibility.teamValue("RED", rBlocked, false, viewer),
                (Boolean) WarfareConfig.HUB_SPAWN_COSTS_MATERIALS.get(),
                (Integer) WarfareConfig.HUB_SPAWN_MATERIAL_COST.get(),
                data.match.mapCenterX,
                data.match.mapCenterZ,
                data.match.mapSizeBlocks,
                data.match.currentMapImage,
                visibleTo(data.vehicles.markedVehicles, v -> v.team, viewer),
                visibleTo(data.structures.hubs, h -> h.team, viewer),
                visibleTo(data.structures.vehicleStations, st -> st.team, viewer),
                data.match.blueFaction,
                data.match.redFaction,
                bName,
                rName,
                data.match.gameMode != null ? data.match.gameMode : "aas",
                data.match.isGameStarted,
                data.match.invasionSetupActive,
                data.match.invasionSetupTimer,
                data.match.invasionDefender != null ? data.match.invasionDefender : "RED",
                data.match.capturePoints,
                data.match.blueSpawns,
                data.match.redSpawns,
                data.match.neutralSpawns,
                getPlayerKitsMap(viewer),
                visibleTo(data.markers.activeMarkers, m -> m.team, viewer),
                data.match.voteActive,
                data.match.voteTimer,
                data.match.votes,
                // командир и голосование за него — только своей команде (врагу — «командира нет, голосования нет»)
                TeamVisibility.teamValue("BLUE", data.squadRegistry.blueCMDId, -1, viewer),
                TeamVisibility.teamValue("RED", data.squadRegistry.redCMDId, -1, viewer),
                TeamVisibility.teamValue("BLUE", data.squadRegistry.blueCmdVoteActive, false, viewer),
                TeamVisibility.teamValue("BLUE", data.squadRegistry.blueCmdCandidateName, "", viewer),
                TeamVisibility.teamValue("BLUE", data.squadRegistry.blueCmdCandidateId, -1, viewer),
                TeamVisibility.teamValue("BLUE", data.squadRegistry.blueCmdVoteTimer, 0, viewer),
                TeamVisibility.teamValue("BLUE", data.squadRegistry.blueCmdVotes, Map.<UUID, Boolean>of(), viewer),
                TeamVisibility.teamValue("RED", data.squadRegistry.redCmdVoteActive, false, viewer),
                TeamVisibility.teamValue("RED", data.squadRegistry.redCmdCandidateName, "", viewer),
                TeamVisibility.teamValue("RED", data.squadRegistry.redCmdCandidateId, -1, viewer),
                TeamVisibility.teamValue("RED", data.squadRegistry.redCmdVoteTimer, 0, viewer),
                TeamVisibility.teamValue("RED", data.squadRegistry.redCmdVotes, Map.<UUID, Boolean>of(), viewer),
                visibleTo(data.match.activeStrikes, st -> st.team, viewer),
                blueArt != null ? blueArt.pos : BlockPos.ZERO,
                redArt != null ? redArt.pos : BlockPos.ZERO,
                blueArt != null ? blueArt.timer : 0,
                redArt != null ? redArt.timer : 0,
                blueArt != null ? blueArt.requesterName : "",
                redArt != null ? redArt.requesterName : "",
                data.match.blueReady,
                data.match.redReady);
    }
}
