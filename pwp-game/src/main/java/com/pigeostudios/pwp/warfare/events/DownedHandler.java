package com.pigeostudios.pwp.warfare.events;

import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.match.CombatRules;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketSyncDownedState;
import com.pigeostudios.pwp.warfare.sound.ModSounds;
import com.pigeostudios.pwp.warfare.stats.MatchStatsTracker;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.event.TickEvent.Phase;
import net.minecraftforge.event.TickEvent.PlayerTickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent.EntityInteract;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;

@EventBusSubscriber(modid = "pwpwarfare")
// Обработчик состояния «ранен» (knockout)
// Управляет нокаутом игроков, возможностью оживления и истечением крови
public class DownedHandler {
    @SubscribeEvent
    public static void onPlayerHurt(LivingHurtEvent event) {
        // хозяин мины/C4 — и когда он уже погиб (сам урон тогда приходит без атакующего)
        ServerPlayer culprit = com.pigeostudios.pwp.warfare.util.DamageOwner.of(
                event.getSource(), event.getEntity().getServer());
        // дуэль в лобби: урон соперника проходит, нока и статистики нет — смерть ведёт DuelService
        if (com.pigeostudios.pwp.warfare.server.DuelService.duelHit(event.getEntity(), culprit)) return;
        if (!event.getEntity().level().isClientSide && event.getEntity() instanceof ServerPlayer && culprit != null) {
            WarfareWorldData data =
                    WarfareWorldData.get((ServerLevel) event.getEntity().level());
            if (!data.match.isGameStarted || data.match.isPaused) {
                event.setCanceled(true);
                return;
            }
        }
        // Track damage dealt by a player to any living entity
        if (culprit != null && culprit != event.getEntity()) {
            MatchStatsTracker.get().recordDamage(culprit, event.getAmount());
            // Tag vehicles with last damager for destruction tracking
            if (WarfareData.of(event.getEntity()).contains(WarfareKeys.TICKET_PENALTY)) {
                WarfareData.of(event.getEntity()).putString(WarfareKeys.LAST_DAMAGER, culprit.getStringUUID());
            }
        }

        if (event.getEntity() instanceof ServerPlayer player) {
            if ((Boolean) WarfareConfig.ENABLE_KNOCKOUT.get()) {
                if (!event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
                    if (!WarfareData.of(player).getBoolean(WarfareKeys.GIVING_UP)) {
                        if (WarfareData.of(player).getBoolean(WarfareKeys.IS_DOWNED)) {
                            // уже добит и ждёт своего тика: следующие пули той же очереди ничего не меняют
                            if (FINISHING.contains(player.getUUID())) {
                                event.setCanceled(true);
                                return;
                            }
                            if (culprit != null) {
                                rememberKnocker(
                                        player, culprit, event.getSource().getDirectEntity());
                            }
                            if (event.getAmount() >= player.getHealth()) {
                                // тимкилл добившему своему засчитает смерть (onKnockedDeath): он теперь
                                // последний в KNOCKED_BY — один тимкилл за убитого
                                event.setCanceled(true);
                                // не здесь: kill() внутри события урона «убивал» дважды (ещё раз — внешний hurt()),
                                // команда теряла двойные тикеты, а стрелку писались два убийства
                                FINISHING.add(player.getUUID());
                            }
                            return;
                        } else {
                            if (event.getAmount() >= player.getHealth()) {
                                if (event.getSource().is(DamageTypeTags.IS_EXPLOSION)) {
                                    return;
                                }

                                long lastRevive = WarfareData.of(player).getLong(WarfareKeys.LAST_REVIVE_TIME);
                                if (lastRevive > 0L
                                        && GameClock.worldTicks(player.level()) - lastRevive
                                                < (Integer) WarfareConfig.REVIVE_COOLDOWN_SECONDS.get() * 20) {
                                    return;
                                }

                                event.setCanceled(true);
                                // хозяин мины/C4 — DamageOwner (мина не Projectile, getEntity() не игрок): раньше нок
                                // миной писался на прошлого обидчика или ни на кого — убийство и тимкилл мимо
                                if (culprit != null) {
                                    rememberKnocker(
                                            player, culprit, event.getSource().getDirectEntity());
                                } else if (event.getSource().getEntity() instanceof Player attackingPlayer) {
                                    rememberKnocker(
                                            player,
                                            attackingPlayer,
                                            event.getSource().getDirectEntity());
                                } else if (player.getLastHurtByMob() instanceof Player lastAttacker) {
                                    rememberKnocker(player, lastAttacker, null);
                                } else {
                                    WarfareData.of(player).remove(WarfareKeys.KNOCKED_BY);
                                    WarfareData.of(player).remove(WarfareKeys.KNOCKED_DISTANCE);
                                    WarfareData.of(player).remove(WarfareKeys.KNOCKED_BY_STRIKE);
                                }

                                // «чем ранен» на экран нока и деплоя (этап 10): враг — без ника
                                com.pigeostudios.pwp.warfare.server.DeathInfoService.send(player, event.getSource());
                                if (isPunishable(
                                        culprit, player, event.getSource().getDirectEntity())) {
                                    // стрелявший должен знать, что уложил своего: его ещё можно поднять
                                    tellShooter(culprit, "pwpwarfare.teamkill.you_downed", player);
                                }
                                enterDownedState(player);
                            }
                        }
                    }
                }
            }
        }
    }

    /** Добитые, чья смерть выполнится на их ближайшем тике (в памяти). */
    private static final java.util.Set<java.util.UUID> FINISHING = new java.util.HashSet<>();

    private static boolean isAlly(ServerPlayer a, ServerPlayer b) {
        return a.getTeam() != null && b.getTeam() != null && a.getTeam().isAlliedTo(b.getTeam());
    }

    /** Урон своему, за который отвечает стрелок: не он сам, не удар командира и не по болванчику. */
    private static boolean isPunishable(
            ServerPlayer culprit, ServerPlayer victim, net.minecraft.world.entity.Entity direct) {
        return culprit != null
                && culprit != victim
                && isAlly(culprit, victim)
                && !com.pigeostudios.pwp.warfare.server.StrikeShells.isStrike(direct)
                && !com.pwp.api.bot.Bots.isBot(victim);
    }

    private static void tellShooter(ServerPlayer shooter, String key, ServerPlayer victim) {
        PlayerFeedback.deny(shooter, key, victim.getScoreboardName());
    }

    /** Кто нокнул и с какого расстояния: к моменту сдачи стрелок может быть мёртв или уже на другом конце карты. */
    private static void rememberKnocker(
            ServerPlayer victim, Player attacker, net.minecraft.world.entity.Entity direct) {
        WarfareData.of(victim).putString(WarfareKeys.KNOCKED_BY, attacker.getScoreboardName());
        WarfareData.of(victim)
                .putBoolean(
                        WarfareKeys.KNOCKED_BY_STRIKE,
                        com.pigeostudios.pwp.warfare.server.StrikeShells.isStrike(direct));
        double distance = com.pigeostudios.pwp.warfare.util.DamageOwner.isCharge(direct)
                ? 0 // мина: где хозяин — не дальность выстрела
                : attacker.distanceTo(victim);
        WarfareData.of(victim).putDouble(WarfareKeys.KNOCKED_DISTANCE, distance);
    }

    // Перевод игрока в состояние «ранен»
    public static void enterDownedState(ServerPlayer player) {
        if (player.isPassenger()) {
            player.stopRiding();
        }

        FINISHING.remove(player.getUUID());
        WarfareData.of(player).putBoolean(WarfareKeys.IS_DOWNED, true);
        WarfareData.of(player).putLong(WarfareKeys.DOWNED_TICK, GameClock.worldTicks(player.level()));
        player.setHealth(6.0F);
        player.setPose(Pose.SWIMMING);
        player.level()
                .playSound(
                        null,
                        player.getX(),
                        player.getY(),
                        player.getZ(),
                        (SoundEvent) ModSounds.PLAYER_DOWNED.get(),
                        SoundSource.PLAYERS,
                        1.5F,
                        1.0F);
        PacketHandler.syncDowned(player, true);
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent event) {
        if (event.phase == Phase.END && !event.player.level().isClientSide) {
            ServerPlayer player = (ServerPlayer) event.player;
            if (FINISHING.remove(player.getUUID()) && WarfareData.of(player).getBoolean(WarfareKeys.IS_DOWNED)) {
                forceGiveUp(player);
                return;
            }
            if (WarfareData.of(player).getBoolean(WarfareKeys.IS_DOWNED)) {
                player.setPose(Pose.SWIMMING);
                player.setDeltaMovement(0.0, player.getDeltaMovement().y, 0.0);
                long downedTick = WarfareData.of(player).getLong(WarfareKeys.DOWNED_TICK);
                long maxDownedTicks = ((Integer) WarfareConfig.MAX_DOWNED_TIME_SECONDS.get()).intValue() * 20L;
                // как в Squad: пока раненого поднимают (аптечка или бинт), кровь стоит — начало нока сдвигается на
                // тик (на паузе матча сдвиг делает MatchPauseGuard, здесь не трогаем)
                if (!MatchPauseGuard.isPaused(player.serverLevel()) && beingRevived(player)) {
                    downedTick++;
                    WarfareData.of(player).putLong(WarfareKeys.DOWNED_TICK, downedTick);
                }
                // пауза: кровь не идёт — начало нока сдвинет MatchPauseGuard при снятии паузы
                if (!MatchPauseGuard.isPaused(player.serverLevel())
                        && GameClock.worldTicks(player.level()) - downedTick >= maxDownedTicks) {
                    forceGiveUp(player);
                }
            }
            enforceBaseRestriction(player);
        }
    }

    /**
     * Принудительная смерть лежачего (истечение крови или сдача). На паузе матча урона нет ({@link MatchPauseGuard}) —
     * смерть не наступает, игрок остаётся в ноке. Если {@code kill()} всё же отменили, нок восстанавливается (иначе
     * игрок жив, не в ноке и с висящим «сдаётся»). true — игрок погиб.
     */
    public static boolean forceGiveUp(ServerPlayer player) {
        return forceGiveUp(player, false);
    }

    /**
     * То же; {@code leaving} — игрок выходит из боя (выход с сервера): смерть засчитывается и на паузе, как вне её
     * ({@link MatchPauseGuard#killThroughPause}), иначе вышедший на паузе раненый не погибал.
     */
    public static boolean forceGiveUp(ServerPlayer player, boolean leaving) {
        if (!leaving && MatchPauseGuard.isPaused(player.serverLevel())) {
            PlayerFeedback.deny(player, "pwpwarfare.pause.denied");
            return false;
        }
        player.level()
                .playSound(
                        null,
                        player.getX(),
                        player.getY(),
                        player.getZ(),
                        ModSounds.PLAYER_DOWNED.get(),
                        SoundSource.PLAYERS,
                        1.5F,
                        1.0F);
        String victimName = player.getScoreboardName();
        String killerName = WarfareData.of(player).getString(WarfareKeys.KNOCKED_BY);
        ServerLevel level = player.serverLevel();
        // на матче ванильный gamerule всегда выключен (MatchConfigLoader: «X убит Y» уходит и врагу) — своё сообщение
        // о добивании (только своей команде) там решает флаг карты showDeathMessages (hideDeathMessages)
        boolean showMessages = com.pwp.api.ServerRole.isMatchServer()
                || level.getGameRules().getBoolean(GameRules.RULE_SHOWDEATHMESSAGES);
        if (showMessages) {
            WarfareWorldData wd = WarfareWorldData.get(level);
            if (!wd.match.hideDeathMessages) {
                MutableComponent logMsg;
                if (killerName != null && !killerName.isEmpty()) {
                    logMsg = Component.translatable(
                                    "pwpwarfare.msg.downed.finished_by",
                                    Component.literal(victimName).withStyle(ChatFormatting.WHITE),
                                    Component.literal(killerName).withStyle(ChatFormatting.GOLD))
                            .withStyle(ChatFormatting.GRAY);
                } else {
                    logMsg = Component.translatable(
                                    "pwpwarfare.msg.downed.bled_out",
                                    Component.literal(victimName).withStyle(ChatFormatting.WHITE))
                            .withStyle(ChatFormatting.GRAY);
                }

                // потери — только своей команде и модератору-наблюдателю (врагу ник и момент гибели не уходят)
                String victimTeam =
                        player.getTeam() == null ? "NEUTRAL" : player.getTeam().getName();
                PacketHandler.tellTeam(player.server, victimTeam, logMsg);
            }
        }

        if (killerName != null && !killerName.isEmpty()) {
            ServerPlayer killer = player.server.getPlayerList().getPlayerByName(killerName);
            if (killer != null) {
                player.setLastHurtByPlayer(killer);
            }
        }

        WarfareData.of(player).remove(WarfareKeys.KNOCKED_BY);
        WarfareData.of(player).putBoolean(WarfareKeys.GIVING_UP, true);
        WarfareData.of(player).putBoolean(WarfareKeys.IS_DOWNED, false);
        PacketHandler.syncDowned(player, false);
        if (leaving) MatchPauseGuard.killThroughPause(player);
        else player.kill();
        if (player.isAlive()) {
            // смерть отменили (урон закрыт событием) — вернуть нок как был
            WarfareData.of(player).remove(WarfareKeys.GIVING_UP);
            WarfareData.of(player).putBoolean(WarfareKeys.IS_DOWNED, true);
            if (killerName != null && !killerName.isEmpty()) {
                WarfareData.of(player).putString(WarfareKeys.KNOCKED_BY, killerName);
            }
            PacketHandler.syncDowned(player, true);
            return false;
        }
        return true;
    }

    @SubscribeEvent
    public static void onReviveInteract(EntityInteract event) {
        if (event.getTarget() instanceof ServerPlayer target) {
            ServerPlayer medic = (ServerPlayer) event.getEntity();
            if (WarfareData.of(target).getBoolean(WarfareKeys.IS_DOWNED)) {
                if (medic.getTeam() == null
                        || target.getTeam() == null
                        || !medic.getTeam().isAlliedTo(target.getTeam())) {
                    if (!medic.level().isClientSide) {
                        medic.displayClientMessage(
                                Component.translatable("pwpwarfare.revive.enemy")
                                        .withStyle(ChatFormatting.RED),
                                true);
                    }

                    event.setCanceled(true);
                    return;
                }

                ItemStack held = medic.getItemInHand(event.getHand());

                ResourceLocation heldId = ForgeRegistries.ITEMS.getKey(held.getItem());
                if (heldId.equals(new ResourceLocation("pwp_medicine", "bandage"))) {
                    return;
                }

                String reviveItemName = (String) WarfareConfig.REVIVE_ITEM.get();
                Item reviveItem = (Item) ForgeRegistries.ITEMS.getValue(new ResourceLocation(reviveItemName));
                // Shift + ПКМ без аптечки в руке — оттащить раненого (любой боец своей команды, как в Squad)
                if (held.getItem() != reviveItem && medic.isShiftKeyDown()) {
                    event.setCanceled(true);
                    if (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND) {
                        com.pigeostudios.pwp.warfare.server.DragService.tryStart(medic, target);
                    }
                    return;
                }
                if (held.getItem() == reviveItem) {
                    event.setCanceled(true);
                    // как в Squad: поднимает только медик, удерживая предмет REVIVE_TIME_SECONDS
                    if (!CombatRules.canRevive(
                            WarfareData.of(medic).getString(WarfareKeys.CURRENT_KIT), medic.isCreative())) {
                        medic.displayClientMessage(
                                Component.translatable("pwpwarfare.revive.medic_only")
                                        .withStyle(ChatFormatting.RED),
                                true);
                        return;
                    }
                    // раненого тащат — сначала пусть отпустят (как у бинта)
                    if (com.pigeostudios.pwp.warfare.server.DragService.isDragged(target)) {
                        PlayerFeedback.deny(medic, "pwpwarfare.revive.cancelled");
                        return;
                    }
                    // сквозь стену не поднимают: честный клиент так не нацелится — без сообщения
                    if (!com.pigeostudios.pwp.warfare.util.LineOfSight.clear(medic, target)) return;
                    ReviveChannel cur = REVIVES.get(medic.getUUID());
                    if (cur != null && cur.target.equals(target.getUUID())) return; // уже поднимает
                    REVIVES.put(
                            medic.getUUID(),
                            new ReviveChannel(
                                    target.getUUID(), MatchPauseGuard.matchTicks(medic.server), event.getHand()));
                    com.pigeostudios.pwp.warfare.server.ReviveFeedback.progress(medic, target, 0);
                }
            }
        }
    }

    /**
     * Тимкилл: строка стрелку и лестница наказаний. Зовут только из смерти жертвы ({@code PlayerLifecycleEvents}):
     * убил сразу или жертва умерла из нока, в который её уложил (или где добил) союзник — как в Squad.
     */
    public static void handleTeamkill(ServerPlayer attacker, ServerPlayer victim) {
        // болванчика наказывать некого и незачем
        if (com.pwp.api.bot.Bots.isBot(attacker)) return;
        tellShooter(attacker, "pwpwarfare.teamkill.you_killed", victim);
        int teamKills = WarfareData.of(attacker).getInt(WarfareKeys.TEAM_KILLS) + 1;
        WarfareData.of(attacker).putInt(WarfareKeys.TEAM_KILLS, teamKills);

        // лестница (этап 10a): верх — бан (community.teamkillBanMinutes) или исключение из матча,
        // автожалоба модераторам на ступени ограничения, каждый тимкилл — в историю наказаний
        int banMinutes = com.pwp.api.ServerRole.settings().community().teamkillBanMinutes();
        com.pigeostudios.pwp.warfare.match.TeamkillLadder.Step step =
                com.pigeostudios.pwp.warfare.match.TeamkillLadder.step(
                        teamKills, WarfareConfig.TEAMKILL_SPECTATOR_THRESHOLD.get(), banMinutes);
        com.pwp.api.core.CoreApi.recordPunishment(
                attacker.getStringUUID(), "TEAMKILL", "teamkill #" + teamKills + " " + step, null, null);
        if (com.pigeostudios.pwp.warfare.match.TeamkillLadder.autoReport(teamKills)) {
            com.pwp.coreserver.community.ReportService.auto(
                    attacker, "teamkill", teamKills + " teamkills in this match");
        }
        if (step == com.pigeostudios.pwp.warfare.match.TeamkillLadder.Step.BAN) {
            attacker.server
                    .getPlayerList()
                    .broadcastSystemMessage(
                            Component.translatable(
                                            "pwpwarfare.message.teamkill_ban_broadcast",
                                            attacker.getScoreboardName(),
                                            banMinutes)
                                    .withStyle(ChatFormatting.RED),
                            false);
            String name = attacker.getGameProfile().getName();
            attacker.server
                    .getCommands()
                    .performPrefixedCommand(
                            attacker.server
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "pwpban " + name + " " + banMinutes + "m teamkill x" + teamKills);
            disconnectLater(attacker, Component.translatable("pwpwarfare.message.teamkill_ban_self", banMinutes));
            return;
        }
        if (step == com.pigeostudios.pwp.warfare.match.TeamkillLadder.Step.KICK) {
            // не в наблюдатели (решение владельца 07.12): наблюдатель видит всю карту и сливает её своим
            KICKED.add(attacker.getUUID());
            attacker.server
                    .getPlayerList()
                    .broadcastSystemMessage(
                            Component.translatable(
                                            "pwpwarfare.message.teamkill_kick_broadcast", attacker.getScoreboardName())
                                    .withStyle(ChatFormatting.RED),
                            false);
            disconnectLater(attacker, Component.translatable("pwpwarfare.message.teamkill_kick_self"));
            return;
        }

        if (step == com.pigeostudios.pwp.warfare.match.TeamkillLadder.Step.RESTRICT) {
            sendTeamkillWarning(attacker);
            long restrictionUntil = GameClock.worldTicks(attacker.level()) + 20L * 60L * 5L;
            WarfareData.of(attacker).putLong(WarfareKeys.BASE_RESTRICTED_UNTIL, restrictionUntil);
            PlayerFeedback.deny(attacker, "pwpwarfare.message.teamkill_restrict");
            return;
        }

        // как в Squad: случайный тимкилл — красная строка по центру (уже показана в начале), без титра на весь
        // экран; титр — только последнее предупреждение перед ограничением и сама ступень ограничения
        if (com.pigeostudios.pwp.warfare.match.TeamkillLadder.lastWarning(teamKills)) {
            sendTeamkillWarning(attacker, "pwpwarfare.message.teamkill_last_warning");
        }
    }

    private static void sendTeamkillWarning(ServerPlayer target) {
        sendTeamkillWarning(target, "pwpwarfare.message.teamkill_warn_subtitle");
    }

    private static void sendTeamkillWarning(ServerPlayer target, String subtitleKey) {
        target.connection.send(new ClientboundSetTitlesAnimationPacket(10, 140, 20));
        target.connection.send(new ClientboundSetSubtitleTextPacket(
                Component.translatable(subtitleKey).withStyle(ChatFormatting.YELLOW)));
        target.connection.send(
                new ClientboundSetTitleTextPacket(Component.translatable("pwpwarfare.msg.teamkill.warning_title")
                        .withStyle(new ChatFormatting[] {ChatFormatting.DARK_RED, ChatFormatting.BOLD})));
        target.playNotifySound(net.minecraft.sounds.SoundEvents.ANVIL_LAND, SoundSource.MASTER, 1.0F, 0.8F);
    }

    private static void enforceBaseRestriction(ServerPlayer player) {
        long restrictedUntil = WarfareData.of(player).getLong(WarfareKeys.BASE_RESTRICTED_UNTIL);
        if (restrictedUntil <= 0) return;

        if (GameClock.worldTicks(player.level()) >= restrictedUntil) {
            WarfareData.of(player).remove(WarfareKeys.BASE_RESTRICTED_UNTIL);
            player.sendSystemMessage(Component.translatable("pwpwarfare.message.teamkill_restrict_expired")
                    .withStyle(ChatFormatting.GREEN));
            return;
        }

        String teamName = player.getTeam() != null ? player.getTeam().getName().toUpperCase() : "";
        if (teamName.isEmpty()) return;

        WarfareWorldData data = WarfareWorldData.get(player.serverLevel());
        String currentDim = player.level().dimension().location().toString();

        boolean insideZone = false;
        for (WarfareWorldData.MainProtectionZone zone : data.structures.mainZones) {
            if (zone.team.equalsIgnoreCase(teamName) && zone.isInside(player.position())) {
                insideZone = true;
                break;
            }
        }

        if (insideZone) return;

        BlockPos spawn =
                teamName.equals("BLUE") ? data.match.blueSpawns.get(currentDim) : data.match.redSpawns.get(currentDim);
        if (spawn == null) return;

        player.teleportTo(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5);
        long remaining = (restrictedUntil - GameClock.worldTicks(player.level())) / 20L;
        PlayerFeedback.deny(player, "pwpwarfare.message.teamkill_restrict_remaining", remaining);
        player.playNotifySound(net.minecraft.sounds.SoundEvents.ENDERMAN_TELEPORT, SoundSource.MASTER, 1.0F, 1.0F);
    }

    /**
     * Исключённые из матча за тимкиллы (верхняя ступень без бана): обратно в этот матч не пускаем. В памяти — до
     * конца матча (процесс матча завершается вместе с ним), сброс боя — {@link #clearKicked()}.
     */
    private static final java.util.Set<java.util.UUID> KICKED = new java.util.HashSet<>();

    /** Исключён из этого матча за тимкиллы. */
    public static boolean isKickedForTeamkills(ServerPlayer player) {
        return KICKED.contains(player.getUUID());
    }

    /** Новый бой на том же сервере — исключение снято. */
    public static void clearKicked() {
        KICKED.clear();
    }

    /** Исключённый за тимкиллы перезаходит в тот же матч — снова кик. */
    @SubscribeEvent
    public static void onKickedLogin(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && isKickedForTeamkills(player)) {
            disconnectLater(player, Component.translatable("pwpwarfare.message.teamkill_kick_self"));
        }
    }

    /**
     * Кик на следующем тике: тимкилл засчитывается внутри события смерти жертвы, а выход посреди боя — тоже смерть
     * (LeaveRules), и вложенная смерть стрелка в чужом событии смерти путала бы статистику.
     */
    private static void disconnectLater(ServerPlayer player, Component reason) {
        net.minecraft.server.MinecraftServer server = player.server;
        server.tell(new net.minecraft.server.TickTask(server.getTickCount(), () -> {
            if (!player.hasDisconnected()) player.connection.disconnect(reason);
        }));
    }

    public static void clearTeamkillPunishment(ServerPlayer player) {
        WarfareData.of(player).remove(WarfareKeys.TEAM_KILLS);
        WarfareData.of(player).remove(WarfareKeys.BASE_RESTRICTED_UNTIL);
        KICKED.remove(player.getUUID());
        player.sendSystemMessage(
                Component.translatable("pwpwarfare.msg.teamkill.cleared").withStyle(ChatFormatting.GREEN));
    }

    public static void revivePlayer(ServerPlayer player) {
        WarfareData.of(player).putBoolean(WarfareKeys.IS_DOWNED, false);
        WarfareData.of(player).remove(WarfareKeys.DOWNED_TICK);
        WarfareData.of(player).remove(WarfareKeys.KNOCKED_DISTANCE);
        WarfareData.of(player).remove(WarfareKeys.GIVING_UP);
        // кто положил — только для этого нока: иначе следующий нок без стрелка (падение) засчитался бы старому стрелку
        WarfareData.of(player).remove(WarfareKeys.KNOCKED_BY);
        WarfareData.of(player).remove(WarfareKeys.KNOCKED_BY_STRIKE);
        WarfareData.of(player).putLong(WarfareKeys.LAST_REVIVE_TIME, GameClock.worldTicks(player.level()));
        player.setHealth(2.0F);
        player.setPose(Pose.STANDING);
        PacketHandler.syncDowned(player, false);
        // как в Squad: поднятый — «ранен» (1 сердце, регенерации нет, повторный нок вскоре — смерть)
        com.pwp.api.util.PlayerFeedback.info(
                player, "pwpwarfare.revive.wounded", WarfareConfig.REVIVE_COOLDOWN_SECONDS.get());
    }

    /**
     * Враг вошёл в обзор раненого — досылаем состояние нока (поза лежащего). Своей команде
     * оно уходит сразу из {@code PacketHandler.syncDowned}, врагам — только при видимости.
     */
    @SubscribeEvent
    public static void onStartTracking(net.minecraftforge.event.entity.player.PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer target
                && event.getEntity() instanceof ServerPlayer tracker
                && WarfareData.of(target).getBoolean(WarfareKeys.IS_DOWNED)) {
            PacketHandler.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> tracker), new PacketSyncDownedState(target.getId(), true));
        }
    }

    // ===== Канал подъёма (в памяти: MatchPauseGuard.matchTicks; рестарт сервера = канал сброшен) =====

    private record ReviveChannel(java.util.UUID target, long startTick, net.minecraft.world.InteractionHand hand) {}

    private static final java.util.Map<java.util.UUID, ReviveChannel> REVIVES = new java.util.HashMap<>();

    /** Шаг подъёма любого способа: кого поднимают и когда (тик матча без пауз) — для паузы крови. */
    private record RevivePing(java.util.UUID target, long at) {}

    /** Поднимающий → его последний шаг подъёма. Пишет {@code ReviveFeedback} (аптечка и бинт шлют его оба). */
    private static final java.util.Map<java.util.UUID, RevivePing> REVIVE_STEPS = new java.util.HashMap<>();

    /** Шаг подъёма {@code target} (раз в {@code ReviveFeedback.PERIOD_TICKS}): кровь раненого стоит. */
    public static void noteReviveStep(ServerPlayer reviver, ServerPlayer target) {
        REVIVE_STEPS.put(
                reviver.getUUID(), new RevivePing(target.getUUID(), MatchPauseGuard.matchTicks(reviver.server)));
    }

    /** Подъём окончен или сорвался — кровь снова идёт. */
    public static void noteReviveStopped(ServerPlayer reviver) {
        REVIVE_STEPS.remove(reviver.getUUID());
    }

    /** Раненого сейчас поднимают ({@link CombatRules#bleedHeld}); устаревшие шаги (срыв без «стоп») забываются. */
    private static boolean beingRevived(ServerPlayer target) {
        if (REVIVE_STEPS.isEmpty()) return false;
        long now = MatchPauseGuard.matchTicks(target.server);
        REVIVE_STEPS.values().removeIf(s -> !CombatRules.bleedHeld(s.at(), now));
        for (RevivePing s : REVIVE_STEPS.values()) {
            if (s.target().equals(target.getUUID())) return true;
        }
        return false;
    }

    /** Раненого начали тащить — каналы подъёма на нём сбрасываются (медику — «прервано»). */
    public static void cancelRevivesOf(ServerPlayer target) {
        var it = REVIVES.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            if (!e.getValue().target().equals(target.getUUID())) continue;
            it.remove();
            ServerPlayer medic = target.server.getPlayerList().getPlayer(e.getKey());
            if (medic != null) {
                com.pigeostudios.pwp.warfare.server.ReviveFeedback.stop(medic);
                medic.displayClientMessage(
                        Component.translatable("pwpwarfare.revive.cancelled").withStyle(ChatFormatting.YELLOW), true);
            }
        }
    }

    @SubscribeEvent
    public static void onReviveTick(net.minecraftforge.event.TickEvent.ServerTickEvent event) {
        if (event.phase != Phase.END || REVIVES.isEmpty()) return;
        net.minecraft.server.MinecraftServer server = event.getServer();
        if (server.overworld() != null && MatchPauseGuard.isPaused(server.overworld())) return;
        // часы матча без пауз: на паузе подъём стоит (раньше начатый до паузы канал дотикивал и поднимал раненого
        // посреди замершего матча)
        long now = MatchPauseGuard.matchTicks(server);
        long required = WarfareConfig.REVIVE_TIME_SECONDS.get() * 20L;
        var it = REVIVES.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            ServerPlayer medic = server.getPlayerList().getPlayer(e.getKey());
            ServerPlayer target = server.getPlayerList().getPlayer(e.getValue().target());
            if (medic == null || target == null) {
                if (medic != null) com.pigeostudios.pwp.warfare.server.ReviveFeedback.stop(medic);
                it.remove();
                continue;
            }
            Item reviveItem =
                    ForgeRegistries.ITEMS.getValue(new ResourceLocation((String) WarfareConfig.REVIVE_ITEM.get()));
            ItemStack held = medic.getItemInHand(e.getValue().hand());
            boolean stateOk = WarfareData.of(target).getBoolean(WarfareKeys.IS_DOWNED)
                    && !com.pigeostudios.pwp.warfare.server.DragService.isDragged(target)
                    && medic.isAlive()
                    && !WarfareData.of(medic).getBoolean(WarfareKeys.IS_DOWNED)
                    && medic.level() == target.level()
                    && held.getItem() == reviveItem
                    && com.pigeostudios.pwp.warfare.util.LineOfSight.clear(medic, target);
            long elapsed = now - e.getValue().startTick();
            switch (CombatRules.reviveStep(elapsed, required, medic.distanceToSqr(target), stateOk)) {
                case CONTINUE -> {
                    if (elapsed % com.pigeostudios.pwp.warfare.server.ReviveFeedback.PERIOD_TICKS == 0) {
                        com.pigeostudios.pwp.warfare.server.ReviveFeedback.progress(
                                medic, target, CombatRules.revivePercent(elapsed, required));
                    }
                }
                case DONE -> {
                    it.remove();
                    com.pigeostudios.pwp.warfare.server.ReviveFeedback.stop(medic);
                    revivePlayer(target);
                    MatchStatsTracker.get().recordRevive(medic);
                    if (!medic.isCreative()) held.shrink(1);
                    medic.displayClientMessage(
                            Component.translatable("pwpwarfare.revive.done").withStyle(ChatFormatting.GREEN), true);
                }
                case CANCEL_DISTANCE, CANCEL_STATE -> {
                    it.remove();
                    com.pigeostudios.pwp.warfare.server.ReviveFeedback.stop(medic);
                    if (WarfareData.of(target).getBoolean(WarfareKeys.IS_DOWNED)) {
                        medic.displayClientMessage(
                                Component.translatable("pwpwarfare.revive.cancelled")
                                        .withStyle(ChatFormatting.YELLOW),
                                true);
                    }
                }
            }
        }
    }
}
