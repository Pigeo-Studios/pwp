package com.pigeostudios.pwp.warfare.client;

import com.mojang.blaze3d.platform.InputConstants.Type;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;

@EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT, bus = Bus.MOD)
// Регистрация клавиш мода: карта, меню отряда, пинг (логистика — меню техники J)
public class ModKeyBindings {
    public static final KeyMapping OPEN_SQUAD_MENU_KEY = new KeyMapping(
            "key.pwpwarfare.open_squad_menu", KeyConflictContext.IN_GAME, Type.KEYSYM, 75, "key.categories.pwpwarfare");
    public static final KeyMapping SHOW_MAP_KEY = new KeyMapping(
            // Tab — боковая тактическая карта; табло (список игроков) — на тильде (решение владельца 02.12,
            // KeyDefaultsMigration версия 6 переносит клавишу списка игроков с Tab у уже установленных клиентов)
            "key.pwpwarfare.show_map", KeyConflictContext.IN_GAME, Type.KEYSYM, 258, "key.categories.pwpwarfare");
    public static final KeyMapping SHOW_NICKNAMES_KEY = new KeyMapping(
            "key.pwpwarfare.show_nicknames",
            KeyConflictContext.UNIVERSAL,
            Type.KEYSYM,
            340,
            "key.categories.pwpwarfare");
    public static final KeyMapping PLACE_PING_KEY = new KeyMapping(
            "key.pwpwarfare.place_ping", KeyConflictContext.IN_GAME, Type.MOUSE, 2, "key.categories.pwpwarfare");
    public static final KeyMapping SQUAD_PTT_KEY = new KeyMapping(
            "key.pwpwarfare.squad_ptt", KeyConflictContext.IN_GAME, Type.KEYSYM, 66, "key.categories.pwpwarfare");
    public static final KeyMapping COMMAND_PTT_KEY = new KeyMapping(
            "key.pwpwarfare.command_ptt", KeyConflictContext.IN_GAME, Type.KEYSYM, 71, "key.categories.pwpwarfare");
    /**
     * «Фокус»: задержка дыхания и лёгкое приближение при прицеливании. В Squad это клавиша бега (Shift): при
     * прицеливании она держит дыхание. Бег в Minecraft — левый Ctrl, и TaCZ при прицеливании бег не включает
     * ({@code LocalPlayerSprint}), поэтому клавиша общая с бегом без двойного действия (так же сделано дыхание SBW).
     * Левый Alt — свободный обзор: он сбрасывает чужие привязки на своей клавише, «Фокус» там не срабатывал.
     */
    public static final KeyMapping FOCUS_KEY = new KeyMapping(
            "key.pwpwarfare.focus",
            KeyConflictContext.IN_GAME,
            Type.KEYSYM,
            org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_CONTROL,
            "key.categories.pwpwarfare");

    /** Прямая рация командира отряда, как в Squad: нампад 0 — командиру, 1–9 — командиру отряда с этим номером. */
    public static final KeyMapping[] DIRECT_PTT_KEYS = directPttKeys();

    private static KeyMapping[] directPttKeys() {
        KeyMapping[] keys = new KeyMapping[com.pigeostudios.pwp.warfare.match.DirectRadio.KEYS];
        for (int i = 0; i < keys.length; i++) {
            // GLFW_KEY_KP_0 = 320
            keys[i] = new KeyMapping(
                    "key.pwpwarfare.direct_ptt_" + i,
                    KeyConflictContext.IN_GAME,
                    Type.KEYSYM,
                    320 + i,
                    "key.categories.pwpwarfare");
        }
        return keys;
    }
    // Голосования и запрос арты: раньше — сырые коды GLFW в ClientEvents, подписи на HUD — текстом.
    // Дефолты прежние (F9/F10, F7/F8, PgUp/PgDn), теперь переназначаются и подписываются из KeyMapping.
    // 02.12 (решение №5, как в Squad): все запросы — общими PageUp/PageDown (ART_CONFIRM/ART_DENY → ClientRequests);
    // отдельные клавиши голосований по умолчанию сняты (у кого F7–F10 уже сохранены в options.txt — работают как
    // запасные)
    public static final KeyMapping VOTE_START_YES_KEY = new KeyMapping(
            "key.pwpwarfare.vote_start_yes",
            KeyConflictContext.IN_GAME,
            Type.KEYSYM,
            com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue(),
            "key.categories.pwpwarfare");
    public static final KeyMapping VOTE_START_NO_KEY = new KeyMapping(
            "key.pwpwarfare.vote_start_no",
            KeyConflictContext.IN_GAME,
            Type.KEYSYM,
            com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue(),
            "key.categories.pwpwarfare");
    public static final KeyMapping VOTE_CMD_YES_KEY = new KeyMapping(
            "key.pwpwarfare.vote_cmd_yes",
            KeyConflictContext.IN_GAME,
            Type.KEYSYM,
            com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue(),
            "key.categories.pwpwarfare");
    public static final KeyMapping VOTE_CMD_NO_KEY = new KeyMapping(
            "key.pwpwarfare.vote_cmd_no",
            KeyConflictContext.IN_GAME,
            Type.KEYSYM,
            com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue(),
            "key.categories.pwpwarfare");
    public static final KeyMapping ART_CONFIRM_KEY = new KeyMapping(
            "key.pwpwarfare.art_confirm", KeyConflictContext.IN_GAME, Type.KEYSYM, 266, "key.categories.pwpwarfare");
    public static final KeyMapping ART_DENY_KEY = new KeyMapping(
            "key.pwpwarfare.art_deny", KeyConflictContext.IN_GAME, Type.KEYSYM, 267, "key.categories.pwpwarfare");

    // этап 4: бывшие захардкоженные клавиши — теперь переназначаемые (дефолты прежние).
    // «Готов/не готов» и голосование командира — VOTE_START_*/VOTE_CMD_* выше (единые клавиши после слияния веток).
    public static final KeyMapping OPEN_MAP_KEY = new KeyMapping(
            "key.pwpwarfare.open_map", KeyConflictContext.IN_GAME, Type.KEYSYM, 77, "key.categories.pwpwarfare");
    /**
     * Отладка «заполнить» (креатив, PacketDebugFill). Раньше висела на F9 вместе с «готов» — конфликт;
     * теперь по умолчанию НЕ назначена (назначить в «Управление», право проверяет сервер).
     */
    public static final KeyMapping DEBUG_FILL_KEY = new KeyMapping(
            "key.pwpwarfare.debug_fill",
            KeyConflictContext.IN_GAME,
            Type.KEYSYM,
            com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue(),
            "key.categories.pwpwarfare");

    /** Шпаргалка клавиш (этап 17i): держать — список всех функций PWP. По умолчанию H. */
    /** Шпаргалка — F4 (H занят запуском мотора FCP, осмотром TaCZ и SBW). */
    public static final KeyMapping HELP_KEY = new KeyMapping(
            "key.pwpwarfare.help",
            KeyConflictContext.IN_GAME,
            Type.KEYSYM,
            org.lwjgl.glfw.GLFW.GLFW_KEY_F4,
            "key.categories.pwpwarfare");

    /** Тактическая радиалка — коммо-роза как в Squad (этап 17d): всё по роли. По умолчанию Y. */
    public static final KeyMapping TACTICAL_KEY = new KeyMapping(
            "key.pwpwarfare.tactical", KeyConflictContext.IN_GAME, Type.KEYSYM, 89, "key.categories.pwpwarfare");

    /**
     * Радиальное меню техники (этап 17a): в машине или глядя на неё. По умолчанию J — общая с меню лобби
     * ({@code LobbyHud.LOBBY_KEY}): контексты разведены условием в {@code VehicleRadialScreen.onKey} (машина есть —
     * меню техники, нет — в лобби меню лобби), подсветку конфликта в «Управлении» Forge всё равно покажет.
     */
    public static final KeyMapping VEHICLE_MENU_KEY = new KeyMapping(
            "key.pwpwarfare.vehicle_menu", KeyConflictContext.IN_GAME, Type.KEYSYM, 74, "key.categories.pwpwarfare");

    /** Свободный обзор (как в Squad): держать — камера отдельно от ствола. По умолчанию левый Alt. */
    public static final KeyMapping FREE_LOOK_KEY = new KeyMapping(
            "key.pwpwarfare.free_look", KeyConflictContext.IN_GAME, Type.KEYSYM, 342, "key.categories.pwpwarfare");

    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(FREE_LOOK_KEY);
        event.register(OPEN_MAP_KEY);
        event.register(DEBUG_FILL_KEY);
        event.register(VEHICLE_MENU_KEY);
        event.register(TACTICAL_KEY);
        event.register(HELP_KEY);
        event.register(OPEN_SQUAD_MENU_KEY);
        event.register(SHOW_MAP_KEY);
        event.register(SHOW_NICKNAMES_KEY);
        event.register(PLACE_PING_KEY);
        event.register(SQUAD_PTT_KEY);
        event.register(COMMAND_PTT_KEY);
        event.register(FOCUS_KEY);
        for (KeyMapping k : DIRECT_PTT_KEYS) event.register(k);
        event.register(VOTE_START_YES_KEY);
        event.register(VOTE_START_NO_KEY);
        event.register(VOTE_CMD_YES_KEY);
        event.register(VOTE_CMD_NO_KEY);
        event.register(ART_CONFIRM_KEY);
        event.register(ART_DENY_KEY);
    }
}
