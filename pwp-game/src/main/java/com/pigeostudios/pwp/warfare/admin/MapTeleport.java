package com.pigeostudios.pwp.warfare.admin;

import com.pwp.api.net.Net;
import com.pwp.api.security.AccessLevel;
import com.pwp.coreclient.network.data.AdminAction;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Админ: телепорт по клику на тактической карте (ПКМ → «Телепорт сюда»). Клиент шлёт только X/Z; высоту сервер берёт
 * сам — поверхность по {@code MOTION_BLOCKING_NO_LEAVES} (не в кроны и не под землю), точка — внутри границы мира.
 */
public final class MapTeleport {
    private MapTeleport() {}

    public static final String ACTION = "map.teleport";

    static void teleport(ServerPlayer p, int x, int z) {
        AdminAction.runLocal(p, ACTION, AccessLevel.ADMIN, x + " " + z, () -> {
            ServerLevel level = p.serverLevel();
            var border = level.getWorldBorder();
            int cx = (int) Math.floor(Math.max(border.getMinX() + 1, Math.min(border.getMaxX() - 1, x + 0.5)));
            int cz = (int) Math.floor(Math.max(border.getMinZ() + 1, Math.min(border.getMaxZ() - 1, z + 0.5)));
            level.getChunk(cx >> 4, cz >> 4); // столбец должен быть загружен, иначе высота — дно мира
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz);
            if (y <= level.getMinBuildHeight()) return "pwpwarfare.admin.map.teleport.no_ground";
            BlockPos at = new BlockPos(cx, y, cz);
            p.stopRiding();
            p.teleportTo(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, p.getYRot(), p.getXRot());
            p.fallDistance = 0F;
            return null;
        });
    }

    /** C2S: только координаты клика; право (ADMIN) и высоту проверяет сервер. */
    public record Request(int x, int z) implements Net.C2S {
        public static void encode(Request m, FriendlyByteBuf b) {
            b.writeVarInt(m.x);
            b.writeVarInt(m.z);
        }

        public static Request decode(FriendlyByteBuf b) {
            return new Request(b.readVarInt(), b.readVarInt());
        }

        @Override
        public String validate() {
            return Math.abs(x) > 30_000_000 || Math.abs(z) > 30_000_000 ? "coords out of world" : null;
        }

        @Override
        public void handle(ServerPlayer sender) {
            teleport(sender, x, z);
        }
    }

    public static int register(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(Request.class, Request::encode, Request::decode)
                .nextId();
    }
}
