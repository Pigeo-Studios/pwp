package com.pigeostudios.pwp.warfare.client.admin;

import com.pigeostudios.pwp.warfare.admin.PlayerAdminPackets;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.StaffPerm;
import com.pwp.coreclient.admin.AdminPanel;
import com.pwp.coreclient.admin.ModerationTab;
import com.pwp.coreclient.gui.devtest.UiGallery;
import com.pwp.coreclient.network.data.AdminInfo;
import com.pwp.coreclient.ui.UIIcon;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Вкладки warfare в админ-панели core-client: «Матч», «Дивизии», «Боты», «Карта», «Голос» — по праву серверного
 * обработчика (adminMatch — {@code match.control}, adminDivisions — {@code content.kits}, adminBots — {@code bots},
 * voiceMutes — {@code voice.mute}) и разделу сервера match/map.
 */
@OnlyIn(Dist.CLIENT)
public final class WarfareAdminTabs {
    private WarfareAdminTabs() {}

    private static void addPlayerAction(
            String id, String key, UIIcon icon, boolean confirm, java.util.function.Function<String, Object> packet) {
        ModerationTab.addAction(new ModerationTab.ExtraAction(
                id,
                "pwpwarfare.admin.player." + key,
                icon,
                confirm,
                AccessLevel.ADMIN,
                // сервер проверяет MATCH_CONTROL (PlayerAdminPackets.run) — видимость по тому же праву
                com.pwp.api.security.StaffPerm.MATCH_CONTROL,
                name -> PacketHandler.INSTANCE.sendToServer(packet.apply(name))));
    }

    public static void register() {
        // кнопки вкладки «Игроки» (core-client): сервер warfare объявляет их в adminPlayers
        addPlayerAction(
                PlayerAdminPackets.RESET_KIT, "reset_kit", UIIcon.REPLAY, true, PlayerAdminPackets.ResetKit::new);
        addPlayerAction(
                PlayerAdminPackets.RESET_COOLDOWNS,
                "reset_cooldowns",
                UIIcon.REPLAY,
                false,
                PlayerAdminPackets.ResetCooldowns::new);
        addPlayerAction(
                PlayerAdminPackets.GIVE_LEADER,
                "give_leader",
                UIIcon.CHECK,
                false,
                n -> new PlayerAdminPackets.Leader(n, true));
        addPlayerAction(
                PlayerAdminPackets.TAKE_LEADER,
                "take_leader",
                UIIcon.CLOSE,
                true,
                n -> new PlayerAdminPackets.Leader(n, false));
        // аудит 10: отряд и техника игрока
        addPlayerAction(
                PlayerAdminPackets.SQUAD_KICK,
                "squad_kick",
                UIIcon.CLOSE,
                true,
                n -> new PlayerAdminPackets.PlayerOp(PlayerAdminPackets.SQUAD_KICK, n));
        addPlayerAction(
                PlayerAdminPackets.SQUAD_DISBAND,
                "squad_disband",
                UIIcon.CLOSE,
                true,
                n -> new PlayerAdminPackets.PlayerOp(PlayerAdminPackets.SQUAD_DISBAND, n));
        addPlayerAction(
                PlayerAdminPackets.DEMOTE_CMD,
                "demote_commander",
                UIIcon.CLOSE,
                true,
                n -> new PlayerAdminPackets.PlayerOp(PlayerAdminPackets.DEMOTE_CMD, n));
        // кнопка к /pwpwarfare makecmd: право и проверки (лидер отряда, команда) — на сервере
        addPlayerAction(
                PlayerAdminPackets.PROMOTE_CMD,
                "promote_commander",
                UIIcon.CHECK,
                true,
                n -> new PlayerAdminPackets.PlayerOp(PlayerAdminPackets.PROMOTE_CMD, n));
        addPlayerAction(
                PlayerAdminPackets.DISMOUNT,
                "dismount",
                UIIcon.BACK,
                false,
                n -> new PlayerAdminPackets.PlayerOp(PlayerAdminPackets.DISMOUNT, n));
        AdminPanel.registerTab(
                "match",
                "pwpwarfare.admin.tab.match",
                20,
                StaffPerm.MATCH_CONTROL,
                c -> new MatchAdminTab(
                        // «Сохранить навсегда» — server.persist (MatchAdminPackets)
                        c.can(StaffPerm.SERVER_PERSIST),
                        c.preview() ? AdminMatchData.fixture(UiGallery.emptyData()) : null),
                c -> c.has(AdminInfo.FEATURE_MATCH));
        // этап 6d: редактор состава дивизий фракций матча
        AdminPanel.registerTab(
                "divisions",
                "pwpwarfare.admin.tab.divisions",
                30,
                StaffPerm.CONTENT_KITS,
                c -> new DivisionAdminTab(c.preview() ? DivisionAdminTab.fixture(UiGallery.emptyData()) : null),
                c -> c.has(AdminInfo.FEATURE_MATCH));
        // голосовые муты: список со снятием (данные voiceMutes и пакет снятия — право voice.mute, VoiceMuteAdmin)
        AdminPanel.registerTab(
                "voice",
                "pwpwarfare.admin.tab.voice",
                18,
                StaffPerm.VOICE_MUTE,
                c -> new VoiceMutesTab(c.preview() ? VoiceMutesTab.fixture(UiGallery.emptyData()) : null),
                null);
        AdminPanel.registerTab(
                "bots",
                "pwpwarfare.admin.tab.bots",
                45,
                StaffPerm.BOTS,
                c -> new BotAdminTab(),
                c -> c.has(AdminInfo.FEATURE_MATCH));
        AdminPanel.registerTab(
                "map",
                "pwpwarfare.admin.tab.map",
                40,
                // данные — тот же adminMatch
                StaffPerm.MATCH_CONTROL,
                c -> new MapAdminTab(c.preview() ? AdminMatchData.fixture(UiGallery.emptyData()) : null),
                c -> c.has(AdminInfo.FEATURE_MAP));
    }
}
