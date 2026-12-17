package com.pwp.cosmetics.support;

import com.pwp.api.net.Net;
import com.pwp.api.support.SupportRules;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;

/**
 * S→C: у кого в лобби сейчас эффекты «Поддержки PWP» и какой ступени ({@code docs/SUPPORT.md}). Полный список —
 * шлёт {@link SupportFxService} при входе и при каждом изменении; на матче список пуст. Клиент только рисует
 * ({@code SupportFxClient}).
 */
public record SupportFxPacket(Map<UUID, Integer> tiers) implements Net.S2C {
    /** Игроков в лобби — десятки; больше — битый пакет. */
    public static final int MAX = 256;

    public static void encode(SupportFxPacket m, FriendlyByteBuf b) {
        int n = Math.min(MAX, m.tiers.size());
        b.writeVarInt(n);
        int i = 0;
        for (Map.Entry<UUID, Integer> e : m.tiers.entrySet()) {
            if (i++ >= n) break;
            b.writeUUID(e.getKey());
            b.writeByte(e.getValue());
        }
    }

    public static SupportFxPacket decode(FriendlyByteBuf b) {
        int n = Math.max(0, Math.min(MAX, b.readVarInt()));
        Map<UUID, Integer> out = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            UUID id = b.readUUID();
            int t = b.readByte();
            if (SupportRules.validTier(t)) out.put(id, t);
        }
        return new SupportFxPacket(out);
    }

    @Override
    public void handleClient() {
        com.pwp.cosmetics.client.support.SupportFxClient.set(tiers);
    }
}
