package com.pigeostudios.pwp.warfare.bots;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;

/**
 * «Переброс» болванчиков между лобби и матч-сервером: клиента у них нет, поэтому вместо подключения передаётся файл —
 * сколько ботов и с какими настройками. {@code back} — куда матч напишет такой же файл, когда будет останавливаться.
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
        String back) {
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
            return h;
        } catch (JsonParseException e) {
            return null;
        }
    }

    public BotHandoff withCount(int n) {
        return new BotHandoff(n, blue, red, squads, respawn, slots, chaos, look, fire, saveStats, back);
    }
}
