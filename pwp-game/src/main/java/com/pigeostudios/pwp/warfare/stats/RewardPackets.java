package com.pigeostudios.pwp.warfare.stats;

import com.pwp.api.net.Net;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Награды за матч игроку (сеть v2). Раньше XP/Coins считались и начислялись в core, но игрок их
 * не видел: экран победы открывается до расчёта, а значений в нём не было. Сервер шлёт пакет каждому
 * игроку после расчёта (фоновый поток → главный), экран победы подхватывает значения на лету.
 */
public final class RewardPackets {
    private RewardPackets() {}

    public static void register(Net.Registrar r) {
        r.s2c(MatchRewards.class, MatchRewards::encode, MatchRewards::decode);
    }

    public record MatchRewards(long xp, long coins, int assists) implements Net.S2C {
        public static void encode(MatchRewards m, FriendlyByteBuf b) {
            b.writeVarLong(Math.max(0, m.xp));
            b.writeVarLong(Math.max(0, m.coins));
            b.writeVarInt(Math.max(0, m.assists));
        }

        public static MatchRewards decode(FriendlyByteBuf b) {
            return new MatchRewards(b.readVarLong(), b.readVarLong(), b.readVarInt());
        }

        @Override
        public void handleClient() {
            com.pigeostudios.pwp.warfare.client.ClientData.onMatchRewards(xp, coins, assists);
        }
    }

    /** В самый конец канала warfare (протокол 21). */
    public static int registerV21(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .s2c(XpGain.class, XpGain::encode, XpGain::decode)
                .nextId();
    }

    /**
     * «+N XP · причина» на событие матча (этап 4): сервер решает и считает ({@code XpRules}), клиент только
     * показывает плашку {@code UIToast} ({@code ClientXpToast}). {@code reasonKey} — ключ lang
     * {@code pwpwarfare.xp.reason.*}.
     */
    public record XpGain(int xp, String reasonKey) implements Net.S2C {
        public static void encode(XpGain m, FriendlyByteBuf b) {
            b.writeVarInt(Math.max(0, m.xp));
            b.writeUtf(m.reasonKey, 64);
        }

        public static XpGain decode(FriendlyByteBuf b) {
            return new XpGain(b.readVarInt(), b.readUtf(64));
        }

        @Override
        public void handleClient() {
            com.pigeostudios.pwp.warfare.client.ClientXpToast.show(xp, reasonKey);
        }
    }
}
