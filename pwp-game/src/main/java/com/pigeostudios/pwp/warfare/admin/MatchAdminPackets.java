package com.pigeostudios.pwp.warfare.admin;

import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.match.AdminInput;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.StaffPerm;
import com.pwp.coreclient.network.data.AdminAction;
import com.pwp.coreclient.network.data.AdminInfo;
import com.pwp.coreclient.network.data.DataRequests;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * Сеть v2 вкладки «Матч» админ-панели: один пакет = одно действие, поля проверяются в {@code validate()},
 * уровень ADMIN (OWNER — для записи в конфиг) проверяется на сервере в {@link AdminAction#runLocal}, логика —
 * {@link MatchAdmin}. Ответ — {@code actionResult} + свежее {@code adminMatch}.
 */
public final class MatchAdminPackets {
    public static final String START = "match.start";
    public static final String STOP = "match.stop";
    public static final String PAUSE = "match.pause";
    public static final String SKIP_WAITING = "match.skipWaiting";
    public static final String SET_MODE = "match.setMode";
    public static final String SET_DEFENDER = "match.setDefender";
    public static final String SET_FACTION = "match.setFaction";
    public static final String SET_TICKETS = "match.setTickets";
    public static final String SET_WAITING = "match.setWaiting";
    public static final String MAP_PREGEN = "match.mapPregen";

    private MatchAdminPackets() {}

    /** Регистрация типа данных и раздела (commonSetup warfare). */
    public static void registerData() {
        AdminInfo.addFeature(AdminInfo.FEATURE_MATCH);
        AdminInfo.addFeature(AdminInfo.FEATURE_MAP);
        DataRequests.register(MatchAdmin.DATA_TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                return DataRequests.empty();
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                if (!PwpPermissions.has(p, StaffPerm.MATCH_CONTROL)) {
                    JsonObject o = new JsonObject();
                    o.addProperty("error", AdminAction.ERR_NO_PERMISSION);
                    return o.toString();
                }
                return MatchAdmin.toJson(p.serverLevel()).toString();
            }
        });
        // голосовые муты F6 (тип voiceMutes): вкладка «Голос» — список со снятием
        VoiceMuteAdmin.registerData();
    }

    private static void run(ServerPlayer sender, Object packet, String action, StaffPerm perm, Supplier<String> body) {
        // запись пакета (record toString: поля действия) уходит в аудит-лог как details
        AdminAction.runLocal(sender, action, perm, packet.toString(), body);
        // свежее состояние сразу (не ждать опроса вкладки)
        if (PwpPermissions.has(sender, StaffPerm.MATCH_CONTROL)) {
            DataRequests.send(
                    sender,
                    MatchAdmin.DATA_TYPE,
                    MatchAdmin.toJson(sender.serverLevel()).toString());
        }
    }

    public record Start(boolean force) implements Net.C2S {
        public static void encode(Start m, FriendlyByteBuf b) {
            b.writeBoolean(m.force);
        }

        public static Start decode(FriendlyByteBuf b) {
            return new Start(b.readBoolean());
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, this, START, StaffPerm.MATCH_CONTROL, () -> MatchAdmin.start(s.serverLevel(), force));
        }
    }

    public record Stop() implements Net.C2S {
        public static void encode(Stop m, FriendlyByteBuf b) {}

        public static Stop decode(FriendlyByteBuf b) {
            return new Stop();
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, this, STOP, StaffPerm.MATCH_CONTROL, () -> MatchAdmin.stop(s.serverLevel()));
        }
    }

    public record TogglePause() implements Net.C2S {
        public static void encode(TogglePause m, FriendlyByteBuf b) {}

        public static TogglePause decode(FriendlyByteBuf b) {
            return new TogglePause();
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, this, PAUSE, StaffPerm.MATCH_CONTROL, () -> {
                MatchAdmin.togglePause(s.serverLevel());
                return null;
            });
        }
    }

    public record SkipWaiting(boolean force) implements Net.C2S {
        public static void encode(SkipWaiting m, FriendlyByteBuf b) {
            b.writeBoolean(m.force);
        }

        public static SkipWaiting decode(FriendlyByteBuf b) {
            return new SkipWaiting(b.readBoolean());
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, this, SKIP_WAITING, StaffPerm.MATCH_CONTROL, () -> MatchAdmin.skipWaiting(s.serverLevel(), force));
        }
    }

    public record SetMode(String mode) implements Net.C2S {
        public static void encode(SetMode m, FriendlyByteBuf b) {
            b.writeUtf(m.mode, 16);
        }

        public static SetMode decode(FriendlyByteBuf b) {
            return new SetMode(b.readUtf(16));
        }

        @Override
        public String validate() {
            return Validate.oneOf("mode", mode, AdminInput.MODE_AAS, AdminInput.MODE_INVASION);
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, this, SET_MODE, StaffPerm.MATCH_CONTROL, () -> MatchAdmin.setMode(s.serverLevel(), mode));
        }
    }

    public record SetDefender(String team) implements Net.C2S {
        public static void encode(SetDefender m, FriendlyByteBuf b) {
            b.writeUtf(m.team, 8);
        }

        public static SetDefender decode(FriendlyByteBuf b) {
            return new SetDefender(b.readUtf(8));
        }

        @Override
        public String validate() {
            return Validate.oneOf("team", team, "BLUE", "RED");
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, this, SET_DEFENDER, StaffPerm.MATCH_CONTROL, () -> MatchAdmin.setDefender(s.serverLevel(), team));
        }
    }

    public record SetFaction(String team, String faction) implements Net.C2S {
        public static void encode(SetFaction m, FriendlyByteBuf b) {
            b.writeUtf(m.team, 8);
            b.writeUtf(m.faction, 32);
        }

        public static SetFaction decode(FriendlyByteBuf b) {
            return new SetFaction(b.readUtf(8), b.readUtf(32));
        }

        @Override
        public String validate() {
            return Validate.first(Validate.oneOf("team", team, "BLUE", "RED"), Validate.id("faction", faction, 32));
        }

        @Override
        public void handle(ServerPlayer s) {
            run(
                    s,
                    this,
                    SET_FACTION,
                    StaffPerm.MATCH_CONTROL,
                    () -> MatchAdmin.setFaction(s.serverLevel(), team, faction));
        }
    }

    public record SetTickets(String team, int amount) implements Net.C2S {
        public static void encode(SetTickets m, FriendlyByteBuf b) {
            b.writeUtf(m.team, 8);
            b.writeVarInt(m.amount);
        }

        public static SetTickets decode(FriendlyByteBuf b) {
            return new SetTickets(b.readUtf(8), b.readVarInt());
        }

        @Override
        public String validate() {
            return Validate.first(
                    Validate.oneOf("team", team, "BLUE", "RED"),
                    Validate.range("amount", amount, 0, AdminInput.TICKETS_MAX));
        }

        @Override
        public void handle(ServerPlayer s) {
            run(
                    s,
                    this,
                    SET_TICKETS,
                    StaffPerm.MATCH_CONTROL,
                    () -> MatchAdmin.setTickets(s.serverLevel(), team, amount));
        }
    }

    /** {@code persist} — записать дефолт в конфиг «навсегда» (только OWNER). */
    public record SetWaitingSeconds(int seconds, boolean persist) implements Net.C2S {
        public static void encode(SetWaitingSeconds m, FriendlyByteBuf b) {
            b.writeVarInt(m.seconds);
            b.writeBoolean(m.persist);
        }

        public static SetWaitingSeconds decode(FriendlyByteBuf b) {
            return new SetWaitingSeconds(b.readVarInt(), b.readBoolean());
        }

        @Override
        public String validate() {
            return Validate.range("seconds", seconds, AdminInput.WAITING_MIN, AdminInput.WAITING_MAX);
        }

        @Override
        public void handle(ServerPlayer s) {
            run(
                    s,
                    this,
                    SET_WAITING,
                    persist ? StaffPerm.SERVER_PERSIST : StaffPerm.MATCH_CONTROL,
                    () -> MatchAdmin.setWaitingSeconds(s.serverLevel(), seconds, persist));
        }
    }

    /** Регистрация в канале warfare — В КОНЕЦ списка (вызывается из PacketHandler.register). */
    public static void register(Net.Registrar r) {
        r.c2s(Start.class, Start::encode, Start::decode)
                .c2s(Stop.class, Stop::encode, Stop::decode)
                .c2s(TogglePause.class, TogglePause::encode, TogglePause::decode)
                .c2s(SkipWaiting.class, SkipWaiting::encode, SkipWaiting::decode)
                .c2s(SetMode.class, SetMode::encode, SetMode::decode)
                .c2s(SetDefender.class, SetDefender::encode, SetDefender::decode)
                .c2s(SetFaction.class, SetFaction::encode, SetFaction::decode)
                .c2s(SetTickets.class, SetTickets::encode, SetTickets::decode)
                .c2s(SetWaitingSeconds.class, SetWaitingSeconds::encode, SetWaitingSeconds::decode);
    }

    // ---------- 19.11.2026 (протокол 7): рестарт, продление ожидания, победа, перезагрузка ----------

    public static final String RESTART = "match.restart";
    /** Аудит 10: завершить матч (итоги по тикетам) и вернуть всех в лобби — там выбирается новая карта/режим. */
    public static final String TO_LOBBY = "match.toLobby";

    public static final String EXTEND_WAITING = "match.extendWaiting";
    public static final String FORCE_WIN = "match.forceWin";
    public static final String RELOAD_CONFIG = "match.reloadConfig";
    public static final String RELOAD_FACTION_DATA = "match.reloadFactionData";
    public static final String SET_DIVISION = "match.setDivision";

    public record ToLobby() implements Net.C2S {
        public static void encode(ToLobby m, FriendlyByteBuf b) {}

        public static ToLobby decode(FriendlyByteBuf b) {
            return new ToLobby();
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, this, TO_LOBBY, StaffPerm.MATCH_CONTROL, () -> {
                if (com.pigeostudios.pwp.warfare.events.GameLogicEvents.returningToLobby()) {
                    return MatchAdmin.ERR_RETURNING;
                }
                com.pigeostudios.pwp.warfare.server.MatchShutdown.stopGracefully(s.server);
                return null;
            });
        }
    }

    /** Прогрузить всю карту (чанки зоны, затем тайлы) — MapPregen. */
    public record MapPregenStart() implements Net.C2S {
        public static void encode(MapPregenStart m, FriendlyByteBuf b) {}

        public static MapPregenStart decode(FriendlyByteBuf b) {
            return new MapPregenStart();
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, this, MAP_PREGEN, StaffPerm.MATCH_CONTROL, () -> {
                String err = com.pigeostudios.pwp.warfare.server.map.MapPregen.start(s.serverLevel());
                return err; // null — запущено (ответ «OK» и статус во вкладке)
            });
        }
    }

    /** Протокол 20 — в самый конец канала. */
    public static int registerV20(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(MapPregenStart.class, MapPregenStart::encode, MapPregenStart::decode)
                .nextId();
    }

    /** Протокол 12 — в самый конец канала (после PlayerAdminPackets.registerV12). */
    public static int registerV12(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(ToLobby.class, ToLobby::encode, ToLobby::decode)
                .nextId();
    }

    public record Restart() implements Net.C2S {
        public static void encode(Restart m, FriendlyByteBuf b) {}

        public static Restart decode(FriendlyByteBuf b) {
            return new Restart();
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, this, RESTART, StaffPerm.MATCH_CONTROL, () -> MatchAdmin.restart(s.serverLevel()));
        }
    }

    public record ExtendWaiting() implements Net.C2S {
        public static void encode(ExtendWaiting m, FriendlyByteBuf b) {}

        public static ExtendWaiting decode(FriendlyByteBuf b) {
            return new ExtendWaiting();
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, this, EXTEND_WAITING, StaffPerm.MATCH_CONTROL, () -> MatchAdmin.extendWaiting(s.serverLevel()));
        }
    }

    public record ForceWin(String team) implements Net.C2S {
        public static void encode(ForceWin m, FriendlyByteBuf b) {
            b.writeUtf(m.team, 8);
        }

        public static ForceWin decode(FriendlyByteBuf b) {
            return new ForceWin(b.readUtf(8));
        }

        @Override
        public String validate() {
            return Validate.oneOf("team", team, "BLUE", "RED");
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, this, FORCE_WIN, StaffPerm.MATCH_CONTROL, () -> MatchAdmin.forceWin(s.serverLevel(), team));
        }
    }

    public record ReloadConfig() implements Net.C2S {
        public static void encode(ReloadConfig m, FriendlyByteBuf b) {}

        public static ReloadConfig decode(FriendlyByteBuf b) {
            return new ReloadConfig();
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, this, RELOAD_CONFIG, StaffPerm.MATCH_CONTROL, () -> MatchAdmin.reloadMapConfig(s.serverLevel()));
        }
    }

    public record ReloadFactionData() implements Net.C2S {
        public static void encode(ReloadFactionData m, FriendlyByteBuf b) {}

        public static ReloadFactionData decode(FriendlyByteBuf b) {
            return new ReloadFactionData();
        }

        @Override
        public void handle(ServerPlayer s) {
            run(
                    s,
                    this,
                    RELOAD_FACTION_DATA,
                    StaffPerm.MATCH_CONTROL,
                    () -> MatchAdmin.reloadFactionData(s.serverLevel()));
        }
    }

    /** Дивизия команды (этап 6 ROADMAP); {@code division} — id или «auto». */
    public record SetDivision(String team, String division) implements Net.C2S {
        public static void encode(SetDivision m, FriendlyByteBuf b) {
            b.writeUtf(m.team, 8);
            b.writeUtf(m.division, 64);
        }

        public static SetDivision decode(FriendlyByteBuf b) {
            return new SetDivision(b.readUtf(8), b.readUtf(64));
        }

        @Override
        public String validate() {
            return Validate.first(Validate.oneOf("team", team, "BLUE", "RED"), Validate.id("division", division, 64));
        }

        @Override
        public void handle(ServerPlayer s) {
            run(
                    s,
                    this,
                    SET_DIVISION,
                    StaffPerm.MATCH_CONTROL,
                    () -> MatchAdmin.setDivision(s.serverLevel(), team, division));
        }
    }

    // ---------- 18.12.2026: голосование «готовы» за старт кнопкой (раньше — только /pwpwarfare votestart) ----------

    public static final String START_VOTE = "match.startVote";

    /** Включить ({@code active}) или остановить голосование «готовы» за старт ({@link MatchAdmin#setStartVote}). */
    public record StartVote(boolean active) implements Net.C2S {
        public static void encode(StartVote m, FriendlyByteBuf b) {
            b.writeBoolean(m.active);
        }

        public static StartVote decode(FriendlyByteBuf b) {
            return new StartVote(b.readBoolean());
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, this, START_VOTE, StaffPerm.MATCH_CONTROL, () -> MatchAdmin.setStartVote(s.serverLevel(), active));
        }
    }

    /**
     * 18.12.2026 — в самый конец канала: голосование за старт (вкладка «Матч») и голосовые муты ({@link
     * VoiceMuteAdmin}). Только C→S — старому клиенту не мешает, версия канала та же.
     */
    public static int registerTail(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(StartVote.class, StartVote::encode, StartVote::decode)
                .c2s(VoiceMuteAdmin.Unmute.class, VoiceMuteAdmin.Unmute::encode, VoiceMuteAdmin.Unmute::decode)
                .nextId();
    }

    /** Протокол 8 (25.11.2026) — в конец канала, перед пакетом лимитов. */
    public static void registerV8(Net.Registrar r) {
        r.c2s(SetDivision.class, SetDivision::encode, SetDivision::decode);
    }

    /** Регистрация пакетов протокола 7 — В КОНЕЦ канала (после PlayerAdminPackets). */
    public static void registerV7(Net.Registrar r) {
        r.c2s(Restart.class, Restart::encode, Restart::decode)
                .c2s(ExtendWaiting.class, ExtendWaiting::encode, ExtendWaiting::decode)
                .c2s(ForceWin.class, ForceWin::encode, ForceWin::decode)
                .c2s(ReloadConfig.class, ReloadConfig::encode, ReloadConfig::decode)
                .c2s(ReloadFactionData.class, ReloadFactionData::encode, ReloadFactionData::decode);
    }
}
