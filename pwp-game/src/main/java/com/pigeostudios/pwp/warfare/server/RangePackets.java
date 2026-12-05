package com.pigeostudios.pwp.warfare.server;

import com.pwp.api.net.Net;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * Пакеты «Стрельбища» ({@link RangeService}): только экипажу своей машины — заезд и трасса водителю, огневой рубеж
 * команды всем в машине.
 */
public final class RangePackets {
    private RangePackets() {}

    /**
     * Событие заезда ({@code RangeCourse.Event} по порядку): номер ворот, всего ворот, время заезда в тиках, следующие
     * ворота и категория машины (для личного рекорда по виду).
     */
    public record Run(byte event, byte gate, byte total, int elapsed, float nx, float nz, float nr, String category)
            implements Net.S2C {
        public static void encode(Run m, FriendlyByteBuf b) {
            b.writeByte(m.event);
            b.writeByte(m.gate);
            b.writeByte(m.total);
            b.writeVarInt(m.elapsed);
            b.writeFloat(m.nx);
            b.writeFloat(m.nz);
            b.writeFloat(m.nr);
            b.writeUtf(m.category, 32);
        }

        public static Run decode(FriendlyByteBuf b) {
            return new Run(
                    b.readByte(),
                    b.readByte(),
                    b.readByte(),
                    b.readVarInt(),
                    b.readFloat(),
                    b.readFloat(),
                    b.readFloat(),
                    b.readUtf(32));
        }

        @Override
        public void handleClient() {
            com.pigeostudios.pwp.warfare.client.ClientRange.onRun(this);
        }
    }

    /**
     * Трасса команды водителю (сел за руль; экипажу — пустая) и огневой рубеж {@code fireX/fireZ} всем в машине
     * (вылез — пусто и NaN): ворота по порядку и категория машины.
     */
    public record Course(float[] xs, float[] zs, float[] rs, String category, float fireX, float fireZ)
            implements Net.S2C {
        static final int MAX = 32;

        public static void encode(Course m, FriendlyByteBuf b) {
            int n = Math.min(MAX, m.xs.length);
            b.writeVarInt(n);
            for (int i = 0; i < n; i++) {
                b.writeFloat(m.xs[i]);
                b.writeFloat(m.zs[i]);
                b.writeFloat(m.rs[i]);
            }
            b.writeUtf(m.category, 32);
            b.writeFloat(m.fireX);
            b.writeFloat(m.fireZ);
        }

        public static Course decode(FriendlyByteBuf b) {
            int n = Math.min(MAX, Math.max(0, b.readVarInt()));
            float[] xs = new float[n];
            float[] zs = new float[n];
            float[] rs = new float[n];
            for (int i = 0; i < n; i++) {
                xs[i] = b.readFloat();
                zs[i] = b.readFloat();
                rs[i] = b.readFloat();
            }
            return new Course(xs, zs, rs, b.readUtf(32), b.readFloat(), b.readFloat());
        }

        @Override
        public void handleClient() {
            com.pigeostudios.pwp.warfare.client.ClientRange.onCourse(this);
        }
    }

    /** Протокол 28 — в конец канала. */
    public static int register(SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .s2c(Run.class, Run::encode, Run::decode)
                .s2c(Course.class, Course::encode, Course::decode)
                .nextId();
    }
}
