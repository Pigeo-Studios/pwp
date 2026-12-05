package com.pwp.coreserver.community;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.bot.Bots;
import com.pwp.api.core.CoreApi;
import com.pwp.api.feedback.FeedbackRules;
import com.pwp.api.moderation.TicketRules;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.ServerThread;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Ответы модераторов доходят до игрока на любом сервере: раз в {@link #PERIOD_MS} сервер спрашивает core, нет ли
 * непрочитанного для тех, кто онлайн, и показывает строкой в чате и тостом. Игрок был офлайн — получит при входе.
 */
public final class TicketInbox {
    private static final long PERIOD_MS = 15_000L;
    /** Вид записи {@code player_inbox} от кланов (core {@code ClanSuccessionJob.INBOX_KIND}). */
    private static final String CLAN = "clan";

    private static long next;
    private static boolean inFlight;

    /** Проверить без ожидания (модератор только что ответил). */
    public static void soon() {
        next = 0L;
    }

    @SubscribeEvent
    public void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || inFlight || !CoreApi.isConfigured()) return;
        long now = GameClock.realMillis();
        if (now < next) return;
        next = now + PERIOD_MS;
        MinecraftServer server = event.getServer();
        List<String> online = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!Bots.isBot(p)) online.add(p.getStringUUID());
        }
        if (online.isEmpty()) return;
        inFlight = true;
        ServerThread.thenOnServer(CoreApi.claimInbox(online), server, resp -> {
            inFlight = false;
            if (!CoreApi.isSuccess(resp) || !resp.get("data").isJsonArray()) return;
            for (JsonElement e : resp.getAsJsonArray("data")) deliver(server, e.getAsJsonObject());
        });
    }

    private static void deliver(MinecraftServer server, JsonObject m) {
        ServerPlayer p = server.getPlayerList().getPlayer(UUID.fromString(str(m, "uuid")));
        if (p == null) return; // вышел между запросом и ответом — увидит в «Моих обращениях» / «Моих сообщениях»
        String kind = str(m, "kind");
        if (FeedbackRules.KINDS.contains(kind)) {
            show(p, feedbackLine(kind, m));
            return;
        }
        if (CLAN.equals(kind)) {
            show(p, clanLine(m));
            return;
        }
        boolean help = TicketRules.HELP.equals(kind);
        String subject = str(m, "subject");
        String text = str(m, "text");
        String verdict = str(m, "verdict");
        Component line;
        if (verdict.isEmpty()) {
            line = help
                    ? Component.translatable("pwp_core.ticket.inbox.reply_help", str(m, "author"), text)
                    : Component.translatable("pwp_core.ticket.inbox.reply_report", str(m, "author"), subject, text);
        } else {
            Component v = Component.translatable("pwp_core.ticket.verdict." + verdict);
            Component head = help
                    ? Component.translatable("pwp_core.ticket.inbox.closed_help", v)
                    : Component.translatable("pwp_core.ticket.inbox.closed_report", subject, v);
            line = text.isEmpty() ? head : head.copy().append(" ").append(Component.literal(text));
        }
        show(p, line);
    }

    /**
     * Событие клана от core ({@code ClanSuccessionJob}, модерация кланов): {@code verdict} — вид, {@code subject} —
     * тег, {@code author} — кто, {@code text} — число дней или причина. Ключ — {@code pwp_core.clan.inbox.<вид>}.
     */
    private static Component clanLine(JsonObject m) {
        String v = str(m, "verdict");
        String key = v.matches("[a-z_]{1,16}") ? v : "unknown";
        return Component.translatable(
                "pwp_core.clan.inbox." + key, str(m, "subject"), str(m, "author"), str(m, "text"));
    }

    /** «Ваша идея #5: взяли в работу. …» или «Ответ по багу #5 от …: …». */
    private static Component feedbackLine(String kind, JsonObject m) {
        String number = "#" + str(m, "reportId");
        String status = str(m, "verdict");
        String text = str(m, "text");
        String hint = "pwp_core.feedback.inbox.";
        if (status.isEmpty()) {
            return Component.translatable(hint + "reply_" + kind, number, str(m, "author"), text);
        }
        Component head = Component.translatable(
                hint + "status_" + kind, number, Component.translatable("pwp_core.feedback.status." + status));
        return text.isEmpty() ? head : head.copy().append(" — " + text);
    }

    private static void show(ServerPlayer p, Component line) {
        p.sendSystemMessage(line.copy().withStyle(ChatFormatting.AQUA));
        ReportService.notice(p, line, "success");
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }
}
