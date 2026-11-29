package com.pigeostudios.pwp.warfare.vehicles;

import com.pwp.api.util.LogOnce;
import java.lang.reflect.Method;
import net.minecraft.world.entity.Entity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Двигатель FCP (Frontline Combat Pack): у многих машин его надо запускать удержанием клавиши FCP
 * ({@code key.fcp.engine_toggle}, по умолчанию H) — игроки её не находили. FCP — необязательный мод: доступ только
 * рефлексией, без FCP всё возвращает «неприменимо». Состояния FCP: 0 — заглушен, 1 — запускается, 2 — работает.
 */
public final class FcpEngine {
    private static final Logger LOG = LoggerFactory.getLogger(FcpEngine.class);

    public static final byte OFF = 0;
    public static final byte STARTING = 1;
    public static final byte RUNNING = 2;

    private static boolean resolved;
    private static Class<?> vehicleClass;
    private static Method appliesTo, state, holdStart, startTicks, stop;

    private FcpEngine() {}

    private static synchronized boolean resolve() {
        if (resolved) return appliesTo != null;
        resolved = true;
        try {
            Class<?> ctl = Class.forName("frontline.combat.fcp.entity.vehicle.engine.EngineControl");
            vehicleClass = Class.forName("com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity");
            appliesTo = ctl.getMethod("appliesTo", vehicleClass);
            state = ctl.getMethod("state", vehicleClass);
            holdStart = ctl.getMethod("holdStart", vehicleClass);
            startTicks = ctl.getMethod("startTicks", vehicleClass);
            try {
                stop = ctl.getMethod("stop", vehicleClass);
            } catch (NoSuchMethodException e) {
                stop = null; // старый FCP без «заглушить» — пункт будет выключен
                LOG.info("FCP: EngineControl.stop не найден — «Заглушить» из меню J недоступно");
            }
        } catch (ClassNotFoundException e) {
            appliesTo = null; // FCP не установлен — нормально
        } catch (ReflectiveOperationException | LinkageError e) {
            appliesTo = null;
            LOG.warn("FCP engine API not found — engine start from PWP menu disabled", e);
        }
        return appliesTo != null;
    }

    /** У машины двигатель FCP, который запускают вручную. */
    public static boolean applies(Entity v) {
        if (v == null || !resolve() || !vehicleClass.isInstance(v)) return false;
        try {
            return (Boolean) appliesTo.invoke(null, v);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LogOnce.warn(LOG, "fcp-applies", "FCP appliesTo failed", e);
            return false;
        }
    }

    /** Состояние двигателя или -1 (не FCP). */
    public static int state(Entity v) {
        if (!applies(v)) return -1;
        try {
            return (Byte) state.invoke(null, v);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LogOnce.warn(LOG, "fcp-state", "FCP state failed", e);
            return -1;
        }
    }

    /** Один тик удержания «запуск» (как зажатая клавиша FCP); только сервер. */
    public static void holdStart(Entity v) {
        if (!applies(v)) return;
        try {
            holdStart.invoke(null, v);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LogOnce.warn(LOG, "fcp-hold", "FCP holdStart failed", e);
        }
    }

    /** FCP умеет глушить мотор (метод {@code stop}). */
    public static boolean canStop(Entity v) {
        return applies(v) && stop != null;
    }

    /** Заглушить мотор; только сервер. */
    public static void stop(Entity v) {
        if (!canStop(v)) return;
        try {
            stop.invoke(null, v);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LogOnce.warn(LOG, "fcp-stop", "FCP stop failed", e);
        }
    }

    /** Сколько тиков держать запуск у этой машины; 0 — неизвестно. */
    public static int startTicks(Entity v) {
        if (!applies(v)) return 0;
        try {
            return (Integer) startTicks.invoke(null, v);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LogOnce.warn(LOG, "fcp-ticks", "FCP startTicks failed", e);
            return 0;
        }
    }
}
