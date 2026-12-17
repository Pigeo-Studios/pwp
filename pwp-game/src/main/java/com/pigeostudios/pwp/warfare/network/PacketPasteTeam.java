package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent.Context;

// Отладочный пакет: массовая вставка всех китов команды
// Используется для клонирования конфигурации китов между мирами
public class PacketPasteTeam {
    private final String team;
    private final Map<String, CompoundTag> kits;

    public PacketPasteTeam(String team, Map<String, CompoundTag> kits) {
        this.team = team;
        this.kits = kits;
    }

    public static void encode(PacketPasteTeam msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.team);
        buf.writeInt(msg.kits.size());
        msg.kits.forEach((name, tag) -> {
            buf.writeUtf(name);
            buf.writeNbt(tag);
        });
    }

    /** Китов в одной вставке команды не больше (у команды их десятки). */
    static final int MAX_KITS = 256;

    public static PacketPasteTeam decode(FriendlyByteBuf buf) {
        String t = buf.readUtf(PacketSaveKit.MAX_ID);
        // китов команды не больше MAX_KITS; одна квота NBT на весь пакет (а не 2 МБ на каждый кит)
        int size = PacketSaveKit.readCount(buf, MAX_KITS);
        Map<String, CompoundTag> map = new HashMap<>();
        NbtAccounter quota = new NbtAccounter(2_097_152L);

        for (int i = 0; i < size; i++) {
            map.put(buf.readUtf(PacketSaveKit.MAX_ID), buf.readNbt(quota));
        }

        return new PacketPasteTeam(t, map);
    }

    // Перезаписывает существующие киты команды NBT-данными из пакета
    public static void handle(PacketPasteTeam msg, Supplier<Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (EditorAudit.allowed(player, "kit.pasteTeam", msg.team)) {
                WarfareWorldData worldData = WarfareWorldData.get(player.serverLevel());
                Map<String, WarfareWorldData.KitInfo> target =
                        msg.team.equals("BLUE") ? worldData.blueKits : worldData.redKits;
                msg.kits.forEach((name, tag) -> {
                    if (target.containsKey(name)) {
                        target.put(name, WarfareWorldData.KitInfo.load(tag));
                    }
                });
                worldData.setDirty();
                PacketHandler.sendToAllClients(player.serverLevel(), worldData);
                EditorAudit.ok(player, "kit.pasteTeam", msg.team + " " + msg.kits.size() + " kits");
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
