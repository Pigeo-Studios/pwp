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
 * (на «,») и тактическая карта SBW. Версия 5 — один набор наклона (Tactical Movement на Q/E, наклон Leaning or Not
 * снят), клавиши голоса и раций PWP (V, B, G) ничем больше не заняты (ближний бой TaCZ/SBW, смена прицела, группа SVC,
 * Curios, режим огня PointBlank сняты; режим огня TaCZ — на X, как в Squad), с R снята перезагрузка шейдеров Iris и
 * уклонение ParCool, с N — выключение голосового чата целиком, с H/C/X — лишние привязки других модов. Флаг {@code config/pwp_keys_migrated.txt}: после неё ручную настройку игрока не трогаем.
 */
@OnlyIn(Dist.CLIENT)
public final class KeyDefaultsMigration {
    private static final Logger LOG = LoggerFactory.getLogger(KeyDefaultsMigration.class);
    /** Версия правки: новая правка — новое число (флаг хранит последнюю применённую). */
    private static final String VERSION = "8";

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
        if (fixConflicts(mc)) {
            KeyMapping.resetMapping();
            mc.options.save();
        }
        Path flag = mc.gameDirectory.toPath().resolve("config").resolve("pwp_keys_migrated.txt");
        try {
            String applied = Files.isRegularFile(flag) ? Files.readString(flag).trim() : "";
            if (VERSION.equals(applied)) return;
            // только шаги новее применённой версии: иначе каждое повышение версии заново переносило бы клавиши,
            // которые игрок после прошлых шагов сам вернул (шпаргалку на H и т.п.)
            int from = appliedVersion(applied);
            boolean changed = false;
            if (from < 4) changed |= versions1to4(mc, applied);
            if (from < 5) changed |= version5(mc);
            if (from < 6) changed |= version6(mc);
            if (from < 7) changed |= version7(mc);
            if (from < 8) changed |= version8(mc);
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

    /** Номер применённой версии из флага; пусто или мусор — 0 (все шаги). */
    static int appliedVersion(String applied) {
        try {
            return applied.isEmpty() ? 0 : Integer.parseInt(applied);
        } catch (NumberFormatException e) {
            LOG.warn("Флаг правки клавиш не число: «{}» — применяю все шаги", applied);
            return 0;
        }
    }

    /** Версии 1–4: Tab, левый Alt, шпаргалка, J в самолёте, K и Iris, M и голосовой чат. */
    private static boolean versions1to4(Minecraft mc, String applied) {
        boolean changed = false;
        KeyMapping list = find(mc, "key.playerlist");
        InputConstants.Key tab = InputConstants.getKey("key.keyboard.tab");
        if (!"1".equals(applied) && list != null && list.getKey().equals(tab)) {
            // карта с Tab на Caps Lock больше не переносится: с версии 6 Tab — быстрая карта, табло — тильда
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
            changed |= move(find(mc, "key.mute_microphone"), map.getKey(), InputConstants.getKey("key.keyboard.comma"));
            changed |= move(find(mc, "key.superbwarfare.toggle_tactical_map"), map.getKey(), InputConstants.UNKNOWN);
        }
        return changed;
    }

    /**
     * Версия 6 (решение владельца 02.12): табло (список игроков) — на тильде, боковая тактическая карта — на Tab.
     * Клавиша списка игроков уходит с Tab, только если стояла на нём; быстрая карта переезжает с Caps Lock (прежняя
     * привязка по умолчанию) на Tab. Свои переназначения игрока не трогаем.
     */
    private static boolean version6(Minecraft mc) {
        boolean changed = false;
        InputConstants.Key tab = InputConstants.getKey("key.keyboard.tab");
        InputConstants.Key grave = InputConstants.getKey("key.keyboard.grave.accent");
        InputConstants.Key caps = InputConstants.getKey("key.keyboard.caps.lock");
        changed |= move(find(mc, "key.playerlist"), tab, grave);
        changed |= move(find(mc, "key.pwpwarfare.show_map"), caps, tab);
        // смена оружия TaCZ-аддона и прочее на Tab мешало бы карте
        changed |= move(find(mc, "key.taczaddon.switch_gun.desc"), tab, InputConstants.UNKNOWN);
        return changed;
    }

    /**
     * Версия 7 (03.12): список отряда на экране — на {@code I} (у Squad — Y, у PWP Y — тактическое меню). До неё клавиша
     * была без привязки по умолчанию — у установленных клиентов в options.txt сохранено «не назначено», новый дефолт сам
     * не придёт. С {@code I} снимается осмотр ствола PointBlank (стволов PointBlank в китах нет).
     */
    private static boolean version7(Minecraft mc) {
        boolean changed = false;
        InputConstants.Key i = InputConstants.getKey("key.keyboard.i");
        changed |= move(find(mc, "key.pwpwarfare.squad_list"), InputConstants.UNKNOWN, i);
        changed |= move(find(mc, "key.pointblack.inspect"), i, InputConstants.UNKNOWN);
        return changed;
    }

    /**
     * Версия 8 (17.12): клавиши по умолчанию без двух действий. «Фокус» — с левого Alt (там свободный обзор, он
     * сбрасывает чужие привязки своей клавиши) на левый Ctrl: бег, как Shift в Squad (при прицеливании TaCZ не бежит).
     * «Режиссёр» — с нампада 0–3 (прямая рация командиров) на знаки нампада. Переносится только старая привязка.
     */
    private static boolean version8(Minecraft mc) {
        boolean changed = false;
        InputConstants.Key alt = InputConstants.getKey("key.keyboard.left.alt");
        KeyMapping freeLook = find(mc, "key.pwpwarfare.free_look");
        if (freeLook != null && freeLook.getKey().equals(alt)) {
            changed |= move(find(mc, "key.pwpwarfare.focus"), alt, InputConstants.getKey("key.keyboard.left.control"));
        }
        String[][] director = {
            {"key.pwpwarfare.director_action", "key.keyboard.keypad.1", "key.keyboard.keypad.add"},
            {"key.pwpwarfare.director_reset", "key.keyboard.keypad.2", "key.keyboard.keypad.subtract"},
            {"key.pwpwarfare.director_camera", "key.keyboard.keypad.3", "key.keyboard.keypad.multiply"},
            {"key.pwpwarfare.director_screen", "key.keyboard.keypad.0", "key.keyboard.keypad.divide"}
        };
        for (String[] d : director) {
            changed |= move(find(mc, d[0]), InputConstants.getKey(d[1]), InputConstants.getKey(d[2]));
        }
        return changed;
    }

    /** Версия 5: один набор наклона и чистые клавиши голоса/раций (снимается только совпадающая привязка). */
    private static boolean version5(Minecraft mc) {
        boolean changed = false;
        InputConstants.Key none = InputConstants.UNKNOWN;
        // наклон: Tactical Movement (Q/E) остаётся, Leaning or Not на тех же клавишах снимается
        changed |= unbindIfSame(mc, "key.leaningornot.lean_left", "key.tactical.leanleft");
        changed |= unbindIfSame(mc, "key.leaningornot.lean_right", "key.tactical.leanright");
        // G — командная рация: группа SVC, Curios; режим огня TaCZ — на X (освобождаем X от рывка экзоскелета)
        KeyMapping command = find(mc, "key.pwpwarfare.command_ptt");
        if (command != null && !command.isUnbound()) {
            InputConstants.Key g = command.getKey();
            InputConstants.Key x = InputConstants.getKey("key.keyboard.x");
            changed |= move(find(mc, "key.voice_chat_group"), g, none);
            changed |= move(find(mc, "key.curios.open.desc"), g, none);
            if (find(mc, "key.tacz.fire_select.desc") != null
                    && find(mc, "key.tacz.fire_select.desc").getKey().equals(g)) {
                changed |= move(find(mc, "key.survival_instinct.exo_suit_dash"), x, none);
                changed |= move(find(mc, "key.tacz.fire_select.desc"), g, x);
            }
        }
        // B — рация отряда
        KeyMapping squad = find(mc, "key.pwpwarfare.squad_ptt");
        if (squad != null && !squad.isUnbound()) {
            changed |= move(find(mc, "key.pointblack.firemode"), squad.getKey(), none);
            changed |= move(find(mc, "key.warbornrenewed.reb_backpack_toggle"), squad.getKey(), none);
        }
        // V — голос рядом
        KeyMapping voice = find(mc, "key.voice_chat");
        if (voice != null && !voice.isUnbound()) {
            for (String id : new String[] {
                "key.tacz.melee.desc", "key.superbwarfare.melee", "key.tacz.zoom.desc", "key.pointblack.scope_switch"
            }) changed |= move(find(mc, id), voice.getKey(), none);
        }
        // R — перезарядка: перезагрузка шейдеров и уклонение не должны срабатывать вместе с ней
        InputConstants.Key r = InputConstants.getKey("key.keyboard.r");
        changed |= move(find(mc, "iris.keybind.reload"), r, none);
        changed |= move(find(mc, "key.parcool.Dodge"), r, none);
        // N — выключение голосового чата целиком (случайно — и игрок «немой» весь матч)
        changed |= move(find(mc, "key.disable_voice_chat"), InputConstants.getKey("key.keyboard.n"), none);
        // H — запуск мотора и шпаргалка: скрытие иконок и TCT Core; C/X — панели хотбара творчества
        InputConstants.Key h = InputConstants.getKey("key.keyboard.h");
        changed |= move(find(mc, "key.hide_icons"), h, none);
        changed |= move(find(mc, "key.tctcore.tc_tcore_key"), h, none);
        changed |= move(find(mc, "key.saveToolbarActivator"), InputConstants.getKey("key.keyboard.c"), none);
        changed |= move(find(mc, "key.loadToolbarActivator"), InputConstants.getKey("key.keyboard.x"), none);
        return changed;
    }

    /**
     * Конфликты с клавишами PWP, которые проверяются при каждом запуске (не по флагу версии): мод могут поставить в
     * сборку позже. Фонарь TACZ Open Lights по умолчанию на K — там меню отряда и роли; уходит на U (свободна). ПНВ
     * шлема WRB на той же клавише, что ПНВ PWP (в сборке обе на N), снимается: обе шлют один запрос серверу, вместе —
     * очки опускались бы и сразу поднимались.
     */
    private static boolean fixConflicts(Minecraft mc) {
        boolean changed = false;
        KeyMapping squadMenu = find(mc, "key.pwpwarfare.open_squad_menu");
        if (squadMenu != null && !squadMenu.isUnbound()) {
            changed |= move(
                    find(mc, "key.taczflashierflashlights.toggle"),
                    squadMenu.getKey(),
                    InputConstants.getKey("key.keyboard.u"));
        }
        KeyMapping nvg = find(mc, "key.pwpwarfare.nvg");
        if (nvg != null && !nvg.isUnbound()) {
            changed |= move(find(mc, "key.warbornrenewed.nvg_toggle"), nvg.getKey(), InputConstants.UNKNOWN);
        }
        return changed;
    }

    /** Снять {@code id}, если он стоит на той же клавише, что и {@code keep}. */
    private static boolean unbindIfSame(Minecraft mc, String id, String keep) {
        KeyMapping k = find(mc, keep);
        if (k == null || k.isUnbound()) return false;
        return move(find(mc, id), k.getKey(), InputConstants.UNKNOWN);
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
