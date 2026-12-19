package com.pigeostudios.pwp.warfare.client.director;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import com.pigeostudios.pwp.warfare.director.DirectorPackets;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pwp.api.security.AccessLevel;
import com.pwp.coreclient.admin.AdminPanel;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.network.data.DataRequests;
import com.pwp.coreclient.ui.UIToast;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Клиент «Режиссёра»: последнее состояние с сервера (тип данных {@code director}), отправка действий, ответы сервера
 * тостом и клавиши съёмки (Мотор!, Сброс, камера, экран) — работают только у ADMIN+, проверяет всё равно сервер.
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class DirectorClient {
    private static final Logger LOG = LoggerFactory.getLogger(DirectorClient.class);

    // Нампад 0–9 — прямая рация командиров (ModKeyBindings.DIRECT_PTT_KEYS, как в Squad); клавиши «Режиссёра» —
    // знаки нампада: на цифрах каждый выход в прямой эфир давал бы тост «нет доступа», а у админа — ещё и дубль/экран
    public static final KeyMapping ACTION_KEY = key("director_action", GLFW.GLFW_KEY_KP_ADD);
    public static final KeyMapping RESET_KEY = key("director_reset", GLFW.GLFW_KEY_KP_SUBTRACT);
    public static final KeyMapping CAMERA_KEY = key("director_camera", GLFW.GLFW_KEY_KP_MULTIPLY);
    public static final KeyMapping SCREEN_KEY = key("director_screen", GLFW.GLFW_KEY_KP_DIVIDE);

    /** Последнее состояние; пустое — ещё не пришло. */
    private static JsonObject state = new JsonObject();

    private static int version;
    private static boolean listening;
    /** Превью галереи: сеть не трогать. */
    static boolean preview;

    private DirectorClient() {}

    private static KeyMapping key(String id, int code) {
        return new KeyMapping(
                "key.pwpwarfare." + id,
                KeyConflictContext.IN_GAME,
                InputConstants.Type.KEYSYM,
                code,
                "key.categories.pwpwarfare.director");
    }

    public static JsonObject state() {
        return state;
    }

    public static int version() {
        return version;
    }

    static void setState(JsonObject o) {
        state = o;
        version++;
    }

    static boolean allowed() {
        return AdminPanel.level().atLeast(AccessLevel.ADMIN);
    }

    static void listen() {
        if (listening) return;
        listening = true;
        // съёмка: свои частицы основателя (розовые споры и пыль у тела) в кадр не лезут
        com.pwp.cosmetics.client.founder.FounderFxClient.quiet = () -> DirectorCamera.running() || state.has("scene");
        ClientDataResponses.listen((type, json) -> {
            if (DirectorPackets.DATA_TYPE.equals(type)) {
                try {
                    JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                    Minecraft.getInstance().execute(() -> setState(o));
                } catch (RuntimeException e) {
                    LOG.warn("Режиссёр: битое состояние", e);
                }
            } else if (DataRequests.ACTION_RESULT.equals(type)) {
                Minecraft.getInstance().execute(() -> onResult(json));
            }
        });
    }

    /** Ответ на действие: ошибка — тост с причиной, успех — состояние перечитать. */
    private static void onResult(String json) {
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            String action = o.has("action") ? o.get("action").getAsString() : "";
            if (!action.startsWith("director.")) return;
            boolean ok = o.has("success") && o.get("success").getAsBoolean();
            if (!ok) {
                String error = o.has("error") ? o.get("error").getAsString() : "";
                UIToast.show(Component.literal(I18n.exists(error) ? I18n.get(error) : error), UIToast.Kind.ERROR);
            }
            request();
        } catch (RuntimeException e) {
            LOG.warn("Режиссёр: битый ответ действия", e);
        }
    }

    /** Попросить свежее состояние. */
    public static void request() {
        if (preview || Minecraft.getInstance().getConnection() == null) return;
        listen();
        com.pwp.coreclient.network.PacketHandler.INSTANCE.sendToServer(
                new DataRequest(DirectorPackets.DATA_TYPE, "{}"));
    }

    /** Отправить действие (в превью — ничего). */
    public static void send(Object packet) {
        if (preview || Minecraft.getInstance().getConnection() == null) return;
        listen();
        PacketHandler.INSTANCE.sendToServer(packet);
    }

    /** «Мотор!»: дубль и, если включено, камера. */
    public static void action() {
        send(new DirectorPackets.Take("action"));
        if (DirectorCamera.withAction && !DirectorCamera.running()) DirectorCamera.start();
    }

    /** «Сброс»: камера встаёт, все на места. */
    public static void reset() {
        DirectorCamera.stop();
        send(new DirectorPackets.Take("reset"));
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;
        boolean any = false;
        while (ACTION_KEY.consumeClick()) {
            any = true;
            if (allowed()) action();
        }
        while (RESET_KEY.consumeClick()) {
            any = true;
            if (allowed()) reset();
        }
        while (CAMERA_KEY.consumeClick()) {
            any = true;
            if (!allowed()) continue;
            if (DirectorCamera.running()) DirectorCamera.stop();
            else if (!DirectorCamera.start()) UIToast.showKey("pwpwarfare.director.camera.cant", UIToast.Kind.ERROR);
        }
        while (SCREEN_KEY.consumeClick()) {
            any = true;
            if (allowed()) mc.setScreen(new DirectorScreen(null));
        }
        if (any && !allowed()) UIToast.showKey("pwpwarfare.director.no_access", UIToast.Kind.ERROR);
    }

    @EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Keys {
        private Keys() {}

        @SubscribeEvent
        public static void register(RegisterKeyMappingsEvent event) {
            event.register(ACTION_KEY);
            event.register(RESET_KEY);
            event.register(CAMERA_KEY);
            event.register(SCREEN_KEY);
        }
    }
}
