package com.pigeostudios.pwp.warfare.server;

import com.pwp.api.net.Net;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * Стрельбище и танкодром лобби ({@link LobbyRangeService}): клиент шлёт только намерение — «кит такой-то фракции»,
 * «сдать», «в такую-то зону», «машину такую-то». Что выдать, куда поставить и можно ли — решает сервер.
 */
public final class LobbyRangePackets {
    private LobbyRangePackets() {}

    static final int MAX = 64;

    /** Взять снаряжение роли {@code kit} фракции {@code faction}. */
    public record Take(String faction, String kit) implements Net.C2S {
        public static void encode(Take m, FriendlyByteBuf b) {
            b.writeUtf(m.faction, MAX);
            b.writeUtf(m.kit, MAX);
        }

        public static Take decode(FriendlyByteBuf b) {
            return new Take(b.readUtf(MAX), b.readUtf(MAX));
        }

        @Override
        public String validate() {
            if (faction == null || faction.isBlank() || kit == null || kit.isBlank()) return "пустая фракция или кит";
            return null;
        }

        @Override
        public void handle(ServerPlayer sender) {
            LobbyRangeService.take(sender, faction, kit);
        }
    }

    /** Сдать снаряжение. */
    public record Strip() implements Net.C2S {
        public static void encode(Strip m, FriendlyByteBuf b) {}

        public static Strip decode(FriendlyByteBuf b) {
            return new Strip();
        }

        @Override
        public void handle(ServerPlayer sender) {
            LobbyRangeService.strip(sender);
        }
    }

    /** Перенести в зону лобби ({@code LobbyRange.Zone}: 0 — хаб, 1 — пехота, 2 — танкодром). */
    public record GoZone(byte zone) implements Net.C2S {
        public static void encode(GoZone m, FriendlyByteBuf b) {
            b.writeByte(m.zone);
        }

        public static GoZone decode(FriendlyByteBuf b) {
            return new GoZone(b.readByte());
        }

        @Override
        public String validate() {
            return zone < 0 || zone >= com.pigeostudios.pwp.warfare.training.LobbyRange.Zone.values().length
                    ? "нет такой зоны"
                    : null;
        }

        @Override
        public void handle(ServerPlayer sender) {
            LobbyRangeService.goZone(sender, com.pigeostudios.pwp.warfare.training.LobbyRange.Zone.values()[zone]);
        }
    }

    /** Взять машину {@code vehicle} (имя в пуле) фракции {@code faction} на свободную площадку танкодрома. */
    public record TakeVehicle(String faction, String vehicle) implements Net.C2S {
        public static void encode(TakeVehicle m, FriendlyByteBuf b) {
            b.writeUtf(m.faction, MAX);
            b.writeUtf(m.vehicle, MAX);
        }

        public static TakeVehicle decode(FriendlyByteBuf b) {
            return new TakeVehicle(b.readUtf(MAX), b.readUtf(MAX));
        }

        @Override
        public String validate() {
            if (faction == null || faction.isBlank() || vehicle == null || vehicle.isBlank())
                return "пустая фракция или машина";
            return null;
        }

        @Override
        public void handle(ServerPlayer sender) {
            LobbyRangeService.takeVehicle(sender, faction, vehicle);
        }
    }

    /** Раскладка мишеней танкодрома ({@code LobbyRange.Layout} по номеру): одна на всех, сервер держит паузу. */
    public record SetLayout(byte layout) implements Net.C2S {
        public static void encode(SetLayout m, FriendlyByteBuf b) {
            b.writeByte(m.layout);
        }

        public static SetLayout decode(FriendlyByteBuf b) {
            return new SetLayout(b.readByte());
        }

        @Override
        public String validate() {
            return layout < 0 || layout >= com.pigeostudios.pwp.warfare.training.LobbyRange.Layout.values().length
                    ? "нет такой раскладки"
                    : null;
        }

        @Override
        public void handle(ServerPlayer sender) {
            LobbyRangeService.setLayout(
                    sender, com.pigeostudios.pwp.warfare.training.LobbyRange.Layout.values()[layout]);
        }
    }

    /** Протокол 32 — в конец канала. */
    public static int register(SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(Take.class, Take::encode, Take::decode)
                .c2s(Strip.class, Strip::encode, Strip::decode)
                .c2s(GoZone.class, GoZone::encode, GoZone::decode)
                .c2s(TakeVehicle.class, TakeVehicle::encode, TakeVehicle::decode)
                .nextId();
    }

    /** 19.12.2026: раскладка мишеней танкодрома — в самый конец канала (только C2S, старым клиентам не мешает). */
    public static int registerTail(SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(SetLayout.class, SetLayout::encode, SetLayout::decode)
                .nextId();
    }
}
