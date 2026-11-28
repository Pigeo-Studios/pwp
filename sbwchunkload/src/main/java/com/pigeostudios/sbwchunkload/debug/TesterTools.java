package com.pigeostudios.sbwchunkload.debug;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.pigeostudios.sbwchunkload.api.ProjectileTracker;
import com.pigeostudios.sbwchunkload.config.ChunkLoadingConfig;
import com.pigeostudios.sbwchunkload.state.ProjectileState;
import com.pigeostudios.sbwchunkload.ticket.ChunkTicketManager;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

/**
 * Tools for testers (2.4.1). Everything is server-side and uses vanilla
 * packets only (particles, action bar, clickable chat), so clients do not
 * need the mod.
 *
 * <ul>
 *   <li>{@code /sbwcl show} - particle outline of every chunk the mod holds
 *       near you (green = ticking, yellow = loaded but not ticking) plus a
 *       red trail along each tracked projectile's flight direction.</li>
 *   <li>{@code /sbwcl hud} - live action-bar counter.</li>
 *   <li>{@code /sbwcl here} - what the mod is doing with the chunk you stand in.</li>
 *   <li>{@code /sbwcl projectiles} - tracked projectiles, click to teleport.</li>
 *   <li>{@code /sbwcl stats [reset]} - every internal counter, resettable.</li>
 * </ul>
 *
 * <p>All state is touched only from the server thread.</p>
 */
@Mod.EventBusSubscriber(modid = "sbwchunkload", bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class TesterTools {

    private static final String PREFIX = "§6[sbwcl] §r";

    /** Redraw period for particles and HUD (ticks). */
    private static final int REFRESH_TICKS = 10;
    /** Chunks farther than this from the viewer are not outlined. */
    private static final int SHOW_RADIUS_CHUNKS = 12;
    /** Hard cap of outlined chunks per viewer per refresh (client FPS). */
    private static final int SHOW_MAX_CHUNKS = 64;

    private static final int LIST_MAX = 10;

    private static final DustParticleOptions GREEN = new DustParticleOptions(new Vector3f(0.2f, 1.0f, 0.2f), 1.6f);
    private static final DustParticleOptions YELLOW = new DustParticleOptions(new Vector3f(1.0f, 0.85f, 0.1f), 1.6f);
    private static final DustParticleOptions RED = new DustParticleOptions(new Vector3f(1.0f, 0.15f, 0.15f), 1.2f);

    /** Viewer UUID -> enabled tools. Server thread only. */
    private static final Map<UUID, Viewer> VIEWERS = new HashMap<>();

    /** HUD rate sampling. */
    private static long lastUpdatesSample = -1;

    private static int updatesPerSecond = 0;
    private static int sampleCounter = 0;

    private TesterTools() {}

    private static final class Viewer {
        boolean show;
        boolean hud;

        boolean idle() {
            return !show && !hud;
        }
    }

    // ===== Command tree =====

    /** Adds the tester sub-commands to /sbwcl and /sbwchunkload. */
    static LiteralArgumentBuilder<CommandSourceStack> attach(LiteralArgumentBuilder<CommandSourceStack> root) {
        return root.then(Commands.literal("tester").executes(TesterTools::help))
                .then(Commands.literal("show")
                        .executes(ctx -> toggleShow(ctx, null))
                        .then(Commands.literal("on").executes(ctx -> toggleShow(ctx, true)))
                        .then(Commands.literal("off").executes(ctx -> toggleShow(ctx, false))))
                .then(Commands.literal("hud")
                        .executes(ctx -> toggleHud(ctx, null))
                        .then(Commands.literal("on").executes(ctx -> toggleHud(ctx, true)))
                        .then(Commands.literal("off").executes(ctx -> toggleHud(ctx, false))))
                .then(Commands.literal("here").executes(TesterTools::here))
                .then(Commands.literal("projectiles").executes(TesterTools::projectiles))
                .then(Commands.literal("stats")
                        .executes(TesterTools::stats)
                        .then(Commands.literal("reset").executes(TesterTools::resetStats)));
    }

    private static int help(CommandContext<CommandSourceStack> ctx) {
        boolean ru = ChunkLoadDebug.isRu(ctx.getSource());
        StringBuilder sb = new StringBuilder(ru ? "§6Инструменты тестера\n" : "§6Tester tools\n");
        sb.append(
                ru
                        ? "§e/sbwcl show §f— частицы: какие чанки мод держит рядом\n"
                        : "§e/sbwcl show §f— particles: which chunks the mod holds near you\n");
        sb.append(
                ru
                        ? "   §a■ зелёный§7 = тикает · §e■ жёлтый§7 = загружен, но не тикает · §c■ красный§7 = путь снаряда\n"
                        : "   §a■ green§7 = ticking · §e■ yellow§7 = loaded, not ticking · §c■ red§7 = projectile path\n");
        sb.append(
                ru
                        ? "§e/sbwcl hud §f— живой счётчик над хотбаром\n"
                        : "§e/sbwcl hud §f— live counter above the hotbar\n");
        sb.append(
                ru
                        ? "§e/sbwcl here §f— что мод делает с чанком под вами\n"
                        : "§e/sbwcl here §f— what the mod does with the chunk you stand in\n");
        sb.append(
                ru
                        ? "§e/sbwcl projectiles §f— летящие снаряды, клик = телепорт\n"
                        : "§e/sbwcl projectiles §f— flying projectiles, click = teleport\n");
        sb.append(
                ru
                        ? "§e/sbwcl stats §f— все счётчики · §e/sbwcl stats reset §f— обнулить\n"
                        : "§e/sbwcl stats §f— all counters · §e/sbwcl stats reset §f— zero them\n");
        sb.append(
                ru
                        ? "§e/sbwcl test §f— доказать, что чанки реально грузятся"
                        : "§e/sbwcl test §f— prove that chunks really load");
        send(ctx.getSource(), sb.toString());
        return 1;
    }

    private static int toggleShow(CommandContext<CommandSourceStack> ctx, Boolean value) {
        ServerPlayer player = requirePlayer(ctx.getSource());
        if (player == null) return 0;
        boolean ru = ChunkLoadDebug.isRu(ctx.getSource());
        Viewer viewer = VIEWERS.computeIfAbsent(player.getUUID(), ignored -> new Viewer());
        viewer.show = value != null ? value : !viewer.show;
        cleanupViewer(player.getUUID(), viewer);
        send(
                ctx.getSource(),
                viewer.show
                        ? (ru
                                ? "§a✔ Визуализация включена.§7 §a■§7 тикает · §e■§7 не тикает · §c■§7 путь снаряда.\n§7Выключить: §f/sbwcl show off"
                                : "§a✔ Visualisation on.§7 §a■§7 ticking · §e■§7 not ticking · §c■§7 projectile path.\n§7Turn off: §f/sbwcl show off")
                        : (ru ? "§7Визуализация выключена." : "§7Visualisation off."));
        return 1;
    }

    private static int toggleHud(CommandContext<CommandSourceStack> ctx, Boolean value) {
        ServerPlayer player = requirePlayer(ctx.getSource());
        if (player == null) return 0;
        boolean ru = ChunkLoadDebug.isRu(ctx.getSource());
        Viewer viewer = VIEWERS.computeIfAbsent(player.getUUID(), ignored -> new Viewer());
        viewer.hud = value != null ? value : !viewer.hud;
        cleanupViewer(player.getUUID(), viewer);
        if (!viewer.hud) player.displayClientMessage(Component.empty(), true);
        send(
                ctx.getSource(),
                viewer.hud
                        ? (ru
                                ? "§a✔ HUD включён.§7 Выключить: §f/sbwcl hud off"
                                : "§a✔ HUD on.§7 Turn off: §f/sbwcl hud off")
                        : (ru ? "§7HUD выключен." : "§7HUD off."));
        return 1;
    }

    // ===== /sbwcl here =====

    private static int here(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        boolean ru = ChunkLoadDebug.isRu(source);
        ServerLevel level = source.getLevel();
        ChunkPos chunk = new ChunkPos(BlockPos.containing(source.getPosition()));
        BlockPos origin = chunk.getWorldPosition();
        ChunkTicketManager manager = ChunkTicketManager.of(level);
        int[] info = manager.chunkInfo(chunk.toLong());

        int corridors = 0;
        for (ProjectileState state : ProjectileTracker.trackedSnapshot()) {
            if (state.level() == level && java.util.Arrays.binarySearch(state.corridor(), chunk.toLong()) >= 0) {
                corridors++;
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append(ru ? "§6Чанк §e" : "§6Chunk §e")
                .append(chunk.x)
                .append(", ")
                .append(chunk.z)
                .append(" §7(")
                .append(level.dimension().location())
                .append(")\n");
        sb.append(ru ? "§7Загружен: " : "§7Loaded: ")
                .append(flag(level.isLoaded(origin), ru))
                .append(ru ? " §7· сущности тикают: " : " §7· entities tick: ")
                .append(flag(level.isPositionEntityTicking(origin), ru))
                .append('\n');
        if (info == null || info[0] <= 0) {
            sb.append(ru ? "§7Мод этот чанк §fне держит§7." : "§7The mod does §fnot hold§7 this chunk.");
            if (info != null) {
                sb.append(ru ? " §8(запись в кэше спит)" : " §8(cache record sleeping)");
            }
        } else {
            sb.append(ru ? "§aМод держит этот чанк§7: ссылок §f" : "§aThe mod holds this chunk§7: refs §f")
                    .append(info[0])
                    .append(ru ? "§7, тикет-дистанция §f" : "§7, ticket distance §f")
                    .append(info[1] < 0 ? "-" : String.valueOf(info[1]));
        }
        sb.append('\n')
                .append(ru ? "§7Коридоров снарядов через чанк: §f" : "§7Projectile corridors here: §f")
                .append(corridors);
        send(source, sb.toString());
        return 1;
    }

    // ===== /sbwcl projectiles =====

    private static int projectiles(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        boolean ru = ChunkLoadDebug.isRu(source);
        Vec3 viewer = source.getPosition();
        int now = source.getServer().getTickCount();

        List<ProjectileState> states = new ArrayList<>();
        for (ProjectileState state : ProjectileTracker.trackedSnapshot()) {
            Entity entity = state.entityRef().get();
            if (entity != null && !entity.isRemoved()) states.add(state);
        }
        if (states.isEmpty()) {
            send(
                    source,
                    ru
                            ? "§7Сейчас не летит ни одного отслеживаемого снаряда.\n§7Выстрелите и повторите (или включите §f/sbwcl hud§7)."
                            : "§7No tracked projectile is flying right now.\n§7Shoot and retry (or turn on §f/sbwcl hud§7).");
            return 1;
        }
        states.sort(Comparator.comparingDouble(state -> {
            Entity entity = state.entityRef().get();
            return entity == null ? Double.MAX_VALUE : entity.position().distanceToSqr(viewer);
        }));

        MutableComponent out = Component.literal(PREFIX
                + (ru ? "§6Снаряды в полёте: §f" : "§6Projectiles in flight: §f")
                + states.size()
                + (states.size() > LIST_MAX ? (ru ? " §7(показаны ближайшие " : " §7(nearest ") + LIST_MAX + ")" : ""));
        for (int i = 0; i < Math.min(LIST_MAX, states.size()); i++) {
            ProjectileState state = states.get(i);
            Entity entity = state.entityRef().get();
            if (entity == null) continue;
            Vec3 pos = entity.position();
            double speed = entity.getDeltaMovement().length() * 20.0;
            String type = String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()));
            String dim = state.level().dimension().location().toString();
            String tp = String.format(Locale.ROOT, "/execute in %s run tp @s %.1f %.1f %.1f", dim, pos.x, pos.y, pos.z);

            String line = String.format(
                    Locale.ROOT,
                    "\n§7%d. §f%s §7· %.0f %s · %s %.0f %s · %s §f%d §7· %s",
                    i + 1,
                    type,
                    Math.sqrt(pos.distanceToSqr(viewer)),
                    ru ? "бл" : "m",
                    ru ? "скорость" : "speed",
                    speed,
                    ru ? "бл/с" : "m/s",
                    ru ? "чанков" : "chunks",
                    state.corridor().length,
                    state.profile().name().toLowerCase(Locale.ROOT));
            String hover = (ru ? "Клик: телепорт к снаряду\n" : "Click: teleport to projectile\n")
                    + String.format(Locale.ROOT, "%.1f %.1f %.1f · %s\n", pos.x, pos.y, pos.z, dim)
                    + (ru ? "Летит: " : "Age: ")
                    + String.format(Locale.ROOT, "%.1f", (now - state.spawnTick()) / 20.0)
                    + (ru ? " с" : " s");
            out.append(Component.literal(line)
                    .withStyle(Style.EMPTY
                            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, tp))
                            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(hover)))));
        }
        out.append(Component.literal(
                        ru ? "\n§8Нажмите на строку, чтобы телепортироваться." : "\n§8Click a line to teleport.")
                .withStyle(ChatFormatting.DARK_GRAY));
        source.sendSuccess(() -> out, false);
        return 1;
    }

    // ===== /sbwcl stats =====

    private static int stats(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        boolean ru = ChunkLoadDebug.isRu(source);
        MinecraftServer server = source.getServer();

        long held = 0, ticking = 0, refreshes = 0, smart = 0, dedup = 0, border = 0, limit = 0;
        StringBuilder perDim = new StringBuilder();
        for (ServerLevel level : server.getAllLevels()) {
            ChunkTicketManager manager = ChunkTicketManager.of(level);
            int active = manager.activeCount();
            held += active;
            if (active > 0) {
                int tick = manager.tickingCount(level);
                ticking += tick;
                perDim.append("\n§7  ")
                        .append(level.dimension().location())
                        .append(": §f")
                        .append(active)
                        .append(ru ? " §7(тикают §f" : " §7(ticking §f")
                        .append(tick)
                        .append("§7)");
            }
            refreshes += manager.totalRefreshes();
            smart += manager.totalSkipsSmart();
            dedup += manager.totalSkipsDedup();
            border += manager.totalSkipsBorder();
            limit += manager.totalSkipsLimit();
        }

        StringBuilder sb = new StringBuilder(ru ? "§6Статистика\n" : "§6Statistics\n");
        sb.append(ru ? "§7Снарядов: §f" : "§7Projectiles: §f")
                .append(ProjectileTracker.trackedCount())
                .append(ru ? " §7· всего принято: §f" : " §7· accepted total: §f")
                .append(ProjectileTracker.totalRegistered())
                .append(ru ? " §7· отказ по лимиту: §f" : " §7· rejected by limit: §f")
                .append(ProjectileTracker.limitSkips())
                .append('\n');
        sb.append(ru ? "§7Чанков держим: §f" : "§7Chunks held: §f")
                .append(held)
                .append("§7/§f")
                .append(ChunkLoadingConfig.MAX_ACTIVE_TICKETS.get())
                .append(ru ? " §7· тикают: §f" : " §7· ticking: §f")
                .append(ticking)
                .append(perDim)
                .append('\n');
        sb.append(ru ? "§7Пересчётов коридора: §f" : "§7Corridor recalcs: §f")
                .append(ProjectileTracker.updatesProcessed())
                .append(ru ? " §7· без изменений: §f" : " §7· unchanged: §f")
                .append(ProjectileTracker.updatesSkipped())
                .append(ru ? " §7· сейчас §f" : " §7· now §f")
                .append(updatesPerSecond)
                .append(ru ? "§7/с\n" : "§7/s\n");
        sb.append(ru ? "§7Тикетов поставлено: §f" : "§7Tickets placed: §f")
                .append(refreshes)
                .append(ru ? "\n§7Пропуски: §fsmart " : "\n§7Skipped: §fsmart ")
                .append(smart)
                .append(ru ? " §7(чанк и так тикал) §f· dedup " : " §7(already ticking) §f· dedup ")
                .append(dedup)
                .append(ru ? " §f· граница " : " §f· border ")
                .append(border)
                .append(ru ? " §f· лимит " : " §f· limit ")
                .append(limit)
                .append('\n');
        sb.append(ru ? "§7Снято с трекинга: §f" : "§7Dropped: §f")
                .append(ProjectileTracker.removals())
                .append(ru ? " §7(граница §f" : " §7(border §f")
                .append(ProjectileTracker.droppedBorder())
                .append(ru ? "§7, дальность §f" : "§7, distance §f")
                .append(ProjectileTracker.droppedDistance())
                .append(ru ? "§7, время §f" : "§7, age §f")
                .append(ProjectileTracker.droppedAge())
                .append(ru ? "§7, остановился §f" : "§7, stopped §f")
                .append(ProjectileTracker.droppedStationary())
                .append("§7)\n");
        sb.append(ru ? "§7Обнулить: §f/sbwcl stats reset" : "§7Reset: §f/sbwcl stats reset");
        send(source, sb.toString());
        return 1;
    }

    private static int resetStats(CommandContext<CommandSourceStack> ctx) {
        ProjectileTracker.resetStats();
        for (ServerLevel level : ctx.getSource().getServer().getAllLevels()) {
            ChunkTicketManager.of(level).resetStats();
        }
        lastUpdatesSample = -1;
        updatesPerSecond = 0;
        send(
                ctx.getSource(),
                ChunkLoadDebug.isRu(ctx.getSource())
                        ? "§a✔ Счётчики обнулены.§7 Снаряды и чанки не тронуты."
                        : "§a✔ Counters reset.§7 Projectiles and chunks untouched.");
        return 1;
    }

    // ===== Live rendering =====

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        // Rate sample once per second, cheap even with nobody watching.
        if (++sampleCounter >= 20) {
            sampleCounter = 0;
            long total = ProjectileTracker.updatesProcessed() + ProjectileTracker.updatesSkipped();
            updatesPerSecond = lastUpdatesSample < 0 ? 0 : (int) Math.max(0, total - lastUpdatesSample);
            lastUpdatesSample = total;
        }

        if (VIEWERS.isEmpty()) return;
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % REFRESH_TICKS != 0) return;

        List<ProjectileState> tracked = null;
        Iterator<Map.Entry<UUID, Viewer>> iterator = VIEWERS.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Viewer> entry = iterator.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) {
                iterator.remove();
                continue;
            }
            Viewer viewer = entry.getValue();
            if (viewer.hud) drawHud(player);
            if (viewer.show) {
                if (tracked == null) tracked = ProjectileTracker.trackedSnapshot();
                drawChunks(player);
                drawProjectiles(player, tracked);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        VIEWERS.remove(event.getEntity().getUUID());
    }

    private static void drawHud(ServerPlayer player) {
        boolean ru = ChunkLoadDebug.isRu(player);
        ServerLevel level = player.serverLevel();
        ChunkTicketManager manager = ChunkTicketManager.of(level);
        int held = manager.activeCount();
        int ticking = held > 0 ? manager.tickingCount(level) : 0;
        boolean on = ChunkLoadingConfig.ENABLED.get();

        String text = (on ? "§a● §6SBWCL" : "§c● §6SBWCL §cOFF")
                + (ru ? " §7снаряды §f" : " §7proj §f") + ProjectileTracker.trackedCount()
                + (ru ? " §7· чанки §f" : " §7· chunks §f") + held
                + (held > 0 ? (ticking == held ? " §a✔" : " §e(" + ticking + ")") : "")
                + "§7/" + ChunkLoadingConfig.MAX_ACTIVE_TICKETS.get()
                + (ru ? " §7· обновл §f" : " §7· upd §f") + updatesPerSecond + (ru ? "§7/с" : "§7/s");
        player.displayClientMessage(Component.literal(text), true);
    }

    private static void drawChunks(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        long[] held = ChunkTicketManager.of(level).heldChunks();
        if (held.length == 0) return;

        int px = player.chunkPosition().x;
        int pz = player.chunkPosition().z;
        double y = player.getY() + 0.3;

        // Nearest first so the cap drops the far ones.
        List<long[]> near = new ArrayList<>();
        for (long key : held) {
            int cx = ChunkPos.getX(key);
            int cz = ChunkPos.getZ(key);
            int dist = Math.max(Math.abs(cx - px), Math.abs(cz - pz));
            if (dist <= SHOW_RADIUS_CHUNKS) near.add(new long[] {key, dist});
        }
        near.sort(Comparator.comparingLong(entry -> entry[1]));

        int drawn = 0;
        for (long[] entry : near) {
            if (drawn++ >= SHOW_MAX_CHUNKS) break;
            long key = entry[0];
            int x0 = ChunkPos.getX(key) << 4;
            int z0 = ChunkPos.getZ(key) << 4;
            boolean ticking = level.isPositionEntityTicking(new BlockPos(x0, 0, z0));
            DustParticleOptions color = ticking ? GREEN : YELLOW;
            // 4 edges x 4 segments = 16 points per chunk outline.
            for (int step = 0; step < 16; step += 4) {
                particle(level, player, color, x0 + step, y, z0);
                particle(level, player, color, x0 + 16, y, z0 + step);
                particle(level, player, color, x0 + 16 - step, y, z0 + 16);
                particle(level, player, color, x0, y, z0 + 16 - step);
            }
        }
    }

    private static void drawProjectiles(ServerPlayer player, List<ProjectileState> tracked) {
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.position();
        for (ProjectileState state : tracked) {
            if (state.level() != level) continue;
            Entity entity = state.entityRef().get();
            if (entity == null || entity.isRemoved()) continue;
            Vec3 pos = entity.position();
            if (pos.distanceToSqr(eye) > 256.0 * 256.0) continue;
            Vec3 velocity = entity.getDeltaMovement();
            double speed = velocity.length();
            particle(level, player, RED, pos.x, pos.y, pos.z);
            if (speed < 0.01) continue;
            // Flight direction: 8 points over the next 32 blocks.
            Vec3 dir = velocity.scale(4.0 / speed);
            for (int i = 1; i <= 8; i++) {
                particle(level, player, RED, pos.x + dir.x * i, pos.y + dir.y * i, pos.z + dir.z * i);
            }
        }
    }

    private static void particle(
            ServerLevel level, ServerPlayer player, DustParticleOptions color, double x, double y, double z) {
        level.sendParticles(player, color, true, x, y, z, 1, 0, 0, 0, 0);
    }

    // ===== Helpers =====

    private static void cleanupViewer(UUID id, Viewer viewer) {
        if (viewer.idle()) VIEWERS.remove(id);
    }

    private static ServerPlayer requirePlayer(CommandSourceStack source) {
        if (source.getEntity() instanceof ServerPlayer player) return player;
        source.sendFailure(Component.literal(PREFIX + "§cOnly a player can use this (needs a screen)."));
        return null;
    }

    private static String flag(boolean value, boolean ru) {
        return value ? (ru ? "§aда" : "§ayes") : (ru ? "§cнет" : "§cno");
    }

    private static void send(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal(PREFIX + text), false);
    }
}
