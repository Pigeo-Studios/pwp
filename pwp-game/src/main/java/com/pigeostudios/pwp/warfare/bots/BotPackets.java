package com.pigeostudios.pwp.warfare.bots;

import com.google.gson.JsonObject;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.PwpPermissions;
import com.pwp.coreclient.network.data.AdminAction;
import com.pwp.coreclient.network.data.DataRequests;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.simple.SimpleChannel;

/** Вкладка «Боты» админ-панели: пакет на действие, всё — ADMIN и в аудит-лог ({@link AdminAction#runLocal}). */
public final class BotPackets {
    public static final String DATA_TYPE = "adminBots";
    public static final String ADD = "bots.add";
    public static final String REMOVE = "bots.remove";
    public static final String CONFIG = "bots.config";
    public static final String ORDER = "bots.order";

    private BotPackets() {}

    private static void run(ServerPlayer s, String action, String details, Supplier<String> body) {
        AdminAction.runLocal(s, action, AccessLevel.ADMIN, details, body);
    }

    public static void registerData() {
        DataRequests.register(DATA_TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                return DataRequests.empty();
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                if (!PwpPermissions.has(p, AccessLevel.ADMIN)) {
                    JsonObject o = new JsonObject();
                    o.addProperty("error", AdminAction.ERR_NO_PERMISSION);
                    return o.toString();
                }
                return BotService.info(p.server).toString();
            }
        });
    }

    /** В самый конец канала warfare. */
    public static int register(SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(Add.class, Add::encode, Add::decode)
                .c2s(Remove.class, Remove::encode, Remove::decode)
                .c2s(Configure.class, Configure::encode, Configure::decode)
                .c2s(Order.class, Order::encode, Order::decode)
                .nextId();
    }

    public record Add(int count, String team) implements Net.C2S {
        public static void encode(Add m, FriendlyByteBuf b) {
            b.writeVarInt(m.count);
            b.writeUtf(m.team, 8);
        }

        public static Add decode(FriendlyByteBuf b) {
            return new Add(b.readVarInt(), b.readUtf(8));
        }

        @Override
        public String validate() {
            return Validate.first(
                    Validate.range("count", count, 1, BotRules.MAX_BOTS),
                    Validate.oneOf("team", team, "AUTO", "BLUE", "RED"));
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, ADD, count + " " + team, () -> BotService.add(s.server, count, team));
        }
    }

    /** {@code count} = 0 — убрать всех. */
    public record Remove(int count) implements Net.C2S {
        public static void encode(Remove m, FriendlyByteBuf b) {
            b.writeVarInt(m.count);
        }

        public static Remove decode(FriendlyByteBuf b) {
            return new Remove(b.readVarInt());
        }

        @Override
        public String validate() {
            return Validate.range("count", count, 0, BotRules.MAX_BOTS);
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, REMOVE, count == 0 ? "all" : String.valueOf(count), () -> BotService.remove(s.server, count));
        }
    }

    /** Настройки: задачи синих и красных, переключатели и стрельба. */
    public record Configure(
            String blue,
            String red,
            boolean squads,
            boolean respawn,
            boolean slots,
            boolean chaos,
            boolean look,
            String fire,
            boolean saveStats,
            boolean partyBots)
            implements Net.C2S {
        public static void encode(Configure m, FriendlyByteBuf b) {
            b.writeUtf(m.blue, 8);
            b.writeUtf(m.red, 8);
            b.writeBoolean(m.squads);
            b.writeBoolean(m.respawn);
            b.writeBoolean(m.slots);
            b.writeBoolean(m.chaos);
            b.writeBoolean(m.look);
            b.writeUtf(m.fire, 8);
            b.writeBoolean(m.saveStats);
            b.writeBoolean(m.partyBots);
        }

        public static Configure decode(FriendlyByteBuf b) {
            return new Configure(
                    b.readUtf(8),
                    b.readUtf(8),
                    b.readBoolean(),
                    b.readBoolean(),
                    b.readBoolean(),
                    b.readBoolean(),
                    b.readBoolean(),
                    b.readUtf(8),
                    b.readBoolean(),
                    // хвостовое поле: клиент без него присылает пакет короче — флаг выключен, протокол прежний
                    b.isReadable() && b.readBoolean());
        }

        @Override
        public String validate() {
            if (BotBehavior.byId(blue) == null || BotBehavior.byId(red) == null) return "behavior";
            return BotFire.byId(fire) == null ? "fire" : null;
        }

        @Override
        public void handle(ServerPlayer s) {
            run(
                    s,
                    CONFIG,
                    toString(),
                    () -> BotService.configure(
                            s,
                            new BotService.Settings(
                                    BotBehavior.byId(blue),
                                    BotBehavior.byId(red),
                                    squads,
                                    respawn,
                                    slots,
                                    chaos,
                                    look,
                                    BotFire.byId(fire),
                                    saveStats,
                                    partyBots,
                                    null)));
        }
    }

    /** Разовый приказ ({@link BotOrders.Order#id}) всем или одной команде. Отчёт приказа — в чат админу. */
    public record Order(String order, String team) implements Net.C2S {
        public static void encode(Order m, FriendlyByteBuf b) {
            b.writeUtf(m.order, 12);
            b.writeUtf(m.team, 8);
        }

        public static Order decode(FriendlyByteBuf b) {
            return new Order(b.readUtf(12), b.readUtf(8));
        }

        @Override
        public String validate() {
            if (BotOrders.Order.byId(order) == null) return "order";
            return Validate.oneOf("team", team, "ALL", "BLUE", "RED");
        }

        @Override
        public void handle(ServerPlayer s) {
            run(
                    s,
                    ORDER,
                    order + " " + team,
                    () -> BotOrders.run(s.server, s, BotOrders.Order.byId(order), team, s::sendSystemMessage));
        }
    }
}
