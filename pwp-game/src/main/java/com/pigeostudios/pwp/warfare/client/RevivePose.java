package com.pigeostudios.pwp.warfare.client;

import net.minecraft.client.model.PlayerModel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Поза поднимающего раненого: на коленях, корпус наклонён, голова вниз, обе руки по очереди работают над раненым.
 * Зовётся из {@code RevivePoseMixin} после ванильной {@code setupAnim}; без неё бинт в руке давал стойку лучника.
 * Меняется только картинка — хитбокс и камера прежние. Размеры — в пикселях модели (16 px = блок, вниз — плюс).
 */
@OnlyIn(Dist.CLIENT)
public final class RevivePose {
    private RevivePose() {}

    /** Насколько опустить корпус, чтобы колени легли на землю. */
    private static final float DROP = 11F;
    /** Присевшего Minecraft уже рисует на 2 px ниже. */
    private static final float CROUCH_RENDER_DROP = 2F;

    private static final float LEAN = 0.45F;
    private static final float BODY_LENGTH = 12F;
    private static final float LEGS_BACK = 1.5F;
    private static final float ARMS_DOWN = -0.8F;
    private static final float ARMS_SWING = 0.3F;
    private static final float ARMS_IN = 0.3F;
    private static final float SWING_SPEED = 0.5F;

    public static void apply(PlayerModel<?> model, LivingEntity entity, float ageInTicks) {
        // ageInTicks == 0 — рука от первого лица (PlayerRenderer.renderHand), её позу не трогаем
        if (ageInTicks == 0F || ClientRevive.by(entity.getId()) == null) return;
        float drop = entity.isCrouching() ? DROP - CROUCH_RENDER_DROP : DROP;
        float swing = Mth.sin(ageInTicks * SWING_SPEED) * ARMS_SWING;

        model.body.xRot = LEAN;
        model.body.y = drop;
        model.head.y = drop + 0.5F;
        model.head.xRot = 0.65F;
        model.head.yRot = 0F;

        model.rightArm.y = drop + 2.2F;
        model.leftArm.y = drop + 2.2F;
        model.rightArm.xRot = ARMS_DOWN + swing;
        model.leftArm.xRot = ARMS_DOWN - swing;
        model.rightArm.yRot = -ARMS_IN;
        model.leftArm.yRot = ARMS_IN;
        model.rightArm.zRot = 0F;
        model.leftArm.zRot = 0F;

        // таз — на нижнем конце наклонённого корпуса, ноги подогнуты назад по земле
        float hipsY = drop + BODY_LENGTH * Mth.cos(LEAN);
        float hipsZ = BODY_LENGTH * Mth.sin(LEAN);
        model.rightLeg.y = hipsY;
        model.leftLeg.y = hipsY;
        model.rightLeg.z = hipsZ;
        model.leftLeg.z = hipsZ;
        model.rightLeg.xRot = LEGS_BACK;
        model.leftLeg.xRot = LEGS_BACK;
        model.rightLeg.yRot = 0.1F;
        model.leftLeg.yRot = -0.1F;
        model.rightLeg.zRot = 0F;
        model.leftLeg.zRot = 0F;

        model.hat.copyFrom(model.head);
        model.jacket.copyFrom(model.body);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightPants.copyFrom(model.rightLeg);
        model.leftPants.copyFrom(model.leftLeg);
    }
}
