package com.pigeostudios.pwp.warfare.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.server.CommanderAbilities;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Готовность способностей командира на клиенте: при открытии меню командира (Y → «Командир», ПКМ на карте) просим у
 * сервера {@link CommanderAbilities#DATA_TYPE} и дальше считаем время сами. Раньше меню не показывало ни готовность,
 * ни кулдаун — способности казались «не работающими».
 */
@OnlyIn(Dist.CLIENT)
public final class CommanderClient {
    private static final Logger LOG = LoggerFactory.getLogger(CommanderClient.class);

    private CommanderClient() {}

    private static final Map<String, Long> READY_AT = new HashMap<>();

    public static void register() {
        ClientDataResponses.listen((type, json) -> {
            if (!CommanderAbilities.DATA_TYPE.equals(type)) return;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                JsonObject ab = o.getAsJsonObject("abilities");
                long now = System.currentTimeMillis();
                Minecraft.getInstance().execute(() -> {
                    for (var e : ab.entrySet())
                        READY_AT.put(e.getKey(), now + e.getValue().getAsLong() * 1000L);
                });
            } catch (RuntimeException e) {
                LOG.warn("Состояние командира: битый ответ", e);
            }
        });
    }

    /** Запросить свежее состояние (меню командира открылось). */
    public static void request() {
        com.pwp.coreclient.network.PacketHandler.INSTANCE.sendToServer(
                new DataRequest(CommanderAbilities.DATA_TYPE, "{}"));
    }

    /** Секунд до готовности (0 — готова или ещё не знаем). */
    public static long secondsLeft(String ability) {
        Long at = READY_AT.get(ability);
        if (at == null) return 0;
        return Math.max(0, (at - System.currentTimeMillis() + 999) / 1000);
    }

    /** «готово» / «3:20». */
    public static String readyText(String ability) {
        long s = secondsLeft(ability);
        if (s <= 0) return Component.translatable("gui.pwpwarfare.cmd.ready").getString();
        return String.format("%d:%02d", s / 60, s % 60);
    }

    /** Значок пункта карты → способность (null — не способность). */
    public static String abilityOfMapIcon(String icon) {
        return switch (icon == null ? "" : icon) {
            case "drone" -> "UAV";
            case "transport_helo" -> "SUPPLY";
            case "attack_helo" -> "CAS";
            case "mortar" -> "ARTILLERY";
            default -> null;
        };
    }
}
