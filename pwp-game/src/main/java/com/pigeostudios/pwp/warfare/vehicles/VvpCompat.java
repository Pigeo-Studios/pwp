package com.pigeostudios.pwp.warfare.vehicles;

import com.atsuishio.superbwarfare.api.event.ProjectileHitEvent;
import com.pwp.api.util.LogOnce;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Переходник для аддона vvp 0.2.x на SBW 0.8.9.2: его {@code SmallCannonShellVehicleDamageHandler} зовёт
 * {@code getDamageValue()}, который в SBW 0.8.9.2 стал protected, — {@code IllegalAccessError} на первом попадании
 * малокалиберного снаряда в технику роняет весь сервер («Ticking entity», краш стенда 29.11). Если метод недоступен,
 * обработчик vvp снимается с шины Forge, а его правило (+15% урона бронебойному малокалиберному снаряду по технике,
 * когда урон попадания больше урона взрыва) повторяется здесь через рефлексию. vvp или SBW поправят доступ — переходник
 * сам выключится.
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class VvpCompat {
    private static final Logger LOG = LoggerFactory.getLogger(VvpCompat.class);
    private static final String VVP_HANDLER = "tech.vvp.vvp.event.SmallCannonShellVehicleDamageHandler";
    private static final String SBW_PROJECTILE =
            "com.atsuishio.superbwarfare.entity.projectile.FastThrowableProjectile";
    private static final String SBW_SMALL_SHELL =
            "com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity";
    private static final String SBW_VEHICLE = "com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity";
    /** Множитель vvp. */
    static final float AP_MULTIPLIER = 1.15F;

    private static boolean installed;
    private static Class<?> smallShell, vehicle;
    private static Method getDamage, setDamage, getExplosion, setExplosion;

    private VvpCompat() {}

    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent e) {
        if (installed) return;
        installed = true;
        try {
            Class<?> handler = Class.forName(VVP_HANDLER, false, VvpCompat.class.getClassLoader());
            Class<?> base = Class.forName(SBW_PROJECTILE, false, VvpCompat.class.getClassLoader());
            Method m = base.getDeclaredMethod("getDamageValue");
            if (Modifier.isPublic(m.getModifiers())) return; // совместимы — ничего не трогаем
            smallShell = Class.forName(SBW_SMALL_SHELL, false, VvpCompat.class.getClassLoader());
            vehicle = Class.forName(SBW_VEHICLE, false, VvpCompat.class.getClassLoader());
            getDamage = access(base, "getDamageValue");
            setDamage = access(base, "setDamageValue", float.class);
            getExplosion = access(base, "getExplosionDamageValue");
            setExplosion = access(base, "setExplosionDamageValue", float.class);
            MinecraftForge.EVENT_BUS.unregister(handler);
            MinecraftForge.EVENT_BUS.addListener(
                    EventPriority.NORMAL, false, ProjectileHitEvent.HitEntity.class, VvpCompat::onHit);
            LOG.warn("vvp несовместим с SBW (getDamageValue protected): обработчик vvp снят, правило +15% — в PWP");
        } catch (ClassNotFoundException absent) {
            LOG.debug("vvp или SBW не установлены — переходник не нужен: {}", absent.getMessage());
        } catch (ReflectiveOperationException | RuntimeException ex) {
            LOG.warn("Переходник vvp не установлен", ex);
        }
    }

    private static Method access(Class<?> c, String name, Class<?>... args) throws NoSuchMethodException {
        Method m = findMethod(c, name, args);
        m.setAccessible(true);
        return m;
    }

    private static Method findMethod(Class<?> c, String name, Class<?>... args) throws NoSuchMethodException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) {
                if (m.getName().equals(name) && java.util.Arrays.equals(m.getParameterTypes(), args)) return m;
            }
        }
        throw new NoSuchMethodException(c.getName() + "." + name);
    }

    private static void onHit(ProjectileHitEvent.HitEntity e) {
        Object p = e.getProjectile();
        Entity target = e.getTarget();
        if (!smallShell.isInstance(p) || !vehicle.isInstance(target)) return;
        try {
            float dmg = (float) getDamage.invoke(p);
            float exp = (float) getExplosion.invoke(p);
            if (!(dmg > exp)) return; // бронебойный профиль: урон попадания больше урона взрыва
            setDamage.invoke(p, dmg * AP_MULTIPLIER);
            setExplosion.invoke(p, exp * AP_MULTIPLIER);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            LogOnce.warn(LOG, "vvp-ap", "Правило vvp (+15% по технике) не применилось", ex);
        }
    }
}
