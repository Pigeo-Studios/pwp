package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.client.ClientHooks;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent.Context;

// Пакет синхронизации данных точки захвата
// Отправляется сервером при изменении статуса, прогресса или владельца точки
public class PacketSyncPoint {
    public final boolean isInside;
    public final String name;
    public final String owner;
    public final float progress;
    public final boolean isLocked;
    public final String nextObjective;
    public final boolean isContested;
    public final String capturingTeam;
    public final int captureRate;

    public PacketSyncPoint(
            boolean isInside,
            String name,
            String owner,
            float progress,
            boolean locked,
            String nextObj,
            boolean contested,
            String capturingTeam,
            int captureRate) {
        this.isInside = isInside;
        this.name = name;
        this.owner = owner;
        this.progress = progress;
        this.isLocked = locked;
        this.nextObjective = nextObj;
        this.isContested = contested;
        this.capturingTeam = capturingTeam;
        this.captureRate = captureRate;
    }

    /** То же содержимое — повтор клиенту ничего не меняет (обработчик идемпотентен). */
    public boolean sameAs(PacketSyncPoint o) {
        return o != null
                && isInside == o.isInside
                && Float.compare(progress, o.progress) == 0
                && isLocked == o.isLocked
                && isContested == o.isContested
                && captureRate == o.captureRate
                && name.equals(o.name)
                && owner.equals(o.owner)
                && nextObjective.equals(o.nextObjective)
                && capturingTeam.equals(o.capturingTeam);
    }

    public static void encode(PacketSyncPoint msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.isInside);
        buf.writeUtf(msg.name);
        buf.writeUtf(msg.owner);
        buf.writeFloat(msg.progress);
        buf.writeBoolean(msg.isLocked);
        buf.writeUtf(msg.nextObjective);
        buf.writeBoolean(msg.isContested);
        buf.writeUtf(msg.capturingTeam);
        buf.writeInt(msg.captureRate);
    }

    public static PacketSyncPoint decode(FriendlyByteBuf buf) {
        return new PacketSyncPoint(
                buf.readBoolean(),
                buf.readUtf(),
                buf.readUtf(),
                buf.readFloat(),
                buf.readBoolean(),
                buf.readUtf(),
                buf.readBoolean(),
                buf.readUtf(),
                buf.readInt());
    }

    // Передаёт состояние точки захвата клиентскому обработчику
    public static void handle(PacketSyncPoint msg, Supplier<Context> ctx) {
        ctx.get()
                .enqueueWork(
                        () -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientHooks.handleSyncPoint(msg)));
        ctx.get().setPacketHandled(true);
    }
}
