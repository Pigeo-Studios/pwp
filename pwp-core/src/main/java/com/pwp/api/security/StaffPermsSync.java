package com.pwp.api.security;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.api.time.GameClock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Переопределения таблицы прав персонала из core ({@code staff_permissions}, правит владелец) → действующая
 * {@link StaffPermTable} сервера: при старте и раз в минуту. core недоступен — остаётся последняя известная таблица
 * (на чистом сервере — умолчания {@link StaffPerm#defaultRole}).
 */
@Mod.EventBusSubscriber(modid = com.pwp.api.PwpCoreMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class StaffPermsSync {
    private static final Logger LOG = LoggerFactory.getLogger(StaffPermsSync.class);
    private static final int REFRESH_TICKS = 20 * 60;

    private StaffPermsSync() {}

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent event) {
        refresh();
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        if (GameClock.serverTicks(server) % REFRESH_TICKS == 0) refresh();
    }

    private static final List<Consumer<MinecraftServer>> LISTENERS = new CopyOnWriteArrayList<>();

    /**
     * Слушатель смены таблицы (на серверном потоке): клиенты прячут вкладки и карточки по правам — без этого
     * персонал в сети видел бы старые права до смены роли или перезахода.
     */
    public static void onChange(Consumer<MinecraftServer> listener) {
        LISTENERS.add(listener);
    }

    /** Перечитать сейчас (после правки в панели «Права»). */
    public static void refresh() {
        if (!CoreApi.isConfigured()) return;
        CoreApi.staffPermissions().thenAccept(r -> {
            Map<String, String> raw = parse(r);
            if (raw == null) return;
            StaffPermTable next = StaffPermTable.of(raw);
            boolean changed = !next.overrides().equals(StaffPermTable.current().overrides());
            StaffPermTable.install(next);
            MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
            if (changed && server != null) server.execute(() -> LISTENERS.forEach(l -> l.accept(server)));
        });
    }

    /** {@code {data:{overrides:{id: ROLE}}}} → карта; нет ответа или отказ — null (таблица не меняется). */
    static Map<String, String> parse(JsonObject r) {
        if (!CoreApi.isSuccess(r) || !r.has("data") || !r.get("data").isJsonObject()) return null;
        JsonObject d = r.getAsJsonObject("data");
        if (!d.has("overrides") || !d.get("overrides").isJsonObject()) return null;
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : d.getAsJsonObject("overrides").entrySet()) {
            if (e.getValue().isJsonPrimitive()) out.put(e.getKey(), e.getValue().getAsString());
        }
        if (!out.isEmpty()) LOG.info("Права персонала: переопределений из core — {}", out.size());
        return out;
    }
}
