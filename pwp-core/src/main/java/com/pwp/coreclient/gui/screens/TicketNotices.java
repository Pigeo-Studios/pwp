package com.pwp.coreclient.gui.screens;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.FeedbackData;
import com.pwp.coreclient.network.data.ReportData;
import com.pwp.coreclient.ui.UIToast;
import com.pwp.coreserver.community.ReportService;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Клиентская сторона обращений: тост (новое обращение — модератору, ответ — игроку) и данные экранов «Сообщество» и «Баг или идея». */
@OnlyIn(Dist.CLIENT)
public final class TicketNotices {
    private static final Logger LOG = LoggerFactory.getLogger(TicketNotices.class);
    private static final long TOAST_MS = 8000L;
    private static int seq;

    private TicketNotices() {}

    public static void init() {
        ClientDataResponses.listen(TicketNotices::onData);
    }

    private static void onData(String type, String json) {
        try {
            if (ReportService.NOTICE_TYPE.equals(type)) {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                Component text = Component.Serializer.fromJson(o.get("text").getAsString());
                if (text == null) return;
                boolean success =
                        o.has("kind") && "success".equals(o.get("kind").getAsString());
                UIToast.show("ticket_" + seq++, text, success ? UIToast.Kind.SUCCESS : UIToast.Kind.INFO, TOAST_MS);
                return;
            }
            boolean mine = ReportData.MINE_TYPE.equals(type) || FeedbackData.MINE_TYPE.equals(type);
            if (!mine && !ReportData.TARGETS_TYPE.equals(type)) return;
            if (Minecraft.getInstance().screen instanceof PWPCommunityScreen s) {
                s.onData(type, JsonParser.parseString(json).getAsJsonObject());
            } else if (mine && Minecraft.getInstance().screen instanceof PWPFeedbackScreen s) {
                s.onData(type, JsonParser.parseString(json).getAsJsonObject());
            }
        } catch (JsonParseException | IllegalStateException | UnsupportedOperationException e) {
            LOG.warn("Обращения: битый ответ {}", type, e);
        }
    }
}
