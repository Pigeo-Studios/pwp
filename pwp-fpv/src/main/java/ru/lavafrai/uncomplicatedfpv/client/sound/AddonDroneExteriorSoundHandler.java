package ru.lavafrai.uncomplicatedfpv.client.sound;

import com.atsuishio.superbwarfare.init.ModItems;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.event.TickEvent.ClientTickEvent;
import net.minecraftforge.event.TickEvent.Phase;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;

/** Звук моторов чужих дронов снаружи (свой управляемый — изнутри, см. {@code AddonDroneEntity.ClientAudio}). */
@OnlyIn(Dist.CLIENT)
public final class AddonDroneExteriorSoundHandler {
    private static final Map<UUID, AddonDroneExteriorSoundInstance> SOUNDS = new HashMap<>();
    private static final Set<UUID> SEEN = new HashSet<>();

    private AddonDroneExteriorSoundHandler() {}

    public static void onClientTick(@NotNull ClientTickEvent event) {
        if (event.phase != Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused()) {
            for (AddonDroneExteriorSoundInstance sound : SOUNDS.values()) sound.forceStop();
            SOUNDS.clear();
            return;
        }
        long now = level.getGameTime();
        String controlledId = controlledDroneId(mc);
        SEEN.clear();
        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof AddonDroneEntity drone)) continue;
            if (drone.isRemoved()
                    || !drone.isAlive()
                    || drone.onGround()
                    || drone.getStringUUID().equals(controlledId)) {
                AddonDroneExteriorSoundInstance old = SOUNDS.remove(drone.getUUID());
                if (old != null) old.requestFadeOut();
                continue;
            }
            SEEN.add(drone.getUUID());
            AddonDroneExteriorSoundInstance sound = SOUNDS.get(drone.getUUID());
            if (sound == null) {
                sound = new AddonDroneExteriorSoundInstance(drone);
                mc.getSoundManager().play(sound);
                SOUNDS.put(drone.getUUID(), sound);
            }
            sound.update(now);
        }
        Iterator<Map.Entry<UUID, AddonDroneExteriorSoundInstance>> it =
                SOUNDS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, AddonDroneExteriorSoundInstance> e = it.next();
            AddonDroneExteriorSoundInstance sound = e.getValue();
            if (!SEEN.contains(e.getKey()) || sound.isStopped()) {
                sound.requestFadeOut();
                if (sound.isStopped()) it.remove();
            }
        }
    }

    /** UUID дрона, которым игрок управляет сейчас (его мотор слышен изнутри), или {@code null}. */
    private static String controlledDroneId(Minecraft mc) {
        if (mc.player == null) return null;
        ItemStack stack = mc.player.getMainHandItem();
        if (!stack.is(ModItems.MONITOR.get())) return null;
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.getBoolean("Linked") || !tag.getBoolean("Using")) return null;
        return tag.getString("LinkedDrone");
    }
}
