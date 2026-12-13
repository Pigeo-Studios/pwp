package com.pigeostudios.pwp.warfare.voicechat;

import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketRadioVoiceActivity;
import com.pigeostudios.pwp.warfare.network.PacketVoiceActivity;
import com.pigeostudios.pwp.warfare.network.PacketVoiceChannelState.Channel;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.core.CoreApi;
import com.pwp.api.time.GameClock;
import de.maxhenkel.voicechat.api.ForgeVoicechatPlugin;
import de.maxhenkel.voicechat.api.Position;
import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.events.PlayerConnectedEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;
import de.maxhenkel.voicechat.api.packets.LocationalSoundPacket;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.server.ServerLifecycleHooks;

@ForgeVoicechatPlugin
public class WarfareVoicechatPlugin implements VoicechatPlugin {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(WarfareVoicechatPlugin.class);
    private static VoicechatServerApi serverApi;
    private static final Map<UUID, Channel> playerChannels = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> lastVoiceActivity = new ConcurrentHashMap<>();
    private static final Map<UUID, Boolean> mutedCache = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> mutedCacheTimestamp = new ConcurrentHashMap<>();
    private static final long MUTE_CACHE_TTL_MS = 5000L;

    // Смещение источника радио-аудио относительно слушателя («рация на плече»):
    // отрядный канал звучит слева, командирский — справа
    private static final double EAR_OFFSET_DISTANCE = 2.0D;
    private static final double EAR_OFFSET_HEIGHT = 1.35D;
    private static final AtomicBoolean CLEANUP_REGISTERED = new AtomicBoolean(false);

    public String getPluginId() {
        return "WARFARE_voicechat";
    }

    public void initialize(VoicechatApi api) {}

    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(VoicechatServerStartedEvent.class, this::onServerStarted);
        registration.registerEvent(MicrophonePacketEvent.class, this::onMicPacket);
        registration.registerEvent(PlayerConnectedEvent.class, this::onPlayerConnectedVoice);
    }

    private void onServerStarted(VoicechatServerStartedEvent event) {
        serverApi = event.getVoicechat();
        ensureCleanupRegistered();
    }

    /** Адресат прямой рации командира отряда (id отряда или {@code DirectRadio.COMMANDER}); нет записи — выключена. */
    private static final Map<UUID, Integer> directTargets = new ConcurrentHashMap<>();

    public static void setDirectTarget(UUID uuid, int target) {
        if (target == com.pigeostudios.pwp.warfare.match.DirectRadio.OFF) directTargets.remove(uuid);
        else directTargets.put(uuid, target);
    }

    /**
     * Прямая рация (как в Squad, нампад): командир отряда говорит одному адресату — командиру другого отряда или
     * командиру команды; звук у адресата — из правого уха, как командный канал. true — пакет обработан.
     */
    private boolean directVoice(
            MicrophonePacketEvent event, ServerPlayer sender, UUID senderId, WarfareWorldData data, String team) {
        Integer target = directTargets.get(senderId);
        if (target == null) return false;
        String name = sender.getScoreboardName();
        WarfareWorldData.Squad own = getPlayerSquad(name, data);
        if (own == null) return false;
        int id = target;
        if (id == com.pigeostudios.pwp.warfare.match.DirectRadio.COMMANDER) {
            id = team.toUpperCase(java.util.Locale.ROOT).contains("BLUE")
                    ? data.squadRegistry.blueCMDId
                    : data.squadRegistry.redCMDId;
        }
        if (!com.pigeostudios.pwp.warfare.match.DirectRadio.allowed(name.equals(own.leader), own.id, id)) return false;
        ServerPlayer listener = null;
        for (WarfareWorldData.Squad s : snapshot(data.squadRegistry.squads)) {
            if (s == null || s.id != id || s.team == null || !s.team.equalsIgnoreCase(team)) continue;
            if (s.leader != null && !s.leader.isEmpty() && s.members.contains(s.leader)) {
                listener = sender.server.getPlayerList().getPlayerByName(s.leader);
            }
        }
        if (listener == null || listener == sender) return false;
        // эксклюзивная рация: рядом стоящие прямой канал не слышат
        event.cancel();
        VoicechatConnection conn = serverApi.getConnectionOf(listener.getUUID());
        if (conn != null) {
            LocationalSoundPacket pkt = event.getPacket()
                    .locationalSoundPacketBuilder()
                    .channelId(senderId)
                    .position(earPosition(listener, true))
                    .build();
            serverApi.sendLocationalSoundPacketTo(conn, pkt);
        }
        long now = GameClock.realMillis();
        if (now - lastVoiceActivity.getOrDefault(senderId, 0L) > 150L) {
            lastVoiceActivity.put(senderId, now);
            PacketRadioVoiceActivity rpkt = new PacketRadioVoiceActivity(name);
            ServerPlayer to = listener;
            PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> to), rpkt);
            PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> sender), rpkt);
        }
        return true;
    }

    public static void setPlayerChannel(UUID uuid, Channel channel) {
        if (channel == Channel.LOCAL) {
            playerChannels.remove(uuid);
        } else {
            playerChannels.put(uuid, channel);
        }
    }

    /**
     * Снимок списка для потока голосового чата: отряды меняет серверный поток, обход живого {@code ArrayList}
     * отсюда даёт ConcurrentModificationException (пакет голоса теряется, лог засыпает предупреждениями).
     * Копия через {@code toArray} не бросает CME; удалённый в этот миг элемент может прийти как null.
     */
    private static <T> java.util.List<T> snapshot(java.util.List<T> list) {
        return list == null ? java.util.List.of() : new java.util.ArrayList<>(list);
    }

    /**
     * Голос пати в лобби ({@code docs/SOCIAL_PLAN.md} §1.7): у игроков без команды участники пати слышат друг друга
     * на любом расстоянии. В матче канал пати не работает (как в Squad: отряд и команда).
     */
    private void partyVoice(MicrophonePacketEvent event, ServerPlayer sender, UUID senderId) {
        if (!com.pwp.lobby.party.PartyService.enabled()) return;
        com.pwp.api.social.PartyBook.Party party =
                com.pwp.lobby.party.PartyService.book().partyOf(senderId.toString());
        if (party == null) return;
        for (String id : party.memberIds()) {
            if (id.equals(senderId.toString())) continue;
            ServerPlayer member = sender.server.getPlayerList().getPlayer(UUID.fromString(id));
            if (member == null || member.getTeam() != null) continue;
            // ближе дальности обычного голоса (max_voice_distance) участник и так слышит — не дублируем
            double near = serverApi.getVoiceChatDistance();
            if (member.level() == sender.level() && member.distanceToSqr(sender) < near * near) continue;
            VoicechatConnection conn = serverApi.getConnectionOf(member.getUUID());
            if (conn == null) continue;
            serverApi.sendStaticSoundPacketTo(
                    conn,
                    event.getPacket()
                            .staticSoundPacketBuilder()
                            .channelId(senderId)
                            .build());
        }
    }

    private void onMicPacket(MicrophonePacketEvent event) {
        try {
            if (serverApi == null || ServerLifecycleHooks.getCurrentServer() == null) {
                return;
            }

            VoicechatConnection senderConn = event.getSenderConnection();
            if (senderConn == null || senderConn.getPlayer() == null) {
                return;
            }

            UUID playerUuid = senderConn.getPlayer().getUuid();
            if (isPlayerVoiceMuted(playerUuid)) {
                event.cancel();
                return;
            }

            ServerPlayer sender =
                    ServerLifecycleHooks.getCurrentServer().getPlayerList().getPlayer(playerUuid);
            if (sender == null) {
                return;
            }

            String pName = sender.getScoreboardName();
            String senderTeam = sender.getTeam() != null ? sender.getTeam().getName() : null;
            if (senderTeam == null) {
                partyVoice(event, sender, playerUuid);
                return;
            }

            Channel channel = playerChannels.getOrDefault(playerUuid, Channel.LOCAL);
            WarfareWorldData data = WarfareWorldData.get(sender.serverLevel());
            if (directVoice(event, sender, playerUuid, data, senderTeam)) return;
            // Канал, которым игрок пользоваться не может (G без лидерства, B без отряда), голос НЕ глушит:
            // остаётся близость (LOCAL), клиент показывает подсказку (решение 6, этап 4)
            WarfareWorldData.Squad own = getPlayerSquad(pName, data);
            if (channel == Channel.SQUAD && own == null) channel = Channel.LOCAL;
            if (channel == Channel.COMMAND
                    && !(own != null
                            && ((own.leader != null && own.leader.equals(pName))
                                    || (own.bravoLeader != null && own.bravoLeader.equals(pName))
                                    || (own.charlieLeader != null && own.charlieLeader.equals(pName))))) {
                channel = Channel.LOCAL;
            }

            // Эксклюзивная рация (как в Squad): при активном радио-канале голос идёт только по рации,
            // отмена исходной рассылки SVC глушит локальную трансляцию всем рядом
            if (channel != Channel.LOCAL) {
                event.cancel();
            }

            if (channel == Channel.SQUAD) {
                WarfareWorldData.Squad squad = getPlayerSquad(pName, data);
                if (squad != null) {
                    // Отрядный канал: у слушателей звук из левого уха.
                    // channelId = UUID говорящего (стабильный), иначе клиент создаёт новый аудио-канал на каждый пакет
                    for (String memberName : snapshot(squad.members)) {
                        if (memberName == null || memberName.equals(pName)) continue;
                        ServerPlayer member = sender.server.getPlayerList().getPlayerByName(memberName);
                        if (member != null) {
                            VoicechatConnection conn = serverApi.getConnectionOf(member.getUUID());
                            if (conn != null) {
                                LocationalSoundPacket pkt = event.getPacket()
                                        .locationalSoundPacketBuilder()
                                        .channelId(playerUuid)
                                        .position(earPosition(member, false))
                                        .build();
                                serverApi.sendLocationalSoundPacketTo(conn, pkt);
                            }
                        }
                    }
                }
            }

            if (channel == Channel.COMMAND) {
                WarfareWorldData.Squad squad = getPlayerSquad(pName, data);
                // Командный канал доступен лидерам отрядов независимо от того, заполнено ли поле leader
                boolean isLeader = squad != null
                        && ((squad.leader != null && squad.leader.equals(pName))
                                || (squad.bravoLeader != null && squad.bravoLeader.equals(pName))
                                || (squad.charlieLeader != null && squad.charlieLeader.equals(pName)));
                if (isLeader) {
                    // Командирский канал: у слушателей звук из правого уха
                    for (WarfareWorldData.Squad s : snapshot(data.squadRegistry.squads)) {
                        if (s == null || s.team == null || !s.team.equalsIgnoreCase(senderTeam)) continue;
                        if (s.leader != null
                                && !s.leader.isEmpty()
                                && s.members.contains(s.leader)
                                && !s.leader.equals(pName)) {
                            ServerPlayer sl = sender.server.getPlayerList().getPlayerByName(s.leader);
                            if (sl != null) {
                                VoicechatConnection conn = serverApi.getConnectionOf(sl.getUUID());
                                if (conn != null) {
                                    LocationalSoundPacket pkt = event.getPacket()
                                            .locationalSoundPacketBuilder()
                                            .channelId(playerUuid)
                                            .position(earPosition(sl, true))
                                            .build();
                                    serverApi.sendLocationalSoundPacketTo(conn, pkt);
                                }
                            }
                        }
                        if (s.bravoLeader != null && !s.bravoLeader.isEmpty() && !s.bravoLeader.equals(pName)) {
                            ServerPlayer bl = sender.server.getPlayerList().getPlayerByName(s.bravoLeader);
                            if (bl != null) {
                                VoicechatConnection conn = serverApi.getConnectionOf(bl.getUUID());
                                if (conn != null) {
                                    LocationalSoundPacket pkt = event.getPacket()
                                            .locationalSoundPacketBuilder()
                                            .channelId(playerUuid)
                                            .position(earPosition(bl, true))
                                            .build();
                                    serverApi.sendLocationalSoundPacketTo(conn, pkt);
                                }
                            }
                        }
                        if (s.charlieLeader != null && !s.charlieLeader.isEmpty() && !s.charlieLeader.equals(pName)) {
                            ServerPlayer cl = sender.server.getPlayerList().getPlayerByName(s.charlieLeader);
                            if (cl != null) {
                                VoicechatConnection conn = serverApi.getConnectionOf(cl.getUUID());
                                if (conn != null) {
                                    LocationalSoundPacket pkt = event.getPacket()
                                            .locationalSoundPacketBuilder()
                                            .channelId(playerUuid)
                                            .position(earPosition(cl, true))
                                            .build();
                                    serverApi.sendLocationalSoundPacketTo(conn, pkt);
                                }
                            }
                        }
                    }
                }
            }

            long now = GameClock.realMillis();
            if (now - lastVoiceActivity.getOrDefault(playerUuid, 0L) > 150L) {
                lastVoiceActivity.put(playerUuid, now);

                if (channel == Channel.SQUAD) {
                    WarfareWorldData.Squad squad = getPlayerSquad(pName, data);
                    if (squad != null) {
                        PacketVoiceActivity vpkt = new PacketVoiceActivity(pName);
                        for (String memberName : snapshot(squad.members)) {
                            if (memberName == null) continue;
                            ServerPlayer p = sender.server.getPlayerList().getPlayerByName(memberName);
                            if (p != null) {
                                PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p), vpkt);
                            }
                        }
                        PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> sender), vpkt);
                    }
                }

                if (channel == Channel.COMMAND) {
                    PacketRadioVoiceActivity rpkt = new PacketRadioVoiceActivity(pName);
                    for (WarfareWorldData.Squad s : snapshot(data.squadRegistry.squads)) {
                        if (s == null || s.team == null || !s.team.equalsIgnoreCase(senderTeam)) continue;
                        if (s.leader != null && !s.leader.isEmpty() && s.members.contains(s.leader)) {
                            ServerPlayer p = sender.server.getPlayerList().getPlayerByName(s.leader);
                            if (p != null) {
                                PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p), rpkt);
                            }
                        }
                        if (s.bravoLeader != null && !s.bravoLeader.isEmpty()) {
                            ServerPlayer bl = sender.server.getPlayerList().getPlayerByName(s.bravoLeader);
                            if (bl != null) {
                                PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> bl), rpkt);
                            }
                        }
                        if (s.charlieLeader != null && !s.charlieLeader.isEmpty()) {
                            ServerPlayer cl = sender.server.getPlayerList().getPlayerByName(s.charlieLeader);
                            if (cl != null) {
                                PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> cl), rpkt);
                            }
                        }
                    }
                    PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> sender), rpkt);
                }
            }
        } catch (Exception e) {
            LOG.warn("onMicPacket: ошибка обработки голосового пакета", e);
        }
    }

    // Позиция источника радио-аудио относительно слушателя: ухо на высоте плеча.
    // Позиция пересчитывается для каждого пакета по текущему положению и повороту слушателя,
    // поэтому звук «привязан» к правому/левому уху и не «уплывает» при повороте головы.
    private static Position earPosition(ServerPlayer listener, boolean rightEar) {
        Vec3 forward = listener.getLookAngle();
        Vec3 right = new Vec3(-forward.z, 0.0D, forward.x);
        double len = Math.sqrt(right.x * right.x + right.z * right.z);
        if (len < 1.0E-5D) {
            right = new Vec3(1.0D, 0.0D, 0.0D);
        } else {
            right = right.scale(1.0D / len);
        }
        Vec3 base = listener.position().add(0.0D, EAR_OFFSET_HEIGHT, 0.0D);
        Vec3 pos = rightEar ? base.add(right.scale(EAR_OFFSET_DISTANCE)) : base.add(right.scale(-EAR_OFFSET_DISTANCE));
        return serverApi.createPosition(pos.x, pos.y, pos.z);
    }

    private void onPlayerConnectedVoice(PlayerConnectedEvent event) {
        try {
            if (serverApi == null || ServerLifecycleHooks.getCurrentServer() == null) {
                return;
            }
        } catch (Exception e) {
            LOG.warn("onPlayerConnectedVoice: ошибка", e);
        }
    }

    private static void ensureCleanupRegistered() {
        if (CLEANUP_REGISTERED.compareAndSet(false, true)) {
            MinecraftForge.EVENT_BUS.addListener(WarfareVoicechatPlugin::onPlayerDisconnected);
        }
    }

    // Очистка состояния канала и кэшей при выходе игрока, чтобы игрок,
    // вышедший с зажатым PTT, после реконнекта не остался в радио-канале
    private static void onPlayerDisconnected(PlayerEvent.PlayerLoggedOutEvent event) {
        try {
            if (event.getEntity() instanceof ServerPlayer sp) {
                playerChannels.remove(sp.getUUID());
                directTargets.remove(sp.getUUID());
                lastVoiceActivity.remove(sp.getUUID());
                invalidateMuteCache(sp.getUUID());
            }
        } catch (Exception e) {
            LOG.warn("onPlayerDisconnected: ошибка", e);
        }
    }

    /**
     * Мут из кэша; устаревшее значение обновляется в фоне (поток voicechat не ждёт HTTP).
     * Пока ответа ещё не было — игрок не замучен (как и раньше при недоступном core-service).
     */
    private static boolean isPlayerVoiceMuted(UUID playerUuid) {
        long now = GameClock.realMillis();
        Long lastCheck = mutedCacheTimestamp.get(playerUuid);
        if (lastCheck == null || now - lastCheck >= MUTE_CACHE_TTL_MS) {
            // Метка ставится сразу — повторные пакеты голоса не плодят запросы, пока идёт этот
            mutedCacheTimestamp.put(playerUuid, now);
            CoreApi.getVoiceMute(playerUuid.toString()).thenAccept(result -> {
                JsonObject data = CoreApi.isSuccess(result) ? CoreApi.dataObject(result) : null;
                if (data != null) {
                    mutedCache.put(
                            playerUuid, data.has("muted") && data.get("muted").getAsBoolean());
                }
            });
        }
        return mutedCache.getOrDefault(playerUuid, false);
    }

    public static void invalidateMuteCache(UUID playerUuid) {
        mutedCache.remove(playerUuid);
        mutedCacheTimestamp.remove(playerUuid);
    }

    public static WarfareWorldData.Squad getPlayerSquad(String playerName, WarfareWorldData data) {
        for (WarfareWorldData.Squad s : snapshot(data.squadRegistry.squads)) {
            if (s != null && s.members.contains(playerName)) {
                return s;
            }
        }
        return null;
    }
}
