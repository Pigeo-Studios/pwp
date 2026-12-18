package com.pigeostudios.pwp.warfare.squad;

import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.item.ModItems;
import com.pigeostudios.pwp.warfare.match.FireteamRules;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketNotification;
import com.pigeostudios.pwp.warfare.network.PacketRequestKitMenu;
import com.pigeostudios.pwp.warfare.network.ResupplyHandler;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.util.PlayerFeedback;
import java.util.ArrayList;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraftforge.network.PacketDistributor;

// Пакет управления отрядом: создание, вступление, выход, кик, повышение, блокировка
// Содержит всю логику работы с отделениями игроков
/**
 * Логика действий отряда (создать/вступить/выйти/кик/повысить/закрыть/огневые группы/распустить).
 * Сетевые пакеты — {@link SquadPackets} (по пакету на действие); общие помощники — ниже.
 */
public final class SquadActions {
    private static final String[] NATO_ALPHABET = new String[] {
        "Alpha",
        "Bravo",
        "Charlie",
        "Delta",
        "Echo",
        "Foxtrot",
        "Golf",
        "Hotel",
        "India",
        "Juliett",
        "Kilo",
        "Lima",
        "Mike",
        "November",
        "Oscar",
        "Papa",
        "Quebec",
        "Romeo",
        "Sierra",
        "Tango",
        "Uniform",
        "Victor",
        "Whiskey",
        "X-ray",
        "Yankee",
        "Zulu"
    };

    private SquadActions() {}

    /** Сигнатура действия: игрок, данные мира, ник, команда игрока. */
    @FunctionalInterface
    interface Action {
        void run(ServerPlayer player, WarfareWorldData data, String pName, String pTeam);
    }

    /**
     * Общая обвязка всех действий (как в старом обработчике): игрок должен быть в команде
     * (или в креативе), после действия — сохранение мира и синхронизация отрядов в измерении.
     */
    static void perform(ServerPlayer player, Action action) {
        WarfareWorldData data = WarfareWorldData.get(player.serverLevel());
        String pName = player.getScoreboardName();
        String pTeam = player.getTeam() != null ? player.getTeam().getName() : "NEUTRAL";
        if (pTeam.equals("NEUTRAL") && !player.isCreative()) {
            PlayerFeedback.deny(player, "pwpwarfare.msg.squad.choose_team_first");
            return;
        }
        action.run(player, data, pName, pTeam);
        data.setDirty();
        PacketHandler.syncSquadsAll(data.squadRegistry.squads);
    }

    /** Действие отряда #0 (бывший PacketSquadAction action=0). */
    static void create(
            ServerPlayer player, WarfareWorldData data, String pName, String pTeam, int squadId, String stringData) {
        // не в отряде — выходить не из чего: снаряжение не трогаем (раньше «Создать отряд» стирало уже взятый кит)
        if (getPlayerSquad(pName, data) != null) leaveCurrentSquad(player, data);
        String rawName = stringData.trim();
        if (rawName.length() > 12) {
            rawName = rawName.substring(0, 12);
        }

        String finalName = rawName.isEmpty() ? getAvailableSquadName(data, pTeam) : rawName;
        int newId = 0;

        for (int i = 1; i < 1000; i++) {
            boolean idTaken = false;

            for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
                if (s.id == i) {
                    idTaken = true;
                    break;
                }
            }

            if (!idTaken) {
                newId = i;
                break;
            }
        }

        String currentDim = player.level().dimension().location().toString();
        WarfareWorldData.Squad newSquad = new WarfareWorldData.Squad(newId, finalName, pTeam, pName, currentDim);
        newSquad.members.add(pName);
        data.squadRegistry.squads.add(newSquad);
        updatePlayerTags(player, newId, true);
        if ((Boolean) WarfareConfig.AUTO_GIVE_SL_RADIO.get()) {
            giveRadio(player);
        }

        player.displayClientMessage(
                Component.translatable("pwpwarfare.msg.squad.created", finalName)
                        .withStyle(ChatFormatting.GOLD),
                true);
        onBecameLeader(player, data);
        PacketRequestKitMenu.sendKitMenu(player, data);
        com.pigeostudios.pwp.warfare.social.PartyMatch.onSquadChanged(player);
    }

    /** Действие отряда #1 (бывший PacketSquadAction action=1). */
    static void join(
            ServerPlayer player, WarfareWorldData data, String pName, String pTeam, int squadId, String stringData) {
        join(player, data, pName, pTeam, squadId, false);
    }

    /**
     * Вступить в отряд своей команды. {@code invited} — по приглашению лидера ({@link SquadInviteService}): замок
     * отряда не мешает (друг попадает в закрытый отряд друга), полный отряд — по-прежнему отказ.
     */
    static void join(
            ServerPlayer player, WarfareWorldData data, String pName, String pTeam, int squadId, boolean invited) {
        for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
            if (s.id == squadId && s.team.equalsIgnoreCase(pTeam)) {
                // уже в этом отряде: выход ниже удалил бы отряд из реестра (единственный боец) и сбросил кит
                if (s.members.contains(pName)) {
                    PlayerFeedback.info(player, "pwpwarfare.squad.quick_join.already");
                    return;
                }
                // отказ — плашкой над хотбаром (видна и в меню K), с подсказкой, что сделать
                if (s.isLocked && !invited && !player.isCreative()) {
                    PlayerFeedback.deny(player, "pwpwarfare.msg.squad.locked");
                    return;
                }

                if (s.members.size() >= com.pigeostudios.pwp.warfare.match.SquadPick.MAX_MEMBERS) {
                    PlayerFeedback.deny(player, "pwpwarfare.msg.squad.full");
                    return;
                }

                // из другого отряда — выход со сбросом кита (как раньше); без отряда — снаряжение остаётся
                if (getPlayerSquad(pName, data) != null) leaveCurrentSquad(player, data);
                s.members.add(pName);
                updatePlayerTags(player, s.id, false);
                player.displayClientMessage(
                        Component.translatable("pwpwarfare.msg.squad.joined", s.name)
                                .withStyle(ChatFormatting.GREEN),
                        true);
                int hours = leaderHours(s);
                if (hours >= 0 && !s.leader.equals(pName)) {
                    player.sendSystemMessage(
                            Component.translatable("pwpwarfare.msg.squad.leader_hours", s.leader, hours)
                                    .withStyle(ChatFormatting.GRAY));
                }
                PacketRequestKitMenu.sendKitMenu(player, data);
                com.pigeostudios.pwp.warfare.social.PartyMatch.onSquadChanged(player);
                break;
            }
        }
    }

    /**
     * «Быстро вступить»: первый открытый отряд своей команды в этом измерении со свободным местом
     * (по id), иначе — новый отряд с автоименем. Уже в отряде — ничего не меняется.
     */
    public static void quickJoin(ServerPlayer player) {
        perform(player, (pl, d, n, t) -> {
            if (getPlayerSquad(n, d) != null) {
                pl.displayClientMessage(
                        Component.translatable("pwpwarfare.squad.quick_join.already")
                                .withStyle(ChatFormatting.YELLOW),
                        true);
                return;
            }
            String dim = pl.level().dimension().location().toString();
            java.util.List<com.pigeostudios.pwp.warfare.match.SquadPick.Squad> cand = new ArrayList<>();
            for (WarfareWorldData.Squad s : d.squadRegistry.squads) {
                cand.add(new com.pigeostudios.pwp.warfare.match.SquadPick.Squad(
                        s.id,
                        s.team.equalsIgnoreCase(t),
                        s.dimension == null || s.dimension.equals(dim),
                        s.isLocked && !pl.isCreative(),
                        s.members.size()));
            }
            int best = com.pigeostudios.pwp.warfare.match.SquadPick.pick(cand);
            if (best >= 0) join(pl, d, n, t, best, "");
            else create(pl, d, n, t, 0, "");
        });
    }

    /** Болванчик ({@code bots}): в отряд из одних болванчиков своей команды со свободным местом, иначе новый. */
    public static void joinBotSquad(ServerPlayer bot) {
        perform(bot, (pl, d, n, t) -> {
            if (getPlayerSquad(n, d) != null) return;
            for (WarfareWorldData.Squad s : d.squadRegistry.squads) {
                if (s.team.equalsIgnoreCase(t)
                        && s.members.size() < com.pigeostudios.pwp.warfare.match.SquadPick.MAX_MEMBERS
                        && s.members.stream().allMatch(com.pigeostudios.pwp.warfare.bots.BotRules::isBotName)) {
                    join(pl, d, n, t, s.id, true);
                    return;
                }
            }
            create(pl, d, n, t, 0, "");
        });
    }

    /** Болванчикам в «суете»: в любой открытый чужой отряд своей команды — как нажал бы игрок. */
    public static void joinAnyOpenSquad(ServerPlayer bot, int index) {
        perform(bot, (pl, d, n, t) -> {
            var open = d.squadRegistry.squads.stream()
                    .filter(s -> s.team.equalsIgnoreCase(t) && !s.isLocked && !s.members.contains(n))
                    .filter(s -> s.members.size() < com.pigeostudios.pwp.warfare.match.SquadPick.MAX_MEMBERS)
                    .toList();
            if (!open.isEmpty()) join(pl, d, n, t, open.get(index % open.size()).id, false);
        });
    }

    /** Нажать «вступить» в отряд {@code squadId}, как игрок: замок и полный отряд — отказ с причиной. */
    public static void joinAsPlayer(ServerPlayer player, int squadId) {
        perform(player, (pl, d, n, t) -> join(pl, d, n, t, squadId, false));
    }

    /** Выйти из отряда (болванчики): сохранение и синхронизация, как у действия из меню. */
    public static void leaveOwn(ServerPlayer bot) {
        perform(bot, (pl, d, n, t) -> leaveCurrentSquad(pl, d));
    }

    /** Свой новый отряд, если игрок ещё не в отряде (админ зовёт болванчиков «ко мне в отряд»). */
    public static void createOwn(ServerPlayer player) {
        perform(player, (pl, d, n, t) -> {
            if (getPlayerSquad(n, d) == null) create(pl, d, n, t, 0, "");
        });
    }

    /** Вступить в отряд по решению админа: замок не мешает, полный отряд — отказ. */
    public static void joinInvited(ServerPlayer player, int squadId) {
        perform(player, (pl, d, n, t) -> join(pl, d, n, t, squadId, true));
    }

    /** Действие отряда #2 (бывший PacketSquadAction action=2). */
    static void leave(
            ServerPlayer player, WarfareWorldData data, String pName, String pTeam, int squadId, String stringData) {
        leaveCurrentSquad(player, data);
        player.displayClientMessage(
                Component.translatable("pwpwarfare.msg.squad.left").withStyle(ChatFormatting.YELLOW), true);
        PacketRequestKitMenu.sendKitMenu(player, data);
    }

    /** Действие отряда #3 (бывший PacketSquadAction action=3). */
    static void kick(
            ServerPlayer player, WarfareWorldData data, String pName, String pTeam, int squadId, String stringData) {
        WarfareWorldData.Squad targetSquad = null;

        for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
            if (s.id == squadId) {
                targetSquad = s;
                break;
            }
        }

        if (targetSquad != null) {
            String targetName = stringData;
            ServerPlayer targetEntity = player.server.getPlayerList().getPlayerByName(targetName);
            boolean isLeaderKicking = targetSquad.leader.equals(pName) && !targetName.equals(pName);
            boolean isKickingOfflineLeader = targetName.equals(targetSquad.leader)
                    && targetEntity == null
                    && targetSquad.members.contains(pName);
            // раньше отказ был молчаливым: игрок жал «Исключить» и ничего не происходило
            if (!isLeaderKicking && !isKickingOfflineLeader) {
                PlayerFeedback.deny(
                        player,
                        targetSquad.leader.equals(pName) && targetName.equals(pName)
                                ? "pwpwarfare.msg.squad.kick_self"
                                : "pwpwarfare.msg.squad.leader_required");
                return;
            }
            if (!targetSquad.members.contains(targetName)) {
                PlayerFeedback.deny(player, "pwpwarfare.msg.squad.kick_not_member");
                return;
            }
            if ((isLeaderKicking || isKickingOfflineLeader) && targetSquad.members.remove(targetName)) {
                // исключённый уходит и из звена (раньше оставался командиром звена)
                passFireteamLead(player.server, targetSquad, targetName);
                targetSquad.removeFromFireteams(targetName);
                if (targetName.equals(targetSquad.leader) && !targetSquad.members.isEmpty()) {
                    targetSquad.leader = targetSquad.members.get(0);
                    leaderLeavesFireteam(player.server, targetSquad);
                    ServerPlayer newLeader = player.server.getPlayerList().getPlayerByName(targetSquad.leader);
                    if (newLeader != null) {
                        updatePlayerTags(newLeader, targetSquad.id, true);
                        if ((Boolean) WarfareConfig.AUTO_GIVE_SL_RADIO.get()) {
                            giveRadio(newLeader);
                        }

                        newLeader.sendSystemMessage(Component.translatable("pwpwarfare.msg.squad.new_leader_offline")
                                .withStyle(ChatFormatting.GOLD));
                        onBecameLeader(newLeader, data);
                        PacketRequestKitMenu.sendKitMenu(newLeader, data);
                    }
                }

                if (targetEntity != null) {
                    removePlayerTags(targetEntity);
                    removeRadio(targetEntity);
                    targetEntity.displayClientMessage(
                            Component.translatable("pwpwarfare.msg.squad.kicked")
                                    .withStyle(ChatFormatting.RED),
                            true);
                    PacketRequestKitMenu.sendKitMenu(targetEntity, data);
                }

                Component text = isKickingOfflineLeader
                        ? Component.translatable(
                                "pwpwarfare.msg.squad.offline_leader_removed", targetName, targetSquad.name)
                        : Component.translatable("pwpwarfare.msg.squad.member_kicked", targetName, targetSquad.name);
                // как в Squad: состав отряда — дело своей команды
                PacketHandler.tellTeam(
                        player.server, targetSquad.team, text.copy().withStyle(ChatFormatting.YELLOW));
                unlockIfTooSmall(player.server, data, targetSquad);
            }
        } else {
            PlayerFeedback.deny(player, "pwpwarfare.msg.squad.invite.squad_gone");
        }
    }

    /** Действие отряда #4 (бывший PacketSquadAction action=4). */
    static void promote(
            ServerPlayer player, WarfareWorldData data, String pName, String pTeam, int squadId, String stringData) {
        WarfareWorldData.Squad mySquad = getPlayerSquad(pName, data);
        if (mySquad != null && mySquad.leader.equals(pName)) {
            String targetName = stringData;
            // повысить себя — нечего менять (раньше лидер снимал с себя роль лидера и тут же получал её снова)
            if (mySquad.members.contains(targetName) && !targetName.equals(pName)) {
                removeRadio(player);
                mySquad.leader = targetName;
                // новый командир отряда не остаётся командиром/бойцом звена — звено следующему (как при уходе)
                leaderLeavesFireteam(player.server, mySquad);
                updatePlayerTags(player, mySquad.id, false);
                onSteppedDown(player);
                ServerPlayer target = player.server.getPlayerList().getPlayerByName(targetName);
                if (target != null) {
                    updatePlayerTags(target, mySquad.id, true);
                    if ((Boolean) WarfareConfig.AUTO_GIVE_SL_RADIO.get()) {
                        giveRadio(target);
                    }

                    mySquad.leader = targetName;
                    target.displayClientMessage(
                            Component.translatable("pwpwarfare.msg.squad.promoted_you")
                                    .withStyle(ChatFormatting.GOLD),
                            true);
                    onBecameLeader(target, data);
                    PacketRequestKitMenu.sendKitMenu(target, data);
                }

                player.sendSystemMessage(Component.translatable("pwpwarfare.msg.squad.promoted", targetName)
                        .withStyle(ChatFormatting.GOLD));
                PacketRequestKitMenu.sendKitMenu(player, data);
            }
        }
    }

    /** Действие отряда #5 (бывший PacketSquadAction action=5). */
    static void toggleLock(
            ServerPlayer player, WarfareWorldData data, String pName, String pTeam, int squadId, String stringData) {
        WarfareWorldData.Squad mySquad = getPlayerSquad(pName, data);
        if (mySquad != null && mySquad.leader.equals(pName)) {
            // как в Squad: закрыть можно от 3 бойцов (экипажи техники — исключение), открыть — всегда
            String deny = com.pigeostudios.pwp.warfare.match.SquadLock.lockDenyReason(
                    mySquad.isLocked, mySquad.members.size(), crewSquad(player.server, data, mySquad));
            if (deny != null && !player.isCreative()) {
                PlayerFeedback.deny(player, deny, com.pigeostudios.pwp.warfare.match.SquadLock.MIN_MEMBERS);
                return;
            }
            mySquad.isLocked = !mySquad.isLocked;
            String status =
                    mySquad.isLocked ? "pwpwarfare.msg.squad.status_locked" : "pwpwarfare.msg.squad.status_open";
            ChatFormatting color = mySquad.isLocked ? ChatFormatting.RED : ChatFormatting.GREEN;
            player.sendSystemMessage(Component.translatable("pwpwarfare.msg.squad.now", Component.translatable(status))
                    .withStyle(color));
        }
    }

    /**
     * Отряд экипажа ({@link com.pigeostudios.pwp.warfare.match.SquadLock#crew}): лидер онлайн в роли «только лидер», не
     * «Офицер» (командир экипажа или пилотов). Лидер офлайн — не экипаж.
     */
    static boolean crewSquad(MinecraftServer server, WarfareWorldData data, WarfareWorldData.Squad s) {
        if (server == null || s == null || s.leader == null || s.leader.isEmpty()) return false;
        ServerPlayer leader = server.getPlayerList().getPlayerByName(s.leader);
        if (leader == null) return false;
        String kit = com.pigeostudios.pwp.warfare.events.KitUtil.getEffectiveKit(leader);
        var kits = com.pigeostudios.pwp.warfare.network.KitAccess.teamKits(leader, data);
        boolean leaderOnly = kits != null
                && kit != null
                && com.pigeostudios.pwp.warfare.network.KitAccess.leaderOnly(kit, kits.get(kit));
        return com.pigeostudios.pwp.warfare.match.SquadLock.crew(kit, leaderOnly);
    }

    /** Закрытый отряд стал меньше порога замка — открыть сам и сказать лидеру (как в Squad). */
    static void unlockIfTooSmall(MinecraftServer server, WarfareWorldData data, WarfareWorldData.Squad s) {
        if (s == null || !s.isLocked || s.members.isEmpty()) return;
        if (!com.pigeostudios.pwp.warfare.match.SquadLock.autoUnlock(
                s.isLocked, s.members.size(), crewSquad(server, data, s))) return;
        s.isLocked = false;
        ServerPlayer leader = server == null ? null : server.getPlayerList().getPlayerByName(s.leader);
        PlayerFeedback.info(
                leader, "pwpwarfare.msg.squad.auto_unlocked", com.pigeostudios.pwp.warfare.match.SquadLock.MIN_MEMBERS);
    }

    /** Действие отряда #6 (бывший PacketSquadAction action=6). */
    static void setBravoLeader(
            ServerPlayer player, WarfareWorldData data, String pName, String pTeam, int squadId, String stringData) {
        WarfareWorldData.Squad mySquad = getPlayerSquad(pName, data);
        if (mySquad != null && (mySquad.leader.equals(pName) || mySquad.bravoLeader.equals(pName))) {
            String target = stringData;
            if (mySquad.members.contains(target)
                    && !mySquad.leader.equals(target)
                    && !mySquad.charlieLeader.equals(target)) {
                mySquad.removeFromFireteams(target);
                String previous = mySquad.bravoLeader;
                mySquad.bravoLeader = target;
                if (!previous.isEmpty() && !previous.equals(target) && !previous.equals(pName)) {
                    notifyMember(player.server, previous, "pwpwarfare.notify.ft.lead_taken");
                }
                if (!mySquad.bravoMembers.contains(target)) {
                    mySquad.bravoMembers.add(target);
                }

                player.sendSystemMessage(Component.translatable("pwpwarfare.msg.squad.ftl_bravo", target)
                        .withStyle(ChatFormatting.GOLD));
                if (!target.equals(pName)) notifyMember(player.server, target, "pwpwarfare.notify.ft.bravo_leader");
            }
        }
    }

    /** Действие отряда #7 (бывший PacketSquadAction action=7). */
    static void setCharlieLeader(
            ServerPlayer player, WarfareWorldData data, String pName, String pTeam, int squadId, String stringData) {
        WarfareWorldData.Squad mySquad = getPlayerSquad(pName, data);
        if (mySquad != null && (mySquad.leader.equals(pName) || mySquad.charlieLeader.equals(pName))) {
            String target = stringData;
            if (mySquad.members.contains(target)
                    && !mySquad.leader.equals(target)
                    && !mySquad.bravoLeader.equals(target)) {
                mySquad.removeFromFireteams(target);
                String previous = mySquad.charlieLeader;
                mySquad.charlieLeader = target;
                if (!previous.isEmpty() && !previous.equals(target) && !previous.equals(pName)) {
                    notifyMember(player.server, previous, "pwpwarfare.notify.ft.lead_taken");
                }
                if (!mySquad.charlieMembers.contains(target)) {
                    mySquad.charlieMembers.add(target);
                }

                player.sendSystemMessage(Component.translatable("pwpwarfare.msg.squad.ftl_charlie", target)
                        .withStyle(ChatFormatting.GOLD));
                if (!target.equals(pName)) notifyMember(player.server, target, "pwpwarfare.notify.ft.charlie_leader");
            }
        }
    }

    /** Действие отряда #8 (бывший PacketSquadAction action=8). */
    static void addToBravo(
            ServerPlayer player, WarfareWorldData data, String pName, String pTeam, int squadId, String stringData) {
        WarfareWorldData.Squad mySquad = getPlayerSquad(pName, data);
        if (mySquad != null && (mySquad.leader.equals(pName) || mySquad.bravoLeader.equals(pName))) {
            String target = stringData;
            if (mySquad.members.contains(target) && !mySquad.leader.equals(target)) {
                passFireteamLead(player.server, mySquad, target);
                mySquad.removeFromFireteams(target);
                mySquad.bravoMembers.add(target);
                if (!target.equals(pName)) notifyMember(player.server, target, "pwpwarfare.notify.ft.bravo_added");
            }
        }
    }

    /** Действие отряда #9 (бывший PacketSquadAction action=9). */
    static void addToCharlie(
            ServerPlayer player, WarfareWorldData data, String pName, String pTeam, int squadId, String stringData) {
        WarfareWorldData.Squad mySquad = getPlayerSquad(pName, data);
        if (mySquad != null && (mySquad.leader.equals(pName) || mySquad.charlieLeader.equals(pName))) {
            String target = stringData;
            if (mySquad.members.contains(target) && !mySquad.leader.equals(target)) {
                passFireteamLead(player.server, mySquad, target);
                mySquad.removeFromFireteams(target);
                mySquad.charlieMembers.add(target);
                if (!target.equals(pName)) notifyMember(player.server, target, "pwpwarfare.notify.ft.charlie_added");
            }
        }
    }

    /** Действие отряда #10 (бывший PacketSquadAction action=10). */
    static void removeFromFireteam(
            ServerPlayer player, WarfareWorldData data, String pName, String pTeam, int squadId, String stringData) {
        WarfareWorldData.Squad mySquad = getPlayerSquad(pName, data);
        if (mySquad != null) {
            String target = stringData;
            boolean canRemove = mySquad.leader.equals(pName)
                    || mySquad.bravoLeader.equals(pName) && mySquad.bravoMembers.contains(target)
                    || mySquad.charlieLeader.equals(pName) && mySquad.charlieMembers.contains(target);
            if (canRemove && (mySquad.bravoMembers.contains(target) || mySquad.charlieMembers.contains(target))) {
                passFireteamLead(player.server, mySquad, target);
                mySquad.removeFromFireteams(target);
                if (!target.equals(pName)) notifyMember(player.server, target, "pwpwarfare.notify.ft.removed");
            }
        }
    }

    /** Действие отряда #11 (бывший PacketSquadAction action=11). */
    static void disband(
            ServerPlayer player, WarfareWorldData data, String pName, String pTeam, int squadId, String stringData) {
        WarfareWorldData.Squad mySquad = getPlayerSquad(pName, data);
        if (mySquad != null && mySquad.id == squadId && mySquad.leader.equals(pName)) {
            String squadName = mySquad.name;
            for (String m : new ArrayList<>(mySquad.members)) {
                mySquad.members.remove(m);
                mySquad.removeFromFireteams(m);
                ServerPlayer mem = player.server.getPlayerList().getPlayerByName(m);
                if (mem != null) {
                    removePlayerTags(mem);
                    removeRadio(mem);
                    mem.displayClientMessage(
                            Component.translatable("pwpwarfare.msg.squad.disbanded_by_leader")
                                    .withStyle(ChatFormatting.RED),
                            true);
                    PacketRequestKitMenu.sendKitMenu(mem, data);
                }
            }
            if (mySquad.id == data.squadRegistry.blueCMDId) data.squadRegistry.blueCMDId = -1;
            if (mySquad.id == data.squadRegistry.redCMDId) data.squadRegistry.redCMDId = -1;
            data.squadRegistry.squads.remove(mySquad);
            com.pigeostudios.pwp.warfare.server.VehicleActionService.releaseOrphanClaims(player.server, data);
            player.sendSystemMessage(
                    Component.translatable("pwpwarfare.msg.squad.disbanded").withStyle(ChatFormatting.GOLD));
        }
    }

    public static String getAvailableSquadName(WarfareWorldData data, String teamName) {
        for (String natoName : NATO_ALPHABET) {
            boolean taken = false;

            for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
                if (s.team.equalsIgnoreCase(teamName) && s.name.equalsIgnoreCase(natoName)) {
                    taken = true;
                    break;
                }
            }

            if (!taken) {
                return natoName;
            }
        }

        return "Squad " + (data.squadRegistry.squads.size() + 1);
    }

    /**
     * Часы лидера отряда на сервере ({@code PlayerHours} из профиля core) или -1: лидер офлайн, бот, core был
     * недоступен — строки просто нет.
     */
    public static int leaderHours(WarfareWorldData.Squad s) {
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || s == null || s.leader == null || s.leader.isEmpty()) return -1;
        ServerPlayer leader = server.getPlayerList().getPlayerByName(s.leader);
        if (leader == null || com.pwp.api.bot.Bots.isBot(leader)) return -1;
        return com.pwp.api.core.PlayerHours.hours(leader.getUUID());
    }

    /** Ранги текущих ролей бойцов отряда (ник → уровень ≥ {@code RoleRank.BADGE_FROM}) для списка отряда. */
    public static net.minecraft.nbt.CompoundTag memberRanks(WarfareWorldData.Squad s) {
        net.minecraft.nbt.CompoundTag out = new net.minecraft.nbt.CompoundTag();
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || s == null) return out;
        for (String m : s.members) {
            ServerPlayer p = server.getPlayerList().getPlayerByName(m);
            if (p == null) continue;
            int rank = com.pwp.api.core.PlayerRoleTime.badge(
                    p.getUUID(), WarfareData.of(p).getString(WarfareKeys.CURRENT_KIT));
            if (rank > 0) out.putInt(m, rank);
        }
        return out;
    }

    /** Тост бойцу по имени (звено: назначен, добавлен, убран, передано). Офлайн — молча. */
    static void notifyMember(MinecraftServer server, String name, String key) {
        if (server == null || name == null || name.isEmpty()) return;
        ServerPlayer p = server.getPlayerList().getPlayerByName(name);
        if (p == null || p.connection == null) return;
        PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p), new PacketNotification(key, (byte) 0));
    }

    /**
     * {@code gone} перестаёт командовать звеном (ушёл, исключён, переведён, стал командиром отряда): звено переходит
     * следующему бойцу этого звена ({@code FireteamRules}), новому командиру — тост. Не командир звена — ничего.
     */
    static void passFireteamLead(MinecraftServer server, WarfareWorldData.Squad s, String gone) {
        if (s.bravoLeader.equals(gone)) {
            String next = FireteamRules.nextLeader(s.bravoMembers, gone, s.leader);
            s.bravoLeader = next != null ? next : "";
            if (next != null) notifyMember(server, next, "pwpwarfare.notify.ft.bravo_passed");
        }
        if (s.charlieLeader.equals(gone)) {
            String next = FireteamRules.nextLeader(s.charlieMembers, gone, s.leader);
            s.charlieLeader = next != null ? next : "";
            if (next != null) notifyMember(server, next, "pwpwarfare.notify.ft.charlie_passed");
        }
    }

    /** Новый командир отряда (унаследовал) не остаётся в звене: его звено — следующему бойцу. */
    private static void leaderLeavesFireteam(MinecraftServer server, WarfareWorldData.Squad s) {
        passFireteamLead(server, s, s.leader);
        s.removeFromFireteams(s.leader);
    }

    public static WarfareWorldData.Squad getPlayerSquad(String playerName, WarfareWorldData data) {
        for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
            if (s.members.contains(playerName)) {
                return s;
            }
        }

        return null;
    }

    // Выход игрока из текущего отряда: очистка данных, назначение нового лидера
    public static void leaveCurrentSquad(ServerPlayer player, WarfareWorldData data) {
        String pName = player.getScoreboardName();

        for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
            if (s.members.contains(pName)) {
                s.members.remove(pName);
                passFireteamLead(player.server, s, pName);
                s.removeFromFireteams(pName);
                String pTeam =
                        player.getTeam() != null ? player.getTeam().getName().toUpperCase() : "NEUTRAL";
                boolean voteCancelled = false;
                if (pTeam.equals("BLUE")
                        && data.squadRegistry.blueCmdVoteActive
                        && data.squadRegistry.blueCmdCandidateName.equals(pName)) {
                    data.squadRegistry.blueCmdVoteActive = false;
                    data.squadRegistry.blueCmdVotes.clear();
                    voteCancelled = true;
                } else if (pTeam.equals("RED")
                        && data.squadRegistry.redCmdVoteActive
                        && data.squadRegistry.redCmdCandidateName.equals(pName)) {
                    data.squadRegistry.redCmdVoteActive = false;
                    data.squadRegistry.redCmdVotes.clear();
                    voteCancelled = true;
                }

                if (voteCancelled) {
                    Component cancelMsg = Component.translatable("pwpwarfare.msg.cmd.cancelled_left", pName)
                            .withStyle(ChatFormatting.RED);
                    PacketHandler.tellTeam(player.server, pTeam, cancelMsg);
                }

                if (s.leader.equals(pName)) {
                    removeRadio(player);
                    if (!s.members.isEmpty()) {
                        s.leader = s.members.get(0);
                        leaderLeavesFireteam(player.server, s);
                        ServerPlayer newLeader = player.server.getPlayerList().getPlayerByName(s.leader);
                        if (newLeader != null) {
                            updatePlayerTags(newLeader, s.id, true);
                            if ((Boolean) WarfareConfig.AUTO_GIVE_SL_RADIO.get()) {
                                giveRadio(newLeader);
                            }
                            onBecameLeader(newLeader, data);
                            PacketRequestKitMenu.sendKitMenu(newLeader, data);
                        }
                    } else {
                        if (s.id == data.squadRegistry.blueCMDId) {
                            data.squadRegistry.blueCMDId = -1;
                        }

                        if (s.id == data.squadRegistry.redCMDId) {
                            data.squadRegistry.redCMDId = -1;
                        }
                    }
                }
                unlockIfTooSmall(player.server, data, s);
                break;
            }
        }

        boolean squadGone = data.squadRegistry.squads.removeIf(sx -> sx.members.isEmpty());
        // закрепления техники за распавшимся отрядом — сразу, до того как его номер возьмёт новый отряд
        if (squadGone)
            com.pigeostudios.pwp.warfare.server.VehicleActionService.releaseOrphanClaims(player.server, data);
        WarfareData.of(player).putString(WarfareKeys.CURRENT_KIT, "Unassigned");
        WarfareData.of(player).putString(WarfareKeys.PENDING_KIT, "");
        player.getInventory().clearContent();
        ResupplyHandler.clearCurios(player);
        player.inventoryMenu.broadcastChanges();
        player.containerMenu.broadcastChanges();
        removePlayerTags(player);
        // клиент должен узнать, что кита больше нет (иначе «Взять снаряжение» не появлялось — ловушка FINDINGS)
        com.pigeostudios.pwp.warfare.events.KitUtil.syncMyKit(player);
        if (!data.match.isGameStarted) {
            player.displayClientMessage(
                    Component.translatable("pwpwarfare.msg.squad.left_pregame").withStyle(ChatFormatting.YELLOW), true);
        } else {
            player.displayClientMessage(
                    Component.translatable("pwpwarfare.msg.squad.left_gear_reset")
                            .withStyle(ChatFormatting.YELLOW),
                    true);
        }

        data.setDirty();
        PacketHandler.sendToAllClients(player.serverLevel(), data);
    }

    /**
     * Игрок стал лидером отряда (создал, повышен, унаследовал). Как в Squad, лидер берёт только роль лидера: она сразу
     * ставится ожидающей ({@code PENDING_KIT}), а живым в своей главной базе — выдаётся сразу. Раньше лидер оставался
     * со «Стрелком», через 2 минуты отряд распускался, а кит всех участников стирался.
     */
    public static void onBecameLeader(ServerPlayer player, WarfareWorldData data) {
        if (player == null || player.isCreative()) return;
        String kit = com.pigeostudios.pwp.warfare.network.KitAccess.leaderKitFor(player, data);
        if (kit == null) return;
        var kits = com.pigeostudios.pwp.warfare.network.KitAccess.teamKits(player, data);
        String effective = com.pigeostudios.pwp.warfare.events.KitUtil.getEffectiveKit(player);
        if (kits != null && com.pigeostudios.pwp.warfare.network.KitAccess.leaderOnly(effective, kits.get(effective))) {
            return; // уже роль лидера (Офицер, командир пилотов или экипажа)
        }
        WarfareData.of(player).putString(WarfareKeys.PENDING_KIT, kit);
        com.pigeostudios.pwp.warfare.events.KitUtil.syncMyKit(player);
        boolean canIssue = player.isAlive()
                && !player.isSpectator()
                && !WarfareData.of(player).getBoolean(WarfareKeys.IS_DOWNED)
                && com.pigeostudios.pwp.warfare.staging.StagingService.inOwnMain(player, data);
        if (canIssue) {
            ResupplyHandler.tryApplyPendingKit(player, data);
            PlayerFeedback.info(
                    player,
                    "pwpwarfare.squad.leader_kit_issued",
                    com.pigeostudios.pwp.warfare.network.KitAccess.displayName(kit));
        } else {
            PlayerFeedback.info(
                    player,
                    "pwpwarfare.squad.leader_kit_pending",
                    com.pigeostudios.pwp.warfare.network.KitAccess.displayName(kit));
        }
    }

    /** Бывший лидер: ожидающая роль лидера ему больше не положена — выбор роли заново (рекомендация в меню). */
    static void onSteppedDown(ServerPlayer player) {
        if (player == null) return;
        WarfareWorldData data = WarfareWorldData.get(player.serverLevel());
        var kits = com.pigeostudios.pwp.warfare.network.KitAccess.teamKits(player, data);
        String pending = WarfareData.of(player).getString(WarfareKeys.PENDING_KIT);
        if (kits != null && com.pigeostudios.pwp.warfare.network.KitAccess.leaderOnly(pending, kits.get(pending))) {
            WarfareData.of(player).remove(WarfareKeys.PENDING_KIT);
            com.pigeostudios.pwp.warfare.events.KitUtil.syncMyKit(player);
        }
    }

    // Выдаёт игроку радиостанцию, если её ещё нет в инвентаре
    public static void giveRadio(ServerPlayer player) {
        if (player != null) {
            boolean hasRadio = false;

            for (ItemStack stack : player.getInventory().items) {
                if (stack.getItem() == ModItems.SQUAD_LEADER_RADIO.get()) {
                    hasRadio = true;
                    break;
                }
            }

            if (!hasRadio && player.getOffhandItem().getItem() == ModItems.SQUAD_LEADER_RADIO.get()) {
                hasRadio = true;
            }

            if (!hasRadio) {
                ItemStack radioStack = new ItemStack((ItemLike) ModItems.SQUAD_LEADER_RADIO.get());
                if (!player.getInventory().add(radioStack)) {
                    player.drop(radioStack, false);
                }
            }
        }
    }

    public static void removeRadio(ServerPlayer player) {
        if (player != null) {
            if ((Boolean) WarfareConfig.AUTO_GIVE_SL_RADIO.get()) {
                player.getInventory()
                        .clearOrCountMatchingItems(
                                p -> p.getItem() == ModItems.SQUAD_LEADER_RADIO.get(),
                                -1,
                                player.inventoryMenu.getCraftSlots());
                player.inventoryMenu.broadcastChanges();
            }
        }
    }

    public static void updatePlayerTags(ServerPlayer p, int squadId, boolean isLeader) {
        WarfareData.of(p).putInt(WarfareKeys.SQUAD_ID, squadId);
        WarfareData.of(p).putBoolean(WarfareKeys.IS_SQUAD_LEADER, isLeader);
    }

    public static void removePlayerTags(ServerPlayer p) {
        WarfareData.of(p).remove(WarfareKeys.SQUAD_ID);
        WarfareData.of(p).remove(WarfareKeys.IS_SQUAD_LEADER);
    }
}
