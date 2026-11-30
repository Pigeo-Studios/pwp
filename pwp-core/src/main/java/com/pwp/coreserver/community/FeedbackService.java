package com.pwp.coreserver.community;

import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.api.feedback.FeedbackRules;
import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.ServerThread;
import com.pwp.coreclient.network.data.DataRequests;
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
 * сообщения забирают боты TG/Discord (как жалобы). Не чаще раза в {@link FeedbackRules#COOLDOWN_MINUTES} мин;
 * отказ — с причиной (ответ {@code feedbackResult} экрану и строка в чат).
 */
public final class FeedbackService {
    private static final Logger LOG = LoggerFactory.getLogger(FeedbackService.class);

    public static final String SENT = "pwp_core.feedback.sent";
    public static final String ERR_COOLDOWN = "pwp_core.feedback.error.cooldown";
    public static final String ERR_CORE = "pwp_core.feedback.error.core";

    /** Карта и режим матча для сообщения (warfare); в лобби — null. */
    public static volatile Function<ServerPlayer, String[]> matchContext;

    private static final Map<String, Long> LAST = new ConcurrentHashMap<>();

    private FeedbackService() {}

    public static void submit(ServerPlayer p, String kind, String text, String clientLog) {
        String k = kind == null ? "" : kind.toLowerCase(Locale.ROOT);
        String err = FeedbackRules.textError(k, text);
        if (err != null) {
            reply(p, false, err, "");
            return;
        }
        long now = GameClock.realMillis();
        boolean staff = PwpPermissions.has(p, AccessLevel.MODERATOR);
        long wait = staff ? 0 : FeedbackRules.waitSeconds(LAST.get(p.getStringUUID()), now);
        if (wait > 0) {
            reply(p, false, ERR_COOLDOWN, String.valueOf((wait + 59) / 60));
            return;
        }
        if (!CoreApi.isConfigured()) {
            reply(p, false, ERR_CORE, "");
            return;
        }
        LAST.put(p.getStringUUID(), now);
        JsonObject o = build(p, k, text.strip(), clientLog);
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
            } else {
                LAST.remove(online.getStringUUID()); // не записалось — можно повторить сразу
                reply(online, false, ERR_CORE, "");
            }
        });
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
        p.sendSystemMessage(Component.translatable(key, arg).withStyle(ok ? ChatFormatting.GREEN : ChatFormatting.RED));
    }
}
