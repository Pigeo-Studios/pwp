package com.pwp.coreserver.community;

import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.api.feedback.FeedbackLimits;
import com.pwp.api.feedback.FeedbackRules;
import com.pwp.api.moderation.TicketRules;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import com.pwp.api.util.ServerThread;
import com.pwp.coreclient.network.data.DataRequests;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * «Баг или идея» из игры (этап 7). Игрок пишет вид и текст в карточке «Меню PWP», клиент прикладывает хвост своего
 * лога (уже почищенный), а сервер сам добавляет координаты, карту/режим ({@link #matchContext} — его ставит warfare),
 * версии модов и ещё раз чистит лог ({@link FeedbackRules#clean}). Запись — в core ({@code player_feedback}), оттуда
 * сообщения забирают боты TG/Discord (как жалобы). Частоту ({@link FeedbackLimits}: кулдаун и лимит за сутки) решает
 * core по БД — лимит переживает перезапуск и смену сервера; здесь — только быстрый кулдаун в памяти, чтобы не
 * дёргать core. Модераторам лимит тот же. Отказ — с причиной (ответ {@code feedbackResult} экрану и строка в чат).
 */
public final class FeedbackService {
    private static final Logger LOG = LoggerFactory.getLogger(FeedbackService.class);

    public static final String SENT = "pwp_core.feedback.sent";
    public static final String ERR_COOLDOWN = "pwp_core.feedback.error.cooldown";
    public static final String ERR_DAILY = "pwp_core.feedback.error.daily";
    public static final String ERR_CORE = "pwp_core.feedback.error.core";

    /** Карта и режим матча для сообщения (warfare); в лобби — null. */
    public static volatile Function<ServerPlayer, String[]> matchContext;

    private static final Map<String, Long> LAST = new ConcurrentHashMap<>();

    private FeedbackService() {}

    /**
     * Выход игрока: метки кулдаунов — по давности, не по выходу (перезаход паузу не обходит); прошедшие — прочь,
     * чтобы карты не росли.
     */
    public static void forget(ServerPlayer p) {
        long now = GameClock.realMillis();
        long cd = FeedbackLimits.COOLDOWN_MINUTES * 60_000L;
        LAST.values().removeIf(t -> now - t >= cd);
        LAST_MESSAGE.values().removeIf(t -> now - t >= MESSAGE_COOLDOWN_MS);
    }

    public static void submit(ServerPlayer p, String kind, String text, String clientLog, String contact) {
        String k = kind == null ? "" : kind.toLowerCase(Locale.ROOT);
        String err = FeedbackRules.textError(k, text);
        if (err == null) err = FeedbackRules.contactError(k, contact);
        if (err != null) {
            reply(p, false, err, "");
            return;
        }
        long now = GameClock.realMillis();
        Long last = LAST.get(p.getStringUUID());
        FeedbackLimits.Wait wait = FeedbackLimits.check(last == null ? List.of() : List.of(last), now);
        if (!wait.allowed()) {
            replyWait(p, wait);
            return;
        }
        if (!CoreApi.isConfigured()) {
            reply(p, false, ERR_CORE, "");
            return;
        }
        LAST.put(p.getStringUUID(), now);
        JsonObject o = build(p, k, text.strip(), clientLog);
        // связь — только у бага; в лог сервера не пишется
        o.addProperty("contact", FeedbackRules.BUG.equals(k) ? contact : "");
        LOG.info(
                "Баг/идея от {}: {} ({} символов лога)",
                p.getGameProfile().getName(),
                k,
                o.get("log").getAsString().length());
        ServerThread.thenForPlayer(CoreApi.sendFeedback(o), p, (online, resp) -> {
            if (CoreApi.isSuccess(resp)) {
                JsonObject d = CoreApi.dataObject(resp);
                reply(
                        online,
                        true,
                        SENT,
                        d != null && d.has("id") ? "#" + d.get("id").getAsString() : "");
            } else if (rateLimited(resp) != null) {
                replyWait(online, rateLimited(resp)); // лимит core (другой сервер, сутки) — кулдаун тут не сбрасываем
            } else {
                LAST.remove(online.getStringUUID()); // не записалось — можно повторить сразу
                reply(online, false, ERR_CORE, "");
            }
        });
    }

    private static final long MESSAGE_COOLDOWN_MS = 10_000L;
    private static final Map<String, Long> LAST_MESSAGE = new ConcurrentHashMap<>();

    /** Дописка игрока в свой баг или идею. */
    public static void followUp(ServerPlayer p, long id, String text) {
        String clean = TicketRules.clean(text, TicketRules.TEXT_MAX);
        if (clean.isEmpty()) return;
        long now = GameClock.realMillis();
        Long last = LAST_MESSAGE.get(p.getStringUUID());
        if (last != null && now - last < MESSAGE_COOLDOWN_MS) {
            PlayerFeedback.deny(p, "pwp_core.report.error.cooldown");
            return;
        }
        LAST_MESSAGE.put(p.getStringUUID(), now);
        String name = p.getGameProfile().getName();
        ServerThread.thenForPlayer(CoreApi.feedbackMessage(id, p.getStringUUID(), name, clean), p, (online, resp) -> {
            if (CoreApi.isSuccess(resp)) {
                say(online, "pwp_core.ticket.message_sent", ChatFormatting.GREEN);
                ReportService.notifyStaff(
                        online.server,
                        Component.translatable("pwp_core.feedback.staff_message", "#" + id, name, clean),
                        name);
                return;
            }
            LAST_MESSAGE.remove(online.getStringUUID());
            String code = resp != null && resp.has("error") ? resp.get("error").getAsString() : "";
            PlayerFeedback.deny(
                    online,
                    "closed".equals(code)
                            ? "pwp_core.report.error.closed"
                            : TicketRules.Decision.parse(code) != null ? "pwp_core.report.error." + code : ERR_CORE);
        });
    }

    private static void say(ServerPlayer p, String key, ChatFormatting color) {
        p.sendSystemMessage(Component.translatable(key).withStyle(color));
    }

    /** Отказ core по частоте ({@code error: rate_limited}) или null. */
    static FeedbackLimits.Wait rateLimited(JsonObject resp) {
        if (resp == null
                || !resp.has("error")
                || !resp.get("error").isJsonPrimitive()
                || !"rate_limited".equals(resp.get("error").getAsString())) return null;
        JsonObject d = CoreApi.dataObject(resp);
        long sec = d != null && d.has("seconds") ? d.get("seconds").getAsLong() : 60;
        boolean daily = d != null && d.has("daily") && d.get("daily").getAsBoolean();
        return new FeedbackLimits.Wait(Math.max(1, sec), daily);
    }

    private static void replyWait(ServerPlayer p, FeedbackLimits.Wait w) {
        reply(p, false, w.daily() ? ERR_DAILY : ERR_COOLDOWN, String.valueOf(w.displayAmount()));
    }

    static JsonObject build(ServerPlayer p, String kind, String text, String clientLog) {
        JsonObject o = new JsonObject();
        o.addProperty("kind", kind);
        o.addProperty("uuid", p.getStringUUID());
        o.addProperty("name", p.getGameProfile().getName());
        o.addProperty("server", ReportService.serverName());
        String[] ctx = context(p);
        o.addProperty("map", ctx[0]);
        o.addProperty("mode", ctx[1]);
        BlockPos b = p.blockPosition();
        o.addProperty(
                "pos",
                b.getX() + " " + b.getY() + " " + b.getZ() + " "
                        + p.level().dimension().location().getPath());
        o.addProperty("versions", versions());
        o.addProperty("text", text);
        o.addProperty("log", FeedbackRules.clean(clientLog));
        return o;
    }

    private static String[] context(ServerPlayer p) {
        Function<ServerPlayer, String[]> f = matchContext;
        if (f != null) {
            try {
                String[] r = f.apply(p);
                if (r != null && r.length >= 2) return new String[] {nz(r[0]), nz(r[1])};
            } catch (RuntimeException e) {
                LOG.warn("Баг/идея: контекст матча не получен", e);
            }
        }
        return new String[] {"lobby", ""};
    }

    /** «pwpcore 1.0.0, pwpwarfare 1.0.0, forge 47.3.0, minecraft 1.20.1» — версии этого сервера. */
    static String versions() {
        StringBuilder sb = new StringBuilder();
        for (String id : new String[] {"pwpcore", "pwpwarfare", "forge", "minecraft"}) {
            ModList.get().getModContainerById(id).ifPresent(c -> {
                if (sb.length() > 0) sb.append(", ");
                sb.append(id).append(' ').append(c.getModInfo().getVersion());
            });
        }
        return sb.toString();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static void reply(ServerPlayer p, boolean ok, String key, String arg) {
        JsonObject r = new JsonObject();
        r.addProperty("ok", ok);
        r.addProperty("key", key);
        r.addProperty("arg", arg);
        DataRequests.send(p, com.pwp.coreclient.network.data.ProgressData.FEEDBACK_RESULT_TYPE, r.toString());
        if (ok) p.sendSystemMessage(Component.translatable(key, arg).withStyle(ChatFormatting.GREEN));
        else PlayerFeedback.deny(p, key, arg);
    }
}
