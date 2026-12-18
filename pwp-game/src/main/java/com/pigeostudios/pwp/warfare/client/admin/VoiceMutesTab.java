package com.pigeostudios.pwp.warfare.client.admin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.admin.VoiceMuteAdmin;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pwp.coreclient.admin.AdminForm;
import com.pwp.coreclient.admin.AdminTab;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UIModal;
import com.pwp.coreclient.ui.layout.Rect;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Вкладка «Голос» (право {@code voice.mute}): активные голосовые муты всех серверов — кто, кем, за что, до какого
 * времени — и «Снять» с подтверждением (игрок может быть не в сети). Вместо {@code /pwpwarfare voicemute list} и
 * {@code voiceunmute}. Выдать мут — карточка игрока («Персонал» / «Игроки»). Опрос раз в 10 с.
 */
@OnlyIn(Dist.CLIENT)
public class VoiceMutesTab implements AdminTab {
    private static final Logger LOG = LoggerFactory.getLogger(VoiceMutesTab.class);
    private static final int POLL_TICKS = 200;
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.systemDefault());

    private JsonObject data;
    private String shown = "";
    private int ticks;
    private Host host;

    /** @param preset фикстура галереи или null */
    public VoiceMutesTab(JsonObject preset) {
        this.data = preset;
    }

    public static JsonObject fixture(boolean empty) {
        JsonObject o = new JsonObject();
        JsonArray arr = new JsonArray();
        if (!empty) {
            long now = System.currentTimeMillis();
            arr.add(row("Griefer_1", true, "ModerMax", "Крик в рацию", now + 25 * 60_000L));
            arr.add(row("ToxicGuy_With_A_Long_Name", false, "Kate_Mod", "Оскорбления в голосе", 0));
        }
        o.add("mutes", arr);
        return o;
    }

    private static JsonObject row(String name, boolean online, String by, String reason, long until) {
        JsonObject r = new JsonObject();
        r.addProperty("uuid", "00000000-0000-0000-0000-00000000000" + (online ? "1" : "2"));
        r.addProperty("name", name);
        r.addProperty("online", online);
        r.addProperty("by", by);
        r.addProperty("reason", reason);
        r.addProperty("expiresAt", until);
        return r;
    }

    @Override
    public void onShown() {
        ticks = POLL_TICKS;
    }

    @Override
    public void tick() {
        if (host == null || host.preview()) return;
        if (++ticks >= POLL_TICKS) {
            ticks = 0;
            host.backend().request(VoiceMuteAdmin.TYPE, "");
        }
    }

    @Override
    public void onData(String type, String json) {
        if (!VoiceMuteAdmin.TYPE.equals(type)) return;
        try {
            data = JsonParser.parseString(json).getAsJsonObject();
        } catch (JsonParseException | IllegalStateException e) {
            LOG.warn("VoiceMutesTab: битый ответ", e);
            return;
        }
        // набор рядов зависит от списка — пересобрать только при изменении
        if (!json.equals(shown) && host != null) host.relayout();
    }

    @Override
    public void init(Host host, Rect area) {
        this.host = host;
        AdminForm f = new AdminForm();
        if (data == null) {
            f.section(Component.translatable("pwpwarfare.admin.voice.title", "…"));
            f.text(() -> Component.translatable("pwp_core.staff.card.loading"), () -> PWPTheme.Text.MUTED);
            shown = "";
            host.add(f.build(area));
            return;
        }
        shown = data.toString();
        if (data.has("error")) {
            f.section(Component.translatable("pwpwarfare.admin.voice.title", "—"));
            String err = data.get("error").getAsString();
            f.text(() -> Component.translatable(err), () -> PWPTheme.Text.DANGER);
            host.add(f.build(area));
            return;
        }
        JsonArray mutes = data.has("mutes") && data.get("mutes").isJsonArray() ? data.getAsJsonArray("mutes") : null;
        int n = mutes == null ? 0 : mutes.size();
        f.section(Component.translatable("pwpwarfare.admin.voice.title", n));
        if (n == 0) {
            f.text(() -> Component.translatable("pwpwarfare.admin.voice.none"), () -> PWPTheme.Text.MUTED);
        } else {
            for (JsonElement e : mutes) {
                JsonObject m = e.getAsJsonObject();
                String uuid = str(m, "uuid");
                String name =
                        str(m, "name").isEmpty() ? uuid.substring(0, Math.min(8, uuid.length())) + "…" : str(m, "name");
                long until = m.has("expiresAt") ? m.get("expiresAt").getAsLong() : 0;
                Component when = until <= 0
                        ? Component.translatable("pwpwarfare.msg.admin_cmd.mute_forever")
                        : Component.translatable(
                                "pwpwarfare.admin.voice.until", TIME.format(Instant.ofEpochMilli(until)));
                String reason = str(m, "reason");
                Component line = Component.translatable(
                        onFlag(m, "online") ? "pwpwarfare.admin.voice.line_online" : "pwpwarfare.admin.voice.line",
                        name,
                        when,
                        str(m, "by"),
                        reason.isEmpty()
                                ? Component.translatable("pwpwarfare.msg.admin_cmd.mute_no_reason")
                                : Component.literal(reason));
                f.control(line, unmute(uuid, name));
            }
        }
        f.paragraph(() -> Component.translatable("pwpwarfare.admin.voice.hint"), () -> PWPTheme.Text.MUTED);
        host.add(f.build(area));
    }

    private UIButton unmute(String uuid, String name) {
        Component label = Component.translatable("pwpwarfare.admin.voice.unmute");
        return new UIButton(
                        label,
                        () -> host.showModal(new UIModal(
                                        label, Component.translatable("pwpwarfare.admin.voice.unmute_confirm", name))
                                .button(Component.translatable("pwp_core.ui.cancel"), UIButton.Style.DARK, null)
                                .button(label, UIButton.Style.ACCENT, () -> host.backend()
                                        .perform(
                                                VoiceMuteAdmin.UNMUTE,
                                                () -> PacketHandler.INSTANCE.sendToServer(
                                                        new VoiceMuteAdmin.Unmute(uuid))))))
                .style(UIButton.Style.DARK)
                .icon(UIIcon.CHECK);
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    private static boolean onFlag(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsBoolean();
    }
}
