package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.client.gui.DeployScreen;
import com.pigeostudios.pwp.warfare.client.gui.DownedScreen;
import com.pigeostudios.pwp.warfare.client.gui.SquadMapScreen;
import com.pigeostudios.pwp.warfare.client.gui.TeamSelectionScreen;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.entity.AGS30Entity;
import com.pigeostudios.pwp.warfare.entity.M2BrowningEntity;
import com.pigeostudios.pwp.warfare.item.ModItems;
import com.pigeostudios.pwp.warfare.item.SupplyTruckMarkerItem;
import com.pigeostudios.pwp.warfare.item.VehicleMarkerItem;
import com.pigeostudios.pwp.warfare.network.PacketApplyMarker;
import com.pigeostudios.pwp.warfare.network.PacketCMDVote;
import com.pigeostudios.pwp.warfare.network.PacketDebugFill;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketPlacePing;
import com.pigeostudios.pwp.warfare.network.PacketToggleAim;
import com.pigeostudios.pwp.warfare.network.PacketVehicleShoot;
import com.pigeostudios.pwp.warfare.network.PacketVoteAction;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ComputeFovModifierEvent;
import net.minecraftforge.client.event.InputEvent.Key;
import net.minecraftforge.client.event.InputEvent.MouseButton.Pre;
import net.minecraftforge.client.event.InputEvent.MouseScrollingEvent;
import net.minecraftforge.client.event.ScreenEvent.Opening;
import net.minecraftforge.client.event.ViewportEvent.ComputeCameraAngles;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.TickEvent.ClientTickEvent;
import net.minecraftforge.event.TickEvent.Phase;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
// Обработчик клиентских событий Forge: ввод с клавиатуры/мыши,
// FOV (метки в мире — WorldMarkersHud) и обработка камеры при нокауте
public class ClientEvents {
    private static float downedCameraProgress = 0.0F;
    private static float initialPitchOnFall = 0.0F;
    private static boolean wasDownedLastFrame = false;
    /** Измерение прошлого тика — сменилось, статусы техники прошлого мира сбрасываются. */
    private static net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> lastDimension;

    // При отключении от сервера сбрасываем метки и возвращаем Discord RPC в базовый статус.
    // Иначе тактические метки остаются в клиентском кэше и «переезжают» на следующий сервер.
    @SubscribeEvent
    public static void onClientLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        MarkerClientCache.clear();
        PathCache.clear();
        ClientData.activeMarkers.clear();
        ClientData.matchSynced = false;
        // роль прошлого сервера не переносится на следующий (лобби → матч → лобби): сервер пришлёт свою при входе
        ClientData.myCurrentKit = "Unassigned";
        ClientData.availableKits = new java.util.ArrayList<>();
        // по id сущности и по нику: на следующем сервере id переиспользуются — чужой игрок рисовался бы «нокнутым»,
        // чужая машина — со статусом прошлой; ники говоривших и скины прошлого матча копились бы за всю игру
        ClientData.DOWNED_PLAYERS.clear();
        ClientData.vehicleStatuses.clear();
        // флаг мейн-зоны и груз грузовика — тоже от прошлого сервера: новый пришлёт свои пакеты
        ClientSafetyState.inMainZone = false;
        ClientLogistics.clear();
        ClientData.SQUAD_SPEAKERS.clear();
        ClientData.RADIO_SPEAKERS.clear();
        ClientSkinManager.clear();
        // статус для Discord лаунчер берёт из core (волна 3Б, M) — отдельного канала игра → лаунчер нет
    }

    // Защитно очищаем при входе на сервер: метки заполнятся заново из синка сервера
    @SubscribeEvent
    public static void onClientLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        MarkerClientCache.clear();
        PathCache.clear();
        ClientData.activeMarkers.clear();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent event) {
        if (event.phase == Phase.END) {
            ClientData.clientTickCounter++;
            Minecraft mc = Minecraft.getInstance();
            // статусы техники: раз в секунду — устаревшие, при смене измерения — все (id сущностей другого мира)
            var dim = mc.level == null ? null : mc.level.dimension();
            if (dim != lastDimension) {
                if (lastDimension != null) ClientData.vehicleStatuses.clear();
                lastDimension = dim;
            }
            if (ClientData.clientTickCounter % 20 == 0) ClientData.purgeVehicleStatuses(System.currentTimeMillis());
            if (mc.player != null) {
                if (ClientData.voteActive && ClientData.voteTimer > 0 && mc.level.getGameTime() % 20L == 0L) {
                    ClientData.voteTimer--;
                }

                RecoilHandler.clientTick();
                Entity vehicle = mc.player.getVehicle();
                if (vehicle instanceof M2BrowningEntity || vehicle instanceof AGS30Entity) {
                    long windowId = mc.getWindow().getWindow();
                    boolean isLeftBtnDown = GLFW.glfwGetMouseButton(windowId, 0) == 1;
                    if (isLeftBtnDown && mc.screen == null) {
                        PacketHandler.INSTANCE.sendToServer(new PacketVehicleShoot());

                        while (mc.options.keyAttack.consumeClick()) {}
                    }
                }

                if (mc.level.getGameTime() % 40L == 0L) {
                    ClientSkinManager.applyAllSkins();
                }

                // убитый LocalPlayer (удалён: KILLED) до возрождения — без capability: данные не читать
                boolean hasData = !mc.player.isRemoved();
                boolean downed = hasData && WarfareData.of(mc.player).getBoolean(WarfareKeys.IS_DOWNED);
                if (downed && mc.player.isAlive()) {
                    mc.player.setDeltaMovement(0.0, mc.player.getDeltaMovement().y, 0.0);
                    if (mc.screen == null) {
                        mc.setScreen(new DownedScreen());
                    }
                } else if (hasData && WarfareData.of(mc.player).contains(WarfareKeys.DOWNED_YAW)) {
                    WarfareData.of(mc.player).remove(WarfareKeys.DOWNED_YAW);
                    WarfareData.of(mc.player).remove(WarfareKeys.DOWNED_PITCH);
                }

                // «чем убит» (этап 10) — пока мёртв или в ноке; поднялся/возродился — сброс
                ClientDeathInfo.tick(!mc.player.isDeadOrDying()
                        && !downed
                        && !ClientData.awaitingRespawn
                        && !ClientData.deployRequested);
                // Респавн завершился — игрок ожил: сбрасываем защиту от экрана смерти
                // и закрываем застрявший деплой/экран смерти (цикл смерти/респавна)
                if (ClientData.awaitingRespawn || ClientData.deployRequested) {
                    if (mc.player.isDeadOrDying()
                            && mc.screen == null
                            && System.currentTimeMillis() >= ClientData.deployBlockedUntil
                            && ClientData.deployBlockedUntil > 0L) {
                        // деплой отклонил сервер (таймер, волна, пауза): игрок всё ещё мёртв, а флаги глушат
                        // экран смерти — без этого после повторной смерти нет ни экрана смерти, ни деплоя.
                        // Сбрасываем и открываем экран заново; таймер ожидания не перезапускаем
                        long keepDeath = ClientData.globalDeathTimestamp;
                        ClientData.awaitingRespawn = false;
                        ClientData.deployRequested = false;
                        ClientData.deployBlockedUntil = 0L;
                        mc.setScreen(null);
                        if (keepDeath > 0L) ClientData.globalDeathTimestamp = keepDeath;
                    } else if (!mc.player.isDeadOrDying()) {
                        ClientData.awaitingRespawn = false;
                        ClientData.deployRequested = false;
                        ClientData.deployBlockedUntil = 0L;
                        ClientData.deadWithoutScreenSince = 0L;
                        if (mc.screen instanceof DeployScreen || mc.screen instanceof WarfareDeathScreen) {
                            mc.setScreen(null);
                        }
                    } else if (mc.screen == null && System.currentTimeMillis() >= ClientData.deployBlockedUntil) {
                        // мёртв, флаги глушат экран смерти, а экрана нет: сервер отказал в респавне (таймер волны,
                        // повторный /kill) или игрок закрыл деплой Esc. Без сброса флагов он висел мёртвым без
                        // экрана — через секунду отдаём ванильному DeathScreen (→ наш экран смерти → деплой)
                        long now = System.currentTimeMillis();
                        if (ClientData.deadWithoutScreenSince == 0L) ClientData.deadWithoutScreenSince = now;
                        else if (now - ClientData.deadWithoutScreenSince > 1000L) {
                            ClientData.awaitingRespawn = false;
                            ClientData.deployRequested = false;
                            ClientData.deadWithoutScreenSince = 0L;
                            mc.setScreen(null); // мёртвому setScreen(null) сам ставит DeathScreen
                        }
                    } else {
                        ClientData.deadWithoutScreenSince = 0L;
                    }
                }
            }
            // рация B/G: канал на сервер + микрофон SVC (без игрока — сброс на «рядом» без пакета)
            RadioPtt.tick(mc);
            ClientRadioSounds.tick(mc);
        }
    }

    @SubscribeEvent
    public static void onMouseScroll(MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (ClientData.isMapOpen && mc.screen == null) {
            double delta = event.getScrollDelta();
            if (delta != 0.0) {
                ClientData.zoomMap(delta);
                event.setCanceled(true);
            }
        }
    }

    private static void tryPlacePingLogic(Minecraft mc) {
        String myName = mc.player.getScoreboardName();
        boolean canPing = false;
        boolean leader = false;

        for (WarfareWorldData.Squad s : ClientData.clientSquads) {
            if (s.leader.equals(myName) || s.bravoLeader.equals(myName) || s.charlieLeader.equals(myName)) {
                canPing = true;
                leader = true;
                break;
            }
            // «Наблюдать»: рядовой боец отряда тоже ставит пинг (перерыв и приоритет командира — на сервере)
            if (s.members.contains(myName)) canPing = true;
        }

        // пинг — любой боец отряда, метка движения (Shift) — только лидеры (сервер проверяет сам)
        if (canPing) {
            boolean isShift = leader && Screen.hasShiftDown();
            PacketHandler.INSTANCE.sendToServer(new PacketPlacePing(isShift));
            mc.player.playSound((SoundEvent) SoundEvents.UI_BUTTON_CLICK.get(), 0.3F, 1.5F);
        }
    }

    @SubscribeEvent
    public static void onMouseInput(Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.level != null) {
            Entity vehicle = mc.player.getVehicle();
            if (event.getButton() == 0 && (vehicle instanceof M2BrowningEntity || vehicle instanceof AGS30Entity)) {
                event.setCanceled(true);
            }

            if (ModKeyBindings.PLACE_PING_KEY.matchesMouse(event.getButton())
                    && event.getAction() == 1
                    && mc.screen == null) {
                tryPlacePingLogic(mc);
                event.setCanceled(true);
            }

            if (event.getButton() != 1
                    || event.getAction() != 1
                    || !(vehicle instanceof M2BrowningEntity) && !(vehicle instanceof AGS30Entity)) {
                if (event.getButton() == 2 && event.getAction() == 1) {
                    ItemStack stack = mc.player.getMainHandItem();
                    if (stack.getItem() instanceof VehicleMarkerItem
                            || stack.getItem() instanceof SupplyTruckMarkerItem) {
                        HitResult result = mc.hitResult;
                        if (result != null && result.getType() == Type.ENTITY) {
                            EntityHitResult entityResult = (EntityHitResult) result;
                            Entity target = entityResult.getEntity();
                            PacketHandler.INSTANCE.sendToServer(new PacketApplyMarker(target.getId()));
                        }
                    }
                }
            } else {
                PacketHandler.INSTANCE.sendToServer(new PacketToggleAim());
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public static void onComputeFov(ComputeFovModifierEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            ItemStack activeStack = mc.player.getUseItem();
            if (activeStack.getItem() == ModItems.BINOCULARS.get()) {
                event.setNewFovModifier(event.getFovModifier() * 0.125F);
            }

            Entity vehicle = mc.player.getVehicle();
            if (vehicle instanceof M2BrowningEntity m2 && m2.isAiming()) {
                event.setNewFovModifier(event.getFovModifier() * 0.6666667F);
            } else if (vehicle instanceof AGS30Entity ags && ags.isAiming()) {
                event.setNewFovModifier(event.getFovModifier() * 0.33333334F);
            }
        }
    }

    private static final ResourceLocation BINOCULAR_SHADER =
            new ResourceLocation("pwpwarfare", "shaders/post/binoculars.json");
    private static boolean wasUsingBinoculars = false;

    @SubscribeEvent
    public static void onClientTickShader(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }

        boolean isUsingBinoculars =
                mc.player.isUsingItem() && mc.player.getUseItem().getItem() == ModItems.BINOCULARS.get();
        if (isUsingBinoculars && !wasUsingBinoculars) {
            mc.execute(() -> mc.gameRenderer.loadEffect(BINOCULAR_SHADER));
            wasUsingBinoculars = true;
        } else if (!isUsingBinoculars && wasUsingBinoculars) {
            mc.execute(() -> mc.gameRenderer.shutdownEffect());
            wasUsingBinoculars = false;
        }
    }

    @SubscribeEvent
    public static void onOpenGui(Opening event) {
        // Ванила пересоздаёт DeathScreen каждый тик, пока клиентский игрок мёртв.
        // Пока идёт респавн после деплоя — глушим экран смерти (флаги НЕ сжигаем,
        // иначе со следующего тика экран «ВЫ МЕРТВЫ» откроется поверх живого игрока).
        if (ClientData.awaitingRespawn
                || ClientData.deployRequested
                || System.currentTimeMillis() < ClientData.deployBlockedUntil) {
            if (event.getScreen() instanceof DeathScreen) {
                event.setNewScreen(null);
            }
            return;
        }
        if (event.getScreen() instanceof DeathScreen && !(event.getScreen() instanceof WarfareDeathScreen)) {
            Component cause = null;
            if (Minecraft.getInstance().player != null) {
                cause = Minecraft.getInstance().player.getCombatTracker().getDeathMessage();
            }

            event.setNewScreen(new WarfareDeathScreen(cause, false));
        }
    }

    @SubscribeEvent
    public static void onKeyInput(Key event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            // общие «принять / отклонить» (PageUp / PageDown) — верхнему запросу очереди: арта, приглашение в отряд,
            // голосование за командира, «готовы» (ClientRequests, решение владельца №5). Только в игре: PageUp в чате
            // листает чат, а не подтверждает арту
            if (event.getAction() == 1
                    && mc.screen == null
                    && ModKeyBindings.ART_CONFIRM_KEY.matches(event.getKey(), event.getScanCode())) {
                ClientRequests.answer(mc, true);
                return;
            }

            if (event.getAction() == 1
                    && mc.screen == null
                    && ModKeyBindings.ART_DENY_KEY.matches(event.getKey(), event.getScanCode())) {
                ClientRequests.answer(mc, false);
                return;
            }

            String myTeam =
                    mc.player.getTeam() != null ? mc.player.getTeam().getName().toUpperCase() : "NEUTRAL";
            boolean isBlue = myTeam.equals("BLUE");
            boolean myTeamCmdActive = isBlue ? ClientData.blueCmdVoteActive : ClientData.redCmdVoteActive;
            String myCandidateName = isBlue ? ClientData.blueCmdCandidateName : ClientData.redCmdCandidateName;
            if (myTeamCmdActive && mc.screen == null) {
                boolean isCandidate = mc.player.getScoreboardName().equals(myCandidateName);
                if (!isCandidate) {
                    if (event.getAction() == 1
                            && ModKeyBindings.VOTE_CMD_YES_KEY.matches(event.getKey(), event.getScanCode())) {
                        PacketHandler.INSTANCE.sendToServer(new PacketCMDVote(true));
                        mc.player.displayClientMessage(
                                Component.translatable("gui.pwpwarfare.hud.vote.cast_yes")
                                        .withStyle(ChatFormatting.GREEN),
                                true);
                        return;
                    }

                    if (event.getAction() == 1
                            && ModKeyBindings.VOTE_CMD_NO_KEY.matches(event.getKey(), event.getScanCode())) {
                        PacketHandler.INSTANCE.sendToServer(new PacketCMDVote(false));
                        mc.player.displayClientMessage(
                                Component.translatable("gui.pwpwarfare.hud.vote.cast_no")
                                        .withStyle(ChatFormatting.RED),
                                true);
                        return;
                    }
                }
            }

            if (ModKeyBindings.PLACE_PING_KEY.matches(event.getKey(), event.getScanCode()) && event.getAction() == 1) {
                tryPlacePingLogic(mc);
            } else {
                if (ClientData.voteActive && mc.screen == null && event.getAction() == 1) {
                    if (ModKeyBindings.VOTE_START_YES_KEY.matches(event.getKey(), event.getScanCode())) {
                        PacketHandler.INSTANCE.sendToServer(new PacketVoteAction(true));
                        return;
                    }

                    if (ModKeyBindings.VOTE_START_NO_KEY.matches(event.getKey(), event.getScanCode())) {
                        PacketHandler.INSTANCE.sendToServer(new PacketVoteAction(false));
                        return;
                    }
                }

                if (event.getAction() == 1
                        && ModKeyBindings.OPEN_SQUAD_MENU_KEY.matches(event.getKey(), event.getScanCode())
                        && mc.screen == null
                        // то же нажатие K, которое закрыло меню деплоя, не открывает его снова
                        && System.currentTimeMillis() - ClientData.deployToggleClosedAt > 250L) {
                    String teamName =
                            mc.player.getTeam() != null ? mc.player.getTeam().getName() : "";
                    boolean isValidTeam = teamName.equalsIgnoreCase("Blue") || teamName.equalsIgnoreCase("Red");
                    if (!isValidTeam) {
                        mc.setScreen(new TeamSelectionScreen());
                    } else {
                        mc.setScreen(new DeployScreen());
                    }
                }

                // карта M: в игре или поверх карточки «Ранен» (как в Squad: раненый смотрит карту, закрыл — снова
                // карточка); то же нажатие M, которое закрыло карту, не открывает её снова
                if (event.getAction() == 1
                        && ModKeyBindings.OPEN_MAP_KEY.matches(event.getKey(), event.getScanCode())
                        && (mc.screen == null || mc.screen instanceof DownedScreen)
                        && !ClientData.isMapOpen
                        && !SquadMapScreen.justClosedByKey()) {
                    mc.setScreen(new SquadMapScreen(mc.screen));
                }

                // быстрая карта: только своя клавиша (по умолчанию Tab, решение владельца 02.12); табло — отдельная
                // клавиша списка игроков (по умолчанию тильда), см. KeyDefaultsMigration. Forge шлёт InputEvent.Key и
                // при открытом экране: Tab в чате (дополнение ника) карту не включает, отпускание гасит всегда
                if (ModKeyBindings.SHOW_MAP_KEY.matches(event.getKey(), event.getScanCode())) {
                    // карточка «Ранен» — не помеха: раненый держит Tab и смотрит боковую карту, как раньше
                    if (event.getAction() == 1 && (mc.screen == null || mc.screen instanceof DownedScreen)) {
                        ClientData.isMapOpen = true;
                    } else if (event.getAction() == 0) {
                        ClientData.isMapOpen = false;
                    }
                }

                if (event.getAction() == 1
                        && ModKeyBindings.DEBUG_FILL_KEY.matches(event.getKey(), event.getScanCode())
                        && mc.player.isCreative()
                        && mc.screen == null) {
                    PacketHandler.INSTANCE.sendToServer(new PacketDebugFill());
                }
            }
        }
    }

    @SubscribeEvent
    public static void onGuiOpen(Opening event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            if ((Boolean) WarfareConfig.PREVENT_VEHICLE_INVENTORY_ACCESS.get()
                    && !mc.player.isCreative()
                    && mc.player.getVehicle() != null
                    && (event.getScreen() instanceof InventoryScreen
                            || event.getScreen() instanceof AbstractContainerScreen)) {
                event.setCanceled(true);
                mc.player.displayClientMessage(
                        Component.translatable("pwpwarfare.msg.vehicle.inventory_disabled")
                                .withStyle(ChatFormatting.RED),
                        true);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onComputeCameraAngles(ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            boolean isDowned = !mc.player.isRemoved()
                    && WarfareData.of(mc.player).getBoolean(WarfareKeys.IS_DOWNED)
                    && mc.player.isAlive();
            if (isDowned) {
                if (!wasDownedLastFrame) {
                    initialPitchOnFall = event.getPitch();
                    wasDownedLastFrame = true;
                }

                if (downedCameraProgress < 1.0F) {
                    downedCameraProgress += 0.07F;
                }
            } else {
                wasDownedLastFrame = false;
                if (downedCameraProgress > 0.0F) {
                    downedCameraProgress -= 0.05F;
                }
            }

            if (downedCameraProgress > 0.0F) {
                float p = downedCameraProgress;
                float stumble = 0.0F;
                if (p < 0.4F) {
                    stumble = Mth.sin(p * (float) Math.PI * 2.5F) * 12.0F;
                }

                float targetPitch = -60.0F;
                float smoothPitch = Mth.lerp(p, initialPitchOnFall, targetPitch) + stumble;
                event.setPitch(smoothPitch);
                event.setRoll(p * 35.0F);
                if (isDowned && p > 0.8F) {
                    float force = (p - 0.8F) * 10.0F;
                    event.setYaw(event.getYaw() + (mc.level.random.nextFloat() - 0.5F) * force);
                    event.setPitch(event.getPitch() + (mc.level.random.nextFloat() - 0.5F) * force);
                }

                if (p >= 1.0F && isDowned) {
                    float breathing = Mth.sin((float) mc.level.getGameTime() * 0.06F) * 1.5F;
                    event.setPitch(targetPitch + breathing);
                }
            }
        }
    }
}
