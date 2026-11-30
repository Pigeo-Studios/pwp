package com.pigeostudios.pwp.warfare.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.stats.MatchSummary;
import com.pwp.coreclient.network.data.ClientDataResponses;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Итоги матча для экрана победы (этап 5 беты): вклад по категориям, лучшие по ролям, срок возврата в лобби — тип
 * {@link MatchSummary#SUMMARY_TYPE} от сервера. Прогресс уровня и заданий — {@code ProgressClient.matchProgress}.
 */
@OnlyIn(Dist.CLIENT)
public final class MatchEndClient {
    private static final Logger LOG = LoggerFactory.getLogger(MatchEndClient.class);

    /** {@code {returnIn, winner, me: {score, kills, deaths, assists, cats}, best: [...]}} или null. */
    public static JsonObject summary;
    /** Когда пришли итоги (мс клиента) — от него отсчёт {@code returnIn}. */
    public static long receivedAt;

    public static int version;

    private MatchEndClient() {}

    public static void init() {
        ClientDataResponses.listen((type, json) -> {
            if (!MatchSummary.SUMMARY_TYPE.equals(type)) return;
            try {
                summary = JsonParser.parseString(json).getAsJsonObject();
                receivedAt = System.currentTimeMillis();
                version++;
            } catch (RuntimeException e) {
                LOG.warn("Итоги матча не разобраны", e);
            }
        });
    }

    /** Новый экран итогов: итоги прошлого матча не показываем. */
    public static void reset() {
        summary = null;
        receivedAt = 0;
        version++;
    }
}
