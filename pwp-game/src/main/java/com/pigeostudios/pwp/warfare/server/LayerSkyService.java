package com.pigeostudios.pwp.warfare.server;

import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.network.KitAccess;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.util.NvgHelmets;
import com.pigeostudios.pwp.warfare.util.PlayerFeedback;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.match.layer.Layer;
import com.pwp.api.match.layer.LayerSky;
import com.pwp.api.match.layer.LayerTime;
import com.pwp.api.match.layer.LayerWeather;
import com.pwp.api.match.layer.Layers;
import com.pwp.api.net.Net;
import com.pwp.api.time.GameClock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityStruckByLightningEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Небо матча по слою ({@code map_config.layer}, пишет лобби — {@code docs/LAYERS_PLAN.md}): время суток стоит (или
 * медленно идёт), погода держится весь матч, молнии грозы безвредны; клиентам — параметры слоя для тумана, потолка
 * яркости и ПНВ ({@link Sky}). ПНВ — клавиша клиента → {@link NvgToggle}: сервер сам проверяет право по слою (все или
 * лидеры) и шлёт {@link NvgState}; картинку прибора (усиление света, зерно, труба) рисует клиент. Ванильное ночное
 * зрение не выдаётся: оно освещает мир целиком, как днём. ПНВ-шлемы WRB ({@link NvgHelmets}) — те же правила: очки
 * шлема и клавиша N ведут к одному состоянию, в шлеме картинку рисует шейдер мода.
 *
 * <p>Применение идемпотентно: предпрогрев и перезапуск карты админом зовут {@link #apply} повторно. Раз в секунду
 * сервер возвращает время, погоду и правила, если их сбили ({@code /time set}, чужой мод, {@code MatchConfigLoader}
 * после старта).
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class LayerSkyService {
    private static final Logger LOG = LoggerFactory.getLogger(LayerSkyService.class);
    /** Щелчок очков ПНВ-шлема WRB (звуки мода; нет мода — без звука). */
    private static final ResourceLocation WRB_NVG_ON = new ResourceLocation("warbornrenewed", "vision.nvg_enable");

    private static final ResourceLocation WRB_NVG_OFF = new ResourceLocation("warbornrenewed", "vision.nvg_disable");

    private static volatile Layer current;
    private static long appliedAt;
    private static final Set<UUID> nvgOn = new HashSet<>();

    private LayerSkyService() {}

    /** Слой матча; null — матч без слоя (день, ясно, ничего не трогаем). */
    public static Layer current() {
        return current;
    }

    /** Из map_config матча (после {@code ModeLayout.apply}): слой → мир и всем клиентам. */
    public static void apply(ServerLevel level, JsonObject root) {
        List<String> errors = new ArrayList<>();
        Layer layer = Layers.current(root, errors);
        for (String e : errors) LOG.warn("map_config: слой не применён — {}", e);
        Layer before = current;
        current = layer;
        if (layer == null) return;
        if (before == null || !before.id().equals(layer.id())) appliedAt = GameClock.serverTicks(level.getServer());
        enforce(level, true);
        LOG.info(
                "Слой матча {}: {} {}, туман {}, ПНВ {}",
                layer.id(),
                layer.time().id(),
                layer.weather().id(),
                layer.fogDistance(),
                layer.nvgAvailable() ? layer.nvg().id() : "нет");
        sendAll(level.getServer());
    }

    /** Время, погода и правила мира под слой; {@code force} — ставить, даже если уже так. */
    private static void enforce(ServerLevel level, boolean force) {
        Layer l = current;
        if (l == null) return;
        MinecraftServer server = level.getServer();
        GameRules rules = level.getGameRules();
        if (rules.getBoolean(GameRules.RULE_DAYLIGHT))
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        if (rules.getBoolean(GameRules.RULE_WEATHER_CYCLE)) {
            rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
        }
        long want = com.pwp.api.match.layer.NightShelf.dayTime(
                l.time(), l.cycle(), GameClock.serverTicks(server) - appliedAt);
        if (force || Math.abs(level.getDayTime() - want) > 1) level.setDayTime(want);
        LayerWeather w = l.weather();
        boolean rain = w.precipitation();
        boolean thunder = w.thunder();
        if (force || level.isRaining() != rain || level.isThundering() != thunder) {
            // длительности большие: цикл погоды выключен, но и с ним погода не сменилась бы до конца боя
            int forever = 20 * 60 * 60 * 6;
            level.setWeatherParameters(rain ? 0 : forever, rain ? forever : 0, rain, thunder);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || current == null) return;
        MinecraftServer server = event.getServer();
        if (server == null) return;
        long t = GameClock.serverTicks(server);
        // шлемы — 4 раза в секунду: очки WRB опускаются клиентом сразу, отказ не должен запаздывать
        if (t % 5 == 0) syncHelmets(server);
        if (t % 20 != 0) return;
        enforce(server.overworld(), false);
        refreshNvg(server);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) send(p);
    }

    /** Вышел — ПНВ выключен (после входа клиент начинает с выключенным). */
    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        nvgOn.remove(event.getEntity().getUUID());
    }

    /** Молнии грозы — только вспышка и гром: без урона, поджога и превращений. */
    @SubscribeEvent
    public static void onLightning(EntityStruckByLightningEvent event) {
        Layer l = current;
        if (l != null && l.weather().thunder()) event.setCanceled(true);
    }

    // ---------- ПНВ ----------

    /** Лидер для ПНВ «у лидеров»: командир, лидер отряда или звена (тот же реестр, что у меток и ралли). */
    static boolean leader(ServerPlayer p) {
        WarfareWorldData data = WarfareWorldData.get(p.serverLevel());
        WarfareWorldData.Squad s = KitAccess.squadOf(p.getScoreboardName(), data);
        if (s == null) return false;
        String n = p.getScoreboardName();
        return n.equals(s.leader) || n.equals(s.bravoLeader) || n.equals(s.charlieLeader);
    }

    /** null — можно, иначе ключ причины. */
    static String nvgDenied(ServerPlayer p) {
        Layer l = current;
        if (l == null || !l.time().dark()) return "pwpwarfare.nvg.denied.day";
        if (l.nvg() == Layer.Nvg.NONE) return "pwpwarfare.nvg.denied.none";
        if (!LayerSky.nvgAllowed(l.time(), l.nvg(), leader(p))) return "pwpwarfare.nvg.denied.leaders";
        if (!p.isAlive()) return "pwpwarfare.nvg.denied.dead";
        return null;
    }

    /** Клавиша N: в ПНВ-шлеме WRB — те же очки шлема, без него — «общий» ПНВ (фильтр рисует клиент). */
    static void toggle(ServerPlayer p) {
        UUID id = p.getUUID();
        ItemStack helmet = NvgHelmets.worn(p);
        if (nvgOn.contains(id)) {
            NvgHelmets.setDown(helmet, false);
            setOn(p, false);
            return;
        }
        String deny = nvgDenied(p);
        if (deny != null) {
            PlayerFeedback.deny(p, deny);
            return;
        }
        NvgHelmets.setDown(helmet, true);
        setOn(p, true);
    }

    /**
     * Очки ПНВ-шлемов WRB по правилам слоя: опустил своей клавишей мода — сервер включает ПНВ, если слой
     * разрешает, иначе поднимает очки с причиной; поднял — ПНВ выключен.
     */
    private static void syncHelmets(MinecraftServer server) {
        for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) {
            ItemStack helmet = NvgHelmets.worn(p);
            if (helmet.isEmpty()) continue;
            boolean down = NvgHelmets.down(helmet);
            boolean on = nvgOn.contains(p.getUUID());
            if (down && !on) {
                String deny = nvgDenied(p);
                if (deny != null) {
                    NvgHelmets.setDown(helmet, false);
                    PlayerFeedback.deny(p, deny);
                    continue;
                }
                setOn(p, true);
            } else if (!down && on) {
                setOn(p, false);
            }
        }
    }

    /** Состояние ПНВ игрока → клиенту (картинку прибора рисует он); щелчок очков шлема WRB слышат все рядом. */
    private static void setOn(ServerPlayer p, boolean on) {
        boolean changed = on ? nvgOn.add(p.getUUID()) : nvgOn.remove(p.getUUID());
        PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p), new NvgState(on));
        if (changed && !NvgHelmets.worn(p).isEmpty()) {
            SoundEvent click = ForgeRegistries.SOUND_EVENTS.getValue(on ? WRB_NVG_ON : WRB_NVG_OFF);
            if (click != null)
                p.level().playSound(null, p.getX(), p.getY(), p.getZ(), click, SoundSource.PLAYERS, 0.6F, 1F);
        }
    }

    /** Раз в секунду: право могло пропасть (умер, перестал быть лидером) — снять ПНВ и поднять очки шлема. */
    private static void refreshNvg(MinecraftServer server) {
        if (nvgOn.isEmpty()) return;
        for (UUID id : List.copyOf(nvgOn)) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) {
                nvgOn.remove(id);
                continue;
            }
            if (nvgDenied(p) != null) {
                NvgHelmets.setDown(NvgHelmets.worn(p), false);
                setOn(p, false);
            }
        }
    }

    // ---------- сеть ----------

    private static Sky packet() {
        Layer l = current;
        if (l == null) return new Sky("", "", "", LayerTime.DAY.id(), LayerWeather.CLEAR.id(), 0, false, "none");
        return new Sky(
                l.id(),
                l.map(),
                l.mode(),
                l.time().id(),
                l.weather().id(),
                l.fogDistance(),
                l.cycle(),
                l.nvgAvailable() ? l.nvg().id() : "none");
    }

    static void send(ServerPlayer p) {
        PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p), packet());
    }

    private static void sendAll(MinecraftServer server) {
        if (server == null) server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        PacketHandler.INSTANCE.send(PacketDistributor.ALL.noArg(), packet());
    }

    /**
     * Слой матча клиенту: id (для логов), карта и режим (заставка), время и погода, туман в блоках, ход времени, ПНВ
     * ({@code none|leaders|all}). Не состояние боя — одно на всех, видимость по командам не нужна.
     */
    public record Sky(
            String layer, String map, String mode, String time, String weather, int fog, boolean cycle, String nvg)
            implements Net.S2C {
        public static void encode(Sky m, FriendlyByteBuf b) {
            b.writeUtf(m.layer, 64);
            b.writeUtf(m.map, 64);
            b.writeUtf(m.mode, 32);
            b.writeUtf(m.time, 16);
            b.writeUtf(m.weather, 16);
            b.writeVarInt(Math.max(0, m.fog));
            b.writeBoolean(m.cycle);
            b.writeUtf(m.nvg, 16);
        }

        public static Sky decode(FriendlyByteBuf b) {
            return new Sky(
                    b.readUtf(64),
                    b.readUtf(64),
                    b.readUtf(32),
                    b.readUtf(16),
                    b.readUtf(16),
                    b.readVarInt(),
                    b.readBoolean(),
                    b.readUtf(16));
        }

        @Override
        public void handleClient() {
            com.pigeostudios.pwp.warfare.client.ClientLayerSky.accept(this);
        }
    }

    /** ПНВ игрока включён/выключен (только ему самому). */
    public record NvgState(boolean on) implements Net.S2C {
        public static void encode(NvgState m, FriendlyByteBuf b) {
            b.writeBoolean(m.on);
        }

        public static NvgState decode(FriendlyByteBuf b) {
            return new NvgState(b.readBoolean());
        }

        @Override
        public void handleClient() {
            com.pigeostudios.pwp.warfare.client.ClientLayerSky.nvgState(on);
        }
    }

    /** Клавиша ПНВ: включить/выключить. Право проверяет сервер. */
    public record NvgToggle() implements Net.C2S {
        public static void encode(NvgToggle m, FriendlyByteBuf b) {}

        public static NvgToggle decode(FriendlyByteBuf b) {
            return new NvgToggle();
        }

        @Override
        public void handle(ServerPlayer sender) {
            toggle(sender);
        }
    }

    public static int register(SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .s2c(Sky.class, Sky::encode, Sky::decode)
                .c2s(NvgToggle.class, NvgToggle::encode, NvgToggle::decode)
                .s2c(NvgState.class, NvgState::encode, NvgState::decode)
                .nextId();
    }
}
