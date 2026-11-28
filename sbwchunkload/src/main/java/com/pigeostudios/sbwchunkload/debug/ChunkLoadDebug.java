package com.pigeostudios.sbwchunkload.debug;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.pigeostudios.sbwchunkload.api.ProjectileTracker;
import com.pigeostudios.sbwchunkload.classifier.ProjectileClassifier;
import com.pigeostudios.sbwchunkload.config.ChunkLoadingConfig;
import com.pigeostudios.sbwchunkload.config.ConfigRegistry;
import com.pigeostudios.sbwchunkload.config.ConfigSetting;
import com.pigeostudios.sbwchunkload.ticket.ChunkTicketManager;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Simple in-game control panel for the mod.
 *
 * <p>Normal players only see on/off, status, a real chunk-load test and three
 * load presets. The full key list lives behind {@code /sbwcl advanced}. Every
 * message is shown in Russian for Russian clients and in English for everyone
 * else (console always gets English).</p>
 */
@Mod.EventBusSubscriber(modid = "sbwchunkload", bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ChunkLoadDebug {

    private static final Logger LOGGER = LogManager.getLogger("sbwchunkload");
    private static final String PREFIX = "§6[sbwcl] §r";
    private static final int TEST_FIRST_CHECK = 40; // 2 s
    private static final int TEST_RETRY_EVERY = 20; // 1 s
    private static final int TEST_MAX_CHECKS = 8; // ~9 s worst case
    private static final int TEST_COOLDOWN = 200; // 10 s

    private static final List<String> KEYS =
            ConfigRegistry.all().stream().map(ConfigSetting::key).toList();

    /** One running /sbwcl test. Only touched from the server thread. */
    private static PendingTest pendingTest;

    private static int lastTestStartTick = -10_000;

    private ChunkLoadDebug() {}

    // ===== Command tree =====

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(build("sbwcl"));
        event.getDispatcher().register(build("sbwchunkload"));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> build(String name) {
        return TesterTools.attach(Commands.literal(name))
                .requires(
                        source -> source.hasPermission(2) || source.getServer().isSingleplayer())
                .executes(ChunkLoadDebug::menu)
                .then(Commands.literal("help").executes(ChunkLoadDebug::menu))
                .then(Commands.literal("on").executes(ctx -> switchPower(ctx, true)))
                .then(Commands.literal("enable").executes(ctx -> switchPower(ctx, true)))
                .then(Commands.literal("off").executes(ctx -> switchPower(ctx, false)))
                .then(Commands.literal("disable").executes(ctx -> switchPower(ctx, false)))
                .then(Commands.literal("toggle").executes(ChunkLoadDebug::toggle))
                .then(Commands.literal("status").executes(ChunkLoadDebug::status))
                .then(Commands.literal("test").executes(ChunkLoadDebug::startTest))
                .then(Commands.literal("check").executes(ChunkLoadDebug::startTest))
                .then(Commands.literal("mode")
                        .executes(ChunkLoadDebug::modeHelp)
                        .then(Commands.literal("light").executes(ctx -> preset(ctx, "light")))
                        .then(Commands.literal("normal").executes(ctx -> preset(ctx, "normal")))
                        .then(Commands.literal("max").executes(ctx -> preset(ctx, "max"))))
                .then(Commands.literal("preset")
                        .executes(ChunkLoadDebug::modeHelp)
                        .then(Commands.literal("light").executes(ctx -> preset(ctx, "light")))
                        .then(Commands.literal("normal").executes(ctx -> preset(ctx, "normal")))
                        .then(Commands.literal("max").executes(ctx -> preset(ctx, "max"))))
                .then(Commands.literal("settings").executes(ChunkLoadDebug::settings))
                .then(Commands.literal("config").executes(ChunkLoadDebug::settings))
                .then(Commands.literal("advanced").executes(ChunkLoadDebug::advanced))
                .then(Commands.literal("list").executes(ChunkLoadDebug::advanced))
                .then(Commands.literal("integrations").executes(ChunkLoadDebug::integrations))
                .then(Commands.literal("info")
                        .then(Commands.argument("key", StringArgumentType.word())
                                .suggests(ChunkLoadDebug::suggestKeys)
                                .executes(ChunkLoadDebug::info)))
                .then(Commands.literal("set")
                        .then(Commands.argument("key", StringArgumentType.word())
                                .suggests(ChunkLoadDebug::suggestKeys)
                                .then(Commands.argument("value", StringArgumentType.greedyString())
                                        .suggests(ChunkLoadDebug::suggestValues)
                                        .executes(ChunkLoadDebug::set))))
                .then(Commands.literal("reset")
                        .then(Commands.literal("all").executes(ChunkLoadDebug::resetAll))
                        .then(Commands.argument("key", StringArgumentType.word())
                                .suggests(ChunkLoadDebug::suggestKeys)
                                .executes(ChunkLoadDebug::reset)));
    }

    // ===== Main menu =====

    private static int menu(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        boolean on = ChunkLoadingConfig.ENABLED.get();
        boolean ru = ru(source);
        StringBuilder sb = new StringBuilder();
        sb.append("§6SBW ChunkLoad §7· ")
                .append(on ? (ru ? "§aВКЛЮЧЁН" : "§aON") : (ru ? "§cВЫКЛЮЧЕН" : "§cOFF"))
                .append('\n');
        sb.append(
                ru
                        ? "§7Грузит чанки под снарядами SBW/TaCZ, чтобы они не застревали.\n"
                        : "§7Loads chunks under SBW/TaCZ projectiles so they don't freeze.\n");
        sb.append(
                ru
                        ? "§7Нагрузка: §alight§7 = минимум · §anormal§7 = баланс · §amax§7 = максимум\n"
                        : "§7Load: §alight§7 = low · §anormal§7 = balanced · §amax§7 = high\n");
        sb.append('\n');
        sb.append(
                ru
                        ? "§e/sbwcl test §f— реально ли грузятся чанки\n"
                        : "§e/sbwcl test §f— real proof that chunks load\n");
        sb.append(ru ? "§e/sbwcl status §f— что происходит сейчас\n" : "§e/sbwcl status §f— what is happening now\n");
        sb.append("§e/sbwcl ")
                .append(on ? "off" : "on")
                .append(" §f— ")
                .append(
                        ru
                                ? (on ? "выключить и отпустить чанки" : "включить")
                                : (on ? "turn off and release chunks" : "turn on"))
                .append('\n');
        sb.append(
                ru
                        ? "§e/sbwcl mode §f— описание режимов и смена нагрузки\n"
                        : "§e/sbwcl mode §f— explain modes and change load\n");
        sb.append(ru ? "§e/sbwcl settings §f— понятные настройки\n" : "§e/sbwcl settings §f— readable settings\n");
        sb.append(
                ru
                        ? "§e/sbwcl show §f— показать загруженные чанки частицами\n"
                        : "§e/sbwcl show §f— show held chunks with particles\n");
        sb.append(
                ru
                        ? "§e/sbwcl tester §f— все инструменты тестера (hud, here, stats...)\n"
                        : "§e/sbwcl tester §f— all tester tools (hud, here, stats...)\n");
        sb.append(ru ? "§7Для продвинутых: §f/sbwcl advanced" : "§7Advanced: §f/sbwcl advanced");
        send(source, sb);
        return 1;
    }

    private static int toggle(CommandContext<CommandSourceStack> ctx) {
        return switchPower(ctx, !ChunkLoadingConfig.ENABLED.get());
    }

    private static int switchPower(CommandContext<CommandSourceStack> ctx, boolean on) {
        CommandSourceStack source = ctx.getSource();
        boolean ru = ru(source);
        try {
            ConfigRegistry.set("enabled", Boolean.toString(on));
        } catch (IllegalArgumentException | IllegalStateException ex) {
            sendFailure(source, ex.getMessage());
            return 0;
        }
        if (!on) {
            cancelPendingTest(source.getServer().getTickCount());
            ProjectileTracker.releaseAll(source.getServer());
            send(
                    source,
                    ru
                            ? "§c✘ ВЫКЛЮЧЕНО.§7 Трекинг остановлен, все чанки мода отпущены.\n§7Проверить: §f/sbwcl status"
                            : "§c✘ OFF.§7 Tracking stopped, all mod chunks released.\n§7Verify: §f/sbwcl status");
        } else {
            send(
                    source,
                    ru
                            ? "§a✔ ВКЛЮЧЕНО.§7 Проверить загрузку: §f/sbwcl test"
                            : "§a✔ ON.§7 Verify chunk loading: §f/sbwcl test");
        }
        return 1;
    }

    // ===== Status =====

    private static int status(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        boolean ru = ru(source);
        MinecraftServer server = source.getServer();
        ServerLevel level = source.getLevel();
        boolean on = ChunkLoadingConfig.ENABLED.get();

        ChunkTicketManager manager = ChunkTicketManager.of(level);
        int tracked = ProjectileTracker.trackedCount();
        int active = manager.activeCount();
        int ticking = manager.tickingCount(level);
        int now = server.getTickCount();

        StringBuilder sb = new StringBuilder();
        sb.append("§6SBW ChunkLoad §7· ")
                .append(on ? (ru ? "§aВКЛЮЧЁН" : "§aON") : (ru ? "§cВЫКЛЮЧЕН" : "§cOFF"))
                .append('\n');

        if (!on) {
            sb.append(
                    ru
                            ? "§7Мод ничего не делает. Чанков держим: §f0§7 (все отпущены).\n"
                            : "§7The mod is idle. Chunks held: §f0§7 (all released).\n");
            sb.append(ru ? "§7Включить: §f/sbwcl on" : "§7Enable: §f/sbwcl on");
            send(source, sb);
            return 1;
        }

        sb.append(ru ? "§7Снарядов сейчас: §f" : "§7Projectiles now: §f")
                .append(tracked)
                .append('\n');
        sb.append(ru ? "§7Дронов в воздухе: §f" : "§7Drones airborne: §f")
                .append(com.pigeostudios.sbwchunkload.drone.DroneTracker.trackedCount())
                .append('\n');
        sb.append(ru ? "§7Чанков держим: §f" : "§7Chunks held: §f").append(active);
        if (active > 0) {
            sb.append(ru ? " §7· тикают: " : " §7· ticking: ")
                    .append(ticking == active ? "§a" : "§e")
                    .append(ticking)
                    .append("§7/§f")
                    .append(active);
            if (ticking == active) {
                sb.append(" §a✔");
            }
        }
        sb.append('\n');

        String last = ProjectileTracker.lastProjectileName();
        if (last == null) {
            sb.append(
                    ru
                            ? "§7Последний снаряд: §eещё не видел§7 — выстрелите и проверьте снова\n"
                            : "§7Last projectile: §enot seen yet§7 — shoot once and check again\n");
        } else {
            double seconds = Math.max(0, now - ProjectileTracker.lastProjectileTick()) / 20.0;
            sb.append(ru ? "§7Последний снаряд: §f" : "§7Last projectile: §f")
                    .append(last)
                    .append(" §7· ")
                    .append(seconds < 1 ? (ru ? "<1с" : "<1s") : fmtSeconds(seconds, ru))
                    .append(ru ? " назад\n" : " ago\n");
        }

        sb.append(ru ? "§7Обновлений трека: §f" : "§7Track updates: §f")
                .append(ProjectileTracker.updatesProcessed())
                .append(ru ? " §7· снято: §f" : " §7· removed: §f")
                .append(ProjectileTracker.removals())
                .append('\n');
        sb.append(ru ? "§7Доказать загрузку: §f/sbwcl test" : "§7Prove chunk loading: §f/sbwcl test");
        send(source, sb);
        return 1;
    }

    // ===== Real chunk-load test =====

    private static int startTest(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        boolean ru = ru(source);
        MinecraftServer server = source.getServer();
        int now = server.getTickCount();

        if (!ChunkLoadingConfig.ENABLED.get()) {
            send(
                    source,
                    ru ? "§cМод выключен.§7 Сначала: §f/sbwcl on" : "§cThe mod is off.§7 Enable first: §f/sbwcl on");
            return 0;
        }
        if (pendingTest != null) {
            send(
                    source,
                    ru
                            ? "§eПроверка уже идёт, подождите пару секунд."
                            : "§eA test is already running, wait a few seconds.");
            return 0;
        }
        if (now - lastTestStartTick < TEST_COOLDOWN) {
            double seconds = (TEST_COOLDOWN - (now - lastTestStartTick)) / 20.0;
            send(
                    source,
                    ru
                            ? "§eНе так часто: подождите " + fmtSeconds(seconds, true) + "."
                            : "§eToo often: wait " + fmtSeconds(seconds, false) + ".");
            return 0;
        }

        ServerLevel level = source.getLevel();
        ChunkPos origin = new ChunkPos(BlockPos.containing(source.getPosition()));
        int simulationDistance = server.getPlayerList().getSimulationDistance();
        int baseDistance = Math.min(24, Math.max(8, simulationDistance + 3));

        ChunkPos target = null;
        int usedDistance = baseDistance;
        boolean loadedBefore = true;
        boolean tickingBefore = true;

        // Prefer a chunk that is genuinely NOT loaded: that is the only way the
        // result proves anything. Try a few distances on both sides.
        outer:
        for (int extra : new int[] {0, 4, 8}) {
            for (int sign : new int[] {1, -1}) {
                int distance = baseDistance + extra;
                ChunkPos candidate = new ChunkPos(origin.x + sign * distance, origin.z);
                if (!level.getWorldBorder().isWithinBounds(candidate.getWorldPosition())) continue;
                if (!level.isLoaded(candidate.getWorldPosition())) {
                    target = candidate;
                    usedDistance = distance;
                    loadedBefore = false;
                    tickingBefore = false;
                    break outer;
                }
            }
        }

        if (target == null) {
            // Everything near the player is already loaded. Use the farthest
            // candidate and tell the truth: the test may be uninformative.
            target = new ChunkPos(origin.x + baseDistance, origin.z);
            usedDistance = baseDistance;
            loadedBefore = level.isLoaded(target.getWorldPosition());
            tickingBefore = loadedBefore && level.isPositionEntityTicking(target.getWorldPosition());
        }

        if (!level.getWorldBorder().isWithinBounds(target.getWorldPosition())) {
            send(
                    source,
                    ru
                            ? "§cРядом граница мира§7 — отойдите от края и повторите."
                            : "§cThe world border is near§7 — move away from the edge and retry.");
            return 0;
        }

        ChunkTicketManager.of(level).probeLoad(level, target.toLong(), now);
        LOGGER.info(
                "[test] probing chunk {},{} ({} chunks away), loadedBefore={}",
                target.x,
                target.z,
                usedDistance,
                loadedBefore);
        lastTestStartTick = now;
        pendingTest =
                new PendingTest(level, source, target, now, loadedBefore, tickingBefore, now + TEST_FIRST_CHECK, ru);

        String state =
                loadedBefore ? (ru ? "§eуже загружен" : "§ealready loaded") : (ru ? "§cне загружен" : "§cnot loaded");
        send(
                source,
                ru
                        ? "§6[Проверка] §fЧанк §e" + target.x + ", " + target.z
                                + " §7(" + usedDistance + " чанков от вас), сейчас " + state + "§7.\n"
                                + "§7Ставлю тикет и жду загрузку..."
                        : "§6[Test] §fChunk §e" + target.x + ", " + target.z
                                + " §7(" + usedDistance + " chunks away), now " + state + "§7.\n"
                                + "§7Placing a ticket and waiting for the chunk...");
        return 1;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || pendingTest == null) return;

        PendingTest test = pendingTest;
        int now = event.getServer().getTickCount();
        if (now < test.nextCheckTick) return;

        boolean loaded = test.level.isLoaded(test.pos.getWorldPosition());
        if (loaded) {
            boolean ticking = test.level.isPositionEntityTicking(test.pos.getWorldPosition());
            finishTest(test, now, loaded, ticking);
            return;
        }

        test.checks++;
        if (test.checks >= TEST_MAX_CHECKS) {
            finishTest(test, now, false, false);
        } else {
            test.nextCheckTick = now + TEST_RETRY_EVERY;
        }
    }

    private static void cancelPendingTest(int now) {
        if (pendingTest == null) return;
        PendingTest test = pendingTest;
        pendingTest = null;
        ChunkTicketManager.of(test.level).probeRelease(test.level, test.pos.toLong(), now);
    }

    private static void finishTest(PendingTest test, int now, boolean loaded, boolean ticking) {
        pendingTest = null;
        ChunkTicketManager.of(test.level).probeRelease(test.level, test.pos.toLong(), now);

        boolean ru = test.ru;
        String where = "§e" + test.pos.x + ", " + test.pos.z + "§7";
        String time = fmtSeconds((now - test.startTick) / 20.0, ru);
        LOGGER.info(
                "[test] chunk {},{}, before loaded={} ticking={} -> after loaded={} ticking={} ({} ticks)",
                test.pos.x,
                test.pos.z,
                test.loadedBefore,
                test.tickingBefore,
                loaded,
                ticking,
                now - test.startTick);

        if (test.loadedBefore && test.tickingBefore) {
            send(
                    test.source,
                    ru
                            ? "§e⚠ Чанк " + where + " уже тикал до проверки.\n"
                                    + "§7Проверка неинформативна — попробуйте в другом месте или дальше от базы."
                            : "§e⚠ Chunk " + where + " was already ticking before the test.\n"
                                    + "§7Not conclusive — try another place or farther from your base.");
            return;
        }
        if (loaded && ticking) {
            send(
                    test.source,
                    ru
                            ? "§a✔ РАБОТАЕТ§7 — доказано.\n"
                                    + "§7Чанк " + where + " был " + (test.loadedBefore ? "§eзагружен" : "§cне загружен")
                                    + "§7, теперь §aзагружен и тикает§7.\n"
                                    + "§7Мод реально прогружает чанки. Время: §f" + time + "§7."
                            : "§a✔ WORKS§7 — proven.\n"
                                    + "§7Chunk " + where + " was "
                                    + (test.loadedBefore ? "§ealready loaded" : "§cnot loaded")
                                    + "§7, now it is §aloaded and ticking§7.\n"
                                    + "§7The mod really loads chunks. Time: §f" + time + "§7.");
            return;
        }
        if (loaded) {
            send(
                    test.source,
                    ru
                            ? "§e⚠ Чанк загрузился, но не тикает.\n"
                                    + "§7Проверьте simulation-distance (сейчас §f"
                                    + test.level.getServer().getPlayerList().getSimulationDistance() + "§7)."
                            : "§e⚠ The chunk loaded but is not ticking.\n"
                                    + "§7Check simulation-distance (currently §f"
                                    + test.level.getServer().getPlayerList().getSimulationDistance() + "§7).");
            return;
        }
        send(
                test.source,
                ru
                        ? "§c✘ НЕ СРАБОТАЛО§7 за " + time + ".\n"
                                + "§7Причины: граница мира, другой мод блокирует загрузку\n"
                                + "§7или мод выключили во время проверки."
                        : "§c✘ DID NOT WORK§7 after " + time + ".\n"
                                + "§7Possible causes: world border, another mod blocks loading,\n"
                                + "§7or the mod was turned off during the test.");
    }

    // ===== Presets =====

    private static int modeHelp(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        boolean ru = ru(source);
        String current = currentPreset();
        StringBuilder sb = new StringBuilder();
        sb.append(ru ? "§6Режимы нагрузки §7· сейчас: " : "§6Load modes §7· current: ")
                .append(presetLabel(ru, current))
                .append('\n');
        sb.append(
                ru
                        ? "§alight §7— до §f256§7 чанков, упреждение §f×1.0§7. Слабый сервер, редкая стрельба.\n"
                        : "§alight §7— up to §f256§7 chunks, lookahead §f×1.0§7. Weak server, rare shooting.\n");
        sb.append(
                ru
                        ? "§anormal §7— до §f512§7 чанков, упреждение §f×1.5§7. Рекомендуется.\n"
                        : "§anormal §7— up to §f512§7 chunks, lookahead §f×1.5§7. Recommended.\n");
        sb.append(
                ru
                        ? "§amax §7— до §f2048§7 чанков, коридор §f2§7, упреждение §f×2.5§7. Плотная стрельба и ракеты.\n"
                        : "§amax §7— up to §f2048§7 chunks, corridor §f2§7, lookahead §f×2.5§7. Dense fire and rockets.\n");
        sb.append(
                ru
                        ? "§7Сменить: §f/sbwcl mode light§7 | §fnormal§7 | §fmax"
                        : "§7Change: §f/sbwcl mode light§7 | §fnormal§7 | §fmax");
        send(source, sb);
        return 1;
    }

    private static int preset(CommandContext<CommandSourceStack> ctx, String name) {
        CommandSourceStack source = ctx.getSource();
        boolean ru = ru(source);
        try {
            switch (name) {
                case "light" -> {
                    ConfigRegistry.set("smartChunkLoading", "true");
                    ConfigRegistry.set("adaptiveLookahead", "true");
                    ConfigRegistry.set("corridorWidth", "1");
                    ConfigRegistry.set("predictionMultiplier", "1.0");
                    ConfigRegistry.set("maxActiveTickets", "256");
                    ConfigRegistry.set("ticketIntervalTicks", "2");
                }
                case "max" -> {
                    ConfigRegistry.set("smartChunkLoading", "true");
                    ConfigRegistry.set("adaptiveLookahead", "true");
                    ConfigRegistry.set("corridorWidth", "2");
                    ConfigRegistry.set("predictionMultiplier", "2.5");
                    ConfigRegistry.set("maxActiveTickets", "2048");
                    ConfigRegistry.set("ticketIntervalTicks", "1");
                }
                default -> {
                    ConfigRegistry.set("smartChunkLoading", "true");
                    ConfigRegistry.set("adaptiveLookahead", "true");
                    ConfigRegistry.set("corridorWidth", "1");
                    ConfigRegistry.set("predictionMultiplier", "1.5");
                    ConfigRegistry.set("maxActiveTickets", "512");
                    ConfigRegistry.set("ticketIntervalTicks", "2");
                }
            }
        } catch (IllegalArgumentException | IllegalStateException ex) {
            sendFailure(source, ex.getMessage());
            return 0;
        }
        send(
                source,
                ru
                        ? "§a✔ Режим: " + presetLabel(true, name) + "§7. Применено сразу.\n§7Подробнее: §f/sbwcl mode"
                        : "§a✔ Mode: " + presetLabel(false, name)
                                + "§7. Applied immediately.\n§7Details: §f/sbwcl mode");
        return 1;
    }

    private static String presetLabel(boolean ru, String preset) {
        return switch (preset) {
            case "light" -> ru ? "§alight§7 (минимум нагрузки)" : "§alight§7 (low load)";
            case "max" -> ru ? "§amax§7 (максимум надёжности)" : "§amax§7 (max reliability)";
            case "normal" -> ru ? "§anormal§7 (баланс, рекомендуется)" : "§anormal§7 (balanced, recommended)";
            default -> ru ? "§eсвои настройки" : "§ecustom";
        };
    }

    private static String currentPreset() {
        int corridor = ChunkLoadingConfig.CORRIDOR_WIDTH.get();
        int maxTickets = ChunkLoadingConfig.MAX_ACTIVE_TICKETS.get();
        double multiplier = ChunkLoadingConfig.PREDICTION_MULTIPLIER.get();
        if (corridor == 1 && maxTickets == 256 && multiplier <= 1.05) return "light";
        if (corridor == 2 && maxTickets >= 2048 && multiplier >= 2.4) return "max";
        if (corridor == 1 && maxTickets == 512 && Math.abs(multiplier - 1.5) < 0.05) return "normal";
        return "custom";
    }

    // ===== Friendly settings =====

    private static int settings(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        boolean ru = ru(source);
        StringBuilder sb = new StringBuilder(ru ? "§6Настройки\n" : "§6Settings\n");
        sb.append(ru ? "§7Включён: " : "§7Enabled: ")
                .append(ChunkLoadingConfig.ENABLED.get() ? (ru ? "§aда" : "§ayes") : (ru ? "§cнет" : "§cno"))
                .append('\n');
        sb.append(ru ? "§7Режим: " : "§7Mode: ")
                .append(presetLabel(ru, currentPreset()))
                .append(ru ? " §7(менять: §f/sbwcl mode§7)\n" : " §7(change: §f/sbwcl mode§7)\n");
        sb.append(ru ? "§7Снаряды: §fSBW " : "§7Projectiles: §fSBW ")
                .append(onOff(ChunkLoadingConfig.TRACK_SBW.get(), ru))
                .append("§7 · §fTaCZ ")
                .append(onOff(ChunkLoadingConfig.TRACK_TACZ.get(), ru))
                .append("§7 · §fPointBlank ")
                .append(onOff(ChunkLoadingConfig.TRACK_POINTBLANK.get(), ru))
                .append(ru ? "§7 · §fаддоны " : "§7 · §faddons ")
                .append(onOff(ChunkLoadingConfig.TRACK_EXTRA_PROJECTILES.get(), ru))
                .append('\n');
        sb.append(ru ? "§7Максимум чанков сразу: §f" : "§7Max chunks at once: §f")
                .append(ChunkLoadingConfig.MAX_ACTIVE_TICKETS.get())
                .append(
                        ru
                                ? " §7(сколько чанков мод держит одновременно)\n"
                                : " §7(how many chunks the mod holds at once)\n");
        sb.append(ru ? "§7Упреждение: §f×" : "§7Lookahead: §f×")
                .append(trim(ChunkLoadingConfig.PREDICTION_MULTIPLIER.get()))
                .append(ru ? " §7(как далеко вперёд грузить)\n" : " §7(how far ahead to preload)\n");
        sb.append(ru ? "§7Ширина коридора: §f" : "§7Corridor width: §f")
                .append(ChunkLoadingConfig.CORRIDOR_WIDTH.get())
                .append(ru ? " §7(чанков по бокам от траектории)\n" : " §7(chunks beside the flight path)\n");
        sb.append(ru ? "§7Отладка в лог: " : "§7Debug log: ")
                .append(onOff(ChunkLoadingConfig.DEBUG.get(), ru))
                .append('\n');
        sb.append(ru ? "§7Изменить: §f/sbwcl set <ключ> <значение>\n" : "§7Change: §f/sbwcl set <key> <value>\n");
        sb.append(ru ? "§7Все ключи: §f/sbwcl advanced" : "§7All keys: §f/sbwcl advanced");
        send(source, sb);
        return 1;
    }

    private static int advanced(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        boolean ru = ru(source);
        StringBuilder sb =
                new StringBuilder(ru ? "§6Все настройки §7(для продвинутых)\n" : "§6All settings §7(advanced)\n");
        for (ConfigSetting setting : ConfigRegistry.all()) {
            sb.append("  ").append(setting.shortLine()).append('\n');
        }
        sb.append(ru ? "§7Изменить: §f/sbwcl set <ключ> <значение>\n" : "§7Change: §f/sbwcl set <key> <value>\n");
        sb.append(ru ? "§7Описание: §f/sbwcl info <ключ>" : "§7Description: §f/sbwcl info <key>");
        send(source, sb);
        return 1;
    }

    private static int integrations(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        boolean ru = ru(source);
        StringBuilder sb = new StringBuilder(ru ? "§6Интеграции\n" : "§6Integrations\n");
        sb.append("§7Superb Warfare: ")
                .append(yesNo(ProjectileClassifier.sbwPresent(), true, ru))
                .append(ru ? " §7(обязателен)\n" : " §7(required)\n");
        sb.append("§7TaCZ: ")
                .append(yesNo(ProjectileClassifier.taczPresent(), false, ru))
                .append(ru ? " §7(опционально)\n" : " §7(optional)\n");
        sb.append("§7Point Blank: ")
                .append(yesNo(ProjectileClassifier.pointblankPresent(), false, ru))
                .append(ru ? " §7(опционально)\n" : " §7(optional)\n");
        sb.append(ru ? "§7Своих классов аддонов: §f" : "§7Custom addon classes: §f")
                .append(ProjectileClassifier.extraClassCount());
        send(source, sb);
        return 1;
    }

    // ===== Raw key access (advanced) =====

    private static CompletableFuture<Suggestions> suggestKeys(
            CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        return SharedSuggestionProvider.suggest(KEYS, builder);
    }

    private static CompletableFuture<Suggestions> suggestValues(
            CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        ConfigSetting setting = ConfigRegistry.find(StringArgumentType.getString(ctx, "key"));
        if (setting == null) return builder.buildFuture();
        return SharedSuggestionProvider.suggest(setting.suggestions(), builder);
    }

    private static int info(CommandContext<CommandSourceStack> ctx) {
        String key = StringArgumentType.getString(ctx, "key");
        ConfigSetting setting;
        try {
            setting = ConfigRegistry.require(key);
        } catch (IllegalArgumentException ex) {
            sendFailure(ctx.getSource(), ex.getMessage());
            return 0;
        }
        send(ctx.getSource(), setting.describe());
        return 1;
    }

    private static int set(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        boolean ru = ru(source);
        String key = StringArgumentType.getString(ctx, "key");
        String raw = StringArgumentType.getString(ctx, "value");

        ConfigSetting setting;
        try {
            setting = ConfigRegistry.set(key, raw);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            sendFailure(source, ex.getMessage());
            return 0;
        }

        if ("enabled".equals(setting.normalizedKey()) && !ChunkLoadingConfig.ENABLED.get()) {
            cancelPendingTest(source.getServer().getTickCount());
            ProjectileTracker.releaseAll(source.getServer());
        }

        send(
                source,
                "§a✔ §f" + setting.key() + " §7= §f" + setting.current() + (ru ? "§7. Применено." : "§7. Applied."));
        return 1;
    }

    private static int reset(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        boolean ru = ru(source);
        String key = StringArgumentType.getString(ctx, "key");

        ConfigSetting setting;
        try {
            setting = ConfigRegistry.reset(key);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            sendFailure(source, ex.getMessage());
            return 0;
        }

        if ("enabled".equals(setting.normalizedKey()) && !ChunkLoadingConfig.ENABLED.get()) {
            cancelPendingTest(source.getServer().getTickCount());
            ProjectileTracker.releaseAll(source.getServer());
        }

        send(source, "§a✔ §f" + setting.key() + (ru ? " §7сброшен к §f" : " §7reset to §f") + setting.current());
        return 1;
    }

    private static int resetAll(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        boolean ru = ru(source);
        try {
            ConfigRegistry.resetAll();
        } catch (IllegalArgumentException | IllegalStateException ex) {
            sendFailure(source, ex.getMessage());
            return 0;
        }
        if (!ChunkLoadingConfig.ENABLED.get()) {
            cancelPendingTest(source.getServer().getTickCount());
            ProjectileTracker.releaseAll(source.getServer());
        }
        send(
                source,
                ru ? "§a✔ Все настройки сброшены к значениям по умолчанию." : "§a✔ All settings reset to defaults.");
        return 1;
    }

    // ===== Helpers =====

    /** Russian for Russian clients; English for everything else and console. */
    private static boolean ru(CommandSourceStack source) {
        return isRu(source);
    }

    static boolean isRu(CommandSourceStack source) {
        return source.getEntity() instanceof ServerPlayer player && isRu(player);
    }

    static boolean isRu(ServerPlayer player) {
        String language = player.getLanguage();
        return language != null && language.toLowerCase(Locale.ROOT).startsWith("ru");
    }

    private static void send(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal(PREFIX + text), false);
    }

    private static void send(CommandSourceStack source, StringBuilder text) {
        send(source, text.toString());
    }

    private static void sendFailure(CommandSourceStack source, String text) {
        source.sendFailure(Component.literal(PREFIX + "§c" + text));
    }

    private static String yesNo(boolean present, boolean required, boolean ru) {
        if (present) return ru ? "§a✔ найден" : "§a✔ found";
        return required ? (ru ? "§c✘ НЕ найден" : "§c✘ NOT found") : (ru ? "§7○ не установлен" : "§7○ not installed");
    }

    private static String onOff(boolean value, boolean ru) {
        if (value) return ru ? "§aвкл" : "§aon";
        return ru ? "§cвыкл" : "§coff";
    }

    private static String trim(double value) {
        if (Math.abs(value - Math.rint(value)) < 0.001) {
            return String.valueOf((int) Math.rint(value));
        }
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String fmtSeconds(double seconds, boolean ru) {
        return String.format(Locale.ROOT, "%.1f", seconds) + (ru ? "с" : "s");
    }

    /** State of one live /sbwcl test. Server thread only. */
    private static final class PendingTest {
        final ServerLevel level;
        final CommandSourceStack source;
        final ChunkPos pos;
        final int startTick;
        final boolean loadedBefore;
        final boolean tickingBefore;
        final boolean ru;
        int nextCheckTick;
        int checks;

        PendingTest(
                ServerLevel level,
                CommandSourceStack source,
                ChunkPos pos,
                int startTick,
                boolean loadedBefore,
                boolean tickingBefore,
                int nextCheckTick,
                boolean ru) {
            this.level = level;
            this.source = source;
            this.pos = pos;
            this.startTick = startTick;
            this.loadedBefore = loadedBefore;
            this.tickingBefore = tickingBefore;
            this.nextCheckTick = nextCheckTick;
            this.ru = ru;
        }
    }
}
