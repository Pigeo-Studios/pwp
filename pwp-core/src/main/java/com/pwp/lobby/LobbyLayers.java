package com.pwp.lobby;

import com.pwp.api.match.layer.Layer;
import com.pwp.api.match.layer.LayerPool;
import com.pwp.api.match.layer.LayerSettings;
import com.pwp.lobby.maps.MapConfig;
import com.pwp.lobby.maps.MapRegistry;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Слои на лобби: пул и ротация ({@code config/pwp-layers.json}, {@link LayerSettings}), варианты голосования ({@link
 * LayerPool}), выбранный слой цикла и история. Правила — в pwp-logic; здесь только состояние и файл.
 */
public final class LobbyLayers {
    private static final Logger log = LoggerFactory.getLogger(LobbyLayers.class);
    private static final Path CONFIG_DIR = Path.of("config");
    private static final Random RNG = new Random();

    private static LayerSettings settings = LayerSettings.DEFAULT;

    private LobbyLayers() {}

    /** Перечитать файл (правка пультом между боями подхватывается к следующему голосованию). */
    public static synchronized LayerSettings reload() {
        settings = LayerSettings.load(CONFIG_DIR, true, log::warn);
        return settings;
    }

    public static synchronized LayerSettings settings() {
        return settings;
    }

    /** Изменить и сохранить (админ: пул, «следующий», голосование/ротация). */
    public static synchronized boolean update(java.util.function.UnaryOperator<LayerSettings> change) {
        LayerSettings next = change.apply(reload());
        boolean ok = LayerSettings.save(CONFIG_DIR, next, log::warn);
        if (ok) settings = next;
        return ok;
    }

    /**
     * Варианты голосования на сейчас: «следующий» от админа — он один; ротация — один по правилам; иначе {@code options}
     * вариантов. Пусто — слоёв нет.
     */
    public static synchronized List<Layer> candidates(int online, int seedingBelow) {
        LayerSettings s = reload();
        List<Layer> all = MapRegistry.votableLayers();
        // «бой вместо разминки» (community.lowOnlineBattle): при 1–5 игроках сидинг возьмёт «Плацдарм»
        if (com.pwp.api.ServerRole.settings().community().lowOnlineBattle()) {
            all = LayerPool.battleInsteadOfWarmup(all);
        }
        if (!s.next().isEmpty()) {
            Layer forced = LayerPool.find(all, s.next());
            if (forced != null) return List.of(forced);
            log.warn("pwp-layers.json: следующий слой «{}» не найден среди карт — голосование как обычно", s.next());
        }
        LayerPool.Request r = s.request(all, online, seedingBelow);
        if (!s.vote()) {
            Layer next = LayerPool.next(r, RNG);
            return next == null ? List.of() : List.of(next);
        }
        return LayerPool.candidates(r, RNG);
    }

    /** Бой на слое запущен: в историю (и снять «следующий», если это он). */
    public static void played(Layer layer) {
        if (layer == null) return;
        update(s -> s.played(layer.id()));
        log.info(
                "Слой матча: {} ({}, {}, {})",
                layer.id(),
                layer.mode(),
                layer.time().id(),
                layer.weather().id());
    }

    /**
     * Слой для карты и режима, выбранных мимо голосования за слой (админ {@code /pwp server start <карта> <режим>}):
     * обычный слой этой пары (день, ясно), иначе любой её слой, иначе слой по умолчанию.
     */
    public static Layer forMapMode(MapConfig map, String mode) {
        if (map == null) return null;
        Layer any = null;
        for (Layer l : map.layers) {
            if (!l.mode().equalsIgnoreCase(mode) || l.event() != null) continue;
            if (!l.special()) return l;
            if (any == null) any = l;
        }
        if (any != null) return any;
        return Layer.basic(com.pwp.api.match.layer.Layers.defaultId(map.name, mode), map.name, mode);
    }

    // ---------- админ (F6 → «Лобби» → «Слои», команды /pwp server layer|nextlayer) ----------

    /** Действие админа со слоями. */
    public enum Op {
        /** Запустить слой сейчас (голосование за слой прерывается). */
        START,
        /** Следующий цикл — на этом слое, без голосования. */
        NEXT,
        /** Снять «следующий слой». */
        CLEAR_NEXT,
        /** Включить/выключить слой в пуле (пустой пул = все: выключение первого слоя включает все остальные). */
        TOGGLE_POOL,
        /** Голосование ↔ ротация. */
        TOGGLE_VOTE;

        public static Op parse(String s) {
            if (s == null) return null;
            try {
                return valueOf(s.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    /** null — сделано, иначе ключ lang причины. */
    public static String admin(Op op, String layerId) {
        if (op == null) return "pwp_core.admin.error.internal";
        MapRegistry.loadAll();
        List<Layer> all = MapRegistry.votableLayers();
        Layer layer = LayerPool.find(all, layerId);
        boolean needsLayer = op == Op.START || op == Op.NEXT || op == Op.TOGGLE_POOL;
        if (needsLayer && layer == null) return "pwp_core.admin.layers.error.unknown";
        String err = null;
        switch (op) {
            case START -> err = start(layer);
            case NEXT -> err = update(s -> s.withNext(layer.id())) ? null : "pwp_core.admin.lobby.error.save_failed";
            case CLEAR_NEXT -> err = update(s -> s.withNext("")) ? null : "pwp_core.admin.lobby.error.save_failed";
            case TOGGLE_POOL -> err = update(s -> s.withPool(LayerPool.togglePool(s.pool(), all, layer.id())))
                    ? null
                    : "pwp_core.admin.lobby.error.save_failed";
            case TOGGLE_VOTE -> err =
                    update(s -> s.withVote(!s.vote())) ? null : "pwp_core.admin.lobby.error.save_failed";
        }
        if (err == null) LobbyMod.broadcastLobbyState();
        return err;
    }

    private static String start(Layer layer) {
        if (com.pwp.lobby.match.MatchAllocator.hasActiveMatch()) return "pwp_core.admin.lobby.error.match_active";
        if (LobbyMod.isModeVoteActive() || FactionVotingManager.isActive()) return "pwp_lobby.msg.cmd.stop_vote_first";
        if (VotingManager.isActive()) VotingManager.stopVoting();
        return LobbyMod.onLayerChosen(layer);
    }

    /**
     * Слои для F6 (тип {@code adminLobby}, поле {@code layers}): настройки пула и по слою — id, карта, режим, время,
     * погода, туман, ПНВ, рамки онлайна, событие, в пуле ли, «следующий».
     */
    public static com.google.gson.JsonObject adminJson() {
        LayerSettings s = reload();
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        o.addProperty("vote", s.vote());
        o.addProperty("options", s.options());
        o.addProperty("noRepeat", s.noRepeat());
        o.addProperty("next", s.next());
        com.google.gson.JsonArray events = new com.google.gson.JsonArray();
        s.events().forEach(events::add);
        o.add("events", events);
        com.google.gson.JsonArray history = new com.google.gson.JsonArray();
        s.history().forEach(history::add);
        o.add("history", history);
        com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
        for (Layer l : MapRegistry.votableLayers()) {
            com.google.gson.JsonObject j = new com.google.gson.JsonObject();
            j.addProperty("id", l.id());
            j.addProperty("map", l.map());
            j.addProperty("mode", l.mode());
            j.addProperty("time", l.time().id());
            j.addProperty("weather", l.weather().id());
            j.addProperty("fog", l.fogDistance());
            j.addProperty("nvg", l.nvgAvailable() ? l.nvg().id() : "none");
            j.addProperty("minPlayers", l.minPlayers());
            j.addProperty("maxPlayers", l.maxPlayers());
            j.addProperty("event", l.event() == null ? "" : l.event());
            j.addProperty("inPool", LayerPool.inPool(s.pool(), l.id()));
            arr.add(j);
        }
        o.add("list", arr);
        return o;
    }
}
