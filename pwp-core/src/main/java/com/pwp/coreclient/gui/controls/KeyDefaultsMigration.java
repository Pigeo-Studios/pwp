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
 * меняет оружие). Версия 2 — свободный обзор на левом Alt: пошаговый наклон Leaning or Not ({@code left_alt}, A/D уходят
 * в наклон — движение «замирает», камера копит крен) снимается, высадка SBW с Alt уходит на F (как «выйти из техники»
 * в Squad), шпаргалка PWP — с H (запуск мотора FCP) на F4. Версия 3 — барражирование SBW с J (меню техники) на L,
 * ванильные «Достижения» с L сняты. Версия 4 — переключение шейдеров Iris снято с K (меню отряда), с M (карта) — выключение микрофона
 * (на «,») и тактическая карта SBW. Флаг {@code config/pwp_keys_migrated.txt}: после неё ручную настройку игрока не трогаем.
 */
@OnlyIn(Dist.CLIENT)
public final class KeyDefaultsMigration {
    private static final Logger LOG = LoggerFactory.getLogger(KeyDefaultsMigration.class);
    /** Версия правки: новая правка — новое число (флаг хранит последнюю применённую). */
    private static final String VERSION = "4";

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
            String applied = Files.isRegularFile(flag) ? Files.readString(flag).trim() : "";
            if (VERSION.equals(applied)) return;
            boolean changed = false;
            KeyMapping list = find(mc, "key.playerlist");
            InputConstants.Key tab = InputConstants.getKey("key.keyboard.tab");
            if (!"1".equals(applied) && list != null && list.getKey().equals(tab)) {
                changed |=
                        move(find(mc, "key.pwpwarfare.show_map"), tab, InputConstants.getKey("key.keyboard.caps.lock"));
                changed |= move(find(mc, "key.taczaddon.switch_gun.desc"), tab, InputConstants.UNKNOWN);
            }
            KeyMapping freeLook = find(mc, "key.pwpwarfare.free_look");
            if (freeLook != null && !freeLook.isUnbound()) {
                InputConstants.Key alt = freeLook.getKey();
                changed |= move(find(mc, "key.leaningornot.left_alt"), alt, InputConstants.UNKNOWN);
                changed |= move(find(mc, "key.superbwarfare.dismount"), alt, InputConstants.getKey("key.keyboard.f"));
            }
            // шпаргалка PWP уходит с H (там запуск мотора FCP, осмотр TaCZ) на F4
            changed |= move(
                    find(mc, "key.pwpwarfare.help"),
                    InputConstants.getKey("key.keyboard.h"),
                    InputConstants.getKey("key.keyboard.f4"));
            // версия 3: в самолёте J перехватывали «Настройки барражирования» SBW — меню техники PWP не открывалось
            KeyMapping vehicleMenu = find(mc, "key.pwpwarfare.vehicle_menu");
            if (vehicleMenu != null && !vehicleMenu.isUnbound()) {
                InputConstants.Key l = InputConstants.getKey("key.keyboard.l");
                changed |= move(find(mc, "key.advancements"), l, InputConstants.UNKNOWN);
                changed |= move(find(mc, "key.superbwarfare.loiter_config"), vehicleMenu.getKey(), l);
            }
            // версия 4: K (меню отряда и роли) перехватывало переключение шейдеров Iris
            KeyMapping squadMenu = find(mc, "key.pwpwarfare.open_squad_menu");
            if (squadMenu != null && !squadMenu.isUnbound()) {
                changed |= move(find(mc, "iris.keybind.toggleShaders"), squadMenu.getKey(), InputConstants.UNKNOWN);
            }
            // и M (карта PWP) открывала ещё и голосовой чат / тактическую карту SBW
            KeyMapping map = find(mc, "key.pwpwarfare.open_map");
            if (map != null && !map.isUnbound()) {
                changed |= move(
                        find(mc, "key.mute_microphone"), map.getKey(), InputConstants.getKey("key.keyboard.comma"));
                changed |=
                        move(find(mc, "key.superbwarfare.toggle_tactical_map"), map.getKey(), InputConstants.UNKNOWN);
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
        LOG.info("Клавиша {}: {} → {} (раскладка как в Squad)", k.getName(), from.getName(), to.getName());
        return true;
    }

    private static KeyMapping find(Minecraft mc, String name) {
        for (KeyMapping k : mc.options.keyMappings) {
            if (k.getName().equals(name)) return k;
        }
        return null;
    }
}
