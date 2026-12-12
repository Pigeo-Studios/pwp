package com.pwp.api.security;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Кто имеет право: {@link StaffPerm} → минимальная роль. По умолчанию — {@link StaffPerm#defaultRole}; владелец
 * переопределяет строку без пересборки (core, таблица {@code staff_permissions}: id права → роль; мод берёт её
 * с кэшем, см. {@code StaffPermsSync}). Неизменяемый снимок: новый набор переопределений — новый объект через
 * {@link #install}.
 *
 * <p>Защита от самоблокировки: право {@link StaffPerm#locked} нельзя опустить ниже владельца, а никакое право не
 * опускается до {@link AccessLevel#PLAYER} (игрок без роли не становится персоналом из-за опечатки в таблице).
 */
public final class StaffPermTable {
    private static final StaffPermTable DEFAULTS = new StaffPermTable(Map.of());
    private static volatile StaffPermTable current = DEFAULTS;

    private final Map<StaffPerm, AccessLevel> min = new EnumMap<>(StaffPerm.class);
    /** Принятые переопределения (id → роль), для показа «изменено» в панели. */
    private final Map<String, AccessLevel> overrides;

    private StaffPermTable(Map<String, String> raw) {
        Map<String, AccessLevel> ok = new LinkedHashMap<>();
        for (StaffPerm p : StaffPerm.values()) min.put(p, p.defaultRole);
        for (Map.Entry<String, String> e : raw.entrySet()) {
            StaffPerm p = StaffPerm.byId(e.getKey());
            if (p == null || e.getValue() == null) continue;
            AccessLevel role = AccessLevel.parse(e.getValue());
            if (!accepts(p, role)) continue;
            min.put(p, role);
            ok.put(p.id, role);
        }
        overrides = Collections.unmodifiableMap(ok);
    }

    /** Таблица по умолчанию (без переопределений). */
    public static StaffPermTable defaults() {
        return DEFAULTS;
    }

    /** Таблица с переопределениями id права → имя роли ({@link AccessLevel#name()}); мусор пропускается. */
    public static StaffPermTable of(Map<String, String> overrides) {
        return overrides == null || overrides.isEmpty() ? DEFAULTS : new StaffPermTable(overrides);
    }

    /** Действующая таблица процесса (мод или core). */
    public static StaffPermTable current() {
        return current;
    }

    /** Поставить действующую таблицу (после чтения переопределений). */
    public static void install(StaffPermTable table) {
        current = table == null ? DEFAULTS : table;
    }

    /** Допустимо ли переопределение: не ниже помощника и не ниже владельца для закрытых прав. */
    public static boolean accepts(StaffPerm perm, AccessLevel role) {
        if (perm == null || role == null || role == AccessLevel.PLAYER) return false;
        return !perm.locked || role == AccessLevel.OWNER;
    }

    public AccessLevel minRole(StaffPerm perm) {
        return min.getOrDefault(perm, AccessLevel.OWNER);
    }

    public boolean allows(AccessLevel role, StaffPerm perm) {
        return perm != null && role != null && role.atLeast(minRole(perm));
    }

    /** Все права роли — по порядку таблицы (клиенту: что показывать в панели). */
    public List<StaffPerm> granted(AccessLevel role) {
        return java.util.Arrays.stream(StaffPerm.values())
                .filter(p -> allows(role, p))
                .toList();
    }

    public Map<String, AccessLevel> overrides() {
        return overrides;
    }

    public boolean isOverridden(StaffPerm perm) {
        return overrides.containsKey(perm.id);
    }
}
