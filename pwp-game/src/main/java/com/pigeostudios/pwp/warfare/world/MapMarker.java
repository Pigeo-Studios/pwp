package com.pigeostudios.pwp.warfare.world;

import com.pigeostudios.pwp.warfare.map.MapMarks;
import java.util.UUID;
import net.minecraft.core.BlockPos;

/** Метка карты (сервер — {@code MarkerManager}, клиент — {@code MarkerClientCache}); правила — {@link MapMarks}. */
public class MapMarker {
    public UUID id;
    /** Сторона (цвет) метки на проводе — {@link MapMarks.Side#wire}: squad / team / enemy. */
    public String team;

    public String category, iconType;
    public BlockPos pos;
    public UUID ownerUUID;
    public long createdAt;
    /** Команда автора (BLUE/RED) — кому рассылать; только на сервере, клиенту не уходит. */
    public String ownerTeam;

    public MapMarker(
            UUID id,
            String team,
            String category,
            String iconType,
            BlockPos pos,
            UUID ownerUUID,
            long createdAt,
            String ownerTeam) {
        this.id = id;
        this.team = team;
        this.category = category;
        this.iconType = iconType;
        this.pos = pos;
        this.ownerUUID = ownerUUID;
        this.createdAt = createdAt;
        this.ownerTeam = ownerTeam == null ? "" : ownerTeam;
    }

    public MapMarks.Side side() {
        return MapMarks.Side.of(team);
    }

    public boolean isExpired(long now) {
        return MapMarks.expired(MapMarks.Kind.MARK, createdAt, now);
    }

    public float getAlpha(long now) {
        return MapMarks.alpha(MapMarks.Kind.MARK, now - createdAt);
    }
}
