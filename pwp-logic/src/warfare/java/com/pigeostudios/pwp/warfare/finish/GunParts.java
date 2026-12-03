package com.pigeostudios.pwp.warfare.finish;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.cosmetics.GunFinish;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Из какого материала деталь ствола TaCZ — чтобы отделка ({@link GunFinish}) красила корпус и мебель, а ствол, затвор,
 * спуск, патроны и насадки оставляла родными (docs/SKINS_CASES_MODLOG.md, 02.12).
 *
 * <p>Источники по убыванию надёжности: ручная правка ствола ({@link #parseOverrides}) → имя кости или ближайшего
 * предка ({@link #role}) → цвет текстуры под кубиком ({@link #woodPixel}) → форма кубика ({@link #longThin}). Кости-
 * контейнеры ({@code body}, {@code Gunbody}, {@code main_body}, {@code upper}) ролью не считаются: в них дерево и металл
 * вперемешку, материал решают цвет и форма. Пограничные по цвету кубики берут материал соседей ({@link #smooth}) —
 * иначе одна деталь выходит пятнами.
 */
public final class GunParts {
    private GunParts() {}

    /** Материал детали; {@code debugRgb} — цвет отладочного вида ({@code -Dpwp.finish.debugParts=true}). */
    public enum Material {
        /** Корпус и пластиковая мебель — узор. */
        PAINT(0x3C78FF),
        /** Дерево — родное, узор только у сплошных отделок ({@link GunFinish#wrap()}). */
        WOOD(0x2EC850),
        /** Рабочий металл: ствол, затвор, спуск, пины. */
        METAL(0xE62828),
        /** Магазин — узор. */
        MAG(0xFFC800),
        /** Прицельные и кронштейны. */
        SIGHT(0x965AFF),
        /** Служебное: патроны, гильзы, точки рук, светящиеся метки — не трогать никогда. */
        SKIP(0xFFFFFF);

        public final int debugRgb;

        Material(int debugRgb) {
            this.debugRgb = debugRgb;
        }

        /** Материал по имени из файла правок ({@code paint}, {@code wood}…) или null. */
        public static Material of(String name) {
            if (name == null) return null;
            String v = name.trim().toUpperCase(Locale.ROOT);
            for (Material m : values()) if (m.name().equals(v)) return m;
            return null;
        }
    }

    /** Роль кости по имени. */
    public enum Role {
        SKIP,
        ACTION,
        METAL,
        WOOD,
        MAG,
        BARREL,
        SIGHT,
        STOCK,
        FORE,
        GRIP
    }

    /** Словарь в порядке проверки: первое совпадение решает ({@code mag_release} — механика, не магазин). */
    private static final Object[][] DICT = {
        {
            Role.SKIP,
            // ^(left|right)hand — только точки рук: у CIBR весь ствол лежит под костью righthand_and_gun
            p("hand_pos|^(left|right)hand\\d*$|^camera|constraint|_pos\\d*$|^shell|bullet|^ammo|^\\d+x\\d+|laser"
                    + "|muzzle_flash|illuminated|glow|^text|_view$")
        },
        {
            Role.ACTION,
            // кожух-затвор пистолета (slide) — не механика, а корпус: его красят, как в CS
            p("bolt|hammer|trigger|safety|selector|fire_?mode|switch|release|charg|(^|_)pins?(_|\\d|$)"
                    + "|spring|extractor|cocking|lever|catch|ejector|firing|striker|pull")
        },
        {Role.METAL, p("steel|metal|^iron$")},
        {Role.WOOD, p("wood|timber")},
        {Role.MAG, p("mag|clip|drum|belt")},
        {Role.BARREL, p("barrel|muzzle|suppress|silenc|brake|compens|hider|gas_?(tube|block)|piston|bipod|bayonet")},
        {Role.SIGHT, p("sight|scope|iron|mount|optic|carry|reticle|lens")},
        {Role.STOCK, p("stock|butt|cheek")},
        {Role.FORE, p("handguard|forend|fore_?end|fore_?arm|(^|_)guard")},
        {Role.GRIP, p("grip|handle")},
    };

    private static Pattern p(String re) {
        return Pattern.compile(re);
    }

    /** Роль кости по её имени; null — имя ничего не говорит (контейнер, {@code bone7}, {@code octagon3}). */
    public static Role role(String bone) {
        if (bone == null || bone.isEmpty()) return null;
        String n = bone.toLowerCase(Locale.ROOT);
        for (Object[] e : DICT) if (((Pattern) e[1]).matcher(n).find()) return (Role) e[0];
        return null;
    }

    /** Роль по пути кости от неё к корню: первая кость с понятным именем. */
    public static Role role(List<String> leafToRoot) {
        for (String b : leafToRoot) {
            Role r = role(b);
            if (r != null) return r;
        }
        return null;
    }

    /**
     * Пиксель дерева, два окна: красно-коричневое (оттенок 4–18°, насыщенность ≥ 0,35 — орех АК, kar98, ППШ) и
     * насыщенное рыжее (18–32°, ≥ 0,5 — СВД, бук). Тан-пластик (FN Evolys 19–20°, SCAR 22–28° при насыщенности 0,36–0,41),
     * койот/FDE (~34°), песок, латунь, олива и красные детали — не дерево. Коричневый пластик цветом от ореха не отличить —
     * его исправляют правкой ствола. Пороги сняты с паков 02.12 (docs/SKINS_CASES_MODLOG.md).
     */
    public static boolean woodPixel(int argb) {
        if ((argb >>> 24) < 16) return false;
        int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        if (max != r || max == min) return false;
        double v = max / 255.0, sat = (max - min) / (double) max;
        if (v < 0.08 || v > 0.85) return false;
        double hue = 60.0 * (g - b) / (max - min); // max = r: оттенок от −60 до 60
        if (hue >= 4 && hue < 18) return sat >= 0.35;
        return hue >= 18 && hue <= 32 && sat >= 0.50;
    }

    /** Длинный тонкий брусок (ствол, газовая трубка, шомпол): длина ≥ 8 средних сторон, средняя ≤ 2,5 пикселя модели. */
    public static boolean longThin(double sx, double sy, double sz) {
        double a = Math.abs(sx), b = Math.abs(sy), c = Math.abs(sz);
        double lo = Math.min(a, Math.min(b, c)), hi = Math.max(a, Math.max(b, c));
        double mid = a + b + c - lo - hi;
        return mid <= 2.5 && hi >= 8 * Math.max(mid, 0.05);
    }

    /** Кубик: границы в пикселях модели (система кости) и сколько под ним пикселей дерева из непрозрачных. */
    public record Cube(double x0, double y0, double z0, double x1, double y1, double z1, int woodPx, int opaquePx) {
        public double woodShare() {
            return opaquePx <= 0 ? 0 : woodPx / (double) opaquePx;
        }

        boolean touches(Cube o) {
            double e = 0.05;
            return Math.min(x0, x1) <= Math.max(o.x0, o.x1) + e
                    && Math.min(o.x0, o.x1) <= Math.max(x0, x1) + e
                    && Math.min(y0, y1) <= Math.max(o.y0, o.y1) + e
                    && Math.min(o.y0, o.y1) <= Math.max(y0, y1) + e
                    && Math.min(z0, z1) <= Math.max(o.z0, o.z1) + e
                    && Math.min(o.z0, o.z1) <= Math.max(z0, z1) + e;
        }
    }

    /** Доля дерева, с которой кубик — дерево. */
    static final double WOOD_SHARE = 0.5;
    /** Ближе этого к порогу — решение по соседям ({@link #smooth}). */
    static final double AMBIGUOUS_BAND = 0.2;

    private static boolean woodAllowed(Role role) {
        return role == null || role == Role.STOCK || role == Role.GRIP || role == Role.FORE;
    }

    /** Материал кубика по роли кости, цвету и форме. */
    public static Material decide(Role role, Cube c) {
        if (role != null) {
            switch (role) {
                case SKIP:
                    return Material.SKIP;
                case ACTION:
                case BARREL:
                case METAL:
                    return Material.METAL;
                case SIGHT:
                    return Material.SIGHT;
                case MAG:
                    return Material.MAG;
                case WOOD:
                    return Material.WOOD;
                default:
                    break;
            }
        }
        if (c.woodShare() >= WOOD_SHARE) return Material.WOOD;
        if (role == null && longThin(c.x1 - c.x0, c.y1 - c.y0, c.z1 - c.z0)) return Material.METAL;
        return Material.PAINT;
    }

    /** Цвет кубика на грани «дерево или нет» — решат соседи. */
    public static boolean ambiguous(Role role, Cube c) {
        return woodAllowed(role) && c.opaquePx() > 0 && Math.abs(c.woodShare() - WOOD_SHARE) < AMBIGUOUS_BAND;
    }

    /**
     * Пограничный кубик берёт «дерево или нет» у большинства уверенных соседей той же кости (касаются гранями): так
     * приклад не выходит пятнами. Координаты — в системе одной кости. Меняет {@code mats} на месте.
     */
    public static void smooth(List<Cube> cubes, Material[] mats, boolean[] ambiguous) {
        Material[] src = mats.clone();
        for (int i = 0; i < cubes.size(); i++) {
            if (!ambiguous[i] || (src[i] != Material.WOOD && src[i] != Material.PAINT)) continue;
            int wood = 0, other = 0;
            for (int j = 0; j < cubes.size(); j++) {
                if (i == j || ambiguous[j] || !cubes.get(i).touches(cubes.get(j))) continue;
                if (src[j] == Material.WOOD) wood++;
                else if (src[j] == Material.PAINT) other++;
            }
            if (wood > other) mats[i] = Material.WOOD;
            else if (other > wood) mats[i] = Material.PAINT;
        }
    }

    /** Красит ли отделка деталь: корпус и магазин — всегда, дерево и металл — только сплошные, служебное — никогда. */
    public static boolean paints(GunFinish f, Material m) {
        if (f == null || m == null) return false;
        return switch (m) {
            case PAINT, MAG -> true;
            case WOOD, METAL, SIGHT -> f.wrap();
            case SKIP -> false;
        };
    }

    /**
     * Ручные правки: {@code {"tacz:kar98": {"bone12": "wood", "Gunbody": "paint"}}} — материал кости и всех её потомков
     * (у потомка своя правка — она). Особый ключ {@value #COLOR_WOOD} — чем на этом стволе считать «дерево по цвету»
     * (тан-пластик, который цветом не отличить от ореха): {@code {"tacz:fn_evolys": {"*wood": "paint"}}}. Имена ствола и
     * костей без учёта регистра; битые записи пропускаются.
     */
    public static Map<String, Map<String, Material>> parseOverrides(String json) {
        Map<String, Map<String, Material>> out = new HashMap<>();
        if (json == null || json.isBlank()) return out;
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) return out;
        for (Map.Entry<String, JsonElement> gun : root.getAsJsonObject().entrySet()) {
            if (!gun.getValue().isJsonObject() || gun.getKey().startsWith("_")) continue;
            Map<String, Material> bones = new HashMap<>();
            JsonObject o = gun.getValue().getAsJsonObject();
            for (Map.Entry<String, JsonElement> b : o.entrySet()) {
                if (!b.getValue().isJsonPrimitive()) continue;
                Material m = Material.of(b.getValue().getAsString());
                if (m != null) bones.put(b.getKey().toLowerCase(Locale.ROOT), m);
            }
            if (!bones.isEmpty()) out.put(gun.getKey().toLowerCase(Locale.ROOT), bones);
        }
        return out;
    }

    /**
     * Материал кубика упрощённой (LOD) модели по полной модели того же ствола: тот материал, чьи кубики (без служебных)
     * больше всего перекрывают {@code box} по объёму. Кости LOD безымянные ({@code lod}), а вдали ствол видят другие
     * игроки — он должен выглядеть как вблизи. Коробки — x0, y0, z0, x1, y1, z1 в системе модели (абсолютные координаты
     * Bedrock, у обеих моделей общие). null — пересечений нет (решают цвет и форма).
     */
    public static Material vote(double[] box, List<double[]> refBoxes, List<Material> refMats) {
        // голосуют точки ПОВЕРХНОСТИ кубика LOD (цвет виден снаружи): полый кожух полной модели вокруг ствола не
        // проигрывает стволу внутри сплошного бруска LOD; каждая точка даёт материалу не больше 1 — вложенные
        // варианты одной детали (mag_standard и mag_extended_1..3) не складываются вчетверо
        double[] acc = new double[Material.values().length];
        boolean any = false;
        boolean[] hit = new boolean[acc.length];
        double[] lo = {Math.min(box[0], box[3]), Math.min(box[1], box[4]), Math.min(box[2], box[5])};
        double[] hi = {Math.max(box[0], box[3]), Math.max(box[1], box[4]), Math.max(box[2], box[5])};
        double[] pt = new double[3];
        for (int axis = 0; axis < 3; axis++) {
            int a1 = (axis + 1) % 3, a2 = (axis + 2) % 3;
            for (int side = 0; side < 2; side++) {
                pt[axis] = side == 0 ? lo[axis] : hi[axis];
                for (int i = 0; i < VOTE_GRID; i++) {
                    pt[a1] = lo[a1] + (hi[a1] - lo[a1]) * (i + 0.5) / VOTE_GRID;
                    for (int j = 0; j < VOTE_GRID; j++) {
                        pt[a2] = lo[a2] + (hi[a2] - lo[a2]) * (j + 0.5) / VOTE_GRID;
                        java.util.Arrays.fill(hit, false);
                        for (int r = 0; r < refBoxes.size() && r < refMats.size(); r++) {
                            Material m = refMats.get(r);
                            if (m == null || m == Material.SKIP || hit[m.ordinal()]) continue;
                            if (contains(refBoxes.get(r), pt, VOTE_TOLERANCE)) hit[m.ordinal()] = true;
                        }
                        for (int k = 0; k < hit.length; k++)
                            if (hit[k]) {
                                acc[k]++;
                                any = true;
                            }
                    }
                }
            }
        }
        if (!any) return null;
        int best = 0;
        for (int i = 1; i < acc.length; i++) if (acc[i] > acc[best]) best = i;
        return Material.values()[best];
    }

    private static final Pattern HIDDEN_VARIANT = p("mag_extended|additional_mag");

    /**
     * Кость — вариант детали, скрытый по умолчанию (удлинённые магазины TaCZ показывает только с насадкой, запасной —
     * только при перезарядке): в голосовании LOD не участвует, иначе крупный скрытый магазин «перекрашивает» коробку.
     */
    public static boolean hiddenVariant(List<String> leafToRoot) {
        for (String b : leafToRoot)
            if (b != null && HIDDEN_VARIANT.matcher(b.toLowerCase(Locale.ROOT)).find()) return true;
        return false;
    }

    /** Точек на сторону грани при голосовании LOD. */
    static final int VOTE_GRID = 4;
    /** Допуск попадания точки в кубик полной модели (пиксели модели): LOD грубее и чуть смещён. */
    static final double VOTE_TOLERANCE = 0.3;

    static boolean contains(double[] b, double[] p, double e) {
        for (int k = 0; k < 3; k++) {
            if (p[k] < Math.min(b[k], b[k + 3]) - e || p[k] > Math.max(b[k], b[k + 3]) + e) return false;
        }
        return true;
    }

    /** Ключ правки: замена «дерева по цвету» на этом стволе. */
    public static final String COLOR_WOOD = "*wood";

    /** Правка для кости по пути к корню или null. */
    public static Material override(Map<String, Material> gun, List<String> leafToRoot) {
        if (gun == null || gun.isEmpty()) return null;
        for (String b : leafToRoot) {
            Material m = gun.get(b.toLowerCase(Locale.ROOT));
            if (m != null) return m;
        }
        return null;
    }

    /**
     * Итоговый материал кубика: правка кости ({@code forced}) главнее всего; дерево, найденное по цвету (не по имени
     * кости), на стволе с {@value #COLOR_WOOD} заменяется.
     */
    public static Material finalMaterial(Material decided, Material forced, Role role, Map<String, Material> gun) {
        if (forced != null) return forced;
        if (decided == Material.WOOD && role != Role.WOOD && gun != null) {
            Material repl = gun.get(COLOR_WOOD);
            if (repl != null) return repl;
        }
        return decided;
    }
}
