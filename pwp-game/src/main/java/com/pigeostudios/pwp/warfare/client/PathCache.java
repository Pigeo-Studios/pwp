package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.world.PathPoint;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Пути своей команды на клиенте (с сервера; свой новый путь кладётся сразу, сервер присылает тот же id). Рисуемый
 * сейчас путь — в {@code MapMarkInput}, не здесь. Правила — {@link com.pigeostudios.pwp.warfare.map.MapMarks}.
 */
public final class PathCache {
    private PathCache() {}

    /** Тип — {@code squad} / {@code enemy} / {@code team} / {@code cmd_squads} (сторона — {@code MapMarks.Side.of}). */
    public record ServerPath(String type, int squadNum, List<PathPoint> points, long createdAt) {}

    public static final Map<UUID, ServerPath> serverPaths = new LinkedHashMap<>();

    public static void clear() {
        serverPaths.clear();
    }
}
