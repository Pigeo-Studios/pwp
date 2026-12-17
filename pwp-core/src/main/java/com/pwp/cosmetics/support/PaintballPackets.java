package com.pwp.cosmetics.support;

import com.pwp.api.cosmetics.Paintball;
import com.pwp.api.net.Net;
import net.minecraft.network.FriendlyByteBuf;

/** Пакеты пейнтбола лобби ({@link PaintballService}, {@code docs/SUPPORT.md}). */
public final class PaintballPackets {
    private PaintballPackets() {}

    /** S→C: шарик вылетел — клиент сам ведёт его по тем же правилам ({@link Paintball#step}), чтобы видеть полёт. */
    public record Shot(
            int id, int shooter, double x, double y, double z, float vx, float vy, float vz, int color, byte kind)
            implements Net.S2C {
        public static void encode(Shot m, FriendlyByteBuf b) {
            b.writeVarInt(m.id);
            b.writeVarInt(m.shooter);
            b.writeDouble(m.x);
            b.writeDouble(m.y);
            b.writeDouble(m.z);
            b.writeFloat(m.vx);
            b.writeFloat(m.vy);
            b.writeFloat(m.vz);
            b.writeInt(m.color);
            b.writeByte(m.kind);
        }

        public static Shot decode(FriendlyByteBuf b) {
            return new Shot(
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readDouble(),
                    b.readDouble(),
                    b.readDouble(),
                    b.readFloat(),
                    b.readFloat(),
                    b.readFloat(),
                    b.readInt(),
                    b.readByte());
        }

        @Override
        public void handleClient() {
            com.pwp.cosmetics.client.support.PaintballClient.onShot(this);
        }
    }

    /**
     * S→C: шарик попал. {@code target} — id игрока (−1 — блок, тогда {@code face} — грань, {@code Direction}
     * {@code get3DDataValue}; −2 — хлопушка хлопнула в воздухе); точка попадания и направление полёта — чтобы клиент
     * положил кляксу или рассыпал конфетти ({@code kind}).
     */
    public record Hit(
            int id,
            int target,
            double x,
            double y,
            double z,
            byte face,
            float dx,
            float dy,
            float dz,
            int color,
            byte kind)
            implements Net.S2C {
        public static void encode(Hit m, FriendlyByteBuf b) {
            b.writeVarInt(m.id);
            b.writeVarInt(m.target + 2);
            b.writeDouble(m.x);
            b.writeDouble(m.y);
            b.writeDouble(m.z);
            b.writeByte(m.face);
            b.writeFloat(m.dx);
            b.writeFloat(m.dy);
            b.writeFloat(m.dz);
            b.writeInt(m.color);
            b.writeByte(m.kind);
        }

        public static Hit decode(FriendlyByteBuf b) {
            return new Hit(
                    b.readVarInt(),
                    b.readVarInt() - 2,
                    b.readDouble(),
                    b.readDouble(),
                    b.readDouble(),
                    b.readByte(),
                    b.readFloat(),
                    b.readFloat(),
                    b.readFloat(),
                    b.readInt(),
                    b.readByte());
        }

        @Override
        public void handleClient() {
            com.pwp.cosmetics.client.support.PaintballClient.onHit(this);
        }
    }
}
