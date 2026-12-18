package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pwp.api.net.Net;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * Подъём раненого виден всем рядом: кто кого поднимает и на сколько процентов. По этому клиент ставит поднимающего на
 * колено (анимация), показывает ему полосу прогресса, а раненому — «Вас поднимает …» (иначе тот сдавался посреди
 * подъёма). Шлют оба способа (аптечка и бинт) раз в четверть секунды; {@link #stop} — конец или срыв, а если пакет о
 * нём не ушёл (сменил слот, вышел), клиент сам забывает подъём без свежих пакетов.
 */
public final class ReviveFeedback {
    private ReviveFeedback() {}

    /** Как часто слать прогресс, тиков. */
    public static final int PERIOD_TICKS = 5;

    /** S2C: игрок {@code reviver} поднимает {@code target} (id сущностей); {@code percent < 0} — подъём окончен. */
    public record Packet(int reviver, int target, int percent) implements Net.S2C {
        public static void encode(Packet m, FriendlyByteBuf b) {
            b.writeVarInt(m.reviver);
            b.writeVarInt(m.target);
            b.writeVarInt(m.percent);
        }

        public static Packet decode(FriendlyByteBuf b) {
            return new Packet(b.readVarInt(), b.readVarInt(), b.readVarInt());
        }

        @Override
        public void handleClient() {
            com.pigeostudios.pwp.warfare.client.ClientRevive.update(reviver, target, percent);
        }
    }

    public static void progress(ServerPlayer reviver, ServerPlayer target, int percent) {
        // пока идёт подъём, кровь раненого стоит (как в Squad) — любой способ подъёма шлёт этот шаг
        com.pigeostudios.pwp.warfare.events.DownedHandler.noteReviveStep(reviver, target);
        send(reviver, new Packet(reviver.getId(), target.getId(), percent));
    }

    public static void stop(ServerPlayer reviver) {
        com.pigeostudios.pwp.warfare.events.DownedHandler.noteReviveStopped(reviver);
        send(reviver, new Packet(reviver.getId(), 0, -1));
    }

    /** Тем, кто видит поднимающего, и ему самому (раненый в трёх блоках — среди них). */
    private static void send(ServerPlayer reviver, Packet packet) {
        PacketHandler.INSTANCE.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> reviver), packet);
    }

    public static int register(SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .s2c(Packet.class, Packet::encode, Packet::decode)
                .nextId();
    }
}
