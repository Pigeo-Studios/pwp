package ru.lavafrai.uncomplicatedfpv.client.renderer;

import com.atsuishio.superbwarfare.init.ModItems;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.Objects;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider.Context;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.client.model.AddonDroneModel;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;
import ru.lavafrai.uncomplicatedfpv.entity.FpvDroneEntity;
import ru.lavafrai.uncomplicatedfpv.entity.MavicDroneWithDropEntity;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public final class AddonDroneRenderer<T extends AddonDroneEntity> extends GeoEntityRenderer<T> {
    @NotNull
    public static final AddonDroneRenderer.Companion Companion = new AddonDroneRenderer.Companion();

    public AddonDroneRenderer(@NotNull Context context) {
        super(context, new AddonDroneModel<>());
        this.shadowRadius = 0.25F;
    }

    @NotNull
    public RenderType getRenderType(
            @NotNull T animatable,
            @NotNull ResourceLocation texture,
            @Nullable MultiBufferSource bufferSource,
            float partialTick) {
        RenderType var10000 = RenderType.entityTranslucent(this.getTextureLocation((T) animatable));
        return var10000;
    }

    public void render(
            @NotNull T entity,
            float entityYaw,
            float partialTicks,
            @NotNull PoseStack poseStack,
            @NotNull MultiBufferSource buffer,
            int packedLight) {
        poseStack.pushPose();
        poseStack.mulPose(Axis.YP.rotationDegrees(-entity.getYaw(partialTicks)));
        poseStack.mulPose(Axis.XP.rotationDegrees(entity.getBodyPitch(partialTicks)));
        poseStack.mulPose(Axis.ZP.rotationDegrees(entity.getRoll(partialTicks)));
        super.render((T) entity, entityYaw, partialTicks, poseStack, buffer, packedLight);
        poseStack.popPose();
    }

    public void renderRecursively(
            @NotNull PoseStack poseStack,
            @NotNull T animatable,
            @NotNull GeoBone bone,
            @NotNull RenderType renderType,
            @NotNull MultiBufferSource bufferSource,
            @NotNull VertexConsumer buffer,
            boolean isReRender,
            float partialTick,
            int packedLight,
            int packedOverlay,
            float red,
            float green,
            float blue,
            float alpha) {
        String name;
        label82:
        {
            name = bone.getName();
            if (animatable instanceof FpvDroneEntity) {
                if (name.startsWith("snarad_")) {
                    boolean var10000;
                    label77:
                    {
                        String ammoType = this.getCurrentAmmoType((T) animatable);
                        switch (name.hashCode()) {
                            case -2053476358:
                                if (name.equals("snarad_rpg-7vm")) {
                                    var10000 = Objects.equals(ammoType, "superbwarfare:rpg_rocket_standard");
                                    break label77;
                                }
                                break;
                            case -902649883:
                                if (name.equals("snarad_mortar")) {
                                    var10000 = Objects.equals(ammoType, "superbwarfare:mortar_shell");
                                    break label77;
                                }
                                break;
                            case 766740182:
                                if (name.equals("snarad_rpg-7tbg")) {
                                    var10000 = Objects.equals(ammoType, "superbwarfare:rpg_rocket_tbg");
                                    break label77;
                                }
                        }

                        var10000 = false;
                    }

                    boolean shouldShow = var10000;
                    bone.setHidden(!this.hasAmmo((T) animatable) || !shouldShow);
                    break label82;
                }
            }

            if (Objects.equals(name, "snarad")) {
                bone.setHidden(!this.hasAmmo((T) animatable));
            }
        }

        if (Objects.equals(name, "granade1") || Objects.equals(name, "granade2")) {
            boolean var10001;
            if (animatable instanceof MavicDroneWithDropEntity && this.isGrenadeAttached((T) animatable)) {
                int ammo = this.getAmmoCount((T) animatable);
                var10001 = Objects.equals(name, "granade1") ? ammo < 1 : ammo < 2;
            } else {
                var10001 = true;
            }

            bone.setHidden(var10001);
        }

        if (!animatable.onGround()) {
            AddonDroneRenderer.Companion var20 = Companion;
            if (var20.isRotorBone(name)) {
                bone.setRotY((float) (System.currentTimeMillis() % 36000000L) / 12.0F);
            }
        }

        if (Objects.equals(name, "camera")) {
            bone.setRotX((float)
                    Math.toRadians(-Mth.clamp(this.getControllerPitch((T) animatable, partialTick), -90.0F, 90.0F)));
        }

        super.renderRecursively(
                poseStack,
                (T) animatable,
                bone,
                renderType,
                bufferSource,
                buffer,
                isReRender,
                partialTick,
                packedLight,
                packedOverlay,
                red,
                green,
                blue,
                alpha);
    }

    private final int getAmmoCount(T entity) {
        int var2;
        try {
            int var8;
            label17:
            {
                EntityDataAccessor<Integer> var10000 = AddonDroneEntity.Companion.getAmmoAccessor();
                if (var10000 != null) {
                    var it = var10000;
                    Integer var7 = entity.getEntityData().get(it);
                    if (var7 != null) {
                        var8 = var7;
                        break label17;
                    }
                }

                var8 = 0;
            }

            var2 = var8;
        } catch (Exception var6) {
            var2 = 0;
        }

        return var2;
    }

    private final boolean isGrenadeAttached(T entity) {
        boolean display;
        try {
            EntityDataAccessor<String> var10000 = AddonDroneEntity.Companion.getDisplayEntityAccessor();
            String var9;
            if (var10000 != null) {
                var it = var10000;
                var9 = entity.getEntityData().get(it);
            } else {
                var9 = null;
            }

            String displayx = var9;
            CharSequence var3 = displayx;
            boolean var10;
            if (var3 == null
                    || var3.length() == 0
                    || !displayx.contains("rgo_grenade") && !Objects.equals(displayx, "superbwarfare:rgo_grenade")) {
                ItemStack currentItem = this.getCurrentItem((T) entity);
                ResourceLocation var11 = ForgeRegistries.ITEMS.getKey(currentItem.getItem());
                var10 = Objects.equals(var11 != null ? var11.toString() : null, "superbwarfare:rgo_grenade");
            } else {
                var10 = true;
            }

            display = var10;
        } catch (Exception var6) {
            display = false;
        }

        return display;
    }

    private final String getCurrentAmmoType(T entity) {
        try {
            ItemStack var3 = this.getCurrentItem((T) entity);
            ItemStack display = !var3.isEmpty() ? var3 : null;
            if (display != null) {
                ResourceLocation var13 = ForgeRegistries.ITEMS.getKey(display.getItem());
                String var14 = var13 != null ? var13.toString() : null;
                if (var14 == null) {
                    var14 = "";
                }

                return var14;
            }

            EntityDataAccessor<String> var10000 = AddonDroneEntity.Companion.getDisplayEntityAccessor();
            String var12;
            if (var10000 != null) {
                var it = var10000;
                var12 = entity.getEntityData().get(it);
            } else {
                var12 = null;
            }

            String displayx = var12;
            CharSequence var9 = displayx;
            if (var9 != null && var9.length() != 0 && displayx.startsWith("superbwarfare:")) {
                return displayx;
            }
        } catch (Exception var7) {
        }

        return "";
    }

    private final boolean hasAmmo(T entity) {
        boolean displayEntity;
        try {
            EntityDataAccessor<String> var10000 = AddonDroneEntity.Companion.getDisplayEntityAccessor();
            String var8;
            if (var10000 != null) {
                var it = var10000;
                var8 = entity.getEntityData().get(it);
            } else {
                var8 = null;
            }

            String displayEntityx = var8;
            CharSequence var3 = displayEntityx;
            displayEntity = var3 != null && var3.length() != 0
                    || !this.getCurrentItem((T) entity).isEmpty();
        } catch (Exception var6) {
            displayEntity = false;
        }

        return displayEntity;
    }

    private final ItemStack getCurrentItem(T entity) {
        ItemStack var10000 = AddonDroneEntity.Companion.getCurrentItem(entity);
        if (var10000 == null) {
            var10000 = ItemStack.EMPTY;
        }

        return var10000;
    }

    private final float getControllerPitch(T animatable, float partialTick) {
        LocalPlayer var10000 = Minecraft.getInstance().player;
        if (var10000 == null) {
            return 0.0F;
        } else {
            LocalPlayer player = var10000;
            ItemStack var10001 = player.getMainHandItem();
            if (this.isLinkedMonitor(var10001, (T) animatable)) {
                return Mth.lerp(partialTick, player.xRotO, player.getXRot());
            } else {
                int slot = 0;

                for (int var5 = player.getInventory().getContainerSize(); slot < var5; slot++) {
                    var10001 = player.getInventory().getItem(slot);
                    if (this.isLinkedMonitor(var10001, (T) animatable)) {
                        return Mth.lerp(partialTick, player.xRotO, player.getXRot());
                    }
                }

                return 0.0F;
            }
        }
    }

    private final boolean isLinkedMonitor(ItemStack stack, T animatable) {
        if (!Objects.equals(stack.getItem(), ModItems.MONITOR.get())) {
            return false;
        } else {
            CompoundTag var10000 = stack.getTag();
            if (var10000 == null) {
                return false;
            } else {
                CompoundTag tag = var10000;
                return tag.getBoolean("Using")
                        && tag.getBoolean("Linked")
                        && Objects.equals(tag.getString("LinkedDrone"), animatable.getStringUUID());
            }
        }
    }

    public static final class Companion {
        private Companion() {}

        private final boolean isRotorBone(String name) {
            String[] var2 = new String[] {
                "wingFL",
                "wingFR",
                "wingBL",
                "wingBR",
                "rotor_fl",
                "rotor_fr",
                "rotor_bl",
                "rotor_br",
                "rotor_left",
                "rotor_right"
            };
            return Set.of(var2).contains(name);
        }
    }
}
