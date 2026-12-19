package com.pigeostudios.pwp.warfare.bots;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.events.MainZoneFireGuard;
import com.pigeostudios.pwp.warfare.util.Teams;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.api.item.IGun;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * Куда смотрит и стреляет ли один болванчик: осматривается понемногу, а при включённой стрельбе целится и даёт короткие
 * очереди из ствола кита через серверный API TaCZ (запрет огня в мейне и на паузе действует как на людей). Меткость
 * нарочно плохая: это манекен для проверки, а не противник.
 */
final class BotGaze {
    private static final double RANGE = 60;
    private static final float SPREAD = 2.5F;
    /** Цикл очереди: стрелять {@link #BURST} тиков из {@link #CYCLE}. */
    private static final int CYCLE = 40;

    private static final int BURST = 12;

    private UUID target;
    private float spreadYaw;
    private float spreadPitch;
    private float lookBase;
    private float lookYaw;
    private float lookPitch;
    private int lookTicks;
    private boolean walking;
    private int ticks;
    /** Целится (поза прицела TaCZ отдана) — снимать позу, когда перестал. */
    private boolean aiming;
    /** Этот тик занят боем: целится в цель (между очередями тоже). */
    private boolean engaged;
    /** Этот тик жмёт спуск (идёт очередь). */
    private boolean firing;

    /**
     * Раз в тик, после ходьбы: поворот головы и стрельба.
     *
     * @param walking идёт — тогда смотрит куда идёт (если не целится)
     */
    void tick(ServerPlayer bot, BotService.Settings settings, int index, boolean walking) {
        ticks++;
        firing = false;
        engaged = false;
        if (bot.isDeadOrDying() || bot.isSpectator() || WarfareData.of(bot).getBoolean(WarfareKeys.IS_DOWNED)) {
            aim(bot, false);
            return;
        }
        engaged = settings.fire() != BotFire.OFF && shoot(bot, settings.fire(), index);
        // поза прицела TaCZ (её видят все от третьего лица): целится стоя; на ходу — от бедра, чтобы не тормозить
        aim(bot, engaged && !walking);
        if (engaged) return;
        if (settings.look() && !walking) lookAround(bot);
        // встал после ходьбы — осматривается вокруг того направления, куда шёл
        if (walking != this.walking) {
            this.walking = walking;
            lookTicks = 0;
        }
    }

    /** Целится ли сейчас (ведёт цель, в том числе между очередями). */
    boolean engaged() {
        return engaged;
    }

    /** Жмёт ли спуск в этот тик. */
    boolean firing() {
        return firing;
    }

    /**
     * Поза прицела TaCZ: сервер ставит флаг, TaCZ раздаёт его всем, кто видит бота. Держим каждый тик, пока целится
     * (TaCZ сам снимает прицел на перезарядке), и снимаем один раз, когда перестал.
     */
    private void aim(ServerPlayer bot, boolean on) {
        if (!on && !aiming) return;
        aiming = on;
        IGunOperator.fromLivingEntity(bot).aim(on);
    }

    /** Небольшое «брожение камерой»: раз в пару секунд новый взгляд рядом с прежним, поворот плавный. */
    private void lookAround(ServerPlayer bot) {
        RandomSource random = bot.getRandom();
        if (lookTicks-- <= 0) {
            if (lookTicks < -1) lookBase = bot.getYRot();
            lookTicks = 30 + random.nextInt(50);
            lookYaw = lookBase + random.nextInt(81) - 40;
            lookPitch = random.nextInt(17) - 8;
        }
        face(bot, BotAim.turn(bot.getYRot(), lookYaw, 3), BotAim.turn(bot.getXRot(), lookPitch, 2));
    }

    private static void face(ServerPlayer bot, float yaw, float pitch) {
        bot.setYRot(yaw);
        bot.setYHeadRot(yaw);
        bot.setXRot(pitch);
    }

    /** true — сейчас целится (взгляд занят). */
    private boolean shoot(ServerPlayer bot, BotFire mode, int index) {
        if (bot.isPassenger() || MainZoneFireGuard.isFireBlocked(bot)) return false;
        int phase = (ticks + index * 7) % CYCLE;
        if (phase == 0) {
            RandomSource random = bot.getRandom();
            spreadYaw = (random.nextFloat() * 2 - 1) * SPREAD;
            spreadPitch = (random.nextFloat() * 2 - 1) * SPREAD;
        }
        float yaw;
        float pitch;
        if (mode == BotFire.AIR) {
            yaw = bot.getYRot();
            pitch = -60;
        } else {
            if (ticks % 10 == 0) target = findTarget(bot);
            ServerPlayer enemy =
                    target == null ? null : bot.server.getPlayerList().getPlayer(target);
            if (enemy == null || !enemy.isAlive()) return false;
            Vec3 to = enemy.getEyePosition().add(0, -0.4, 0).subtract(bot.getEyePosition());
            yaw = BotSteering.toward(0, 0, to.x, to.z, 0).yaw() + spreadYaw;
            pitch = BotAim.pitchTo(to.x, to.y, to.z) + spreadPitch;
        }
        if (!holdGun(bot)) return false;
        face(bot, yaw, pitch);
        if (phase < BURST) {
            firing = true;
            pull(bot, yaw, pitch);
        }
        return true;
    }

    private static void pull(ServerPlayer bot, float yaw, float pitch) {
        IGunOperator operator = IGunOperator.fromLivingEntity(bot);
        ShootResult result = operator.shoot(() -> pitch, () -> yaw);
        switch (result) {
                // UNKNOWN_FAIL — так TaCZ отвечает, пока оружие ни разу не доставали (у человека это делает клиент)
            case NOT_DRAW, UNKNOWN_FAIL -> operator.draw(bot::getMainHandItem);
            case NO_AMMO -> operator.reload();
            case NEED_BOLT -> operator.bolt();
            default -> {}
        }
    }

    /** Ствол кита в руку (из хотбара); false — стрелять нечем. */
    private static boolean holdGun(ServerPlayer bot) {
        if (IGun.getIGunOrNull(bot.getMainHandItem()) != null) return true;
        var inventory = bot.getInventory();
        for (int slot = 0; slot < 9; slot++) {
            if (IGun.getIGunOrNull(inventory.getItem(slot)) == null) continue;
            inventory.selected = slot;
            IGunOperator.fromLivingEntity(bot).draw(bot::getMainHandItem);
            return true;
        }
        return false;
    }

    /** Ближайший видимый живой враг. */
    private static UUID findTarget(ServerPlayer bot) {
        String team = Teams.of(bot);
        if (team.isEmpty()) return null;
        ServerPlayer best = null;
        double bestDistance = RANGE * RANGE;
        for (ServerPlayer p : bot.serverLevel().players()) {
            double distance = p.distanceToSqr(bot);
            if (distance >= bestDistance || !p.isAlive() || p.isSpectator() || p.isCreative()) continue;
            String other = Teams.of(p);
            if (other.isEmpty() || other.equals(team) || WarfareData.of(p).getBoolean(WarfareKeys.IS_DOWNED)) continue;
            if (!bot.hasLineOfSight(p)) continue;
            best = p;
            bestDistance = distance;
        }
        return best == null ? null : best.getUUID();
    }
}
