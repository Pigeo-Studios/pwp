package com.pwp.cosmetics.network;

import com.pwp.api.net.Net;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;

/**
 * S→C: у кого сейчас горят визуалы основателя (крылья, нимб, печать, частицы). Полный список — шлёт
 * {@link com.pwp.cosmetics.FounderService} при входе и при каждом изменении. Клиент только рисует.
 */
public record FounderFxPacket(List<UUID> players) implements Net.S2C {
    /** Владельцев на сервере единицы; больше — битый пакет. */
    public static final int MAX = 16;

    public static void encode(FounderFxPacket m, FriendlyByteBuf b) {
        int n = Math.min(MAX, m.players.size());
        b.writeVarInt(n);
        for (int i = 0; i < n; i++) b.writeUUID(m.players.get(i));
    }

    public static FounderFxPacket decode(FriendlyByteBuf b) {
        int n = Math.max(0, Math.min(MAX, b.readVarInt()));
        List<UUID> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) out.add(b.readUUID());
        return new FounderFxPacket(out);
    }

    @Override
    public void handleClient() {
        com.pwp.cosmetics.client.founder.FounderFxClient.set(players);
    }
}
