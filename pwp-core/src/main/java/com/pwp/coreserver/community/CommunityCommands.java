package com.pwp.coreserver.community;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.pwp.api.core.CoreApi;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.util.RequestGuard;
import com.pwp.api.util.ServerThread;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

/**
 * Команды публичного сервера (этап 10). Основной путь — GUI (пауза → «Пожаловаться», «Привязать Discord»;
 * F6), команды — фолбэк и для консоли:
 *
 * <ul>
 *   <li>{@code /report <ник> <причина> [подробности]} — жалоба
 *   <li>{@code /a <текст>} — админ-чат: видят только модераторы и выше на этом сервере
 *   <li>{@code /link} — код привязки Discord (в Discord: {@code /link <код>})
 *   <li>{@code /pwpchat reload} — перечитать фильтр чата (op 2+)
 * </ul>
 */
public final class CommunityCommands {
    private static final RequestGuard LINK_GUARD = new RequestGuard(10_000);

    private CommunityCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("report")
                .then(Commands.argument("player", StringArgumentType.word())
                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(
                                ctx.getSource().getServer().getPlayerNames(), b))
                        .then(Commands.argument("reason", StringArgumentType.word())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(ReportService.REASONS, b))
                                .executes(ctx -> report(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "player"),
                                        StringArgumentType.getString(ctx, "reason"),
                                        ""))
                                .then(Commands.argument("details", StringArgumentType.greedyString())
                                        .executes(ctx -> report(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "player"),
                                                StringArgumentType.getString(ctx, "reason"),
                                                StringArgumentType.getString(ctx, "details")))))));

        d.register(Commands.literal("a")
                .requires(s -> PwpPermissions.has(s, StaffPerm.CHAT_STAFF))
                .then(Commands.argument("message", StringArgumentType.greedyString())
                        .executes(ctx -> adminChat(ctx.getSource(), StringArgumentType.getString(ctx, "message")))));

        d.register(Commands.literal("link").executes(ctx -> link(ctx.getSource())));

        // примерить вид ствола (админ, этап 11): ствол в руке получает GunDisplayId — затем «Меню PWP» → Админ →
        // «Каталог скинов» → «Новый» с этим стволом в руке сохраняет скин ствола
        d.register(Commands.literal("pwpskin")
                .requires(s -> s.hasPermission(2))
                .then(Commands.literal("try")
                        .then(Commands.argument(
                                        "display", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                .executes(ctx -> trySkin(
                                        ctx.getSource(),
                                        net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "display")
                                                .toString()))))
                .then(Commands.literal("clear").executes(ctx -> trySkin(ctx.getSource(), "")))
                // проба отделки стволов (тест вида): /pwpskin finish <id> [износ 0..999] [узор 0..999], /pwpskin finish
                // off
                .then(Commands.literal("finish")
                        .then(Commands.literal("off").executes(ctx -> tryFinish(ctx.getSource(), "", 0, 0)))
                        .then(Commands.argument("id", StringArgumentType.word())
                                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                        java.util.Arrays.stream(com.pwp.api.cosmetics.GunFinish.values())
                                                .map(com.pwp.api.cosmetics.GunFinish::id),
                                        b))
                                .executes(ctx ->
                                        tryFinish(ctx.getSource(), StringArgumentType.getString(ctx, "id"), 0, 0))
                                .then(Commands.argument(
                                                "wear",
                                                com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 999))
                                        .executes(ctx -> tryFinish(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id"),
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(
                                                        ctx, "wear"),
                                                0))
                                        .then(Commands.argument(
                                                        "seed",
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.integer(
                                                                0, 999))
                                                .executes(ctx -> tryFinish(
                                                        ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "id"),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(
                                                                ctx, "wear"),
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(
                                                                ctx, "seed"))))))));

        // мут текстового чата (кнопка «Мут чата» в F6 → ModerationAction.ChatMute); op 2+
        d.register(Commands.literal("pwpmute")
                .requires(s -> PwpPermissions.has(s, StaffPerm.CHAT_MUTE_SHORT))
                .then(Commands.argument("player", net.minecraft.commands.arguments.EntityArgument.player())
                        .then(Commands.argument(
                                        "minutes",
                                        com.mojang.brigadier.arguments.IntegerArgumentType.integer(
                                                1, com.pwp.api.security.ModerationInput.MUTE_MINUTES_MAX))
                                .executes(ctx -> mute(ctx.getSource(), ctx, ""))
                                .then(Commands.argument("reason", StringArgumentType.greedyString())
                                        .executes(ctx -> mute(
                                                ctx.getSource(), ctx, StringArgumentType.getString(ctx, "reason")))))));
        d.register(Commands.literal("pwpchat")
                .requires(s -> PwpPermissions.has(s, StaffPerm.SERVER_SETTINGS))
                .then(Commands.literal("reload").executes(ctx -> {
                    int n = ChatGuard.reload();
                    com.pwp.coreclient.network.data.AdminAudit.recordSource(
                            ctx.getSource(), "chat.reload", "", com.pwp.api.admin.AuditTrail.Result.OK, null);
                    ctx.getSource().sendSuccess(() -> Component.translatable("pwp_core.chat.reloaded", n), true);
                    return n;
                })));
    }

    private static int mute(
            CommandSourceStack src, com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx, String reason)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer t = net.minecraft.commands.arguments.EntityArgument.getPlayer(ctx, "player");
        int minutes = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "minutes");
        String who = t.getGameProfile().getName() + " " + minutes + "m";
        // срок — тоже право: короткий мут у помощника, долгий — у модератора; старшего по роли не заткнуть
        StaffPerm perm = StaffPerm.forMute(minutes);
        boolean self = src.getEntity() != null && src.getEntity().getUUID().equals(t.getUUID());
        if (!PwpPermissions.has(src, perm)) {
            src.sendFailure(Component.translatable("pwp_core.admin.error.no_permission"));
            com.pwp.coreclient.network.data.AdminAudit.recordSource(
                    src, "chat.mute", who, com.pwp.api.admin.AuditTrail.Result.DENIED, perm.id);
            return 0;
        }
        if (!self && !PwpPermissions.level(src).outranks(PwpPermissions.level(t))) {
            src.sendFailure(Component.translatable("pwp_core.admin.mod.error.rank"));
            com.pwp.coreclient.network.data.AdminAudit.recordSource(
                    src, "chat.mute", who, com.pwp.api.admin.AuditTrail.Result.DENIED, "rank");
            return 0;
        }
        ChatGuard.mute(t.getUUID(), minutes);
        t.sendSystemMessage(Component.translatable("pwp_core.chat.muted_you", minutes, reason.isEmpty() ? "-" : reason)
                .withStyle(net.minecraft.ChatFormatting.RED));
        com.pwp.coreclient.network.data.AdminAudit.recordSource(
                src,
                "chat.mute",
                t.getGameProfile().getName() + " " + minutes + "m",
                com.pwp.api.admin.AuditTrail.Result.OK,
                null);
        src.sendSuccess(
                () -> Component.translatable(
                        "pwp_core.chat.muted_ok", t.getGameProfile().getName(), minutes),
                true);
        return 1;
    }

    private static int trySkin(CommandSourceStack src, String display) {
        ServerPlayer p = src.getPlayer();
        if (p == null) return 0;
        var stack = p.getMainHandItem();
        if (stack.isEmpty() || !stack.hasTag() || !stack.getTag().contains("GunId", 8)) {
            src.sendFailure(Component.translatable("pwp_core.skin.try.no_gun"));
            return 0;
        }
        var tag = stack.getTag();
        tag.remove(com.pwp.api.cosmetics.WeaponSkin.MARK_TAG);
        if (display.isEmpty()) tag.remove(com.pwp.api.cosmetics.WeaponSkin.DISPLAY_TAG);
        else tag.putString(com.pwp.api.cosmetics.WeaponSkin.DISPLAY_TAG, display);
        src.sendSuccess(
                () -> Component.translatable(
                        display.isEmpty() ? "pwp_core.skin.try.cleared" : "pwp_core.skin.try.set",
                        tag.getString("GunId"),
                        display),
                false);
        return 1;
    }

    /** Проба отделки на своих стволах до перезахода (op 2+, аудит). Пусто — убрать пробу. */
    private static int tryFinish(CommandSourceStack src, String id, int wear, int seed) {
        ServerPlayer p = src.getPlayer();
        if (p == null) return 0;
        com.pwp.api.cosmetics.GunFinish f = id.isEmpty() ? null : com.pwp.api.cosmetics.GunFinish.of(id);
        if (!id.isEmpty() && f == null) {
            src.sendFailure(Component.translatable("pwp_core.skin.finish.unknown", id));
            return 0;
        }
        com.pwp.cosmetics.WeaponSkinService.trialFinish(
                p.getUUID(), f == null ? null : new com.pwp.cosmetics.WeaponSkinService.FinishPick(f, wear, seed));
        com.pwp.cosmetics.WeaponSkinService.apply(p);
        com.pwp.coreclient.network.data.AdminAudit.recordSource(
                src, "skin.finish.try", id + " " + wear + " " + seed, com.pwp.api.admin.AuditTrail.Result.OK, null);
        src.sendSuccess(
                () -> f == null
                        ? Component.translatable("pwp_core.skin.finish.off")
                        : Component.translatable(
                                "pwp_core.skin.finish.set",
                                Component.translatable(f.langKey()),
                                com.pwp.api.cosmetics.ItemTraits.wearText(wear),
                                Component.translatable(com.pwp.api.cosmetics.ItemTraits.wear(wear)
                                        .langKey())),
                false);
        return 1;
    }

    private static int report(CommandSourceStack src, String target, String reason, String details) {
        ServerPlayer p = src.getPlayer();
        if (p == null) {
            src.sendFailure(Component.translatable("pwp_core.report.error.console"));
            return 0;
        }
        String err = ReportService.report(p, target, reason.toLowerCase(java.util.Locale.ROOT), clip(details));
        if (err != null) {
            src.sendFailure(Component.translatable(err));
            return 0;
        }
        return 1;
    }

    private static int adminChat(CommandSourceStack src, String message) {
        String name = src.getTextName();
        // все каналы чата — через ChatGuard (фильтр мата; модераторы без антиспама); консоль — как есть
        String text = src.getPlayer() == null ? clip(message) : ChatGuard.filter(src.getPlayer(), clip(message));
        if (text == null) return 0;
        MutableComponent line = Component.translatable("pwp_core.chat.admin_prefix")
                .withStyle(ChatFormatting.RED)
                .append(Component.literal(" " + name + ": ").withStyle(ChatFormatting.WHITE))
                .append(Component.literal(text).withStyle(ChatFormatting.GOLD));
        // персоналу — строкой чата PWP (канал «персонал», волна 3); консоли — текстом
        ServerPlayer from = src.getPlayer();
        for (ServerPlayer p : src.getServer().getPlayerList().getPlayers()) {
            if (!PwpPermissions.has(p, StaffPerm.CHAT_STAFF)) continue;
            if (from != null) com.pwp.coreserver.chat.ChatLines.send(p, com.pwp.api.chat.ChatChannel.STAFF, from, text);
            else
                com.pwp.coreserver.chat.ChatLines.sendRemote(
                        p, com.pwp.api.chat.ChatChannel.STAFF, null, name, text, null, 0);
        }
        src.getServer().sendSystemMessage(line);
        return 1;
    }

    private static int link(CommandSourceStack src) {
        ServerPlayer p = src.getPlayer();
        if (p == null) return 0;
        boolean started = ServerThread.guardedForPlayer(
                LINK_GUARD, "discord.link", p, () -> CoreApi.discordCode(p.getStringUUID()), (online, resp) -> {
                    if (!CoreApi.isSuccess(resp) || !resp.has("data")) {
                        online.sendSystemMessage(
                                Component.translatable("pwp_core.link.error").withStyle(ChatFormatting.RED));
                        return;
                    }
                    String code = resp.getAsJsonObject("data").get("code").getAsString();
                    online.sendSystemMessage(Component.translatable(
                                    "pwp_core.link.code",
                                    Component.literal(code).withStyle(s -> s.withColor(ChatFormatting.AQUA)
                                            .withBold(true)
                                            .withClickEvent(new ClickEvent(
                                                    ClickEvent.Action.COPY_TO_CLIPBOARD, "/link " + code))
                                            .withHoverEvent(new HoverEvent(
                                                    HoverEvent.Action.SHOW_TEXT,
                                                    Component.translatable("pwp_core.link.copy")))))
                            .withStyle(ChatFormatting.GREEN));
                });
        if (!started)
            p.sendSystemMessage(Component.translatable("pwp_core.link.wait").withStyle(ChatFormatting.YELLOW));
        return 1;
    }

    private static String clip(String s) {
        String t = s == null ? "" : s.replaceAll("\\p{Cntrl}", " ").trim();
        return t.length() > 200 ? t.substring(0, 200) : t;
    }
}
