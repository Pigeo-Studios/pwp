package com.pigeostudios.pwp.warfare.bots;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * «Переброс» болванчиков между лобби и матч-сервером: клиента у них нет, поэтому вместо подключения передаётся файл —
 * сколько ботов и с какими настройками. {@code back} — куда матч напишет такой же файл, когда будет останавливаться.
 * {@code names} — имена ботов (бот на другой стороне заводится с тем же именем и uuid: пати, статистика); пусто —
 * любые свободные. {@code partyBots} — тестовый флаг «болванчики в пати» ({@code Bots.partyBots}).
 */
public record BotHandoff(
        int count,
        String blue,
        String red,
        boolean squads,
        boolean respawn,
        boolean slots,
        boolean chaos,
        boolean look,
        String fire,
        boolean saveStats,
        String back,
        boolean partyBots,
        List<String> names) {
    private static final Gson GSON = new Gson();

    public String toJson() {
        return GSON.toJson(this);
    }

    /** null — файл битый или ботов в нём нет. */
    public static BotHandoff parse(String json) {
        try {
            BotHandoff h = GSON.fromJson(json, BotHandoff.class);
            if (h == null || h.count <= 0) return null;
            if (BotBehavior.byId(h.blue) == null || BotBehavior.byId(h.red) == null) return null;
            if (BotFire.byId(h.fire) == null) return null;
            // имена — только вида BOT_NN: файл лежит на диске, чужое имя игрока ботом не заводим
            List<String> clean = new ArrayList<>();
            if (h.names != null) for (String n : h.names) if (BotRules.isBotName(n)) clean.add(n);
            return new BotHandoff(
                    h.count,
                    h.blue,
                    h.red,
                    h.squads,
                    h.respawn,
                    h.slots,
                    h.chaos,
                    h.look,
                    h.fire,
                    h.saveStats,
                    h.back,
                    h.partyBots,
                    List.copyOf(clean));
        } catch (JsonParseException e) {
            return null;
        }
    }

    public BotHandoff withCount(int n) {
        return new BotHandoff(
                n, blue, red, squads, respawn, slots, chaos, look, fire, saveStats, back, partyBots, names);
    }

    /** Имена без null (старый файл без поля). */
    public List<String> namesOrEmpty() {
        return names == null ? List.of() : names;
    }
}
