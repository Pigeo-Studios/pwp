package ru.lavafrai.uncomplicatedfpv.client.sound;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.event.TickEvent.ClientTickEvent;
import net.minecraftforge.event.TickEvent.Phase;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.client.ClientDroneIndex;
import ru.lavafrai.uncomplicatedfpv.entity.Shahed136Entity;
import ru.lavafrai.uncomplicatedfpv.registry.ModSounds;

/** Звук Шахеда: мотор и свист пикирования; слышен и издалека (сервер шлёт старт звука). */
@OnlyIn(Dist.CLIENT)
public final class ShahedSoundHandler {
    private static final long HARD_REMOVE_TICKS = 200L;
    private static final Map<UUID, Controller> CONTROLLERS = new HashMap<>();

    private ShahedSoundHandler() {}

    public static void stopFor(@NotNull UUID shahedId) {
        Controller controller = CONTROLLERS.remove(shahedId);
        if (controller != null) controller.stopHard();
    }

    public static void startFor(@NotNull UUID shahedId, int entityId, double x, double y, double z) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        Controller controller = CONTROLLERS.computeIfAbsent(shahedId, id -> new Controller());
        controller.bindEntity(entityId);
        Entity entity = level.getEntity(entityId);
        if (entity instanceof Shahed136Entity shahed && shahed.getUUID().equals(shahedId)) {
            controller.updateFromEntity(shahed, level.getGameTime());
        } else {
            controller.startAt(mc, x, y, z, level.getGameTime());
        }
    }

    public static void onClientTick(@NotNull ClientTickEvent event) {
        if (event.phase != Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused()) {
            for (Controller controller : CONTROLLERS.values()) controller.stopHard();
            CONTROLLERS.clear();
            return;
        }
        long now = level.getGameTime();
        for (Controller controller : CONTROLLERS.values()) controller.seenThisTick = false;
        List<Shahed136Entity> shaheds = ClientDroneIndex.shaheds();
        Map<UUID, Shahed136Entity> byUuid = new HashMap<>();
        for (Shahed136Entity shahed : shaheds) byUuid.put(shahed.getUUID(), shahed);
        for (Map.Entry<UUID, Controller> e : CONTROLLERS.entrySet()) {
            Shahed136Entity shahed = e.getValue().findEntity(level, e.getKey(), byUuid);
            if (shahed != null) e.getValue().updateFromEntity(shahed, now);
        }
        for (Shahed136Entity shahed : shaheds) {
            Controller controller = CONTROLLERS.computeIfAbsent(shahed.getUUID(), id -> new Controller());
            controller.bindEntity(shahed.getId());
            controller.updateFromEntity(shahed, now);
        }
        CONTROLLERS.values().removeIf(controller -> controller.shouldRemove(now));
    }

    private static final class Controller {
        boolean seenThisTick;

        @Nullable
        private ShahedEngineLoopSoundInstance engine;

        @Nullable
        private ShahedDiveLoopSoundInstance dive;

        private long lastSeenTick = -1L;
        private int entityId = -1;

        void bindEntity(int id) {
            this.entityId = id;
        }

        @Nullable
        Shahed136Entity findEntity(ClientLevel level, UUID shahedId, Map<UUID, Shahed136Entity> byUuid) {
            if (entityId >= 0
                    && level.getEntity(entityId) instanceof Shahed136Entity shahed
                    && shahed.getUUID().equals(shahedId)) {
                return shahed;
            }
            return byUuid.get(shahedId);
        }

        private void ensureEngine(Minecraft mc) {
            if (engine == null || engine.isStopped()) {
                engine = new ShahedEngineLoopSoundInstance(ModSounds.SHAHED136_ENGINE.get());
                mc.getSoundManager().play(engine);
            }
        }

        private void ensureDive(Minecraft mc) {
            if (dive == null || dive.isStopped()) {
                dive = new ShahedDiveLoopSoundInstance(ModSounds.SHAHED136_DIVE.get());
                mc.getSoundManager().play(dive);
            }
        }

        void startAt(Minecraft mc, double x, double y, double z, long nowTick) {
            seenThisTick = true;
            lastSeenTick = nowTick;
            ensureEngine(mc);
            if (engine != null) engine.update(x, y, z, 0.4F, 0.0F, 0.0F, 0.2F, 0.0F, nowTick);
        }

        void updateFromEntity(Shahed136Entity shahed, long nowTick) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) return;
            seenThisTick = true;
            lastSeenTick = nowTick;
            if (shahed.isRemoved() || !shahed.isAlive()) {
                stopHard();
                return;
            }
            if (!shahed.isLaunched()) {
                if (engine != null) engine.requestFadeOut();
                if (dive != null) dive.requestFadeOut();
                return;
            }
            Vec3 motion = shahed.getDeltaMovement();
            double speed = motion.length();
            float diveFactor = (float) Mth.clamp(-motion.y / 2.0, 0.0, 0.8);
            float climbFactor = (float) Mth.clamp(motion.y / 1.8, 0.0, 1.0);
            float speedFactor = (float) Mth.clamp(speed / 3.0, 0.0, 1.0);
            float turnFactor = Mth.clamp(Math.abs(Mth.wrapDegrees(shahed.getYRot() - shahed.yRotO)) / 8.0F, 0.0F, 1.0F);
            float engineMix = Mth.clamp(shahed.getCurrentSpeed() / 2.5F, 0.0F, 1.0F);
            ensureEngine(mc);
            if (engine != null) {
                engine.update(
                        shahed.getX(),
                        shahed.getY(),
                        shahed.getZ(),
                        engineMix,
                        diveFactor,
                        climbFactor,
                        speedFactor,
                        turnFactor,
                        nowTick);
            }
            if (motion.y < -0.5) {
                ensureDive(mc);
                float diveIntensity = (float) Mth.clamp(-motion.y / 2.0, 0.0, 1.0);
                if (dive != null)
                    dive.update(shahed.getX(), shahed.getY(), shahed.getZ(), diveIntensity, speedFactor, nowTick);
            } else if (dive != null) {
                dive.requestFadeOut();
            }
        }

        boolean shouldRemove(long nowTick) {
            if ((engine == null || engine.isStopped()) && (dive == null || dive.isStopped())) return true;
            if (!seenThisTick && lastSeenTick >= 0L && nowTick - lastSeenTick > HARD_REMOVE_TICKS) {
                stopHard();
                return true;
            }
            return false;
        }

        void stopHard() {
            if (engine != null) engine.forceStop();
            engine = null;
            if (dive != null) dive.forceStop();
            dive = null;
        }
    }
}
