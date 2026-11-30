package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.client.ClientHooks;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent.Context;

public class PacketOpenVictoryScreen {
    public final String winnerName;
    public final String winnerFaction;
    public final String subText;
    public final boolean isBlueWinner;
    public final int matchKills;
    public final int matchDeaths;
    public final int matchVehicleKills;
    public final int matchVehiclesDestroyed;
    public final int matchAirVehiclesDestroyed;
    public final int matchCaptures;
    public final int matchRevives;
    public final int matchHeadshots;
    public final int matchScore;
    public final int matchDurationSec;
    /** Код {@code VictoryDegree} (сервер считает сам: тикеты врага клиенту не уходят). */
    public final String degree;
    /** Для этого игрока: 1 — победа, 2 — поражение, 0 — без команды (наблюдатель). */
    public final byte outcome;
    /** Фракция проигравших — второй флаг на экране итогов. */
    public final String loserFaction;

    public static final byte OUTCOME_NONE = 0;
    public static final byte OUTCOME_WIN = 1;
    public static final byte OUTCOME_LOSE = 2;

    public PacketOpenVictoryScreen(
            String winnerName,
            String winnerFaction,
            String subText,
            boolean isBlueWinner,
            int matchKills,
            int matchDeaths,
            int matchVehicleKills,
            int matchVehiclesDestroyed,
            int matchAirVehiclesDestroyed,
            int matchCaptures,
            int matchRevives,
            int matchHeadshots,
            int matchScore,
            int matchDurationSec,
            String degree,
            byte outcome,
            String loserFaction) {
        this.winnerName = winnerName;
        this.winnerFaction = winnerFaction;
        this.subText = subText;
        this.isBlueWinner = isBlueWinner;
        this.matchKills = matchKills;
        this.matchDeaths = matchDeaths;
        this.matchVehicleKills = matchVehicleKills;
        this.matchVehiclesDestroyed = matchVehiclesDestroyed;
        this.matchAirVehiclesDestroyed = matchAirVehiclesDestroyed;
        this.matchCaptures = matchCaptures;
        this.matchRevives = matchRevives;
        this.matchHeadshots = matchHeadshots;
        this.matchScore = matchScore;
        this.matchDurationSec = matchDurationSec;
        this.degree = degree != null ? degree : "";
        this.outcome = outcome;
        this.loserFaction = loserFaction != null ? loserFaction : "";
    }

    public static void encode(PacketOpenVictoryScreen msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.winnerName);
        buf.writeUtf(msg.winnerFaction);
        buf.writeUtf(msg.subText);
        buf.writeBoolean(msg.isBlueWinner);
        buf.writeInt(msg.matchKills);
        buf.writeInt(msg.matchDeaths);
        buf.writeInt(msg.matchVehicleKills);
        buf.writeInt(msg.matchVehiclesDestroyed);
        buf.writeInt(msg.matchAirVehiclesDestroyed);
        buf.writeInt(msg.matchCaptures);
        buf.writeInt(msg.matchRevives);
        buf.writeInt(msg.matchHeadshots);
        buf.writeInt(msg.matchScore);
        buf.writeInt(msg.matchDurationSec);
        buf.writeUtf(msg.degree, 32);
        buf.writeByte(msg.outcome);
        buf.writeUtf(msg.loserFaction, 64);
    }

    public static PacketOpenVictoryScreen decode(FriendlyByteBuf buf) {
        return new PacketOpenVictoryScreen(
                buf.readUtf(),
                buf.readUtf(),
                buf.readUtf(),
                buf.readBoolean(),
                buf.readInt(),
                buf.readInt(),
                buf.readInt(),
                buf.readInt(),
                buf.readInt(),
                buf.readInt(),
                buf.readInt(),
                buf.readInt(),
                buf.readInt(),
                buf.readInt(),
                buf.readUtf(32),
                buf.readByte(),
                buf.readUtf(64));
    }

    public static void handle(PacketOpenVictoryScreen msg, Supplier<Context> ctx) {
        ctx.get()
                .enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                        Dist.CLIENT,
                        () -> () -> ClientHooks.openVictoryScreen(
                                msg.winnerName,
                                msg.winnerFaction,
                                msg.subText,
                                msg.isBlueWinner,
                                msg.matchKills,
                                msg.matchDeaths,
                                msg.matchVehicleKills,
                                msg.matchVehiclesDestroyed,
                                msg.matchAirVehiclesDestroyed,
                                msg.matchCaptures,
                                msg.matchRevives,
                                msg.matchHeadshots,
                                msg.matchScore,
                                msg.matchDurationSec,
                                msg.degree,
                                msg.outcome,
                                msg.loserFaction)));
        ctx.get().setPacketHandled(true);
    }
}
