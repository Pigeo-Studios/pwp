package com.pigeostudios.pwp.warfare.map;

/**
 * Имя файла значка карты ({@code textures/gui/map_icons/<имя>.png}) по id метки и стороне. Приказы и запрос арты —
 * свои значки без цветового суффикса: раньше для них искались несуществующие {@code order_move_g.png} /
 * {@code art_request_g.png}, и метка рисовалась пустой текстурой (плейтест 29.11).
 */
public final class MapIcons {
    private MapIcons() {}

    /** Суффикс цвета по стороне метки — {@link MapMarks.Side}: враг «_r», командир «_y», лидеры «_g». */
    public static String suffix(String team) {
        return MapMarks.Side.of(team).suffix;
    }

    public static String file(String id, String suffix) {
        if (id == null || id.isEmpty()) return "circle";
        if (id.startsWith("order_")) return "marker_" + id.substring("order_".length());
        var request = com.pigeostudios.pwp.warfare.match.SupportRequests.ofMenu(id);
        if (request != null) return request.iconFile();
        return id + (suffix == null ? "" : suffix);
    }
}
