package com.pigeostudios.pwp.warfare.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.duel.DuelHall;
import com.pigeostudios.pwp.warfare.duel.DuelMatch;
import com.pigeostudios.pwp.warfare.duel.DuelRules;
import com.pigeostudios.pwp.warfare.events.KitUtil;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.ResupplyHandler;
import com.pigeostudios.pwp.warfare.training.LobbyRange;
import com.pigeostudios.pwp.warfare.util.DamageOwner;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.bot.Bots;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import com.pwp.coreclient.network.data.DataRequests;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Дуэли 1 на 1 в лобби, как на UKN (правила — {@link DuelHall}/{@link DuelMatch}, арены — {@link LobbyRange},
 * исследование — {@code docs/LOBBY_DUELS.md}). Только на лобби ({@link LobbyRangeService#active()}).
 *
 * <ul>
 *   <li>Карточка «Дуэли» в «Меню PWP» (Esc в лобби; тип данных {@link #TYPE}) → {@link DuelPackets}: игрок создаёт
 *       комнату и сам задаёт её настройки (имя, дизайн арены — пять готовых или «Случайная» по зерну, кит хозяина и
 *       кит соперника, до 1/2/3 побед, 60/120/180 с раунд, открытая или по приглашению), зовёт игроков или ждёт, кто
 *       войдёт; «Быстрый вход» — в первую открытую. Позванному — {@link DuelPackets.Offer}: тост и карточка запроса
 *       (PageUp/PageDown).
 *   <li>Создал комнату — хозяин сразу на арене, на своём месте (сторона A), и ждёт соперника там же: полёт выключен,
 *       снаряжение и переносы «Стрельбища» закрыты, инвентарь лобби при нём. Закрыл комнату — в хаб; ушёл с арены
 *       (перенесли, {@code /tp}) — комната закрывается. После боя хозяин снова ждёт на арене, соперник — в хаб.
 *   <li>У комнаты свой слот-арена: строится процедурно при создании и смене вида
 *       ({@link LobbyRangeService#buildArena}), перед каждым боем — заново (починка). Вошёл соперник — бой сразу.
 *   <li>Раунд: на места, киты сторон заново, здоровье полное, 3 с отсчёта на месте; урон — только между двумя и только
 *       в бою ({@link #onAttack}); смертельный выстрел смерти не даёт — очко сопернику ({@link #onDamage}). Счёт и
 *       время — полоса босса, раунды и итог — титрами.
 *   <li>Вышел из арены, умер по-настоящему ({@code /kill}), сдался — поражение; вышел с сервера — ещё и минута без
 *       дуэлей. После итога оба — в хаб, кит забирается, инвентарь лобби возвращается (в матч ничего не уходит: выход с
 *       лобби — тот же возврат до сохранения игрока).
 * </ul>
 *
 * Ничего не пишет ни в статистику матчей, ни в core: счёт побед и комнаты — в памяти лобби.
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class DuelService {
    private static final Logger LOG = LoggerFactory.getLogger(DuelService.class);
    public static final String TYPE = "lobbyDuels";
    private static final String M = "pwpwarfare.duel.";

    private static DuelHall hall = new DuelHall(LobbyRange.DUEL_SLOTS);
    /** Комната → полоса счёта. */
    private static final Map<Integer, ServerBossEvent> BARS = new HashMap<>();
    /** Инвентарь лобби на время дуэли (вернуть после). */
    private static final Map<UUID, ListTag> SAVED = new HashMap<>();
    /** Последняя дуэль игрока — для «Реванш». */
    private static final Map<UUID, Last> LAST = new HashMap<>();
    /** Победы, поражения, ничьи за жизнь лобби. */
    private static final Map<UUID, int[]> RECORD = new HashMap<>();
    /** id → ник (для сообщений, когда игрок уже вышел). */
    private static final Map<String, String> NAMES = new HashMap<>();

    private record Last(String opponent, DuelRules.Settings settings, String result, long until) {}

    private DuelService() {}

    static boolean active() {
        return LobbyRangeService.active() && LobbyRangeService.plan() != null;
    }

    public static void register() {
        DataRequests.register(TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                return DataRequests.empty();
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                return menu(p).toString();
            }
        });
    }

    // ================================================================ кто есть кто

    private static String id(ServerPlayer p) {
        NAMES.put(p.getStringUUID(), p.getScoreboardName());
        return p.getStringUUID();
    }

    /**
     * Ники ушедших, на которых больше не ссылается ни одна комната: вышедший посреди боя остаётся в книге до итога,
     * снимаем после конца боя или закрытия комнаты.
     */
    private static void pruneNames(MinecraftServer server) {
        NAMES.keySet().removeIf(id -> player(server, id) == null && hall.roomOf(id) == null);
    }

    private static ServerPlayer player(MinecraftServer server, String id) {
        try {
            return server.getPlayerList().getPlayer(UUID.fromString(id));
        } catch (IllegalArgumentException e) {
            com.pwp.api.util.LogOnce.warn(LOG, "Duel:id", "Дуэли: не UUID в книге — " + id, e);
            return null;
        }
    }

    private static String name(String id) {
        return NAMES.getOrDefault(id, "?");
    }

    private static long now(MinecraftServer server) {
        return GameClock.serverTicks(server);
    }

    /** Игрок сейчас в дуэльной комнатке (идёт его дуэль). */
    public static boolean inDuel(ServerPlayer p) {
        return hall.inArena(p.getStringUUID());
    }

    /** Слот арены, где хозяин ждёт соперника (своя комната без боя), или −1. */
    private static int waitingSlot(String id) {
        DuelHall.Room r = hall.owned(id);
        return r == null || r.fighting() ? -1 : r.slot();
    }

    /**
     * В дуэли или ждёт соперника на арене — отказ с причиной (снаряжение, перенос и машина «Стрельбища» там закрыты).
     */
    static boolean denyInDuel(ServerPlayer p) {
        if (inDuel(p)) {
            PlayerFeedback.deny(p, M + "deny.in_duel");
            return true;
        }
        if (waitingSlot(p.getStringUUID()) < 0) return false;
        PlayerFeedback.deny(p, M + "deny.waiting");
        return true;
    }

    /** Хозяин — на своё место арены (сторона A), ждать соперника; инвентарь лобби при нём. */
    private static void toArena(ServerPlayer p, int slot) {
        if (p.isPassenger()) p.stopRiding();
        double[] at = LobbyRangeService.plan().duelSpawn(slot, 0);
        p.teleportTo(p.server.overworld(), at[0], at[1], at[2], (float) at[3], 0F);
        p.fallDistance = 0;
        noFlight(p);
    }

    /** В хаб лобби, если стоит в арене {@code slot} (вышел сам — не тянем). */
    private static void toHub(ServerPlayer p, int slot) {
        ServerLevel level = p.server.overworld();
        if (p.level() != level || LobbyRange.duelRoomAt(p.getX(), p.getZ()) != slot) return;
        double[] at = LobbyRangeService.plan().spawn();
        p.teleportTo(level, at[0], at[1], at[2], (float) at[3], 0F);
    }

    /** Урон {@code culprit} по {@code victim} — дуэльный (оба в одной комнатке, идёт бой). */
    public static boolean duelHit(LivingEntity victim, ServerPlayer culprit) {
        if (!(victim instanceof ServerPlayer v) || culprit == null || culprit == v) return false;
        int r = hall.arenaOf(v.getStringUUID());
        if (r < 0 || r != hall.arenaOf(culprit.getStringUUID())) return false;
        DuelMatch m = hall.match(r);
        return m != null && m.fighting();
    }

    // ================================================================ действия игрока

    /** Создать свою комнату или поменять настройки (не в бою); арена слота строится в выбранном дизайне. */
    static void configure(ServerPlayer p, DuelRules.Settings s) {
        if (!lobby(p)) return;
        MinecraftServer server = p.server;
        long now = now(server);
        String me = id(p);
        boolean had = hall.owned(me) != null;
        DuelHall.Room before = hall.owned(me);
        DuelRules.Settings old = before == null ? null : before.settings();
        boolean kits = LobbyRangeService.kitInfo(s.factionA(), s.kitA()) != null
                && LobbyRangeService.kitInfo(s.factionB(), s.kitB()) != null;
        String deny = hall.configure(me, s, kits, now);
        if (deny != null) {
            PlayerFeedback.deny(p, deny, "", hall.quitBlockSeconds(me, now));
            return;
        }
        DuelHall.Room r = hall.owned(me);
        boolean rebuilt = old == null || old.design() != s.design() || old.seed() != s.seed();
        if (rebuilt) LobbyRangeService.buildArena(server.overworld(), r.slot(), s.design(), s.seed());
        // новая комната — хозяин на арену ждать; перестроили вокруг него — снова на место (не в укрытии)
        if (!had || rebuilt) toArena(p, r.slot());
        PlayerFeedback.info(p, had ? M + "room_saved" : M + "room_created");
    }

    static void closeRoom(ServerPlayer p) {
        if (!lobby(p)) return;
        String me = id(p);
        DuelHall.Room own = hall.owned(me);
        if (own == null) {
            PlayerFeedback.deny(p, DuelRules.K + "no_room");
            return;
        }
        if (own.fighting()) {
            PlayerFeedback.deny(p, DuelRules.K + "busy_me");
            return;
        }
        DuelHall.Invite out = hall.outgoing(me, now(p.server));
        if (out != null) clearOffer(p.server, out);
        DuelHall.Room r = hall.close(me);
        if (r != null && r.guest() != null) tell(p.server, r.guest(), M + "room_closed", p.getScoreboardName());
        if (r != null) toHub(p, r.slot());
        pruneNames(p.server);
        PlayerFeedback.info(p, M + "closed_room");
    }

    /** Войти соперником в комнату {@code roomId}; меньше нуля — «Быстрый вход». */
    static void join(ServerPlayer p, int roomId) {
        if (!lobby(p)) return;
        long now = now(p.server);
        String me = id(p);
        DuelHall.Invite mine = hall.outgoing(me, now);
        String deny = roomId < 0 ? hall.quickJoin(me, now) : hall.join(me, roomId, false, now);
        if (deny != null) {
            PlayerFeedback.deny(p, deny, "", hall.quitBlockSeconds(me, now));
            return;
        }
        if (mine != null && hall.outgoing(me, now) == null) clearOffer(p.server, mine);
        joined(p, now);
    }

    /** Вошёл в комнату: хозяину — кто, прочие приглашения к вошедшему — снять, бой — начать. */
    private static void joined(ServerPlayer p, long now) {
        MinecraftServer server = p.server;
        String me = id(p);
        DuelHall.Room r = hall.guestRoom(me);
        if (r == null) return;
        for (DuelHall.Invite i : hall.dropInvitesTo(me)) {
            sendClear(p, name(i.from()));
            tell(server, i.from(), M + "target_busy", p.getScoreboardName());
        }
        tell(server, r.owner(), M + "joined", p.getScoreboardName());
        startReady(server, now);
    }

    /** Выйти из чужой комнаты до боя или отозвать своё приглашение. */
    static void leave(ServerPlayer p) {
        if (!lobby(p)) return;
        String me = id(p);
        DuelHall.Room r = hall.leaveAsGuest(me);
        if (r != null) {
            tell(p.server, r.owner(), M + "partner_left", p.getScoreboardName());
            PlayerFeedback.info(p, M + "left_room_ok");
            return;
        }
        DuelHall.Invite i = hall.cancelInvite(me);
        if (i != null) {
            clearOffer(p.server, i);
            PlayerFeedback.info(p, M + "cancelled");
        }
    }

    static void invite(ServerPlayer p, String targetName) {
        if (!lobby(p)) return;
        MinecraftServer server = p.server;
        long now = now(server);
        ServerPlayer t = server.getPlayerList().getPlayerByName(targetName);
        boolean online = t != null && !Bots.isBot(t) && !t.isSpectator();
        String me = id(p);
        DuelHall.Invite prev = hall.outgoing(me, now);
        String deny = hall.invite(me, online ? id(t) : "?" + targetName, online, now);
        if (deny != null) {
            PlayerFeedback.deny(p, deny, targetName, hall.quitBlockSeconds(me, now));
            return;
        }
        if (prev != null && !prev.to().equals(t.getStringUUID())) clearOffer(server, prev);
        DuelHall.Room r = hall.owned(me);
        DuelRules.Settings s = r.settings();
        PacketHandler.INSTANCE.send(
                PacketDistributor.PLAYER.with(() -> t),
                new DuelPackets.Offer(
                        p.getScoreboardName(), s.name(), s.design().id, s.kitA(), s.kitB(), s.wins(), (int)
                                (DuelRules.REQUEST_TICKS / DuelRules.SECOND)));
        PlayerFeedback.info(p, M + "sent", t.getScoreboardName(), DuelRules.REQUEST_TICKS / DuelRules.SECOND);
    }

    static void answer(ServerPlayer p, String fromName, boolean accept) {
        if (!lobby(p)) return;
        MinecraftServer server = p.server;
        long now = now(server);
        ServerPlayer from = server.getPlayerList().getPlayerByName(fromName);
        if (from == null) {
            if (accept) PlayerFeedback.deny(p, DuelRules.K + "expired", fromName);
            sendClear(p, fromName);
            return;
        }
        String me = id(p), them = id(from);
        if (!accept) {
            if (hall.decline(me, them, now) != null) PlayerFeedback.info(from, M + "declined", p.getScoreboardName());
            return;
        }
        String deny = hall.accept(me, them, now);
        if (deny != null) {
            PlayerFeedback.deny(p, deny, fromName, hall.quitBlockSeconds(me, now));
            if ((DuelRules.K + "expired").equals(deny)) sendClear(p, fromName);
            return;
        }
        joined(p, now);
    }

    static void surrender(ServerPlayer p) {
        if (!lobby(p)) return;
        String me = id(p);
        int slot = hall.arenaOf(me);
        if (slot < 0) {
            PlayerFeedback.deny(p, DuelRules.K + "not_in_duel");
            return;
        }
        MinecraftServer server = p.server;
        long now = now(server);
        DuelHall.Left l = hall.leave(me, false, now);
        if (l.event() != null) handle(server, slot, hall.match(slot), l.event(), now);
    }

    static void setAccepting(ServerPlayer p, boolean on) {
        if (!lobby(p)) return;
        hall.setAccepting(id(p), on);
        PlayerFeedback.info(p, on ? M + "accepting_on" : M + "accepting_off");
    }

    private static boolean lobby(ServerPlayer p) {
        if (active()) return !p.isSpectator();
        PlayerFeedback.deny(p, DuelRules.K + "lobby_only");
        return false;
    }

    private static void tell(MinecraftServer server, String id, String key, Object... args) {
        ServerPlayer x = player(server, id);
        if (x != null) PlayerFeedback.info(x, key, args);
    }

    // ================================================================ приглашение позванному

    private static void sendClear(ServerPlayer to, String fromName) {
        PacketHandler.INSTANCE.send(
                PacketDistributor.PLAYER.with(() -> to), new DuelPackets.Offer(fromName, "", "", "", "", 0, 0));
    }

    private static void clearOffer(MinecraftServer server, DuelHall.Invite i) {
        ServerPlayer to = player(server, i.to());
        if (to != null) sendClear(to, name(i.from()));
    }

    // ================================================================ ход дуэлей

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !active()) return;
        MinecraftServer server = e.getServer();
        long now = now(server);
        if (now % DuelRules.SECOND == 0) {
            for (DuelHall.Invite i : hall.expire(now)) {
                ServerPlayer from = player(server, i.from());
                if (from != null) PlayerFeedback.info(from, M + "no_answer", name(i.to()));
                clearOffer(server, i);
            }
            LAST.values().removeIf(l -> l.until() <= now);
        }
        startReady(server, now);
        holdWaiting(server);
        for (int r = 0; r < hall.slotCount(); r++) {
            DuelMatch m = hall.match(r);
            if (m != null) step(server, r, m, now);
        }
    }

    /**
     * Хозяева ждут соперника на своих аренах: полёт выключен; ушёл с арены (перенесли, {@code /tp}) — комната
     * закрывается, хозяину — почему.
     */
    private static void holdWaiting(MinecraftServer server) {
        for (DuelHall.Room r : hall.rooms()) {
            if (r.fighting()) continue;
            ServerPlayer p = player(server, r.owner());
            if (p == null) continue;
            boolean out = p.isSpectator()
                    || p.level() != server.overworld()
                    || LobbyRange.duelRoomAt(p.getX(), p.getZ()) != r.slot();
            if (!out) {
                noFlight(p);
                continue;
            }
            DuelHall.Invite inv = hall.outgoing(r.owner(), now(server));
            if (inv != null) clearOffer(server, inv);
            hall.close(r.owner());
            if (r.guest() != null) tell(server, r.guest(), M + "room_closed", p.getScoreboardName());
            PlayerFeedback.info(p, M + "left_waiting");
            pruneNames(server);
        }
    }

    private static void startReady(MinecraftServer server, long now) {
        for (DuelHall.Start st : hall.pump(now))
            begin(server, st.room().slot(), st.room().match(), now);
    }

    /** Комнатка выдана паре: сохранить инвентарь лобби, полоса счёта, первый раунд. */
    private static void begin(MinecraftServer server, int r, DuelMatch m, long now) {
        ServerPlayer a = player(server, m.a()), b = player(server, m.b());
        if (a == null || b == null) {
            // успел выйти между «вошёл» и боем (выход и так распускает пару) — на всякий случай
            hall.finish(r);
            for (ServerPlayer x : new ServerPlayer[] {a, b})
                if (x != null) PlayerFeedback.info(x, M + "partner_left", "?");
            return;
        }
        // арена — в дизайне комнаты (хозяин мог сменить), побитое прошлым боем — починить
        LobbyRangeService.buildArena(
                server.overworld(), r, m.settings().design(), m.settings().seed());
        ServerBossEvent bar = new ServerBossEvent(
                Component.translatable(M + "bar.wait"),
                BossEvent.BossBarColor.YELLOW,
                BossEvent.BossBarOverlay.PROGRESS);
        for (ServerPlayer x : new ServerPlayer[] {a, b}) {
            if (x.isPassenger()) x.stopRiding();
            SAVED.put(x.getUUID(), x.getInventory().save(new ListTag()));
            bar.addPlayer(x);
            PlayerFeedback.info(
                    x,
                    M + "started",
                    x == a ? b.getScoreboardName() : a.getScoreboardName(),
                    m.settings().wins());
        }
        BARS.put(r, bar);
        LOG.info(
                "Дуэль: {} против {} на арене {} ({} {}/{} против {}/{}, до {} побед)",
                a.getScoreboardName(),
                b.getScoreboardName(),
                r + 1,
                m.settings().design().id,
                m.settings().factionA(),
                m.settings().kitA(),
                m.settings().factionB(),
                m.settings().kitB(),
                m.settings().wins());
        roundStart(server, r, m);
    }

    private static void step(MinecraftServer server, int r, DuelMatch m, long now) {
        ServerPlayer a = player(server, m.a()), b = player(server, m.b());
        DuelMatch.Phase ph = m.phase();
        boolean live =
                ph == DuelMatch.Phase.COUNTDOWN || ph == DuelMatch.Phase.FIGHT || ph == DuelMatch.Phase.ROUND_END;
        if (live) {
            String[] ids = {m.a(), m.b()};
            ServerPlayer[] ps = {a, b};
            for (int i = 0; i < 2; i++) {
                ServerPlayer p = ps[i];
                boolean out = p == null
                        || p.isSpectator()
                        || p.level() != server.overworld()
                        || LobbyRange.duelRoomAt(p.getX(), p.getZ()) != r;
                if (out) {
                    if (p != null) PlayerFeedback.info(p, M + "left_room");
                    DuelHall.Left l = hall.leave(ids[i], false, now);
                    if (l.event() != null) handle(server, r, m, l.event(), now);
                    return;
                }
                noFlight(p);
            }
            if (ph == DuelMatch.Phase.COUNTDOWN) {
                hold(a, r, 0);
                hold(b, r, 1);
                long left = m.phaseUntil() - now;
                if (left > 0 && left % DuelRules.SECOND == 0) countdown(m, a, b, (int) (left / DuelRules.SECOND));
            }
        }
        DuelMatch.Event ev = m.tick(now, hp(a), hp(b));
        if (ev != null) handle(server, r, m, ev, now);
        if (now % 10 == 0 && hall.match(r) == m) bar(r, m, now);
    }

    private static void handle(MinecraftServer server, int r, DuelMatch m, DuelMatch.Event ev, long now) {
        ServerPlayer a = player(server, m.a()), b = player(server, m.b());
        switch (ev) {
            case ROUND_START -> roundStart(server, r, m);
            case FIGHT -> {
                for (ServerPlayer x : new ServerPlayer[] {a, b}) {
                    if (x == null) continue;
                    title(x, Component.translatable(M + "title.fight"), null);
                    sound(x, SoundEvents.NOTE_BLOCK_BELL.get(), 1.4F);
                }
            }
            case ROUND_END -> {
                for (ServerPlayer x : new ServerPlayer[] {a, b}) {
                    if (x == null) continue;
                    heal(x);
                    String mine = x.getStringUUID();
                    DuelMatch.Side me = m.sideOf(mine);
                    String key = m.lastRound() == DuelMatch.Side.DRAW
                            ? "title.round_draw"
                            : m.lastRound() == me ? "title.round_won" : "title.round_lost";
                    int[] sc = m.score(mine);
                    title(
                            x,
                            Component.translatable(M + key),
                            Component.translatable(
                                    m.lastByTime() ? M + "title.score_time" : M + "title.score", sc[0], sc[1]));
                }
            }
            case RESULT -> result(r, m, a, b, now);
            case DONE -> finish(server, r, m, now);
        }
    }

    /** Новый раунд: на места лицом друг к другу, кит заново, здоровье полное, оброненное убрать. */
    private static void roundStart(MinecraftServer server, int r, DuelMatch m) {
        LobbyRange plan = LobbyRangeService.plan();
        ServerLevel level = server.overworld();
        clearItems(level, r);
        String[] ids = {m.a(), m.b()};
        for (int side = 0; side < 2; side++) {
            ServerPlayer p = player(server, ids[side]);
            if (p == null) continue;
            String[] k = m.settings().kit(side);
            WarfareWorldData.KitInfo kit = LobbyRangeService.kitInfo(k[0], k[1]);
            if (kit == null)
                com.pwp.api.util.LogOnce.warn(
                        LOG,
                        "Duel:kit",
                        "Дуэли: кита " + k[0] + "/" + k[1] + " больше нет — раунд без снаряжения",
                        null);
            double[] at = plan.duelSpawn(r, side);
            p.teleportTo(level, at[0], at[1], at[2], (float) at[3], 0F);
            if (kit != null) {
                ResupplyHandler.applyKitToPlayer(p, kit);
                ItemStack box = LobbyRangeService.ammoBox();
                if (!box.isEmpty() && !p.getInventory().add(box))
                    LOG.debug("Дуэли: ящику патронов нет места у {}", p.getScoreboardName());
            }
            heal(p);
            noFlight(p);
        }
    }

    /** Отсчёт перед раундом: цифра крупно, под ней раунд и счёт. */
    private static void countdown(DuelMatch m, ServerPlayer a, ServerPlayer b, int secs) {
        for (ServerPlayer x : new ServerPlayer[] {a, b}) {
            if (x == null) continue;
            int[] sc = m.score(x.getStringUUID());
            title(
                    x,
                    Component.literal(String.valueOf(secs)),
                    Component.translatable(M + "title.round", m.round(), sc[0], sc[1]));
            sound(x, SoundEvents.NOTE_BLOCK_HAT.get(), 1F);
        }
    }

    private static void result(int r, DuelMatch m, ServerPlayer a, ServerPlayer b, long now) {
        DuelMatch.Side w = m.winner();
        LOG.info(
                "Дуэль в комнате {}: {} {}:{} {} — {}{}",
                r + 1,
                name(m.a()),
                m.scoreA(),
                m.scoreB(),
                name(m.b()),
                w,
                m.forfeited() ? " (сдача/уход)" : "");
        String[] ids = {m.a(), m.b()};
        for (String id : ids) {
            DuelMatch.Side me = m.sideOf(id);
            String res = w == DuelMatch.Side.DRAW ? "draw" : w == me ? "won" : "lost";
            int[] rec = RECORD.computeIfAbsent(UUID.fromString(id), k -> new int[3]);
            rec[w == DuelMatch.Side.DRAW ? 2 : w == me ? 0 : 1]++;
            LAST.put(
                    UUID.fromString(id),
                    new Last(
                            name(m.opponent(id)),
                            m.settings(),
                            res,
                            now + DuelRules.RESULT_TICKS + DuelRules.REMATCH_TICKS));
        }
        for (ServerPlayer x : new ServerPlayer[] {a, b}) {
            if (x == null) continue;
            heal(x);
            String mine = x.getStringUUID();
            DuelMatch.Side me = m.sideOf(mine);
            String key = w == DuelMatch.Side.DRAW ? "title.draw" : w == me ? "title.victory" : "title.defeat";
            int[] sc = m.score(mine);
            Component sub = m.forfeited() && w == me
                    ? Component.translatable(M + "title.forfeit", sc[0], sc[1])
                    : Component.translatable(M + "title.score", sc[0], sc[1]);
            title(x, Component.translatable(M + key), sub);
            sound(x, w == me ? SoundEvents.PLAYER_LEVELUP : SoundEvents.NOTE_BLOCK_BASS.get(), 1F);
        }
    }

    /** Итог показан: в хаб, кит забрать, инвентарь лобби вернуть, комнату освободить. */
    private static void finish(MinecraftServer server, int r, DuelMatch m, long now) {
        ServerBossEvent bar = BARS.remove(r);
        if (bar != null) bar.removeAllPlayers();
        LobbyRange plan = LobbyRangeService.plan();
        ServerLevel level = server.overworld();
        DuelHall.Room room = hall.finish(r);
        // комната осталась (хозяин не уходил) — хозяин ждёт следующего соперника на арене, остальные — в хаб
        String waits = room != null && hall.room(room.id()) == room ? room.owner() : null;
        for (String id : new String[] {m.a(), m.b()}) {
            ServerPlayer p = player(server, id);
            if (p == null) continue;
            restore(p);
            // ушёл из комнатки сам (умер, перенесли) — назад не тянем, только кит забираем
            boolean here = LobbyRange.duelRoomAt(p.getX(), p.getZ()) == r && p.level() == level;
            if (here && id.equals(waits)) {
                toArena(p, r);
                PlayerFeedback.info(p, M + "back_waiting", name(m.opponent(id)));
                continue;
            }
            if (here) {
                double[] at = plan.spawn();
                p.teleportTo(level, at[0], at[1], at[2], (float) at[3], 0F);
            }
            PlayerFeedback.info(p, M + "back", name(m.opponent(id)));
        }
        clearItems(level, r);
        pruneNames(server);
        startReady(server, now);
    }

    /** Кит забрать, инвентарь лобби вернуть (как был до дуэли). */
    private static void restore(ServerPlayer p) {
        p.getInventory().clearContent();
        ResupplyHandler.clearCurios(p);
        WarfareData.of(p).remove(WarfareKeys.CURRENT_KIT);
        ListTag saved = SAVED.remove(p.getUUID());
        if (saved != null) p.getInventory().load(saved);
        KitUtil.syncMyKit(p);
        heal(p);
    }

    private static void heal(ServerPlayer p) {
        p.removeAllEffects();
        p.clearFire();
        p.setHealth(p.getMaxHealth());
        p.getFoodData().setFoodLevel(20);
        p.getFoodData().setSaturation(5F);
        p.setAirSupply(p.getMaxAirSupply());
        p.fallDistance = 0;
    }

    /** В отсчёте стоят на месте (поворачиваться можно). */
    private static void hold(ServerPlayer p, int r, int side) {
        if (p == null) return;
        double[] at = LobbyRangeService.plan().duelSpawn(r, side);
        if (p.distanceToSqr(at[0], at[1], at[2]) > 0.25)
            p.teleportTo(p.serverLevel(), at[0], at[1], at[2], p.getYRot(), p.getXRot());
    }

    /** Полёт «Поддержки PWP» в комнатке выключен (вернётся сам после дуэли — {@code SupportFxService}). */
    private static void noFlight(ServerPlayer p) {
        if (!p.getAbilities().mayfly && !p.getAbilities().flying) return;
        p.getAbilities().mayfly = false;
        p.getAbilities().flying = false;
        p.onUpdateAbilities();
    }

    private static double hp(ServerPlayer p) {
        return p == null || p.getMaxHealth() <= 0 ? 0 : p.getHealth() / p.getMaxHealth();
    }

    private static void clearItems(ServerLevel level, int r) {
        int cx = LobbyRange.duelCenterX(r), cz = LobbyRange.duelCenterZ(r), h = LobbyRange.DUEL_HALF + 1;
        LobbyRange plan = LobbyRangeService.plan();
        AABB box = new AABB(
                cx - h, plan.groundY(), cz - h, cx + h + 1, plan.groundY() + LobbyRange.DUEL_WALL_H + 4, cz + h + 1);
        level.getEntitiesOfClass(ItemEntity.class, box).forEach(ItemEntity::discard);
    }

    /** Полоса босса: «Ник 1 : 0 Ник · раунд 2 · 1:23», заполнение — время раунда. */
    private static void bar(int r, DuelMatch m, long now) {
        ServerBossEvent bar = BARS.get(r);
        if (bar == null) return;
        int left = DuelRules.secondsLeft(m.phaseUntil(), now);
        String time = String.format(Locale.ROOT, "%d:%02d", left / 60, left % 60);
        String phase = m.phase().name().toLowerCase(Locale.ROOT);
        bar.setName(Component.translatable(
                M + "bar." + phase, name(m.a()), m.scoreA(), m.scoreB(), name(m.b()), m.round(), time));
        bar.setProgress(
                m.phase() == DuelMatch.Phase.FIGHT
                        ? Math.max(
                                0F,
                                Math.min(
                                        1F,
                                        (m.phaseUntil() - now)
                                                / (float) m.settings().roundTicks()))
                        : 1F);
        bar.setColor(m.phase() == DuelMatch.Phase.FIGHT ? BossEvent.BossBarColor.RED : BossEvent.BossBarColor.YELLOW);
    }

    private static void title(ServerPlayer p, Component title, Component sub) {
        p.connection.send(new ClientboundSetTitlesAnimationPacket(3, 24, 8));
        p.connection.send(new ClientboundSetSubtitleTextPacket(sub == null ? Component.empty() : sub));
        p.connection.send(new ClientboundSetTitleTextPacket(title));
    }

    private static void sound(ServerPlayer p, SoundEvent s, float pitch) {
        p.playNotifySound(s, SoundSource.PLAYERS, 0.8F, pitch);
    }

    // ================================================================ урон

    /**
     * Урон дуэлянту или от дуэлянта проходит, только если это соперники одной комнатки в бою: ни третий, ни свой
     * взрыв, ни падение, ни кровотечение. {@code /kill} — проходит (настоящая смерть = поражение, {@link #onDeath}).
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(LivingAttackEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer v) || !active()) return;
        DamageSource src = e.getSource();
        if (src.is(DamageTypes.GENERIC_KILL)) return;
        ServerPlayer c = DamageOwner.of(src, v.server);
        boolean victimIn = hall.inArena(v.getStringUUID());
        boolean culpritIn = c != null && hall.inArena(c.getStringUUID());
        if (!victimIn && !culpritIn) return;
        if (!duelHit(v, c)) e.setCanceled(true);
    }

    /** Смертельный выстрел соперника: смерти нет — очко сопернику, оба лечатся к следующему раунду. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDamage(LivingDamageEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer v) || !active()) return;
        int r = hall.arenaOf(v.getStringUUID());
        if (r < 0 || e.getSource().is(DamageTypes.GENERIC_KILL)) return;
        ServerPlayer c = DamageOwner.of(e.getSource(), v.server);
        if (!duelHit(v, c)) {
            e.setCanceled(true);
            return;
        }
        if (e.getAmount() < v.getHealth()) return;
        e.setCanceled(true);
        long now = now(v.server);
        DuelMatch m = hall.match(r);
        DuelMatch.Event ev = m.killed(v.getStringUUID(), now);
        if (ev != null) handle(v.server, r, m, ev, now);
    }

    /** Настоящая смерть в комнатке ({@code /kill}) — поражение. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDeath(LivingDeathEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer v) || !active()) return;
        int r = hall.arenaOf(v.getStringUUID());
        if (r < 0) return;
        long now = now(v.server);
        DuelHall.Left l = hall.leave(v.getStringUUID(), false, now);
        if (l.event() != null) handle(v.server, r, hall.match(r), l.event(), now);
    }

    // ================================================================ вход и выход

    /**
     * Вышел (в том числе переброс в матч): дуэль сдана, пара распущена, вызовы сняты. Кит забирается и игрок ставится в
     * хаб до сохранения — в следующий вход он не окажется в закрытой комнатке со снаряжением.
     */
    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !active()) return;
        MinecraftServer server = p.server;
        long now = now(server);
        String me = p.getStringUUID();
        DuelHall.Invite out = hall.outgoing(me, now);
        if (out != null) clearOffer(server, out);
        int r = hall.arenaOf(me);
        int waiting = waitingSlot(me);
        DuelHall.Left l = hall.leave(me, true, now);
        // ждал соперника на арене — в хаб до сохранения (комната закрыта, в следующий вход не в пустой арене)
        if (waiting >= 0 && LobbyRange.duelRoomAt(p.getX(), p.getZ()) == waiting) {
            double[] at = LobbyRangeService.plan().spawn();
            p.moveTo(at[0], at[1], at[2], (float) at[3], 0F);
        }
        // посреди боя второму всё скажет итог («соперник ушёл»), до боя — что дуэли не будет
        if (l.partner() != null && r < 0) {
            ServerPlayer other = player(server, l.partner());
            if (other != null) PlayerFeedback.info(other, M + "partner_left", p.getScoreboardName());
        }
        if (r >= 0) {
            ServerBossEvent bar = BARS.get(r);
            if (bar != null) bar.removePlayer(p);
            restore(p);
            double[] at = LobbyRangeService.plan().spawn();
            p.moveTo(at[0], at[1], at[2], (float) at[3], 0F);
            if (l.event() != null) handle(server, r, hall.match(r), l.event(), now);
        }
        // ник ушедшего нужен, только пока на него ссылается комната (итог боя, полоса счёта); вызовы и место гостя
        // уход уже снял, в «Реванш» ник лежит строкой — иначе книга ников росла бы с каждым заходившим
        if (hall.roomOf(me) == null) NAMES.remove(me);
    }

    /** Вошёл в закрытой комнатке без дуэли (лобби упало посреди боя) — в хаб, кит дуэли забрать. */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !active()) return;
        if (LobbyRange.duelRoomAt(p.getX(), p.getZ()) < 0 || hall.inArena(p.getStringUUID())) return;
        p.getInventory().clearContent();
        ResupplyHandler.clearCurios(p);
        WarfareData.of(p).remove(WarfareKeys.CURRENT_KIT);
        KitUtil.syncMyKit(p);
        double[] at = LobbyRangeService.plan().spawn();
        p.teleportTo(p.serverLevel(), at[0], at[1], at[2], (float) at[3], 0F);
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent e) {
        hall = new DuelHall(LobbyRange.DUEL_SLOTS);
        BARS.clear();
        SAVED.clear();
        LAST.clear();
        RECORD.clear();
        NAMES.clear();
    }

    // ================================================================ меню

    /**
     * Для экрана «Дуэли»: комнаты (чья, вид, киты, кто в ней, идёт ли бой), своя комната или та, где ты соперник,
     * приглашения, свой бой, реванш, счёт, игроки лобби, фракции и роли.
     */
    static JsonObject menu(ServerPlayer p) {
        JsonObject o = new JsonObject();
        o.addProperty("active", active());
        o.addProperty("ready", active() && LobbyRangeService.kitsReady());
        MinecraftServer server = p.server;
        long now = now(server);
        String me = id(p);
        o.addProperty("accepting", hall.accepting(me));
        o.addProperty("slots", hall.slotCount());
        o.addProperty("fights", hall.fights());
        o.addProperty("quitBlock", hall.quitBlockSeconds(me, now));
        JsonArray rooms = new JsonArray();
        for (DuelHall.Room r : hall.rooms()) {
            JsonObject ro = settings(r.settings());
            ro.addProperty("id", r.id());
            ro.addProperty("owner", name(r.owner()));
            ro.addProperty("guest", r.guest() == null ? "" : name(r.guest()));
            ro.addProperty("fighting", r.fighting());
            ro.addProperty("mine", r.owner().equals(me));
            ro.addProperty("joined", me.equals(r.guest()));
            if (r.fighting()) {
                ro.addProperty("scoreA", r.match().scoreA());
                ro.addProperty("scoreB", r.match().scoreB());
                ro.addProperty("round", r.match().round());
            }
            rooms.add(ro);
        }
        o.add("rooms", rooms);
        DuelHall.Invite out = hall.outgoing(me, now);
        if (out != null) {
            JsonObject oo = new JsonObject();
            oo.addProperty("to", name(out.to()));
            oo.addProperty("seconds", out.secondsLeft(now));
            o.add("outgoing", oo);
        }
        JsonArray in = new JsonArray();
        for (DuelHall.Invite i : hall.incoming(me, now)) {
            DuelHall.Room r = hall.room(i.room());
            if (r == null) continue;
            JsonObject io = settings(r.settings());
            io.addProperty("from", name(i.from()));
            io.addProperty("seconds", i.secondsLeft(now));
            in.add(io);
        }
        o.add("incoming", in);
        int slot = hall.arenaOf(me);
        if (slot >= 0) {
            DuelMatch m = hall.match(slot);
            int[] sc = m.score(me);
            JsonObject d = new JsonObject();
            d.addProperty("opponent", name(m.opponent(me)));
            d.addProperty("my", sc[0]);
            d.addProperty("their", sc[1]);
            d.addProperty("round", m.round());
            d.addProperty("wins", m.settings().wins());
            o.add("duel", d);
        }
        Last last = LAST.get(p.getUUID());
        if (last != null && last.until() > now) {
            JsonObject lo = new JsonObject();
            lo.addProperty("opponent", last.opponent());
            lo.addProperty("result", last.result());
            o.add("last", lo);
        }
        int[] rec = RECORD.getOrDefault(p.getUUID(), new int[3]);
        JsonArray ra = new JsonArray();
        for (int x : rec) ra.add(x);
        o.add("record", ra);
        List<ServerPlayer> others = new ArrayList<>(server.getPlayerList().getPlayers());
        others.sort((x, y) -> x.getScoreboardName().compareToIgnoreCase(y.getScoreboardName()));
        JsonArray players = new JsonArray();
        for (ServerPlayer x : others) {
            if (x == p || Bots.isBot(x) || x.isSpectator()) continue;
            String xid = id(x);
            JsonObject po = new JsonObject();
            po.addProperty("name", x.getScoreboardName());
            po.addProperty("busy", hall.busy(xid));
            po.addProperty("inDuel", hall.inArena(xid));
            po.addProperty("accepting", hall.accepting(xid));
            players.add(po);
        }
        o.add("players", players);
        o.add("factions", LobbyRangeService.kitFactions());
        return o;
    }

    private static JsonObject settings(DuelRules.Settings s) {
        JsonObject o = new JsonObject();
        o.addProperty("name", s.name());
        o.addProperty("design", s.design().id);
        o.addProperty("seed", s.seed());
        o.addProperty("factionA", s.factionA());
        o.addProperty("kitA", s.kitA());
        o.addProperty("factionB", s.factionB());
        o.addProperty("kitB", s.kitB());
        o.addProperty("wins", s.wins());
        o.addProperty("roundSeconds", s.roundSeconds());
        o.addProperty("open", s.open());
        return o;
    }
}
