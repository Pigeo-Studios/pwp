package com.pigeostudios.sbwchunkload.classifier;

import com.atsuishio.superbwarfare.entity.projectile.FastThrowableProjectile;
import com.atsuishio.superbwarfare.entity.projectile.ProjectileEntity;
import com.atsuishio.superbwarfare.entity.projectile.TaserBulletEntity;
import com.pigeostudios.sbwchunkload.config.ChunkLoadingConfig;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraftforge.fml.ModList;

/**
 * Classifies supported projectile classes once, but chooses speed-dependent
 * profiles per entity.
 *
 * <p>Superb Warfare is a compile dependency because this addon is built for it.
 * TaCZ and PointBlank are NOT dependencies: their classes are only resolved
 * through the entity's own class loader. A missing optional mod therefore
 * cannot block server startup and cannot produce "missing dependency" errors.</p>
 *
 * <p>TaCZ addons usually reuse {@code com.tacz.guns.entity.EntityKineticBullet},
 * so they are covered automatically. Addons with their own entity classes can
 * be added through {@code extraProjectileClasses} or
 * {@code extraProjectilePackagePrefixes}.</p>
 */
public final class ProjectileClassifier {

    /** TaCZ 1.20.1 base bullet; every standard TaCZ addon bullet extends it. */
    private static final String TACZ_BULLET_CLASS = "com.tacz.guns.entity.EntityKineticBullet";

    private static final String TACZ_PREFIX = "com.tacz.guns.entity.";

    /** Confirmed against pointblank-forge-1.20.1-2.2.0.jar. */
    private static final String POINTBLANK_PROJECTILE_INTERFACE = "com.vicmatskiv.pointblank.entity.ProjectileLike";

    private static final String POINTBLANK_PREFIX = "com.vicmatskiv.pointblank.";

    private static final String SBW_PROJECTILE_CLASS = "com.atsuishio.superbwarfare.entity.projectile.ProjectileEntity";
    private static final String SBW_THROWABLE_CLASS =
            "com.atsuishio.superbwarfare.entity.projectile.FastThrowableProjectile";
    private static final String SBW_TASER_CLASS = "com.atsuishio.superbwarfare.entity.projectile.TaserBulletEntity";

    /**
     * SBW flying entities that deliberately do NOT extend Projectile or
     * FastThrowableProjectile (verified against the 1.20.1 0.8.9.2 sources):
     * the flare decoy and the BLU-43 bomblet move with MoverType.SELF and
     * gravity, so they can cross chunk borders and need the same corridor.
     * Static SBW entities (C4, claymore, EDD, mines, medical kit, ...) are
     * intentionally not listed.
     */
    private static final List<String> SBW_EXTRA_FLYING_CLASSES = List.of(
            "com.atsuishio.superbwarfare.entity.projectile.FlareDecoyEntity",
            "com.atsuishio.superbwarfare.entity.projectile.Blu43Entity");

    /** Class -> Kind. Config changes call {@link #clearCache()}. */
    private static final ConcurrentMap<Class<?>, Kind> KIND_CACHE = new ConcurrentHashMap<>();

    private static final ConcurrentMap<Class<?>, Boolean> POTENTIAL_CACHE = new ConcurrentHashMap<>();

    /** Optional class name -> loaded class (or empty when the mod is absent). */
    private static final ConcurrentMap<String, Optional<Class<?>>> OPTIONAL_TYPES = new ConcurrentHashMap<>();

    private ProjectileClassifier() {}

    public enum Kind {
        SBW_BULLET,
        SBW_THROWABLE,
        TACZ_BULLET,
        POINTBLANK,
        OTHER,
        UNSUPPORTED
    }

    /**
     * Cheap pre-filter for the spawn event. Non-projectile entities (items,
     * mobs, vehicles, PointBlank armor, ...) never reach the ticket subsystem.
     */
    public static boolean isPotentialProjectile(Entity entity) {
        if (entity == null) return false;
        Class<?> type = entity.getClass();
        Boolean cached = POTENTIAL_CACHE.get(type);
        if (cached != null) return cached;

        boolean potential = entity instanceof Projectile
                || isOptionalInstance(type, POINTBLANK_PROJECTILE_INTERFACE)
                || isSbwFlyingEntity(type)
                || matchesExplicitClass(type);

        Boolean previous = POTENTIAL_CACHE.putIfAbsent(type, potential);
        return previous != null ? previous : potential;
    }

    /** Returns the cached integration kind for this entity class. */
    public static Kind kindOf(Entity entity) {
        if (entity == null) return Kind.UNSUPPORTED;
        Class<?> type = entity.getClass();
        Kind cached = KIND_CACHE.get(type);
        if (cached != null) return cached;

        Kind resolved = resolveKind(entity, type);
        Kind previous = KIND_CACHE.putIfAbsent(type, resolved);
        return previous != null ? previous : resolved;
    }

    /** Whether the corresponding integration is enabled in the server config. */
    public static boolean isEnabled(Entity entity) {
        return isEnabled(kindOf(entity));
    }

    public static boolean isEnabled(Kind kind) {
        return switch (kind) {
            case SBW_BULLET, SBW_THROWABLE -> ChunkLoadingConfig.TRACK_SBW.get();
            case TACZ_BULLET -> ChunkLoadingConfig.TRACK_TACZ.get();
            case POINTBLANK -> ChunkLoadingConfig.TRACK_POINTBLANK.get();
            case OTHER -> ChunkLoadingConfig.TRACK_EXTRA_PROJECTILES.get();
                // Explicit ProjectileTracker.register(entity, profile) is a public
                // API for third-party projectiles that are not known to this classifier.
            case UNSUPPORTED -> true;
        };
    }

    /** Returns the runtime profile, using the current entity's actual speed. */
    public static ProjectileProfile classify(Entity entity) {
        return profile(entity, kindOf(entity));
    }

    public static ProjectileProfile profile(Entity entity, Kind kind) {
        return switch (kind) {
            case SBW_BULLET, TACZ_BULLET -> ProjectileProfile.FAST_LINEAR;
            case POINTBLANK -> bySpeed(
                    entity,
                    1.5,
                    4.0,
                    ProjectileProfile.BALLISTIC,
                    ProjectileProfile.SLOW_LINEAR,
                    ProjectileProfile.FAST_LINEAR);
            case SBW_THROWABLE -> bySpeed(
                    entity,
                    1.5,
                    4.0,
                    ProjectileProfile.BALLISTIC,
                    ProjectileProfile.SLOW_LINEAR,
                    ProjectileProfile.HEAVY);
            case OTHER -> bySpeed(
                    entity,
                    1.5,
                    4.0,
                    ProjectileProfile.BALLISTIC,
                    ProjectileProfile.SLOW_LINEAR,
                    ProjectileProfile.FAST_LINEAR);
            case UNSUPPORTED -> ProjectileProfile.STATIC;
        };
    }

    private static Kind resolveKind(Entity entity, Class<?> type) {
        // SBW bullets/tasers (required dependency, direct references).
        if (entity instanceof ProjectileEntity || entity instanceof TaserBulletEntity) {
            return Kind.SBW_BULLET;
        }

        // SBW missiles, shells, bombs, grenades and vehicle weapons.
        // Flare decoys and BLU-43 bomblets are plain Entity subclasses but fly
        // with their own MoverType.SELF tick, so they use the same profile.
        if (entity instanceof FastThrowableProjectile || isSbwFlyingEntity(type)) {
            return Kind.SBW_THROWABLE;
        }

        String className = type.getName();

        // Explicit addon classes always win, even if they are not Projectile.
        if (matchesExplicitClass(type)) {
            return kindByName(className);
        }

        // TaCZ 1.20.1 standard kinetic bullet (and every subclass/addon bullet).
        if (isOptionalInstance(type, TACZ_BULLET_CLASS)) {
            return Kind.TACZ_BULLET;
        }

        // PointBlank/FCL projectiles implement ProjectileLike.
        if (isOptionalInstance(type, POINTBLANK_PROJECTILE_INTERFACE)) {
            return Kind.POINTBLANK;
        }

        // Fallback for forks/addons that keep their classes in known packages
        // but rename the base class. Only real projectiles are considered.
        if (Projectile.class.isAssignableFrom(type)) {
            if (hasTypeNamePrefix(type, TACZ_PREFIX)) {
                return Kind.TACZ_BULLET;
            }
            if (hasTypeNamePrefix(type, POINTBLANK_PREFIX)) {
                return Kind.POINTBLANK;
            }
            if (matchesConfiguredPrefixDeep(type)) {
                return Kind.OTHER;
            }
        }

        return Kind.UNSUPPORTED;
    }

    private static Kind kindByName(String className) {
        String lower = className.toLowerCase(Locale.ROOT);
        if (lower.startsWith(TACZ_PREFIX)) {
            return Kind.TACZ_BULLET;
        }
        if (lower.startsWith(POINTBLANK_PREFIX)) {
            return Kind.POINTBLANK;
        }
        return Kind.OTHER;
    }

    private static boolean matchesExplicitClass(Class<?> type) {
        for (String configured : safeList(ChunkLoadingConfig.EXTRA_PROJECTILE_CLASSES)) {
            if (configured == null) continue;
            String className = configured.trim();
            if (!className.isEmpty() && isOptionalInstance(type, className)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesConfiguredPrefix(String className) {
        for (String configured : safeList(ChunkLoadingConfig.EXTRA_PROJECTILE_PREFIXES)) {
            if (configured == null) continue;
            String prefix = configured.trim();
            if (!prefix.isEmpty() && className.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** Checks configured prefixes against the class, its superclasses and interfaces. */
    private static boolean matchesConfiguredPrefixDeep(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (matchesConfiguredPrefix(current.getName())) return true;
            for (Class<?> itf : current.getInterfaces()) {
                if (matchesConfiguredPrefix(itf.getName())) return true;
            }
        }
        return false;
    }

    private static boolean hasTypeNamePrefix(Class<?> type, String prefix) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (current.getName().startsWith(prefix)) return true;
            for (Class<?> itf : current.getInterfaces()) {
                if (itf.getName().startsWith(prefix)) return true;
            }
        }
        return false;
    }

    private static boolean isOptionalInstance(Class<?> type, String className) {
        Optional<Class<?>> optionalType = OPTIONAL_TYPES.computeIfAbsent(className, name -> {
            try {
                // Use the entity's loader: it can resolve its own mod classes
                // without introducing a compile-time dependency on that mod.
                return Optional.of(Class.forName(name, false, type.getClassLoader()));
            } catch (ClassNotFoundException | LinkageError ignored) {
                return Optional.empty();
            }
        });
        return optionalType.map(optional -> optional.isAssignableFrom(type)).orElse(false);
    }

    /** True for SBW flying entities that do not extend a Projectile class. */
    private static boolean isSbwFlyingEntity(Class<?> type) {
        for (String className : SBW_EXTRA_FLYING_CLASSES) {
            if (isOptionalInstance(type, className)) {
                return true;
            }
        }
        return false;
    }

    private static List<? extends String> safeList(
            net.minecraftforge.common.ForgeConfigSpec.ConfigValue<List<? extends String>> value) {
        try {
            return value.get();
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    private static ProjectileProfile bySpeed(
            Entity entity,
            double slowBound,
            double midBound,
            ProjectileProfile slow,
            ProjectileProfile mid,
            ProjectileProfile fast) {
        double speed = entity.getDeltaMovement().length();
        if (speed <= slowBound) return slow;
        if (speed < midBound) return mid;
        return fast;
    }

    /** Drops class->kind caches after integration settings were changed. */
    public static void clearCache() {
        KIND_CACHE.clear();
        POTENTIAL_CACHE.clear();
    }

    /** Number of cached entity classes (for diagnostics). */
    public static int cacheSize() {
        return KIND_CACHE.size();
    }

    /**
     * Human-readable integration report used by the mod's log and by
     * {@code /sbwchunkload integrations}. It never throws when optional mods
     * are absent.
     */
    public static String integrationReport() {
        StringBuilder sb = new StringBuilder();
        sb.append("Superb Warfare: mod=")
                .append(modLoaded("superbwarfare"))
                .append(", ProjectileEntity=")
                .append(classPresent(SBW_PROJECTILE_CLASS))
                .append(", FastThrowableProjectile=")
                .append(classPresent(SBW_THROWABLE_CLASS))
                .append(", TaserBulletEntity=")
                .append(classPresent(SBW_TASER_CLASS))
                .append('\n');
        StringBuilder sbwExtra = new StringBuilder();
        for (String className : SBW_EXTRA_FLYING_CLASSES) {
            if (sbwExtra.length() > 0) sbwExtra.append(", ");
            sbwExtra.append(className.substring(className.lastIndexOf('.') + 1))
                    .append('=')
                    .append(classPresent(className));
        }
        sb.append("SBW extra flying: ").append(sbwExtra).append('\n');
        sb.append("TaCZ: mod=")
                .append(modLoaded("tacz"))
                .append(", EntityKineticBullet=")
                .append(classPresent(TACZ_BULLET_CLASS))
                .append(" (addons inherit from this class)")
                .append('\n');
        sb.append("PointBlank: mod=")
                .append(modLoaded("pointblank"))
                .append(", ProjectileLike=")
                .append(classPresent(POINTBLANK_PROJECTILE_INTERFACE))
                .append(", packageFallback=")
                .append(POINTBLANK_PREFIX)
                .append('\n');
        List<? extends String> classes = safeList(ChunkLoadingConfig.EXTRA_PROJECTILE_CLASSES);
        List<? extends String> prefixes = safeList(ChunkLoadingConfig.EXTRA_PROJECTILE_PREFIXES);
        sb.append("Extra classes: ")
                .append(classes.isEmpty() ? "-" : String.join(", ", classes))
                .append(", extra prefixes: ")
                .append(prefixes.isEmpty() ? "-" : String.join(", ", prefixes));
        return sb.toString();
    }

    /** Superb Warfare is the only mandatory integration. */
    public static boolean sbwPresent() {
        return modLoaded("superbwarfare") || classPresent(SBW_PROJECTILE_CLASS) || classPresent(SBW_THROWABLE_CLASS);
    }

    /** TaCZ is optional; a missing mod simply means "not installed". */
    public static boolean taczPresent() {
        return modLoaded("tacz") || classPresent(TACZ_BULLET_CLASS);
    }

    /** PointBlank is optional as well. */
    public static boolean pointblankPresent() {
        return modLoaded("pointblank") || classPresent(POINTBLANK_PROJECTILE_INTERFACE);
    }

    /** Number of explicitly configured addon projectile classes. */
    public static int extraClassCount() {
        return safeList(ChunkLoadingConfig.EXTRA_PROJECTILE_CLASSES).size();
    }

    private static boolean classPresent(String className) {
        try {
            Class.forName(className, false, ProjectileClassifier.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError ignored) {
            return false;
        }
    }

    private static boolean modLoaded(String modId) {
        try {
            return ModList.get() != null && ModList.get().isLoaded(modId);
        } catch (Throwable ignored) {
            return false;
        }
    }
}
