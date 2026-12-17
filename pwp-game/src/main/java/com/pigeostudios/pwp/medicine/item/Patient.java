package com.pigeostudios.pwp.medicine.item;

import com.pigeostudios.pwp.warfare.match.CombatRules;
import com.pigeostudios.pwp.warfare.util.LineOfSight;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Цель бинта и аптечки. Выбирается один раз в начале использования и хранится в теге предмета до конца: взгляд по
 * ходу лечения цель не меняет (как {@code ReviveTarget} у подъёма бинтом). Враг — не цель: в Squad бинт и аптечка
 * на врага не действуют, лечим себя.
 */
final class Patient {
    /** UUID того, кого лечим (свой — значит себя). */
    static final String TAG = "HealTarget";

    private static final double REACH = 3.0;

    private Patient() {}

    /** Игрок под взглядом в пределах 3 блоков, не за стеной; null — никого. */
    static Player look(Player player) {
        Vec3 eyePos = player.getEyePosition();
        Vec3 reachVec = eyePos.add(player.getLookAngle().scale(REACH));
        AABB aabb = player.getBoundingBox().inflate(REACH);
        // последний параметр — КВАДРАТ расстояния
        HitResult hit = ProjectileUtil.getEntityHitResult(
                player,
                eyePos,
                reachVec,
                aabb,
                e -> e instanceof Player && !e.isSpectator() && e.isAlive(),
                REACH * REACH);
        if (hit instanceof EntityHitResult ehr
                && ehr.getEntity() instanceof Player target
                && LineOfSight.clear(player, target)) {
            return target;
        }
        return null;
    }

    static boolean allied(Player a, Player b) {
        return a.getTeam() != null && b.getTeam() != null && a.getTeam().isAlliedTo(b.getTeam());
    }

    static void remember(ItemStack stack, Player patient) {
        stack.getOrCreateTag().putUUID(TAG, patient.getUUID());
    }

    static void forget(ItemStack stack) {
        stack.removeTagKey(TAG);
    }

    /**
     * Кого лечим сейчас (сервер). Метки нет — себя (как раньше). null — цель пропала: вышла, умерла, ушла дальше
     * {@link CombatRules#HEAL_MAX_DISTANCE}, в другом мире или уже не своя — лечение отменить без траты. Нок цели
     * проверяет вызывающий: бинт тогда отменяет, аптечка ждёт подъёма.
     */
    static Player recall(ServerPlayer player, ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.hasUUID(TAG)) return player;
        UUID id = tag.getUUID(TAG);
        if (id.equals(player.getUUID())) return player;
        ServerPlayer t = player.server.getPlayerList().getPlayer(id);
        boolean ok = t != null
                && t.isAlive()
                && !t.isSpectator()
                && t.level() == player.level()
                && allied(player, t)
                && CombatRules.healInRange(player.distanceToSqr(t));
        return ok ? t : null;
    }
}
