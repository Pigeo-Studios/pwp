package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.match.TeamVisibility;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.vehicles.Division;
import com.pigeostudios.pwp.warfare.vehicles.DivisionIcon;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.net.Net;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * Заставка старта боя: на GO каждому игроку — кто против кого (флаги и фракции), дивизии сторон со значками, режим и
 * карта; клиент проигрывает её ({@code MatchIntroOverlay}) с басовым ударом вместо прежнего /title «В бой!».
 *
 * <p>Что уходит: фракция, имя и значок дивизии каждой стороны — это и так видно в лобби и на экране «наша против
 * вражеской». Тикеты (свои и врага) не уходят: правило проекта — тикеты врага клиенту не отправляются.
 */
public final class MatchIntroService {
    private MatchIntroService() {}

    /** Сторона боя: фракция (id флага), имя дивизии (из контента), ключ значка {@link DivisionIcon}. */
    public record Side(String faction, String division, String icon, String divisionId) {
        static Side of(String faction, Division d) {
            return new Side(
                    faction == null ? "" : faction,
                    d == null || d.displayName() == null ? "" : d.displayName(),
                    d == null ? "" : DivisionIcon.of(d),
                    d == null ? "" : d.id());
        }

        void write(FriendlyByteBuf b) {
            b.writeUtf(faction, 64);
            b.writeUtf(division, 96);
            b.writeUtf(icon, 32);
            b.writeUtf(divisionId, 64);
        }

        static Side read(FriendlyByteBuf b) {
            return new Side(b.readUtf(64), b.readUtf(96), b.readUtf(32), b.readUtf(64));
        }
    }

    /**
     * @param myTeam "BLUE"/"RED" — своя сторона слева; "" — наблюдатель (синие слева)
     * @param setup Invasion: сейчас подготовка обороны, а не бой
     */
    public record Packet(String mode, String map, String myTeam, boolean setup, Side blue, Side red)
            implements Net.S2C {
        public static void encode(Packet m, FriendlyByteBuf b) {
            b.writeUtf(m.mode, 32);
            b.writeUtf(m.map, 64);
            b.writeUtf(m.myTeam, 8);
            b.writeBoolean(m.setup);
            m.blue.write(b);
            m.red.write(b);
        }

        public static Packet decode(FriendlyByteBuf b) {
            return new Packet(b.readUtf(32), b.readUtf(64), b.readUtf(8), b.readBoolean(), Side.read(b), Side.read(b));
        }

        @Override
        public void handleClient() {
            com.pigeostudios.pwp.warfare.client.MatchIntroOverlay.show(this);
        }
    }

    public static int register(SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .s2c(Packet.class, Packet::encode, Packet::decode)
                .nextId();
    }

    /** GO боя: заставка всем игрокам уровня (боты пропускаются — экрана у них нет). */
    public static void send(ServerLevel level, WarfareWorldData data) {
        Side blue = Side.of(data.match.blueFaction, data.vehicles.blueDivision);
        Side red = Side.of(data.match.redFaction, data.vehicles.redDivision);
        String mode = data.match.gameMode == null ? "" : data.match.gameMode;
        String map = data.match.currentMapImage == null ? "" : data.match.currentMapImage;
        boolean setup = data.match.invasionSetupActive;
        for (ServerPlayer p : List.copyOf(level.players())) {
            if (p.connection == null || com.pwp.api.bot.Bots.isBot(p)) continue;
            String team =
                    TeamVisibility.normalize(p.getTeam() != null ? p.getTeam().getName() : null);
            PacketHandler.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> p),
                    new Packet(mode, map, team == null ? "" : team, setup, blue, red));
        }
    }
}
