package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.map.MapMarks;
import com.pigeostudios.pwp.warfare.server.MarkerManager;
import com.pigeostudios.pwp.warfare.util.PlayerFeedback;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent.Context;

/** Приказ отряда/звена (Y → «Приказы», карта M → «Приказы»); правила — {@link MapMarks}. */
public class PacketSquadMarker {
    /** Тип «снять приказ»: убирает приказ своего звена (лидер — и путевые ромбы). */
    public static final int CLEAR = -1;

    private final int x;
    private final int z;
    private final int type;

    public PacketSquadMarker(int x, int z, int type) {
        this.x = x;
        this.z = z;
        this.type = type;
    }

    public static void encode(PacketSquadMarker msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.x);
        buf.writeInt(msg.z);
        buf.writeInt(msg.type);
    }

    public static PacketSquadMarker decode(FriendlyByteBuf buf) {
        return new PacketSquadMarker(buf.readInt(), buf.readInt(), buf.readInt());
    }

    /**
     * Приказ своего звена: лидер отряда — приказ отряда, лидеры Bravo/Charlie — своего звена. Срок — {@link
     * MapMarks.Kind#ORDER}, видят — отряд/звено ({@link MapMarks#teamWide} — нет).
     */
    public static void handle(PacketSquadMarker msg, Supplier<Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            // 0..3 — двигаться/атаковать/оборонять/строить, -1 — снять приказ; прочее — битый ввод
            boolean known = msg.type == CLEAR || (msg.type >= 0 && msg.type <= 3);
            if (player == null || !known) return;
            if (!MarkerManager.canPlace(player)) {
                PlayerFeedback.deny(player, "pwpwarfare.msg.marker.leaders_only");
                return;
            }
            ServerLevel level = player.serverLevel();
            WarfareWorldData data = WarfareWorldData.get(level);
            String pName = player.getScoreboardName();
            WarfareWorldData.SquadMarker order = msg.type == CLEAR
                    ? null
                    : new WarfareWorldData.SquadMarker(
                            msg.x, 64, msg.z, msg.type, GameClock.worldTicks(level) + MapMarks.Kind.ORDER.life, false);
            for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
                if (!s.members.contains(pName)) continue;
                if (s.leader.equals(pName)) s.marker = order;
                else if (s.bravoLeader.equals(pName)) s.bravoMarker = order;
                else if (s.charlieLeader.equals(pName)) s.charlieMarker = order;
                else return;
                data.setDirty();
                PacketHandler.syncSquadsAll(data.squadRegistry.squads);
                return;
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
