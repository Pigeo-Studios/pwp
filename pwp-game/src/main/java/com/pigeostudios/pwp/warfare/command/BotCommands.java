package com.pigeostudios.pwp.warfare.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.pigeostudios.pwp.warfare.bots.BotBehavior;
import com.pigeostudios.pwp.warfare.bots.BotFire;
import com.pigeostudios.pwp.warfare.bots.BotOrders;
import com.pigeostudios.pwp.warfare.bots.BotRules;
import com.pigeostudios.pwp.warfare.bots.BotService;
import com.pwp.api.admin.AuditTrail;
import com.pwp.coreclient.network.data.AdminAudit;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /pwpbot} — фолбэк вкладки «Боты» админ-панели (консоль, op): {@code add <n> [auto|blue|red]},
 * {@code remove [n]}, {@code mode <задача> [all|blue|red]}, {@code slots|chaos|look|save <true|false>}, {@code fire <off|enemy|air>},
 * {@code <приказ> [all|blue|red]}.
 */
public final class BotCommands {
    private static final String[] TEAMS = {"all", "blue", "red"};

    private BotCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = Commands.literal("pwpbot")
                .requires(s -> s.getEntity() instanceof net.minecraft.world.entity.player.Player
                        ? com.pwp.api.security.PwpPermissions.has(s, com.pwp.api.security.StaffPerm.BOTS)
                        : s.hasPermission(2))
                .then(Commands.literal("add")
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, BotRules.MAX_BOTS))
                                .executes(ctx -> add(ctx, "AUTO"))
                                .then(Commands.argument("team", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                                new String[] {"auto", "blue", "red"}, b))
                                        .executes(ctx -> add(ctx, team(ctx, "AUTO"))))))
                .then(Commands.literal("remove")
                        .executes(ctx -> remove(ctx, 0))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, BotRules.MAX_BOTS))
                                .executes(ctx -> remove(ctx, IntegerArgumentType.getInteger(ctx, "count")))))
                .then(Commands.literal("mode")
                        .then(Commands.argument("behavior", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        Arrays.stream(BotBehavior.values()).map(BotBehavior::id), b))
                                .executes(ctx -> mode(ctx, "ALL"))
                                .then(Commands.argument("team", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(TEAMS, b))
                                        .executes(ctx -> mode(ctx, team(ctx, "ALL"))))))
                .then(Commands.literal("slots")
                        .then(Commands.argument("on", BoolArgumentType.bool()).executes(ctx -> toggle(ctx, "slots"))))
                .then(Commands.literal("chaos")
                        .then(Commands.argument("on", BoolArgumentType.bool()).executes(ctx -> toggle(ctx, "chaos"))))
                .then(Commands.literal("look")
                        .then(Commands.argument("on", BoolArgumentType.bool()).executes(ctx -> toggle(ctx, "look"))))
                .then(Commands.literal("save")
                        .then(Commands.argument("on", BoolArgumentType.bool()).executes(ctx -> toggle(ctx, "save"))))
                .then(Commands.literal("party")
                        .then(Commands.argument("on", BoolArgumentType.bool()).executes(ctx -> toggle(ctx, "party"))))
                .then(Commands.literal("fire")
                        .then(Commands.argument("mode", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        Arrays.stream(BotFire.values()).map(BotFire::id), b))
                                .executes(BotCommands::fire)));
        for (BotOrders.Order order : BotOrders.Order.values()) {
            root.then(Commands.literal(order.id())
                    .executes(ctx -> order(ctx, order, "ALL"))
                    .then(Commands.argument("team", StringArgumentType.word())
                            .suggests((c, b) -> SharedSuggestionProvider.suggest(TEAMS, b))
                            .executes(ctx -> order(ctx, order, team(ctx, "ALL")))));
        }
        dispatcher.register(root);
    }

    /** ALL/AUTO, BLUE или RED; непонятное — {@code fallback}. */
    private static String team(CommandContext<CommandSourceStack> ctx, String fallback) {
        String team = StringArgumentType.getString(ctx, "team").toUpperCase(Locale.ROOT);
        return team.equals("BLUE") || team.equals("RED") ? team : fallback;
    }

    private static int add(CommandContext<CommandSourceStack> ctx, String team) {
        int count = IntegerArgumentType.getInteger(ctx, "count");
        return done(
                ctx,
                "bots.add",
                count + " " + team,
                BotService.add(ctx.getSource().getServer(), count, team));
    }

    private static int remove(CommandContext<CommandSourceStack> ctx, int count) {
        return done(
                ctx,
                "bots.remove",
                count == 0 ? "all" : String.valueOf(count),
                BotService.remove(ctx.getSource().getServer(), count));
    }

    private static int mode(CommandContext<CommandSourceStack> ctx, String team) {
        String id = StringArgumentType.getString(ctx, "behavior");
        BotBehavior behavior = BotBehavior.byId(id);
        ServerPlayer player = ctx.getSource().getPlayer();
        // «за мной» без игрока-источника (консоль) идти не за кем
        if (behavior == null || behavior == BotBehavior.FOLLOW && player == null) {
            return done(ctx, "bots.config", id, "pwpwarfare.bots.error.behavior");
        }
        var s = BotService.settings();
        BotBehavior blue = team.equals("RED") ? s.blue() : behavior;
        BotBehavior red = team.equals("BLUE") ? s.red() : behavior;
        return done(ctx, "bots.config", id + " " + team, BotService.configure(player, s.withTasks(blue, red)));
    }

    private static int toggle(CommandContext<CommandSourceStack> ctx, String key) {
        boolean on = BoolArgumentType.getBool(ctx, "on");
        var s = BotService.settings();
        var next =
                switch (key) {
                    case "slots" -> s.withSlots(on);
                    case "chaos" -> s.withChaos(on);
                    case "save" -> s.withSaveStats(on);
                    case "party" -> s.withPartyBots(on);
                    default -> s.withLook(on);
                };
        return done(
                ctx,
                "bots.config",
                key + "=" + on,
                BotService.configure(ctx.getSource().getPlayer(), next));
    }

    private static int fire(CommandContext<CommandSourceStack> ctx) {
        String id = StringArgumentType.getString(ctx, "mode");
        BotFire mode = BotFire.byId(id);
        if (mode == null) return done(ctx, "bots.config", "fire " + id, "pwpwarfare.bots.error.behavior");
        var next = BotService.settings().withFire(mode);
        return done(
                ctx,
                "bots.config",
                "fire " + id,
                BotService.configure(ctx.getSource().getPlayer(), next));
    }

    private static int order(CommandContext<CommandSourceStack> ctx, BotOrders.Order order, String team) {
        CommandSourceStack src = ctx.getSource();
        String error = BotOrders.run(src.getServer(), src.getPlayer(), order, team, src::sendSystemMessage);
        return done(ctx, "bots.order", order.id() + " " + team, error);
    }

    private static int done(CommandContext<CommandSourceStack> ctx, String action, String details, String error) {
        CommandSourceStack src = ctx.getSource();
        AdminAudit.recordSource(
                src, action, details, error == null ? AuditTrail.Result.OK : AuditTrail.Result.FAILED, error);
        if (error != null) {
            src.sendFailure(Component.translatable(error));
            return 0;
        }
        src.sendSuccess(() -> Component.translatable("pwpwarfare.bots.done"), false);
        return 1;
    }
}
