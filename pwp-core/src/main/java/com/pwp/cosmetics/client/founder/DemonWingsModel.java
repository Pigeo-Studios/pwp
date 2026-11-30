package com.pwp.cosmetics.client.founder;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pwp.api.cosmetics.FounderFx;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Драконьи (кожистые) крылья основателя. Геометрия — модель драконьих крыльев мода Icarus (Cammie,
 * https://github.com/CammiesCorner/Icarus; модель cybercat5555), перенесённая на 1.20.1; текстуры перекрашены под
 * демона ({@code tools/generate_founder_fx.py}). Кости и перепонка — две текстуры на одной UV-развёртке 64×64, третий
 * проход — свечение. Поза — {@link FounderFx#target}.
 */
@OnlyIn(Dist.CLIENT)
public final class DemonWingsModel {
    private final ModelPart leftWing;
    private final ModelPart rightWing;
    private final ModelPart leftJoint;
    private final ModelPart rightJoint;

    public DemonWingsModel(ModelPart root) {
        this.leftWing = root.getChild("leftWing");
        this.rightWing = root.getChild("rightWing");
        this.leftJoint = leftWing.getChild("leftWing01").getChild("leftWing02").getChild("leftWing03");
        this.rightJoint =
                rightWing.getChild("rightWing01").getChild("rightWing02").getChild("rightWing03");
    }

    /** Поза левого крыла; правое — зеркально. */
    public void pose(FounderFx.WingPose p) {
        leftWing.x = 7F;
        leftWing.y = p.y();
        leftWing.xRot = p.xRot();
        leftWing.yRot = p.yRot();
        leftWing.zRot = p.zRot();
        rightWing.x = -7F;
        rightWing.y = p.y();
        rightWing.xRot = p.xRot();
        rightWing.yRot = -p.yRot();
        rightWing.zRot = -p.zRot();
        leftJoint.xRot = p.joint();
        rightJoint.xRot = p.joint();
    }

    public void render(PoseStack pose, VertexConsumer vc, int light, int overlay, float r, float g, float b, float a) {
        leftWing.render(pose, vc, light, overlay, r, g, b, a);
        rightWing.render(pose, vc, light, overlay, r, g, b, a);
    }

    public static LayerDefinition createLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        PartDefinition left = root.addOrReplaceChild("leftWing", CubeListBuilder.create(), PartPose.offset(0F, 5F, 0F));
        PartDefinition right =
                root.addOrReplaceChild("rightWing", CubeListBuilder.create(), PartPose.offset(0F, 5F, 0F));
        side(left, "left", false);
        side(right, "right", true);
        return LayerDefinition.create(mesh, 64, 64);
    }

    /** Одно крыло: плечо → предплечье → кисть с тремя «пальцами»-распорками, нижняя распорка; к каждой — перепонка. */
    private static void side(PartDefinition base, String n, boolean mirror) {
        float s = mirror ? -1F : 1F; // знак сдвигов по X и поворотов по Y/Z для правого крыла
        PartDefinition w1 = base.addOrReplaceChild(
                n + "Wing01",
                CubeListBuilder.create().texOffs(21, 0).mirror(mirror).addBox(-1F, -1F, -1F, 2F, 4F, 5F),
                PartPose.offsetAndRotation(-6F * s, 0F, 0F, 0F, 1.5708F * s, 0.436332F * s));
        PartDefinition w2 = w1.addOrReplaceChild(
                n + "Wing02",
                CubeListBuilder.create().texOffs(0, 47).mirror(mirror).addBox(-0.5F, 0F, -1.5F, 1F, 2F, 8F),
                PartPose.offsetAndRotation(-0.5F * s, 0F, 3.5F, 0.6109F, 0F, 0F));
        PartDefinition w3 = w2.addOrReplaceChild(
                n + "Wing03",
                CubeListBuilder.create().texOffs(39, 0).mirror(mirror).addBox(-0.5F, -1.1F, -0.5F, 1F, 2F, 8F),
                PartPose.offsetAndRotation(0F, 1F, 6.5F, -0.5672F, 0.3054F * s, 0F));
        float bx = mirror ? -0.4F : -0.6F; // кости правого крыла сдвинуты зеркально (как в исходной модели)
        PartDefinition w4 = w3.addOrReplaceChild(
                n + "Wing04",
                CubeListBuilder.create().texOffs(0, 0).mirror(mirror).addBox(bx, -0.8F, -4F, 1F, 1F, 19F),
                PartPose.offsetAndRotation(0F, 0F, 7.5F, -0.7418F, 0F, 0F));
        w4.addOrReplaceChild(
                n + "Wing04Leather",
                CubeListBuilder.create().texOffs(0, 28).mirror(mirror).addBox(0F, 0F, 0F, 0F, 5F, 14F),
                PartPose.ZERO);
        strut(w3, n + "WingStrut01", mirror, bx, 7F, -1.0036F, 22, -0.05F * s, 0F, 5F, 14F);
        strut(w3, n + "WingStrut02", mirror, bx, 6F, -1.309F, 4, -0.1F * s, -1F, 6F, 16F);
        strut(w3, n + "WingStrut03", mirror, bx, 5F, -1.6581F, 12, -0.15F * s, 0F, 6F, 15F);
        PartDefinition low = w2.addOrReplaceChild(
                n + "StrutLowest",
                CubeListBuilder.create()
                        .texOffs(12, 0)
                        .mirror(mirror)
                        .addBox(mirror ? 0.1F : -1.1F, 0F, -0.5F, 1F, 12F, 1F),
                PartPose.offsetAndRotation(0.5F * s, 1F, 2F, -0.3491F, 0F, 0F));
        low.addOrReplaceChild(
                n + "StrutLowestLeather01",
                CubeListBuilder.create().texOffs(0, 0).mirror(mirror).addBox(0F, -1F, 0F, 0F, 12F, 6F),
                PartPose.offset(-0.5F * s, 0F, 0F));
        low.addOrReplaceChild(
                n + "StrutLowestLeather02",
                CubeListBuilder.create().texOffs(28, 28).mirror(mirror).addBox(0F, -1F, -9F, 0F, 12F, 9F),
                PartPose.offsetAndRotation(-0.5F * s, 0F, 0F, 0F, -0.2618F * s, 0F));
    }

    private static void strut(
            PartDefinition parent,
            String name,
            boolean mirror,
            float bx,
            float z,
            float xRot,
            int leatherV,
            float leatherX,
            float leatherZ,
            float leatherH,
            float leatherD) {
        PartDefinition strut = parent.addOrReplaceChild(
                name,
                CubeListBuilder.create().texOffs(21, 0).mirror(mirror).addBox(bx, -0.5F, -0.5F, 1F, 1F, 16F),
                PartPose.offsetAndRotation(0F, 1F, z, xRot, 0F, 0F));
        strut.addOrReplaceChild(
                name + "Leather",
                CubeListBuilder.create()
                        .texOffs(0, leatherV)
                        .mirror(mirror)
                        .addBox(leatherX, 0F, leatherZ, 0F, leatherH, leatherD),
                PartPose.ZERO);
    }
}
