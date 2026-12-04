package com.pigeostudios.pwp.warfare.client.gui.deploy;

import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;

public class PortraitRenderer {
    private static final org.slf4j.Logger PWP_LOG = org.slf4j.LoggerFactory.getLogger(PortraitRenderer.class);

    private final ItemStack[] saved = new ItemStack[6];
    private boolean inSwap;

    /**
     * Портрет бойца с выбранным оружием и бронёй кита в области {@code area}: углублённая
     * подложка с мягким градиентом «пола»; модель вращается перетаскиванием ({@link #drag}).
     */
    public void render(
            GuiGraphics gui, Rect area, int mx, int my, ItemStack weapon, List<ItemStack> armorPieces, float o) {
        int x = area.x(), y = area.y(), w = area.w(), panelH = area.h();
        // как у Squad: боец в полный рост без подложки и рамки (SQUAD_KIT_MENU.md §2.6)
        var p = Minecraft.getInstance().player;
        if (p == null) {
            // галерея/превью без мира: та же модель игрока (скин по умолчанию) с бронёй и стволом роли
            renderStandalone(gui, area, weapon, armorPieces);
            return;
        }
        {
            boolean dead = p.isDeadOrDying();
            int savedDeathTime = p.deathTime;
            if (dead) p.deathTime = 0;
            try {
                swap(p, weapon, armorPieces);
            } catch (Exception e) {
                com.pwp.api.util.LogOnce.warn(
                        PWP_LOG, "PortraitRenderer.swap", "PortraitRenderer: подмена экипировки", e);
                restore(p);
            }

            int sc = scaleFor(area);
            int entityX = x + w / 2;
            int entityY = y + panelH - FOOT_PAD;

            gui.enableScissor(x, y, x + w, y + panelH);
            gui.pose().pushPose();
            try {
                renderRotated(gui, entityX, entityY, sc, p);
            } catch (RuntimeException e) {
                com.pwp.api.util.LogOnce.warn(
                        PWP_LOG, "PortraitRenderer:render", "PortraitRenderer.render: исключение", e);
            }
            gui.pose().popPose();
            gui.disableScissor();

            restore(p);
            if (dead) p.deathTime = savedDeathTime;
        }
    }

    /** Поле под ногами бойца, px. */
    private static final int FOOT_PAD = 4;

    /** Пикселей на блок: боец (≈1,9 блока с запасом) — во всю высоту колонки и не шире её. */
    private static int scaleFor(Rect area) {
        return Math.max(WTheme.PORTRAIT_SCALE_MIN, (int) Math.min((area.h() - FOOT_PAD) / 1.95, area.w() / 1.1));
    }

    /** Модель вращается всегда (и в превью) — подсказку «тяните» экран может показывать. */
    public boolean canRotate() {
        return true;
    }

    private net.minecraft.client.model.PlayerModel<net.minecraft.world.entity.LivingEntity> body;
    private net.minecraft.client.model.HumanoidModel<net.minecraft.world.entity.LivingEntity> innerArmor, outerArmor;

    /**
     * Боец без мира (галерея UI, превью кита): модель игрока из слоя {@code ModelLayers.PLAYER} со скином по
     * умолчанию, броня роли — ванильными слоями брони, ствол — в правой руке, как {@code ItemInHandLayer}. Поворот —
     * тот же {@link #yaw}. Ничего не шлёт и сущностей не создаёт.
     */
    private void renderStandalone(GuiGraphics gui, Rect area, ItemStack weapon, List<ItemStack> armor) {
        var mc = Minecraft.getInstance();
        try {
            if (body == null) {
                var models = mc.getEntityModels();
                body = new net.minecraft.client.model.PlayerModel<>(
                        models.bakeLayer(net.minecraft.client.model.geom.ModelLayers.PLAYER), false);
                innerArmor = new net.minecraft.client.model.HumanoidModel<>(
                        models.bakeLayer(net.minecraft.client.model.geom.ModelLayers.PLAYER_INNER_ARMOR));
                outerArmor = new net.minecraft.client.model.HumanoidModel<>(
                        models.bakeLayer(net.minecraft.client.model.geom.ModelLayers.PLAYER_OUTER_ARMOR));
            }
            int sc = scaleFor(area);
            var ps = gui.pose();
            gui.enableScissor(area.x(), area.y(), area.right(), area.bottom());
            ps.pushPose();
            // как InventoryScreen.renderEntityInInventory: ноги в (x, y), ось Y вверх, затем поворот тела
            ps.translate(area.centerX(), area.bottom() - FOOT_PAD, 150);
            ps.scale(sc, sc, -sc);
            ps.mulPose(new Quaternionf().rotateZ((float) Math.PI));
            ps.mulPose(new Quaternionf().rotateX((float) Math.toRadians(-8.0)));
            ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-yaw));
            // как LivingEntityRenderer: модель в своих координатах (y вниз, начало — 1,5 блока над ногами)
            ps.scale(-1F, -1F, 1F);
            ps.translate(0F, -1.501F, 0F);
            com.mojang.blaze3d.platform.Lighting.setupForEntityInInventory();
            var buf = gui.bufferSource();
            int light = 0xF000F0;
            int overlay = net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
            // стойка: правая рука чуть вперёд (держит ствол), остальное — прямо
            pose(body);
            body.hat.copyFrom(body.head);
            body.jacket.copyFrom(body.body);
            body.rightSleeve.copyFrom(body.rightArm);
            body.leftSleeve.copyFrom(body.leftArm);
            body.rightPants.copyFrom(body.rightLeg);
            body.leftPants.copyFrom(body.leftLeg);
            body.setAllVisible(true);
            var skin = net.minecraft.client.resources.DefaultPlayerSkin.getDefaultSkin();
            body.renderToBuffer(ps, buf.getBuffer(body.renderType(skin)), light, overlay, 1F, 1F, 1F, 1F);
            if (armor != null) {
                for (ItemStack a : armor) {
                    if (a.isEmpty() || !(a.getItem() instanceof net.minecraft.world.item.ArmorItem ai)) continue;
                    renderArmor(ps, buf, ai, light, overlay);
                }
            }
            if (weapon != null && !weapon.isEmpty()) {
                ps.pushPose();
                body.translateToHand(net.minecraft.world.entity.HumanoidArm.RIGHT, ps);
                ps.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-90F));
                ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180F));
                ps.translate(1F / 16F, 0.125F, -0.625F);
                try {
                    mc.getItemRenderer()
                            .renderStatic(
                                    weapon,
                                    net.minecraft.world.item.ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
                                    light,
                                    overlay,
                                    ps,
                                    buf,
                                    null,
                                    0);
                } catch (RuntimeException e) {
                    com.pwp.api.util.LogOnce.warn(
                            PWP_LOG, "PortraitRenderer.weapon", "PortraitRenderer: ствол без мира не нарисован", e);
                }
                ps.popPose();
            }
            gui.flush();
            com.mojang.blaze3d.platform.Lighting.setupFor3DItems();
            ps.popPose();
            gui.disableScissor();
        } catch (RuntimeException e) {
            com.pwp.api.util.LogOnce.warn(
                    PWP_LOG, "PortraitRenderer.standalone", "PortraitRenderer: модель без мира", e);
        }
    }

    private static void pose(net.minecraft.client.model.HumanoidModel<?> m) {
        for (var part : new net.minecraft.client.model.geom.ModelPart[] {
            m.head, m.hat, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg
        }) part.resetPose();
        m.rightArm.xRot = -0.35F;
        m.leftArm.xRot = 0.05F;
        m.leftArm.zRot = -0.05F;
    }

    /** Броня ванильным слоем: голова/грудь/ботинки — внешний, штаны — внутренний (как HumanoidArmorLayer). */
    private void renderArmor(
            com.mojang.blaze3d.vertex.PoseStack ps,
            net.minecraft.client.renderer.MultiBufferSource buf,
            net.minecraft.world.item.ArmorItem ai,
            int light,
            int overlay) {
        EquipmentSlot slot = ai.getEquipmentSlot();
        boolean legs = slot == EquipmentSlot.LEGS;
        var m = legs ? innerArmor : outerArmor;
        pose(m);
        m.setAllVisible(false);
        switch (slot) {
            case HEAD -> {
                m.head.visible = true;
                m.hat.visible = true;
            }
            case CHEST -> {
                m.body.visible = true;
                m.rightArm.visible = true;
                m.leftArm.visible = true;
            }
            case LEGS -> {
                m.body.visible = true;
                m.rightLeg.visible = true;
                m.leftLeg.visible = true;
            }
            case FEET -> {
                m.rightLeg.visible = true;
                m.leftLeg.visible = true;
            }
            default -> {
                return;
            }
        }
        String name = ai.getMaterial().getName();
        String ns = "minecraft", path = name;
        int c = name.indexOf(':');
        if (c >= 0) {
            ns = name.substring(0, c);
            path = name.substring(c + 1);
        }
        var tex = net.minecraft.resources.ResourceLocation.tryBuild(
                ns, "textures/models/armor/" + path + "_layer_" + (legs ? 2 : 1) + ".png");
        if (tex == null
                || Minecraft.getInstance().getResourceManager().getResource(tex).isEmpty()) return;
        m.renderToBuffer(
                ps,
                buf.getBuffer(net.minecraft.client.renderer.RenderType.armorCutoutNoCull(tex)),
                light,
                overlay,
                1F,
                1F,
                1F,
                1F);
    }

    /** Поворот куклы (градусы вокруг вертикали), меняется перетаскиванием мышью. */
    private float yaw = WTheme.PORTRAIT_DEFAULT_YAW;

    private boolean dragging;

    /** ЛКМ по кукле — начать вращение. */
    public boolean startDrag(Rect area, double mx, double my) {
        dragging = area.contains(mx, my);
        return dragging;
    }

    public boolean drag(double dx) {
        if (!dragging) return false;
        yaw = (yaw + (float) dx * WTheme.PORTRAIT_DRAG_DEG_PER_PX) % 360F;
        return true;
    }

    public void stopDrag() {
        dragging = false;
    }

    /**
     * Модель целиком повёрнута на {@link #yaw} (как в Squad: вращение мышью, а не «смотрит на
     * курсор»). Повороты сущности подменяются только на время отрисовки.
     */
    private void renderRotated(GuiGraphics gui, int x, int y, int scale, LivingEntity e) {
        float bodyRot = e.yBodyRot, yRot = e.getYRot(), xRot = e.getXRot();
        float headO = e.yHeadRotO, head = e.yHeadRot, bodyO = e.yBodyRotO;
        Quaternionf pose = new Quaternionf().rotateZ((float) Math.PI);
        Quaternionf cam = new Quaternionf().rotateX((float) Math.toRadians(-8.0));
        pose.mul(cam);
        float r = 180F + yaw;
        e.yBodyRot = r;
        e.yBodyRotO = r;
        e.setYRot(r);
        e.setXRot(0F);
        e.yHeadRot = r;
        e.yHeadRotO = r;
        try {
            InventoryScreen.renderEntityInInventory(gui, x, y, scale, pose, cam, e);
        } finally {
            e.yBodyRot = bodyRot;
            e.yBodyRotO = bodyO;
            e.setYRot(yRot);
            e.setXRot(xRot);
            e.yHeadRotO = headO;
            e.yHeadRot = head;
        }
    }

    private void swap(net.minecraft.world.entity.player.Player p, ItemStack weapon, List<ItemStack> armor) {
        if (inSwap) {
            restore(p);
            return;
        }
        inSwap = true;
        saved[0] = p.getItemBySlot(EquipmentSlot.MAINHAND);
        saved[1] = p.getItemBySlot(EquipmentSlot.OFFHAND);
        saved[2] = p.getItemBySlot(EquipmentSlot.HEAD);
        saved[3] = p.getItemBySlot(EquipmentSlot.CHEST);
        saved[4] = p.getItemBySlot(EquipmentSlot.LEGS);
        saved[5] = p.getItemBySlot(EquipmentSlot.FEET);

        p.setItemSlot(EquipmentSlot.MAINHAND, weapon.isEmpty() ? saved[0] : weapon.copy());
        p.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);

        if (armor != null) {
            for (ItemStack a : armor) {
                if (a.isEmpty()) continue;
                var item = a.getItem();
                if (item instanceof net.minecraft.world.item.ArmorItem ai) {
                    p.setItemSlot(ai.getEquipmentSlot(), a.copy());
                }
            }
        }
    }

    private void restore(net.minecraft.world.entity.player.Player p) {
        if (!inSwap) return;
        inSwap = false;
        p.setItemSlot(EquipmentSlot.MAINHAND, saved[0]);
        p.setItemSlot(EquipmentSlot.OFFHAND, saved[1]);
        p.setItemSlot(EquipmentSlot.HEAD, saved[2]);
        p.setItemSlot(EquipmentSlot.CHEST, saved[3]);
        p.setItemSlot(EquipmentSlot.LEGS, saved[4]);
        p.setItemSlot(EquipmentSlot.FEET, saved[5]);
    }
}
