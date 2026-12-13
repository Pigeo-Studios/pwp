package com.pwp.core.api;

import com.google.gson.JsonObject;
import com.pwp.api.moderation.ChatMute;
import com.pwp.core.db.ChatMuteRepository;
import com.pwp.core.model.ApiResponse;
import io.javalin.Javalin;
import java.util.Collection;
import java.util.Map;

/**
 * Мут чата в базе (волна 3, находка 7 ROADMAP): выдаёт и снимает staff-действие «Мут чата» игрового сервера; срок —
 * как у бана ({@link BanDuration}). Серверы узнают о мутах опросом {@code /launcher/ban-check} (поле {@code mutes}),
 * поэтому мут общий на все серверы и переживает перезапуск. Только по ключу сервера ({@code AccessPolicy}).
 */
public final class ChatMuteController {
    /** Шов для тестов: хранилище мутов. */
    interface Store {
        void set(String uuid, long until, String reason, String by, long now) throws Exception;

        boolean clear(String uuid) throws Exception;

        Map<String, Long> active(Collection<String> uuids, long now) throws Exception;
    }

    static volatile Store store = new Store() {
        @Override
        public void set(String uuid, long until, String reason, String by, long now) throws Exception {
            ChatMuteRepository.set(uuid, until, reason, by, now);
        }

        @Override
        public boolean clear(String uuid) throws Exception {
            return ChatMuteRepository.clear(uuid);
        }

        @Override
        public Map<String, Long> active(Collection<String> uuids, long now) throws Exception {
            return ChatMuteRepository.active(uuids, now);
        }
    };

    public ChatMuteController(Javalin app) {
        app.post("/api/v1/chat/mute", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            if (uuid == null || uuid.isEmpty()) {
                ctx.json(ApiResponse.error("uuid required"));
                return;
            }
            int minutes = BanDuration.minutes(str(o, "duration"));
            if (minutes == BanDuration.INVALID) {
                ctx.json(ApiResponse.error("bad duration")); // не «навсегда» по опечатке
                return;
            }
            long now = System.currentTimeMillis();
            long until = ChatMute.until(minutes, now);
            String reason = str(o, "reason");
            if (reason.length() > 256) reason = reason.substring(0, 256);
            store.set(uuid, until, reason, str(o, "by"), now);
            ctx.json(ApiResponse.ok(Map.of("until", until, "minutes", minutes)));
        });

        app.post("/api/v1/chat/unmute", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            if (uuid == null || uuid.isEmpty()) {
                ctx.json(ApiResponse.error("uuid required"));
                return;
            }
            ctx.json(ApiResponse.ok(Map.of("removed", store.clear(uuid))));
        });
    }

    /** Для ответа {@code ban-check}: действующие муты игроков сервера. */
    static Map<String, Long> activeFor(Collection<String> uuids) throws Exception {
        return store.active(uuids, System.currentTimeMillis());
    }

    private static String str(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }
}
