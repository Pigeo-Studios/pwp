package com.pigeostudios.pwp.warfare.observe;

import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.security.AccessLevel;
import com.pwp.coreclient.network.data.AdminAction;
import com.pwp.coreclient.network.data.ModerationAction;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * Пакеты наблюдателя. Всё про позиции и стрельбу уходит только тому, кого сервер считает модератором-наблюдателем
 * ({@link ObserverService}) — иначе это готовый wallhack.
 */
public final class ObserverPackets {
    private ObserverPackets() {}

    /** Флаги строки игрока. */
    public static final int DOWNED = 1;

    public static final int IN_VEHICLE = 2;
    public static final int SUSPICIOUS = 4;
    public static final int BOT = 8;

    private static final int ENTRIES_MAX = 256;

    public static int register(SimpleChannel channel, int id) {
        return new Net.Registrar(channel, id)
                .c2s(Subscribe.class, Subscribe::encode, Subscribe::decode)
                .c2s(Watch.class, Watch::encode, Watch::decode)
                .s2c(Snapshot.class, Snapshot::encode, Snapshot::decode)
                .s2c(Shot.class, Shot::encode, Shot::decode)
                .nextId();
    }

    /** Присылать / не присылать данные наблюдения. */
    public record Subscribe(boolean on) implements Net.C2S {
        public static void encode(Subscribe m, FriendlyByteBuf b) {
            b.writeBoolean(m.on);
        }

        public static Subscribe decode(FriendlyByteBuf b) {
            return new Subscribe(b.readBoolean());
        }

        @Override
        public void handle(ServerPlayer sender) {
            ObserverService.subscribe(sender, on);
        }
    }

    /** Смотреть камерой игрока (войти в наблюдение, если ещё нет); пустой ник — свободная камера. */
    public record Watch(String target) implements Net.C2S {
        public static void encode(Watch m, FriendlyByteBuf b) {
            b.writeUtf(m.target, 16);
        }

        public static Watch decode(FriendlyByteBuf b) {
            return new Watch(b.readUtf(16));
        }

        @Override
        public String validate() {
            return target.isEmpty() ? null : Validate.id("target", target, 16);
        }

        @Override
        public void handle(ServerPlayer sender) {
            AdminAction.runLocal(
                    sender,
                    ModerationAction.SPECTATE,
                    AccessLevel.MODERATOR,
                    target.isEmpty() ? "free camera" : target,
                    () -> ModerationAction.watch(sender, target));
        }
    }

    /** Игрок в кадре наблюдения. */
    public record Entry(
            int entityId,
            UUID uuid,
            String name,
            String team,
            float x,
            float y,
            float z,
            float yaw,
            float pitch,
            float health,
            float maxHealth,
            int flags,
            String kit,
            String held,
            int shots,
            int hits,
            int headshots) {

        void write(FriendlyByteBuf b) {
            b.writeVarInt(entityId);
            b.writeUUID(uuid);
            b.writeUtf(name, 16);
            b.writeUtf(team, 8);
            b.writeFloat(x);
            b.writeFloat(y);
            b.writeFloat(z);
            b.writeFloat(yaw);
            b.writeFloat(pitch);
            b.writeFloat(health);
            b.writeFloat(maxHealth);
            b.writeByte(flags);
            b.writeUtf(kit, 64);
            b.writeUtf(held, 512);
            b.writeVarInt(shots);
            b.writeVarInt(hits);
            b.writeVarInt(headshots);
        }

        static Entry read(FriendlyByteBuf b) {
            return new Entry(
                    b.readVarInt(),
                    b.readUUID(),
                    b.readUtf(16),
                    b.readUtf(8),
                    b.readFloat(),
                    b.readFloat(),
                    b.readFloat(),
                    b.readFloat(),
                    b.readFloat(),
                    b.readFloat(),
                    b.readFloat(),
                    b.readByte(),
                    b.readUtf(64),
                    b.readUtf(512),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readVarInt());
        }

        public boolean is(int flag) {
            return (flags & flag) != 0;
        }
    }

    /** Все игроки измерения наблюдателя, кроме него самого и других наблюдателей. */
    public record Snapshot(List<Entry> players) implements Net.S2C {
        public static void encode(Snapshot m, FriendlyByteBuf b) {
            int n = Math.min(m.players.size(), ENTRIES_MAX);
            b.writeVarInt(n);
            for (int i = 0; i < n; i++) m.players.get(i).write(b);
        }

        public static Snapshot decode(FriendlyByteBuf b) {
            int n = Math.min(b.readVarInt(), ENTRIES_MAX);
            List<Entry> out = new ArrayList<>(n);
            for (int i = 0; i < n; i++) out.add(Entry.read(b));
            return new Snapshot(out);
        }

        @Override
        public void handleClient() {
            com.pigeostudios.pwp.warfare.client.observe.ObserverClient.snapshot(this);
        }
    }

    /** Путь одной пули. */
    public record Shot(
            UUID shooter,
            float x0,
            float y0,
            float z0,
            float x1,
            float y1,
            float z1,
            boolean hitPlayer,
            boolean headshot)
            implements Net.S2C {
        public static void encode(Shot m, FriendlyByteBuf b) {
            b.writeUUID(m.shooter);
            b.writeFloat(m.x0);
            b.writeFloat(m.y0);
            b.writeFloat(m.z0);
            b.writeFloat(m.x1);
            b.writeFloat(m.y1);
            b.writeFloat(m.z1);
            b.writeBoolean(m.hitPlayer);
            b.writeBoolean(m.headshot);
        }

        public static Shot decode(FriendlyByteBuf b) {
            return new Shot(
                    b.readUUID(),
                    b.readFloat(),
                    b.readFloat(),
                    b.readFloat(),
                    b.readFloat(),
                    b.readFloat(),
                    b.readFloat(),
                    b.readBoolean(),
                    b.readBoolean());
        }

        @Override
        public void handleClient() {
            com.pigeostudios.pwp.warfare.client.observe.ObserverClient.shot(this);
        }
    }
}
