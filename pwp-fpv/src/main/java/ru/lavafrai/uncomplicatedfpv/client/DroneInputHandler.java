package ru.lavafrai.uncomplicatedfpv.client;

import com.atsuishio.superbwarfare.entity.vehicle.DroneEntity;
import com.atsuishio.superbwarfare.event.ClientEventHandler;
import com.atsuishio.superbwarfare.init.ModItems;
import com.atsuishio.superbwarfare.init.ModKeyMappings;
import com.atsuishio.superbwarfare.tools.EntityFindUtil;
import com.mojang.blaze3d.platform.InputConstants.Key;
import com.mojang.blaze3d.platform.InputConstants.Type;
import java.util.Objects;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.client.event.InputEvent.MouseButton.Pre;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.client.overlay.MavicTelemetryHudRenderer;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;
import ru.lavafrai.uncomplicatedfpv.entity.MavicDroneWithDropEntity;
import ru.lavafrai.uncomplicatedfpv.network.ModNetworking;

public final class DroneInputHandler {
    @NotNull
    public static final DroneInputHandler INSTANCE = new DroneInputHandler();

    private static final int RIGHT_MOUSE_BUTTON = 1;
    private static final ResourceLocation TRIGGER_CLICK_SOUND = new ResourceLocation("superbwarfare", "trigger_click");

    private DroneInputHandler() {}

    public final void onMouseButtonPressed(@NotNull Pre event) {
        if (event.getAction() == 1 && (this.isFireMouseButton(event.getButton()) || event.getButton() == 1)) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                LocalPlayer player = mc.player;
                if (mc.level != null && mc.gameMode != null) {
                    ItemStack stack = player.getMainHandItem();
                    if (stack.is(ModItems.MONITOR.get())) {
                        CompoundTag var10000 = stack.getTag();
                        if (var10000 != null ? var10000.getBoolean("Linked") : false) {
                            var10000 = stack.getTag();
                            if (var10000 == null) {
                                return;
                            }

                            CompoundTag tag = var10000;
                            if (!tag.getBoolean("Using")) {
                                return;
                            }

                            String droneId = tag.getString("LinkedDrone");
                            if (droneId.length() != 0 && !Objects.equals(droneId, "none")) {
                                Level var10 = player.level();
                                DroneEntity var8 = EntityFindUtil.findDrone(var10, droneId);
                                AddonDroneEntity var11 =
                                        var8 instanceof AddonDroneEntity ? (AddonDroneEntity) var8 : null;
                                if ((var8 instanceof AddonDroneEntity ? (AddonDroneEntity) var8 : null) == null) {
                                    return;
                                }

                                AddonDroneEntity drone = var11;
                                if (this.isFireMouseButton(event.getButton())
                                        && drone instanceof MavicDroneWithDropEntity) {
                                    MavicTelemetryHudRenderer.INSTANCE.showDropHint();
                                    if (!((MavicDroneWithDropEntity) drone).hasDropAmmo()) {
                                        this.playEmptyDropSound(mc);
                                        return;
                                    }

                                    return;
                                }

                                if (player.getVehicle() != drone) {
                                    return;
                                }

                                tag.putBoolean("Using", false);
                                CameraType var10001 = ClientEventHandler.lastCameraType;
                                if (ClientEventHandler.lastCameraType == null) {
                                    var10001 = CameraType.FIRST_PERSON;
                                }

                                mc.options.setCameraType(var10001);
                                ModNetworking.requestExitDroneControl();
                                event.setCanceled(true);
                                return;
                            }

                            return;
                        }
                    }
                }
            }
        }
    }

    private final void playEmptyDropSound(Minecraft mc) {
        if (mc.player != null) {
            LocalPlayer player = mc.player;
            if (mc.level != null) {
                ClientLevel level = mc.level;
                SoundEvent var10000 = ForgeRegistries.SOUND_EVENTS.getValue(TRIGGER_CLICK_SOUND);
                if (var10000 != null) {
                    SoundEvent sound = var10000;
                    level.playLocalSound(
                            player.getX(), player.getY(), player.getZ(), sound, SoundSource.PLAYERS, 1.0F, 1.0F, false);
                }
            }
        }
    }

    private final boolean isFireMouseButton(int button) {
        Key var10000 = ModKeyMappings.FIRE.getKey();
        Key fireKey = var10000;
        return fireKey.getType() == Type.MOUSE && fireKey.getValue() == button;
    }
}
