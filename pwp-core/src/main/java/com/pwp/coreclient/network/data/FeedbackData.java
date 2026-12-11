package com.pwp.coreclient.network.data;

import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.api.feedback.FeedbackStatus;
import com.pwp.api.moderation.TicketRules;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.util.ServerThread;
import com.pwp.coreserver.community.FeedbackService;
import com.pwp.coreserver.community.TicketInbox;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * Что дальше происходит с «Багом или идеей» (отправка — {@link ProgressData.SendFeedback}).
 *
 * <ul>
 *   <li>тип {@link #MINE_TYPE} — свои сообщения со статусами и ответами;
 *   <li>тип {@link #ADMIN_TYPE} (ADMIN+, q {@code status} open | closed) — очередь, новые сверху, со связью авторов;
 *   <li>C2S {@link Follow} — игрок дописывает в свой незаконченный баг или идею;
 *   <li>C2S {@link Answer} (ADMIN+) — статус и/или ответ; автор получает уведомление на любом сервере.
 * </ul>
 */
public final class FeedbackData {
    public static final String MINE_TYPE = "myFeedback";
    public static final String ADMIN_TYPE = "adminFeedback";
    public static final String ACTION_ANSWER = "feedback.answer";
    private static final int ADMIN_LIMIT = 50;

    private FeedbackData() {}

    private static boolean staff(ServerPlayer p) {
        return PwpPermissions.has(p, StaffPerm.TICKETS_BUGS);
    }

    private static JsonObject list(JsonObject response) {
        JsonObject o = new JsonObject();
        if (CoreApi.isSuccess(response)
                && response.has("data")
                && response.get("data").isJsonArray()) {
            o.add("items", response.getAsJsonArray("data"));
        } else {
            o.addProperty("error", AdminAction.ERR_CORE_DOWN);
        }
        return o;
    }

    public static void registerData() {
        DataRequests.register(MINE_TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                return CoreApi.feedbackBy(p.getStringUUID());
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                return list(r).toString();
            }
        });

        DataRequests.register(ADMIN_TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                if (!staff(p)) return DataRequests.empty();
                return CoreApi.listFeedback(status(q), ADMIN_LIMIT);
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                if (!staff(p)) {
                    JsonObject denied = new JsonObject();
                    denied.addProperty("error", AdminAction.ERR_NO_PERMISSION);
                    return denied.toString();
                }
                JsonObject o = list(r);
                o.addProperty("status", status(q));
                return o.toString();
            }
        });
    }

    private static String status(JsonObject q) {
        return "closed".equals(DataRequests.str(q, "status", "open")) ? "closed" : "open";
    }

    /** Реплика игрока в своём баге или идее. */
    public record Follow(long id, String text) implements Net.C2S {
        public static void encode(Follow m, FriendlyByteBuf b) {
            b.writeVarLong(m.id);
            b.writeUtf(m.text, TicketRules.TEXT_MAX);
        }

        public static Follow decode(FriendlyByteBuf b) {
            return new Follow(b.readVarLong(), b.readUtf(TicketRules.TEXT_MAX));
        }

        @Override
        public String validate() {
            return id > 0 ? Validate.text("text", text, TicketRules.TEXT_MAX) : "id: " + id;
        }

        @Override
        public void handle(ServerPlayer sender) {
            FeedbackService.followUp(sender, id, text);
        }
    }

    /** {@code status} — код {@link FeedbackStatus} из тех, что ставит админ, или "" (не менять). */
    public record Answer(long id, String status, String text) implements Net.C2S {
        public static void encode(Answer m, FriendlyByteBuf b) {
            b.writeVarLong(m.id);
            b.writeUtf(m.status, 8);
            b.writeUtf(m.text, TicketRules.TEXT_MAX);
        }

        public static Answer decode(FriendlyByteBuf b) {
            return new Answer(b.readVarLong(), b.readUtf(8), b.readUtf(TicketRules.TEXT_MAX));
        }

        @Override
        public String validate() {
            if (id <= 0) return "id: " + id;
            if (!status.isEmpty()) {
                FeedbackStatus s = FeedbackStatus.parse(status);
                if (s == null || !s.settable()) return "status: " + status;
            } else if (text.isBlank()) {
                return "nothing to change";
            }
            return Validate.optionalText("text", text, TicketRules.TEXT_MAX);
        }

        @Override
        public void handle(ServerPlayer sender) {
            AdminAction.runLocal(sender, ACTION_ANSWER, StaffPerm.TICKETS_BUGS, id + " " + status + " " + text, () -> {
                ServerThread.thenForPlayer(
                        CoreApi.answerFeedback(id, sender.getGameProfile().getName(), status, text),
                        sender,
                        (online, resp) -> {
                            if (!CoreApi.isSuccess(resp)) {
                                JsonObject o = new JsonObject();
                                o.addProperty("action", ACTION_ANSWER);
                                o.addProperty("success", false);
                                o.addProperty("error", AdminAction.ERR_CORE_DOWN);
                                DataRequests.send(online, DataRequests.ACTION_RESULT, o.toString());
                                return;
                            }
                            TicketInbox.soon();
                            DataRequests.refresh(online, ADMIN_TYPE);
                        });
                return null;
            });
        }
    }
}
