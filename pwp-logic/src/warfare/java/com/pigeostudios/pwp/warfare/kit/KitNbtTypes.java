package com.pigeostudios.pwp.warfare.kit;

import java.util.Map;

/**
 * Каким типом NBT писать число из JSON кита. TaCZ читает свои поля строго по типу
 * ({@code CompoundTag.contains(key, тип)}): число патронов в магазине — только {@code TAG_INT}, патрон в стволе —
 * только {@code TAG_BYTE}. Если записать «9» байтом, TaCZ решит, что поля нет, и выдаст пустой магазин.
 *
 * <p>Список снят javap с {@code com.tacz.guns.api.item.nbt.*} (TaCZ 1.20.1-1.2.0-hotfix). Обновил TaCZ — сверь.
 * Для прочих ключей — {@link Kind#AUTO}: прежнее «самый узкий тип» (байт, short, int, long; float, double).
 */
public final class KitNbtTypes {
    private KitNbtTypes() {}

    /** Тип записи числа. */
    public enum Kind {
        AUTO,
        BYTE,
        INT,
        FLOAT
    }

    private static final Map<String, Kind> TACZ = Map.ofEntries(
            // GunItemDataAccessor
            Map.entry("GunCurrentAmmoCount", Kind.INT),
            Map.entry("GunLevelExp", Kind.INT),
            Map.entry("DummyAmmo", Kind.INT),
            Map.entry("MaxDummyAmmo", Kind.INT),
            Map.entry("LaserColor", Kind.INT),
            Map.entry("HasBulletInBarrel", Kind.BYTE),
            Map.entry("AttachmentLock", Kind.BYTE),
            Map.entry("HeatAmount", Kind.FLOAT),
            // AmmoBoxItemDataAccessor
            Map.entry("AmmoCount", Kind.INT),
            Map.entry("Level", Kind.INT),
            Map.entry("Creative", Kind.BYTE),
            Map.entry("AllTypeCreative", Kind.BYTE),
            // AttachmentItemDataAccessor
            Map.entry("ZoomNumber", Kind.INT));

    /** Тип для ключа; неизвестный ключ — {@link Kind#AUTO}. */
    public static Kind of(String key) {
        return key == null ? Kind.AUTO : TACZ.getOrDefault(key, Kind.AUTO);
    }
}
