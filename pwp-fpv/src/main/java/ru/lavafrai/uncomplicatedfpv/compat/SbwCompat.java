package ru.lavafrai.uncomplicatedfpv.compat;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Отвязка монитора SBW от дрона: штатный {@code MonitorItem.disLink}, а если в этой версии SBW его нет — по NBT. */
public final class SbwCompat {
    private static final Logger LOG = LoggerFactory.getLogger("uncomplicatedfpv");

    @NotNull
    public static final SbwCompat INSTANCE = new SbwCompat();

    private SbwCompat() {}

    public void disLinkMonitor(@NotNull ItemStack stack, @NotNull Player player) {
        Method method = DisLink.METHOD;
        if (method != null) {
            try {
                method.invoke(null, stack, player);
                return;
            } catch (ReflectiveOperationException e) {
                LOG.warn("SBW MonitorItem.disLink упал, отвязываю монитор по NBT", e);
            }
        }
        CompoundTag tag = stack.getTag();
        if (tag != null) {
            tag.putBoolean("Linked", false);
            tag.putBoolean("Using", false);
            tag.putString("LinkedDrone", "none");
        }
    }

    /** Ищется один раз при первом обращении. */
    private static final class DisLink {
        @Nullable
        static final Method METHOD = find();

        @Nullable
        private static Method find() {
            for (String name : new String[] {
                "com.atsuishio.superbwarfare.item.misc.MonitorItem", "com.atsuishio.superbwarfare.item.Monitor"
            }) {
                try {
                    Method m = Class.forName(name).getMethod("disLink", ItemStack.class, Player.class);
                    if (Modifier.isStatic(m.getModifiers())) return m;
                } catch (ReflectiveOperationException e) {
                    LOG.debug("SBW: нет {}.disLink", name);
                }
            }
            LOG.info("SBW: MonitorItem.disLink не найден, монитор отвязывается по NBT");
            return null;
        }
    }
}
