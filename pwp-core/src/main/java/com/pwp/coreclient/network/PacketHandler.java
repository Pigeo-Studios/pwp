package com.pwp.coreclient.network;

import com.pwp.api.net.Net;
import com.pwp.coreclient.CoreClientMod;
import com.pwp.coreclient.network.data.AdminAction;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.network.data.DataResponse;
import com.pwp.coreclient.network.data.ModerationAction;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

public class PacketHandler {

    // 2 — этап 1: PacketAction вместо PacketApiAction, новый формат LobbyStatePacket.
    // 3 — этап 2: сеть v2 (DataRequest/DataResponse, AdminAction.*), удалены мёртвые Vote*/JoinMatchPacket
    // 4: LobbyStatePacket.minPlayers (этап 4); 5: LobbyStatePacket.prepState/prepPercent/prepError (этап 5)
    // 8 (25.11.2026): слияние в pwp-core — пакеты косметики (бывший канал pwp_cosmetics:main) в конце
    // 16 (30.11.2026): кейсы — CaseData.Open/Salvage в конце
    // 17 (03.12.2026): праздничные события — EventData.Buy в конце
    // 18 (05.12.2026): слои — хвост LobbyStatePacket (layer*), AdminAction.LobbyLayer* в конце
    // 19 (05.12.2026): пати лобби (PartyData.*), кланы (ClanData.*) и турниры (TournamentData.*), docs/SOCIAL_PLAN.md
    // 20 (05.12.2026): «Соц-2» — друзья и ЛС (FriendData.*), цвет тега и вызовы кланов, настройки сообщества админу
    // (05.12.2026): «Соц-3» — ClanData.Mute/Motd/Settings/ApplyNote и ClanAdmin.Act в конце; старый клиент их не
    // шлёт — версия та же
    // 21 (11.12.2026): персонал — StaffData.Run в конце (панель F6 «Персонал», docs/STAFF_PLAN.md)
    // 22 (13.12.2026): чат PWP — ChatNet.Line (строка чата структурой) и ChatNet.Say (канал строки ввода) в конце;
    // старый клиент не знает Line — версия выше
    // (13.12.2026): «Ищу пати» — PartyData.Lfg в конце; старый клиент его не шлёт — версия та же
    // 24 (18.12.2026): ReportData.Claim — флаг force («Перехватить» в F6 «Обращения»), формат пакета изменился
    private static final String PROTOCOL_VERSION = "24";
    public static final SimpleChannel INSTANCE = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(CoreClientMod.MODID, "network"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals);

    private static int id = 0;

    public static void register() {
        // дорогие пакеты (вход в матч, пати, кланы, турниры — рассылки и запросы в core) — 4 в секунду на игрока
        com.pwp.api.net.PacketFloodGuard.markCostly(
                JoinMatchServerPacket.class,
                com.pwp.coreclient.network.data.PartyData.class,
                com.pwp.coreclient.network.data.ClanData.class,
                com.pwp.coreclient.network.data.TournamentData.class);
        // старые registerMessage — с направлением: Forge проверяет его до decode (без него сервер разбирал
        // LobbyStatePacket от клиента — массив длиной из пакета; проверка безопасности 13.12)
        // S→C: переход на другой сервер (лобби ↔ матч)
        INSTANCE.registerMessage(
                id++,
                ConnectToServerPacket.class,
                ConnectToServerPacket::encode,
                ConnectToServerPacket::decode,
                ConnectToServerPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        // S→C: авторитетное состояние лобби для GUI
        INSTANCE.registerMessage(
                id++,
                LobbyStatePacket.class,
                LobbyStatePacket::encode,
                LobbyStatePacket::decode,
                LobbyStatePacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        // Сеть v2 (record-DTO, проверка на сервере). Новые пакеты — только в конец.
        Net.Registrar v2 = new Net.Registrar(INSTANCE, id)
                .c2s(JoinMatchServerPacket.class, JoinMatchServerPacket::encode, JoinMatchServerPacket::decode)
                .c2s(DataRequest.class, DataRequest::encode, DataRequest::decode)
                .s2c(DataResponse.class, DataResponse::encode, DataResponse::decode)
                .c2s(AdminAction.SaveSkin.class, AdminAction.SaveSkin::encode, AdminAction.SaveSkin::decode)
                .c2s(AdminAction.DeleteSkin.class, AdminAction.DeleteSkin::encode, AdminAction.DeleteSkin::decode)
                .c2s(
                        AdminAction.DeleteFactionVehicle.class,
                        AdminAction.DeleteFactionVehicle::encode,
                        AdminAction.DeleteFactionVehicle::decode)
                // этап 2: админ-панель, вкладка «Лобби»
                .c2s(
                        AdminAction.LobbyStartVote.class,
                        AdminAction.LobbyStartVote::encode,
                        AdminAction.LobbyStartVote::decode)
                .c2s(
                        AdminAction.LobbyStopVote.class,
                        AdminAction.LobbyStopVote::encode,
                        AdminAction.LobbyStopVote::decode)
                .c2s(
                        AdminAction.LobbySaveSettings.class,
                        AdminAction.LobbySaveSettings::encode,
                        AdminAction.LobbySaveSettings::decode)
                // уровень доступа (AccessSync) и вкладка «Модерация»
                .s2c(AccessLevelPacket.class, AccessLevelPacket::encode, AccessLevelPacket::decode)
                .c2s(ModerationAction.Kick.class, ModerationAction.Kick::encode, ModerationAction.Kick::decode)
                .c2s(ModerationAction.Ban.class, ModerationAction.Ban::encode, ModerationAction.Ban::decode)
                .c2s(ModerationAction.Warn.class, ModerationAction.Warn::encode, ModerationAction.Warn::decode)
                .c2s(
                        ModerationAction.VoiceMute.class,
                        ModerationAction.VoiceMute::encode,
                        ModerationAction.VoiceMute::decode)
                .c2s(
                        ModerationAction.TeamJoin.class,
                        ModerationAction.TeamJoin::encode,
                        ModerationAction.TeamJoin::decode)
                .c2s(
                        ModerationAction.ClearTeamkill.class,
                        ModerationAction.ClearTeamkill::encode,
                        ModerationAction.ClearTeamkill::decode)
                // 19.11.2026 (протокол 7): игроки в админ-панели, сервер, объявления
                .c2s(
                        ModerationAction.Teleport.class,
                        ModerationAction.Teleport::encode,
                        ModerationAction.Teleport::decode)
                .c2s(
                        ModerationAction.Spectate.class,
                        ModerationAction.Spectate::encode,
                        ModerationAction.Spectate::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ServerAdmin.Announce.class,
                        com.pwp.coreclient.network.data.ServerAdmin.Announce::encode,
                        com.pwp.coreclient.network.data.ServerAdmin.Announce::decode);
        // 8: косметика (раньше — свой канал pwp_cosmetics:main)
        id = com.pwp.cosmetics.CosmeticsMod.registerPackets(INSTANCE, v2.nextId());
        // 8: игровой магазин за Coins (этап 8 ROADMAP)
        id = new Net.Registrar(INSTANCE, id)
                .c2s(
                        com.pwp.coreclient.network.data.ShopData.Buy.class,
                        com.pwp.coreclient.network.data.ShopData.Buy::encode,
                        com.pwp.coreclient.network.data.ShopData.Buy::decode)
                .nextId();
        // 9: жалобы игроков (этап 10a)
        id = new Net.Registrar(INSTANCE, id)
                .c2s(
                        com.pwp.coreclient.network.data.ReportData.Send.class,
                        com.pwp.coreclient.network.data.ReportData.Send::encode,
                        com.pwp.coreclient.network.data.ReportData.Send::decode)
                .nextId();
        // 10 (26.11.2026): мут текстового чата из F6 (аудит админ-панели)
        id = new Net.Registrar(INSTANCE, id)
                .c2s(
                        ModerationAction.ChatMute.class,
                        ModerationAction.ChatMute::encode,
                        ModerationAction.ChatMute::decode)
                .nextId();
        // 11 (30.11.2026): «Баг или идея» из «Меню PWP» (этап 7 беты)
        id = new Net.Registrar(INSTANCE, id)
                .c2s(
                        com.pwp.coreclient.network.data.ProgressData.SendFeedback.class,
                        com.pwp.coreclient.network.data.ProgressData.SendFeedback::encode,
                        com.pwp.coreclient.network.data.ProgressData.SendFeedback::decode)
                .nextId();
        // 12 (30.11.2026): админ-экран «Косметика» — предмет каталога с ценой в Coins, выдача (этап 8 беты)
        id = new Net.Registrar(INSTANCE, id)
                .c2s(
                        com.pwp.coreclient.network.data.CosmeticAdmin.SaveItem.class,
                        com.pwp.coreclient.network.data.CosmeticAdmin.SaveItem::encode,
                        com.pwp.coreclient.network.data.CosmeticAdmin.SaveItem::decode)
                .c2s(
                        com.pwp.coreclient.network.data.CosmeticAdmin.Grant.class,
                        com.pwp.coreclient.network.data.CosmeticAdmin.Grant::encode,
                        com.pwp.coreclient.network.data.CosmeticAdmin.Grant::decode)
                .nextId();
        // 13 (30.11.2026): обращения — «позвать админа», дописка, взять в работу, ответить, закрыть с вердиктом
        // (старое закрытие по одной жалобе убрано)
        id = new Net.Registrar(INSTANCE, id)
                .c2s(
                        com.pwp.coreclient.network.data.ReportData.Help.class,
                        com.pwp.coreclient.network.data.ReportData.Help::encode,
                        com.pwp.coreclient.network.data.ReportData.Help::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ReportData.Follow.class,
                        com.pwp.coreclient.network.data.ReportData.Follow::encode,
                        com.pwp.coreclient.network.data.ReportData.Follow::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ReportData.Claim.class,
                        com.pwp.coreclient.network.data.ReportData.Claim::encode,
                        com.pwp.coreclient.network.data.ReportData.Claim::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ReportData.Reply.class,
                        com.pwp.coreclient.network.data.ReportData.Reply::encode,
                        com.pwp.coreclient.network.data.ReportData.Reply::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ReportData.Resolve.class,
                        com.pwp.coreclient.network.data.ReportData.Resolve::encode,
                        com.pwp.coreclient.network.data.ReportData.Resolve::decode)
                .nextId();
        // 14 (30.11.2026): визуалы основателя — у кого горят крылья, нимб и печать
        id = new Net.Registrar(INSTANCE, id)
                .s2c(
                        com.pwp.cosmetics.network.FounderFxPacket.class,
                        com.pwp.cosmetics.network.FounderFxPacket::encode,
                        com.pwp.cosmetics.network.FounderFxPacket::decode)
                .nextId();
        // 15 (30.11.2026): «Баг или идея» со связью; ответ и статус от админа
        id = new Net.Registrar(INSTANCE, id)
                .c2s(
                        com.pwp.coreclient.network.data.FeedbackData.Answer.class,
                        com.pwp.coreclient.network.data.FeedbackData.Answer::encode,
                        com.pwp.coreclient.network.data.FeedbackData.Answer::decode)
                .c2s(
                        com.pwp.coreclient.network.data.FeedbackData.Follow.class,
                        com.pwp.coreclient.network.data.FeedbackData.Follow::encode,
                        com.pwp.coreclient.network.data.FeedbackData.Follow::decode)
                .nextId();
        // 16 (30.11.2026): кейсы за Coins — открыть, распылить; админ-форма кейсов (docs/SKINS_CASES_PLAN.md)
        id = new Net.Registrar(INSTANCE, id)
                .c2s(
                        com.pwp.cosmetics.CaseData.Open.class,
                        com.pwp.cosmetics.CaseData.Open::encode,
                        com.pwp.cosmetics.CaseData.Open::decode)
                .c2s(
                        com.pwp.cosmetics.CaseData.Salvage.class,
                        com.pwp.cosmetics.CaseData.Salvage::encode,
                        com.pwp.cosmetics.CaseData.Salvage::decode)
                .c2s(
                        com.pwp.coreclient.network.data.CaseAdmin.Save.class,
                        com.pwp.coreclient.network.data.CaseAdmin.Save::encode,
                        com.pwp.coreclient.network.data.CaseAdmin.Save::decode)
                .nextId();
        // 17 (03.12.2026): праздничные события — покупка в магазине дня / на «Ночном рынке»
        id = new Net.Registrar(INSTANCE, id)
                .c2s(
                        com.pwp.cosmetics.EventData.Buy.class,
                        com.pwp.cosmetics.EventData.Buy::encode,
                        com.pwp.cosmetics.EventData.Buy::decode)
                .nextId();
        // 18 (05.12.2026): слои лобби — F6 → «Лобби» → «Слои» (docs/LAYERS_PLAN.md)
        id = new Net.Registrar(INSTANCE, id)
                .c2s(AdminAction.LobbyLayer.class, AdminAction.LobbyLayer::encode, AdminAction.LobbyLayer::decode)
                .nextId();
        // 19 (05.12.2026): пати лобби — создать, позвать, ответ, код, выйти, исключить, лидер, новый код, распустить,
        // «по одному» в очереди
        id = new Net.Registrar(INSTANCE, id)
                .c2s(
                        com.pwp.coreclient.network.data.PartyData.Create.class,
                        com.pwp.coreclient.network.data.PartyData.Create::encode,
                        com.pwp.coreclient.network.data.PartyData.Create::decode)
                .c2s(
                        com.pwp.coreclient.network.data.PartyData.Invite.class,
                        com.pwp.coreclient.network.data.PartyData.Invite::encode,
                        com.pwp.coreclient.network.data.PartyData.Invite::decode)
                .c2s(
                        com.pwp.coreclient.network.data.PartyData.Answer.class,
                        com.pwp.coreclient.network.data.PartyData.Answer::encode,
                        com.pwp.coreclient.network.data.PartyData.Answer::decode)
                .c2s(
                        com.pwp.coreclient.network.data.PartyData.JoinCode.class,
                        com.pwp.coreclient.network.data.PartyData.JoinCode::encode,
                        com.pwp.coreclient.network.data.PartyData.JoinCode::decode)
                .c2s(
                        com.pwp.coreclient.network.data.PartyData.Leave.class,
                        com.pwp.coreclient.network.data.PartyData.Leave::encode,
                        com.pwp.coreclient.network.data.PartyData.Leave::decode)
                .c2s(
                        com.pwp.coreclient.network.data.PartyData.Kick.class,
                        com.pwp.coreclient.network.data.PartyData.Kick::encode,
                        com.pwp.coreclient.network.data.PartyData.Kick::decode)
                .c2s(
                        com.pwp.coreclient.network.data.PartyData.Promote.class,
                        com.pwp.coreclient.network.data.PartyData.Promote::encode,
                        com.pwp.coreclient.network.data.PartyData.Promote::decode)
                .c2s(
                        com.pwp.coreclient.network.data.PartyData.NewCode.class,
                        com.pwp.coreclient.network.data.PartyData.NewCode::encode,
                        com.pwp.coreclient.network.data.PartyData.NewCode::decode)
                .c2s(
                        com.pwp.coreclient.network.data.PartyData.Disband.class,
                        com.pwp.coreclient.network.data.PartyData.Disband::encode,
                        com.pwp.coreclient.network.data.PartyData.Disband::decode)
                .c2s(
                        com.pwp.coreclient.network.data.PartyData.Split.class,
                        com.pwp.coreclient.network.data.PartyData.Split::encode,
                        com.pwp.coreclient.network.data.PartyData.Split::decode)
                .nextId();
        // 19 (05.12.2026): кланы — создать, позвать, заявка, ответ, боец, выйти, распустить, описание, переименовать,
        // чат
        id = new Net.Registrar(INSTANCE, id)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Create.class,
                        com.pwp.coreclient.network.data.ClanData.Create::encode,
                        com.pwp.coreclient.network.data.ClanData.Create::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Invite.class,
                        com.pwp.coreclient.network.data.ClanData.Invite::encode,
                        com.pwp.coreclient.network.data.ClanData.Invite::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Apply.class,
                        com.pwp.coreclient.network.data.ClanData.Apply::encode,
                        com.pwp.coreclient.network.data.ClanData.Apply::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Answer.class,
                        com.pwp.coreclient.network.data.ClanData.Answer::encode,
                        com.pwp.coreclient.network.data.ClanData.Answer::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Member.class,
                        com.pwp.coreclient.network.data.ClanData.Member::encode,
                        com.pwp.coreclient.network.data.ClanData.Member::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Leave.class,
                        com.pwp.coreclient.network.data.ClanData.Leave::encode,
                        com.pwp.coreclient.network.data.ClanData.Leave::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Disband.class,
                        com.pwp.coreclient.network.data.ClanData.Disband::encode,
                        com.pwp.coreclient.network.data.ClanData.Disband::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Edit.class,
                        com.pwp.coreclient.network.data.ClanData.Edit::encode,
                        com.pwp.coreclient.network.data.ClanData.Edit::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Rename.class,
                        com.pwp.coreclient.network.data.ClanData.Rename::encode,
                        com.pwp.coreclient.network.data.ClanData.Rename::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Chat.class,
                        com.pwp.coreclient.network.data.ClanData.Chat::encode,
                        com.pwp.coreclient.network.data.ClanData.Chat::decode)
                .nextId();
        // 19 (05.12.2026): турниры — заявить команду, войти по коду, выйти, «В бой», судья, статус
        id = new Net.Registrar(INSTANCE, id)
                .c2s(
                        com.pwp.coreclient.network.data.TournamentData.Register.class,
                        com.pwp.coreclient.network.data.TournamentData.Register::encode,
                        com.pwp.coreclient.network.data.TournamentData.Register::decode)
                .c2s(
                        com.pwp.coreclient.network.data.TournamentData.Join.class,
                        com.pwp.coreclient.network.data.TournamentData.Join::encode,
                        com.pwp.coreclient.network.data.TournamentData.Join::decode)
                .c2s(
                        com.pwp.coreclient.network.data.TournamentData.Leave.class,
                        com.pwp.coreclient.network.data.TournamentData.Leave::encode,
                        com.pwp.coreclient.network.data.TournamentData.Leave::decode)
                .c2s(
                        com.pwp.coreclient.network.data.TournamentData.Play.class,
                        com.pwp.coreclient.network.data.TournamentData.Play::encode,
                        com.pwp.coreclient.network.data.TournamentData.Play::decode)
                .c2s(
                        com.pwp.coreclient.network.data.TournamentData.Judge.class,
                        com.pwp.coreclient.network.data.TournamentData.Judge::encode,
                        com.pwp.coreclient.network.data.TournamentData.Judge::decode)
                .c2s(
                        com.pwp.coreclient.network.data.TournamentData.SetStatus.class,
                        com.pwp.coreclient.network.data.TournamentData.SetStatus::encode,
                        com.pwp.coreclient.network.data.TournamentData.SetStatus::decode)
                .nextId();
        // 20 (05.12.2026): друзья — заявка, ответ, отозвать/удалить/разблокировать, блок, ЛС, «к другу»; кланы — цвет
        // тега, вызов, ответ, «В бой»; настройки сообщества
        id = new Net.Registrar(INSTANCE, id)
                .c2s(
                        com.pwp.coreclient.network.data.FriendData.Request.class,
                        com.pwp.coreclient.network.data.FriendData.Request::encode,
                        com.pwp.coreclient.network.data.FriendData.Request::decode)
                .c2s(
                        com.pwp.coreclient.network.data.FriendData.Answer.class,
                        com.pwp.coreclient.network.data.FriendData.Answer::encode,
                        com.pwp.coreclient.network.data.FriendData.Answer::decode)
                .c2s(
                        com.pwp.coreclient.network.data.FriendData.Touch.class,
                        com.pwp.coreclient.network.data.FriendData.Touch::encode,
                        com.pwp.coreclient.network.data.FriendData.Touch::decode)
                .c2s(
                        com.pwp.coreclient.network.data.FriendData.Block.class,
                        com.pwp.coreclient.network.data.FriendData.Block::encode,
                        com.pwp.coreclient.network.data.FriendData.Block::decode)
                .c2s(
                        com.pwp.coreclient.network.data.FriendData.Dm.class,
                        com.pwp.coreclient.network.data.FriendData.Dm::encode,
                        com.pwp.coreclient.network.data.FriendData.Dm::decode)
                .c2s(
                        com.pwp.coreclient.network.data.FriendData.JoinFriend.class,
                        com.pwp.coreclient.network.data.FriendData.JoinFriend::encode,
                        com.pwp.coreclient.network.data.FriendData.JoinFriend::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Color.class,
                        com.pwp.coreclient.network.data.ClanData.Color::encode,
                        com.pwp.coreclient.network.data.ClanData.Color::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Challenge.class,
                        com.pwp.coreclient.network.data.ClanData.Challenge::encode,
                        com.pwp.coreclient.network.data.ClanData.Challenge::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.ChallengeAnswer.class,
                        com.pwp.coreclient.network.data.ClanData.ChallengeAnswer::encode,
                        com.pwp.coreclient.network.data.ClanData.ChallengeAnswer::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.ChallengeStart.class,
                        com.pwp.coreclient.network.data.ClanData.ChallengeStart::encode,
                        com.pwp.coreclient.network.data.ClanData.ChallengeStart::decode)
                .c2s(
                        com.pwp.coreclient.network.data.SocialAdmin.Set.class,
                        com.pwp.coreclient.network.data.SocialAdmin.Set::encode,
                        com.pwp.coreclient.network.data.SocialAdmin.Set::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Mute.class,
                        com.pwp.coreclient.network.data.ClanData.Mute::encode,
                        com.pwp.coreclient.network.data.ClanData.Mute::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Motd.class,
                        com.pwp.coreclient.network.data.ClanData.Motd::encode,
                        com.pwp.coreclient.network.data.ClanData.Motd::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Settings.class,
                        com.pwp.coreclient.network.data.ClanData.Settings::encode,
                        com.pwp.coreclient.network.data.ClanData.Settings::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.ApplyNote.class,
                        com.pwp.coreclient.network.data.ClanData.ApplyNote::encode,
                        com.pwp.coreclient.network.data.ClanData.ApplyNote::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanAdmin.Act.class,
                        com.pwp.coreclient.network.data.ClanAdmin.Act::encode,
                        com.pwp.coreclient.network.data.ClanAdmin.Act::decode)
                .c2s(
                        com.pwp.coreclient.network.data.StaffData.Run.class,
                        com.pwp.coreclient.network.data.StaffData.Run::encode,
                        com.pwp.coreclient.network.data.StaffData.Run::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Style.class,
                        com.pwp.coreclient.network.data.ClanData.Style::encode,
                        com.pwp.coreclient.network.data.ClanData.Style::decode)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Emblem.class,
                        com.pwp.coreclient.network.data.ClanData.Emblem::encode,
                        com.pwp.coreclient.network.data.ClanData.Emblem::decode)
                .s2c(
                        com.pwp.coreclient.chat.ChatNet.Line.class,
                        com.pwp.coreclient.chat.ChatNet.Line::encode,
                        com.pwp.coreclient.chat.ChatNet.Line::decode)
                .c2s(
                        com.pwp.coreclient.chat.ChatNet.Say.class,
                        com.pwp.coreclient.chat.ChatNet.Say::encode,
                        com.pwp.coreclient.chat.ChatNet.Say::decode)
                .c2s(
                        com.pwp.coreclient.network.data.PartyData.Lfg.class,
                        com.pwp.coreclient.network.data.PartyData.Lfg::encode,
                        com.pwp.coreclient.network.data.PartyData.Lfg::decode)
                .nextId();
        // 23 (13.12.2026): «Поддержка PWP» — у кого эффекты лобби и какой ступени, пейнтбол лобби (docs/SUPPORT.md;
        // стреляют предметом лобби — обычный ПКМ игры, своего C→S нет)
        id = new Net.Registrar(INSTANCE, id)
                .s2c(
                        com.pwp.cosmetics.support.SupportFxPacket.class,
                        com.pwp.cosmetics.support.SupportFxPacket::encode,
                        com.pwp.cosmetics.support.SupportFxPacket::decode)
                .s2c(
                        com.pwp.cosmetics.support.PaintballPackets.Shot.class,
                        com.pwp.cosmetics.support.PaintballPackets.Shot::encode,
                        com.pwp.cosmetics.support.PaintballPackets.Shot::decode)
                .s2c(
                        com.pwp.cosmetics.support.PaintballPackets.Hit.class,
                        com.pwp.cosmetics.support.PaintballPackets.Hit::encode,
                        com.pwp.cosmetics.support.PaintballPackets.Hit::decode)
                .nextId();
        // (16.12.2026): контракт клана недели — ClanData.Contract в конце; старый клиент его не шлёт — версия та же
        id = new Net.Registrar(INSTANCE, id)
                .c2s(
                        com.pwp.coreclient.network.data.ClanData.Contract.class,
                        com.pwp.coreclient.network.data.ClanData.Contract::encode,
                        com.pwp.coreclient.network.data.ClanData.Contract::decode)
                .nextId();
    }
}
