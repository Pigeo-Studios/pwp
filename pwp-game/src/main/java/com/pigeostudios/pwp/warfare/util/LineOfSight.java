package com.pigeostudios.pwp.warfare.util;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Линия видимости между двумя сущностями: сквозь стены не лечат и не поднимают. Блоки — по коллизии (трава и
 * цветы не мешают), жидкости не мешают. Сначала «глаза → глаза»; у лежащего глаза у самой земли, поэтому вторая
 * попытка — в середину его хитбокса.
 */
public final class LineOfSight {
    private LineOfSight() {}

    public static boolean clear(Entity from, Entity to) {
        if (from == null || to == null || from.level() != to.level()) return false;
        Vec3 eye = from.getEyePosition();
        return open(from, eye, to.getEyePosition())
                || open(from, eye, to.getBoundingBox().getCenter());
    }

    private static boolean open(Entity from, Vec3 a, Vec3 b) {
        return from.level()
                        .clip(new ClipContext(a, b, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, from))
                        .getType()
                == HitResult.Type.MISS;
    }
}
