package com.pwp.coreclient.network.data;

import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.api.feedback.FeedbackContact;
import com.pwp.api.feedback.FeedbackRules;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.coreserver.community.FeedbackService;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * Этапы 6–7 беты: данные «Заданий» и пакет «Баг или идея».
 *
 * <ul>
 *   <li>тип {@link #QUESTS_TYPE} — задания недели, уровень и «Основатель» игрока из core ({@code {ok, data}};
 *       core недоступен — {@code {ok: false}});
 *   <li>тип {@link #MATCH_PROGRESS_TYPE} — только от сервера после итогов матча (уровень «было → стало», задания);
 *   <li>C2S {@link SendFeedback} — вид, текст, связь (для бага) и хвост клиентского лога (сервер чистит его ещё раз и сам добавляет
 *       координаты, карту, версии — {@link FeedbackService}).
 * </ul>
 */
public final class ProgressData {
    public static final String QUESTS_TYPE = "weeklyQuests";
    public static final String MATCH_PROGRESS_TYPE = "matchProgress";
    /** Ответ на «Баг или идея» экрану: {@code {ok, key, arg}} — ключ lang результата. */
    public static final String FEEDBACK_RESULT_TYPE = "feedbackResult";

    private ProgressData() {}

    public static void registerData() {
        DataRequests.register(QUESTS_TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                return CoreApi.isConfigured() ? CoreApi.getQuests(p.getStringUUID()) : DataRequests.empty();
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                JsonObject o = new JsonObject();
                JsonObject d = CoreApi.isSuccess(r) ? CoreApi.dataObject(r) : null;
                o.addProperty("ok", d != null);
                if (d != null) o.add("data", d);
                return o.toString();
            }
        });
    }

    /** Байт хвоста лога в пакете (с запасом под текст: пакет клиент → сервер у Minecraft ≤ 32 КиБ). */
    static final int MAX_LOG_WIRE = FeedbackRules.MAX_LOG_BYTES + 512;

    /**
     * «Баг или идея»: {@code kind} — bug | idea, текст игрока, хвост лога клиента (почищенный), связь
     * {@code tg:ник} / {@code ds:ник} (у идеи — пусто).
     */
    public record SendFeedback(String kind, String text, String log, String contact) implements Net.C2S {
        public static void encode(SendFeedback m, FriendlyByteBuf b) {
            b.writeUtf(m.kind, 8);
            b.writeUtf(m.text, FeedbackRules.MAX_TEXT + 100);
            b.writeByteArray(fit(m.log));
            b.writeUtf(m.contact, FeedbackContact.MAX_INPUT);
        }

        public static SendFeedback decode(FriendlyByteBuf b) {
            String kind = b.readUtf(8);
            String text = b.readUtf(FeedbackRules.MAX_TEXT + 100);
            String log = new String(b.readByteArray(MAX_LOG_WIRE), StandardCharsets.UTF_8);
            return new SendFeedback(kind, text, log, b.readUtf(FeedbackContact.MAX_INPUT));
        }

        /** Хвост лога в лимит пакета: лишнее отрезается с начала (свежие строки — в конце). */
        static byte[] fit(String log) {
            byte[] bytes = (log == null ? "" : log).getBytes(StandardCharsets.UTF_8);
            if (bytes.length <= MAX_LOG_WIRE) return bytes;
            byte[] out = new byte[MAX_LOG_WIRE];
            System.arraycopy(bytes, bytes.length - MAX_LOG_WIRE, out, 0, MAX_LOG_WIRE);
            return out;
        }

        @Override
        public String validate() {
            return Validate.first(
                    Validate.oneOf("kind", kind, FeedbackRules.KINDS.toArray(String[]::new)),
                    Validate.optionalText("text", text, FeedbackRules.MAX_TEXT + 100),
                    Validate.optionalText("contact", contact, FeedbackContact.MAX_INPUT));
        }

        @Override
        public void handle(ServerPlayer sender) {
            FeedbackService.submit(sender, kind, text, log, contact);
        }
    }
}
