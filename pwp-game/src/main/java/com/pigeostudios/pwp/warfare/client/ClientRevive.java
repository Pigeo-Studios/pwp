package com.pigeostudios.pwp.warfare.client;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Идущие рядом подъёмы раненых на клиенте (по {@code ReviveFeedback.Packet}): кто кого поднимает и на сколько. Из них
 * берутся поза поднимающего ({@link RevivePose}), его полоса прогресса и строка на экране раненого.
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare", bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientRevive {
    private ClientRevive() {}

    /** Сервер шлёт раз в 250 мс; запас на лаг. Дольше без пакетов — подъём прерван. */
    private static final long STALE_MS = 1000L;

    /** Подъём: кого поднимают (id), готовность в процентах, когда пришло. */
    public record Revive(int reviver, int target, int percent, long at) {
        private boolean fresh() {
            return System.currentTimeMillis() - at <= STALE_MS;
        }
    }

    private static final Map<Integer, Revive> BY_REVIVER = new HashMap<>();

    public static void update(int reviver, int target, int percent) {
        if (percent < 0) {
            BY_REVIVER.remove(reviver);
            return;
        }
        BY_REVIVER.put(reviver, new Revive(reviver, target, percent, System.currentTimeMillis()));
    }

    /** Кого сейчас поднимает этот игрок; null — никого. */
    public static Revive by(int reviver) {
        Revive r = BY_REVIVER.get(reviver);
        return r != null && r.fresh() ? r : null;
    }

    /** Кто сейчас поднимает этого раненого; null — никто. */
    public static Revive of(int target) {
        for (Revive r : BY_REVIVER.values()) {
            if (r.target() == target && r.fresh()) return r;
        }
        return null;
    }

    /** Поднимающий разворачивается корпусом к раненому: поза на колене смотрит на того, кого поднимают. */
    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || BY_REVIVER.isEmpty()) return;
        BY_REVIVER.values().removeIf(r -> !r.fresh());
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        for (Revive r : BY_REVIVER.values()) {
            Entity who = mc.level.getEntity(r.reviver());
            Entity target = mc.level.getEntity(r.target());
            if (!(who instanceof LivingEntity living) || target == null) continue;
            double dx = target.getX() - who.getX();
            double dz = target.getZ() - who.getZ();
            if (dx * dx + dz * dz < 1.0E-4) continue;
            living.yBodyRot = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90F;
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut e) {
        BY_REVIVER.clear();
    }
}
