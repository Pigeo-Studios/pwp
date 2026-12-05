package com.pigeostudios.pwp.warfare.map;

import com.pwp.coreclient.ui.color.TeamPalette;
import com.pwp.coreclient.ui.color.TeamShape.Relation;
import java.util.ArrayList;
import java.util.List;

/**
 * Перекраска значков карты под палитру режима цветового зрения (docs/COLORBLIND.md). Генератор
 * {@code tools/generate_map_icons.py} кладёт рядом с запечёнными {@code <база>_g/_r/_y.png} «карты ролей»
 * ({@code map_icons/roles/<имя>.png}: R — доля корпуса, G — белого, B — тёмного ободка, A — покрытие) и индекс
 * {@code roles/index.txt}; клиент ({@code MapIconRecolor}) собирает из них значки в цветах палитры и подменяет
 * текстуры под теми же именами — рисующий код не меняется. Вражеский значок при включённых формах — ромб
 * (вторая карта ролей строки).
 */
public final class MapIconRoles {
    private MapIconRoles() {}

    /** Белый символ на светлой плашке не читается — на ней символ тёмный (как {@code _plate} генератора). */
    public static final int DARK_SYMBOL = 0xFF1E2126;

    /** Строка индекса: файл значка, слот палитры, карта ролей, карта ролей с формой врага (или null). */
    public record Entry(String target, Relation slot, boolean plate, String role, String shapedRole) {
        /** Карта ролей для режима: ромб врага — только при включённых формах. */
        public String roleFor(boolean shapes) {
            return shapes && shapedRole != null ? shapedRole : role;
        }
    }

    /** Разбор {@code roles/index.txt}: битые строки пропускаются (их нет — генератор пишет их сам). */
    public static List<Entry> parse(List<String> lines) {
        List<Entry> out = new ArrayList<>();
        for (String raw : lines) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] p = line.split("\\s+");
            if (p.length < 3) continue;
            String slotId = p[1];
            boolean plate = slotId.startsWith("plate_");
            if (plate) slotId = slotId.substring("plate_".length());
            Relation slot =
                    switch (slotId) {
                        case "friendly" -> Relation.FRIENDLY;
                        case "enemy" -> Relation.ENEMY;
                        case "command" -> Relation.COMMAND;
                        case "squad" -> Relation.SQUAD;
                        default -> null;
                    };
            if (slot == null) continue;
            out.add(new Entry(p[0], slot, plate, p[2], p.length > 3 ? p[3] : null));
        }
        return out;
    }

    /** Цвет корпуса значка для слота. */
    public static int bodyColor(TeamPalette p, Entry e) {
        return p.mark(e.slot());
    }

    /**
     * Пиксель значка из пикселя карты ролей ({@code roleArgb} 0xAARRGGBB): корпус·R + белый·G + ободок·B, альфа —
     * как у роли. На светлой плашке белый символ заменяется тёмным.
     */
    public static int compose(int roleArgb, int body, boolean plate) {
        int a = (roleArgb >>> 24) & 0xFF;
        if (a == 0) return 0;
        double cb = ((roleArgb >> 16) & 0xFF) / 255.0;
        double cw = ((roleArgb >> 8) & 0xFF) / 255.0;
        double cr = (roleArgb & 0xFF) / 255.0;
        int white = plate && isLight(body) ? DARK_SYMBOL : 0xFFFFFFFF;
        int rim = TeamPalette.rimOf(body);
        int r = ch(body, 16, cb) + ch(white, 16, cw) + ch(rim, 16, cr);
        int g = ch(body, 8, cb) + ch(white, 8, cw) + ch(rim, 8, cr);
        int b = ch(body, 0, cb) + ch(white, 0, cw) + ch(rim, 0, cr);
        return (a << 24) | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }

    /** Светлый цвет (как {@code sum(body) > 560} у генератора плашек). */
    public static boolean isLight(int rgb) {
        return ((rgb >> 16) & 0xFF) + ((rgb >> 8) & 0xFF) + (rgb & 0xFF) > 560;
    }

    private static int ch(int c, int shift, double k) {
        return (int) Math.round(((c >> shift) & 0xFF) * k);
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
