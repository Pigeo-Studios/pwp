package com.pwp.coreclient.gui.controls;

import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Разовая правка клавиш у уже установленных клиентов (раньше всё сохранялось с конфликтами на Tab): как в Squad, Tab —
 * табло ({@code key.playerlist}), быстрая карта — Caps Lock, смена ствола аддона TaCZ с Tab снимается (иначе Tab ещё и
 * меняет оружие). Флаг {@code config/pwp_keys_migrated.txt}: после неё ручную настройку игрока не трогаем.
 */
@OnlyIn(Dist.CLIENT)
public final class KeyDefaultsMigration {
    private static final Logger LOG = LoggerFactory.getLogger(KeyDefaultsMigration.class);
    /** Версия правки: новая правка — новое число (флаг хранит последнюю применённую). */
    private static final String VERSION = "1";

    private static boolean done;

    private KeyDefaultsMigration() {}

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(KeyDefaultsMigration::onTick);
    }

    private static void onTick(TickEvent.ClientTickEvent e) {
        if (done || e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.options == null) return;
        done = true;
        Path flag = mc.gameDirectory.toPath().resolve("config").resolve("pwp_keys_migrated.txt");
        try {
            if (Files.isRegularFile(flag)
                    && VERSION.equals(Files.readString(flag).trim())) return;
            boolean changed = false;
            KeyMapping list = find(mc, "key.playerlist");
            InputConstants.Key tab = InputConstants.getKey("key.keyboard.tab");
            if (list != null && list.getKey().equals(tab)) {
                changed |=
                        move(find(mc, "key.pwpwarfare.show_map"), tab, InputConstants.getKey("key.keyboard.caps.lock"));
                changed |= move(find(mc, "key.taczaddon.switch_gun.desc"), tab, InputConstants.UNKNOWN);
            }
            if (changed) {
                KeyMapping.resetMapping();
                mc.options.save();
            }
            Files.createDirectories(flag.getParent());
            Files.writeString(flag, VERSION);
        } catch (Exception ex) {
            LOG.warn("Правка клавиш по умолчанию не применилась", ex);
        }
    }

    private static boolean move(KeyMapping k, InputConstants.Key from, InputConstants.Key to) {
        if (k == null || !k.getKey().equals(from)) return false;
        k.setKey(to);
        LOG.info("Клавиша {}: {} → {} (Tab — табло, как в Squad)", k.getName(), from.getName(), to.getName());
        return true;
    }

    private static KeyMapping find(Minecraft mc, String name) {
        for (KeyMapping k : mc.options.keyMappings) {
            if (k.getName().equals(name)) return k;
        }
        return null;
    }
}
