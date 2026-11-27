package com.pigeostudios.pwp.warfare.kit;

import java.util.Locale;

/**
 * Вариант ствола в выборе снаряжения (как в Squad: «Iron sights / Red dot / Scope»): ствол один, варианты отличаются
 * прицелом или глушителем. Подпись варианта — по приписке к имени ствола ({@code "G36K (Red Dot)"}, её ставит
 * генератор китов) или, если приписки нет, по обвесу прицела. Ключ lang — {@code gui.pwpwarfare.deploy.variant.<kind>}.
 */
public final class LoadoutVariant {
    private LoadoutVariant() {}

    public enum Kind {
        IRON,
        RED_DOT,
        OPTIC,
        SUPPRESSED,
        /** Не распознали — показываем имя предмета как есть. */
        OTHER
    }

    /**
     * @param displayName имя предмета (с припиской в скобках или без)
     * @param scopeId id обвеса прицела ({@code AttachmentSCOPE.AttachmentId}) или null
     * @param muzzleId id обвеса дульного устройства или null
     */
    public static Kind of(String displayName, String scopeId, String muzzleId) {
        String suffix = suffix(displayName);
        if (suffix != null) {
            String s = suffix.toLowerCase(Locale.ROOT);
            if (s.contains("red dot") || s.contains("ред-дот") || s.contains("коллиматор")) return Kind.RED_DOT;
            if (s.contains("optic") || s.contains("оптик") || s.contains("scope")) return Kind.OPTIC;
            if (s.contains("suppress") || s.contains("глушит")) return Kind.SUPPRESSED;
            if (s.contains("iron") || s.contains("мушк")) return Kind.IRON;
        }
        if (muzzleId != null && muzzleId.toLowerCase(Locale.ROOT).contains("silencer")) return Kind.SUPPRESSED;
        if (scopeId == null || scopeId.isBlank()) return Kind.IRON;
        String sc = scopeId.toLowerCase(Locale.ROOT);
        if (sc.contains("sight_") || sc.contains("holosun") || sc.contains("rmr") || sc.contains("dot")) {
            return Kind.RED_DOT;
        }
        if (sc.contains("scope")
                || sc.contains("acog")
                || sc.contains("lpvo")
                || sc.contains("1p87")
                || sc.contains("elcan")
                || sc.contains("pso")) {
            return Kind.OPTIC;
        }
        return Kind.OTHER;
    }

    /** Имя ствола без приписки: {@code "G36K (Red Dot)"} → {@code "G36K"}. */
    public static String baseName(String displayName) {
        if (displayName == null) return "";
        int i = displayName.lastIndexOf(" (");
        return i > 0 && displayName.endsWith(")") ? displayName.substring(0, i) : displayName;
    }

    /** Приписка в скобках в конце имени или null. */
    static String suffix(String displayName) {
        if (displayName == null) return null;
        int i = displayName.lastIndexOf(" (");
        if (i <= 0 || !displayName.endsWith(")")) return null;
        return displayName.substring(i + 2, displayName.length() - 1);
    }

    /** Ключ lang подписи варианта; для {@link Kind#OTHER} — null (имя предмета). */
    public static String langKey(Kind k) {
        return k == Kind.OTHER
                ? null
                : "gui.pwpwarfare.deploy.variant." + k.name().toLowerCase(Locale.ROOT);
    }
}
