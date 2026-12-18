package com.pigeostudios.pwp.warfare.admin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.pigeostudios.pwp.warfare.voicechat.WarfareVoicechatPlugin;
import com.pwp.api.core.CoreApi;
import com.pwp.api.net.Net;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.staff.TargetRank;
import com.pwp.coreclient.network.data.AdminAction;
import com.pwp.coreclient.network.data.DataRequests;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Голосовые муты в F6 (вкладка «Голос», право {@code voice.mute}) вместо {@code /pwpwarfare voicemute list} и
 * {@code voiceunmute}: тип данных {@link #TYPE} — активные муты из core с ником (в сети или кэш профилей сервера), пакет
 * {@link Unmute} — снять по uuid, в том числе с игрока не в сети. Ранг цели — {@link TargetRank} (модератор не снимает
 * мут с админа, как и команда); после снятия — сброс кэша голоса, чтобы игрок заговорил сразу.
 */
public final class VoiceMuteAdmin {
    public static final String TYPE = "voiceMutes";
    public static final String UNMUTE = "voice.unmute";

    private VoiceMuteAdmin() {}

    static void registerData() {
        DataRequests.register(TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                if (!PwpPermissions.has(p, StaffPerm.VOICE_MUTE)) return DataRequests.empty();
                return CoreApi.getVoiceMutes();
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                JsonObject o = new JsonObject();
                if (!PwpPermissions.has(p, StaffPerm.VOICE_MUTE)) {
                    o.addProperty("error", AdminAction.ERR_NO_PERMISSION);
                    return o.toString();
                }
                if (r == null
                        || !CoreApi.isSuccess(r)
                        || !r.has("data")
                        || !r.get("data").isJsonArray()) {
                    o.addProperty("error", AdminAction.ERR_CORE_DOWN);
                    return o.toString();
                }
                JsonArray out = new JsonArray();
                for (JsonElement e : r.getAsJsonArray("data")) {
                    if (!e.isJsonObject()) continue;
                    JsonObject m = e.getAsJsonObject();
                    String uuid = str(m, "uuid");
                    if (uuid.isEmpty()) continue;
                    JsonObject row = new JsonObject();
                    row.addProperty("uuid", uuid);
                    row.addProperty("name", nameOf(p.server, uuid));
                    row.addProperty("online", online(p.server, uuid));
                    row.addProperty("by", str(m, "mutedByNickname"));
                    row.addProperty("reason", str(m, "reason"));
                    // 0 — навсегда
                    row.addProperty(
                            "expiresAt",
                            m.has("expiresAt") && m.get("expiresAt").isJsonPrimitive()
                                    ? m.get("expiresAt").getAsLong()
                                    : 0L);
                    out.add(row);
                }
                o.add("mutes", out);
                return o.toString();
            }
        });
    }

    /** Ник по uuid: в сети → кэш профилей сервера → пусто (клиент покажет начало uuid). */
    private static String nameOf(MinecraftServer server, String uuid) {
        UUID id = parse(uuid);
        if (id == null) return "";
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        if (p != null) return p.getGameProfile().getName();
        var cache = server.getProfileCache();
        if (cache == null) return "";
        Optional<GameProfile> gp = cache.get(id);
        return gp.map(GameProfile::getName).orElse("");
    }

    private static boolean online(MinecraftServer server, String uuid) {
        UUID id = parse(uuid);
        return id != null && server.getPlayerList().getPlayer(id) != null;
    }

    private static UUID parse(String uuid) {
        try {
            return UUID.fromString(uuid);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    /** Снять голосовой мут по uuid (игрок может быть не в сети). */
    public record Unmute(String uuid) implements Net.C2S {
        public static void encode(Unmute m, FriendlyByteBuf b) {
            b.writeUtf(m.uuid, 36);
        }

        public static Unmute decode(FriendlyByteBuf b) {
            return new Unmute(b.readUtf(36));
        }

        @Override
        public String validate() {
            return parse(uuid) == null ? "uuid: не uuid" : null;
        }

        @Override
        public void handle(ServerPlayer sender) {
            UUID id = parse(uuid);
            MinecraftServer server = sender.server;
            String name = nameOf(server, uuid);
            AdminAction.run(sender, UNMUTE, name.isEmpty() ? uuid : name, StaffPerm.VOICE_MUTE, () -> TargetRank.check(
                            sender.createCommandSourceStack(), uuid, name.isEmpty() ? null : name)
                    .thenCompose(deny -> {
                        if (deny != null) {
                            JsonObject o = new JsonObject();
                            o.addProperty("success", false);
                            o.addProperty("error", deny);
                            return CompletableFuture.completedFuture(o);
                        }
                        return CoreApi.voiceUnmute(uuid);
                    })
                    .thenApply(resp -> {
                        if (CoreApi.isSuccess(resp)) {
                            // кэш голоса — на серверном потоке; игрок в сети узнаёт о снятии строкой
                            server.execute(() -> {
                                WarfareVoicechatPlugin.invalidateMuteCache(id);
                                ServerPlayer target = server.getPlayerList().getPlayer(id);
                                if (target != null) {
                                    target.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                                                    "pwpwarfare.msg.admin_cmd.unmuted_you")
                                            .withStyle(net.minecraft.ChatFormatting.GREEN));
                                }
                                ServerPlayer me = server.getPlayerList().getPlayer(sender.getUUID());
                                if (me != null) DataRequests.refresh(me, TYPE);
                            });
                        }
                        return resp;
                    }));
        }
    }
}
