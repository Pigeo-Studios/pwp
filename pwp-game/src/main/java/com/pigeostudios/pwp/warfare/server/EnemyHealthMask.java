package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.match.TeamVisibility;
import com.pigeostudios.pwp.warfare.mixin.LivingEntityHealthAccessor;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * Здоровье врага не уходит клиенту (античит, ESP «полоски HP»). Ванильный трекинг шлёт метаданные игрока — и с ними
 * HP — всем, кто его видит, без учёта команды. Пакет метаданных (и он же внутри пачки появления сущности) для зрителя
 * чужой команды пересобирается с полным здоровьем по правилу {@link TeamVisibility#health}. Своим, себе и
 * модератору-наблюдателю — как есть: кольцо HP медика у прицела показывает только союзников.
 * Зовётся из {@code EnemyHealthMaskMixin} на каждую отправку — проверки дешёвые, лишнее не пересобирается.
 */
public final class EnemyHealthMask {
    private EnemyHealthMask() {}

    public static Packet<?> filter(ServerPlayer viewer, Packet<?> packet) {
        if (viewer == null) return packet;
        if (packet instanceof ClientboundSetEntityDataPacket data) return mask(viewer, data);
        if (packet instanceof ClientboundBundlePacket bundle) return maskBundle(viewer, bundle);
        return packet;
    }

    @SuppressWarnings("unchecked")
    private static Packet<?> maskBundle(ServerPlayer viewer, ClientboundBundlePacket bundle) {
        List<Packet<ClientGamePacketListener>> out = null;
        int i = 0;
        for (Packet<ClientGamePacketListener> sub : bundle.subPackets()) {
            Packet<?> m = sub instanceof ClientboundSetEntityDataPacket data ? mask(viewer, data) : sub;
            if (m != sub && out == null) {
                out = new ArrayList<>();
                int j = 0;
                for (Packet<ClientGamePacketListener> prev : bundle.subPackets()) {
                    if (j++ >= i) break;
                    out.add(prev);
                }
            }
            if (out != null) out.add((Packet<ClientGamePacketListener>) m);
            i++;
        }
        return out == null ? bundle : new ClientboundBundlePacket(out);
    }

    private static Packet<?> mask(ServerPlayer viewer, ClientboundSetEntityDataPacket data) {
        if (data.id() == viewer.getId()) return data;
        EntityDataAccessor<Float> healthId = LivingEntityHealthAccessor.pwp$healthId();
        List<SynchedEntityData.DataValue<?>> items = data.packedItems();
        int at = -1;
        for (int k = 0; k < items.size(); k++) {
            if (items.get(k).id() == healthId.getId()) {
                at = k;
                break;
            }
        }
        if (at < 0) return data;
        Entity e = viewer.serverLevel().getEntity(data.id());
        if (!(e instanceof Player target)) return data;
        if (!(items.get(at).value() instanceof Float hp)) return data;
        String team = target.getTeam() != null ? target.getTeam().getName() : null;
        float shown = TeamVisibility.health(team, hp, target.getMaxHealth(), PacketHandler.viewerKey(viewer));
        if (shown == hp) return data;
        List<SynchedEntityData.DataValue<?>> copy = new ArrayList<>(items);
        copy.set(at, SynchedEntityData.DataValue.create(healthId, shown));
        return new ClientboundSetEntityDataPacket(data.id(), copy);
    }
}
