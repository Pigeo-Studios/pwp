package com.pwp.coreserver.staff;

import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.security.StaffPermsSync;
import com.pwp.api.staff.StaffAction;
import com.pwp.api.staff.StaffActions;
import com.pwp.api.staff.StaffContext;
import com.pwp.api.staff.StaffField;
import com.pwp.coreserver.community.ChatGuard;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Встроенные действия персонала pwp-core (docs/STAFF_PLAN.md §5–7): предупреждение, мут чата и голоса, кик, бан,
 * разбан, заметка, телепорт и наблюдение, объявление, роль, выдача и отзыв, таблица прав. Каждое — одна
 * регистрация: панель, команда и журнал появляются сами. Матчевые действия регистрирует warfare.
 */
public final class CoreStaffActions {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(CoreStaffActions.class);
    public static final String ERR_PLAYER = "pwp_core.staff.error.player";
    public static final String ERR_NOT_VERIFIED = "pwp_core.staff.error.not_verified";
    public static final String ERR_DEVICE_UNKNOWN = "pwp_core.staff.error.device_unknown";
    public static final String ERR_OFFLINE = "pwp_core.admin.mod.error.offline";
    public static final String ERR_RANK = "pwp_core.admin.mod.error.rank";
    public static final String ERR_SELF = "pwp_core.admin.mod.error.self";
    public static final String ERR_CORE = "pwp_core.admin.error.core_down";
    public static final String ERR_CONSOLE = "pwp_core.staff.error.console";
    public static final String ERR_UNAVAILABLE = "pwp_core.admin.mod.error.unavailable";

    /** Виды выдачи; право — {@link #grantPerm}. */
    public static final List<String> GRANT_KINDS = List.of("cosmetic", "coins", "xp", "support");

    public static final List<String> ROLES = List.of("user", "helper", "moderator", "admin", "owner");

    private CoreStaffActions() {}

    private static CompletableFuture<String> ok() {
        return CompletableFuture.completedFuture(null);
    }

    private static CompletableFuture<String> err(String key) {
        return CompletableFuture.completedFuture(key);
    }

    /** Ошибка ответа core: null — успех, текст core — отказ, нет ответа — «core недоступен». */
    static String coreError(JsonObject r) {
        if (CoreApi.isSuccess(r)) return null;
        if (r != null && r.has("error") && r.get("error").isJsonPrimitive())
            return r.get("error").getAsString();
        return ERR_CORE;
    }

    /** Право по сроку мута: «навсегда» и мусор (0) — старшее право ({@link StaffPerm#forMute}). */
    static int muteMinutes(String duration) {
        return (int) Math.min(Integer.MAX_VALUE, StaffPerm.durationMinutes(duration));
    }

    public static StaffPerm grantPerm(String kind) {
        return switch (kind == null ? "" : kind) {
            case "coins", "xp" -> StaffPerm.GRANT_CURRENCY;
            case "support" -> StaffPerm.GRANT_SUPPORT;
            default -> StaffPerm.GRANT_COSMETIC;
        };
    }

    public static StaffPerm rolePerm(String role) {
        return AccessLevel.fromRole(role).atLeast(AccessLevel.ADMIN)
                ? StaffPerm.STAFF_ROLES
                : StaffPerm.STAFF_ROLES_JUNIOR;
    }

    /** Уведомить игрока, если он здесь (главный поток). */
    private static void tell(StaffContext ctx, String name, Component msg) {
        ctx.server().execute(() -> {
            ServerPlayer p = ctx.online(name);
            if (p != null) p.sendSystemMessage(msg);
        });
    }

    /**
     * Цель по нику (без учёта регистра) не старше исполнителя: в сети — по её уровню, вне сети — op и роль из core
     * (core не ответил — отказ). {@code then} получает uuid проверенной цели и выполняется на серверном потоке.
     */
    private static CompletableFuture<String> withTarget(
            StaffContext ctx, Function<String, CompletableFuture<String>> then) {
        return ctx.uuidOf(ctx.target())
                .thenComposeAsync(
                        uuid -> {
                            if (uuid == null) return err(ERR_PLAYER);
                            return ctx.rankError(uuid).thenCompose(rank -> rank != null ? err(rank) : then.apply(uuid));
                        },
                        ctx.server());
    }

    /** Наказание с проверкой цели и записью в историю core (номер дела). */
    private static CompletableFuture<String> punish(
            StaffContext ctx, String type, Integer minutes, Runnable effect, Component notice) {
        return withTarget(ctx, uuid -> record(ctx, uuid, type, minutes, effect, notice));
    }

    /** Цель уже проверена: эффект и уведомление — на серверном потоке, затем запись в историю core. */
    private static CompletableFuture<String> record(
            StaffContext ctx, String uuid, String type, Integer minutes, Runnable effect, Component notice) {
        String name = ctx.target();
        String reason = ctx.text("reason", "-");
        String category = ctx.str("template");
        return ctx.server()
                .submit(() -> {
                    if (effect != null) effect.run();
                    if (notice != null) tell(ctx, name, notice);
                    return uuid;
                })
                .thenCompose(u -> CoreApi.isConfigured()
                        ? CoreApi.recordPunishment(u, type, reason, ctx.actorUuid(), minutes, category)
                                .thenApply(r -> (String) null)
                        : ok());
    }

    public static void register() {
        StaffActions.register(StaffAction.builder("warn", StaffPerm.PLAYER_WARN)
                .player()
                .field(StaffField.template("template"))
                .reason(false)
                .handle(ctx -> punish(
                        ctx,
                        "WARN",
                        null,
                        null,
                        Component.translatable("pwp_core.staff.notice.warn", ctx.text("reason", "-"))
                                .withStyle(ChatFormatting.GOLD))));

        // мут чата (волна 3): в базе core — общий на все серверы и после перезапуска; срок как у бана (BanDuration).
        // Единственный путь мута: панель F6, /staff, кнопка «Мут чата» модерации и /pwpmute идут сюда.
        StaffActions.register(StaffAction.builder("mute", StaffPerm.CHAT_MUTE_SHORT)
                .player()
                .field(StaffField.duration("duration"))
                .field(StaffField.template("template"))
                .reason(false)
                .permFor(a -> StaffPerm.forMute(muteMinutes(a.get("duration"))))
                .handle(ctx -> {
                    String duration = ctx.str("duration").toLowerCase(Locale.ROOT);
                    String reason = ctx.text("reason", "-");
                    long minutes = StaffPerm.durationMinutes(duration);
                    return withTarget(ctx, uuid -> {
                        if (!CoreApi.isConfigured()) return err(ERR_CORE);
                        return CoreApi.chatMute(uuid, duration, reason, ctx.actorUuid())
                                .thenCompose(r -> {
                                    String e = coreError(r);
                                    if (e != null) return err(e);
                                    JsonObject d = CoreApi.dataObject(r);
                                    long until = d != null && d.has("until")
                                            ? d.get("until").getAsLong()
                                            : 0;
                                    java.util.UUID id = java.util.UUID.fromString(uuid);
                                    Component notice = minutes <= 0
                                            ? Component.translatable("pwp_core.chat.muted_you_forever", reason)
                                            : Component.translatable("pwp_core.chat.muted_you", minutes, reason);
                                    return record(
                                            ctx,
                                            uuid,
                                            "MUTE",
                                            minutes <= 0 ? null : (int) Math.min(Integer.MAX_VALUE, minutes),
                                            () -> ChatGuard.apply(id, until),
                                            notice.copy().withStyle(ChatFormatting.RED));
                                });
                    });
                }));

        StaffActions.register(StaffAction.builder("unmute", StaffPerm.CHAT_MUTE_SHORT)
                .player()
                .reason(true)
                .handle(ctx -> ctx.uuidOf(ctx.target()).thenCompose(uuid -> {
                    if (uuid == null) return err(ERR_PLAYER);
                    if (!CoreApi.isConfigured()) return err(ERR_CORE);
                    return CoreApi.chatUnmute(uuid).thenApply(r -> {
                        String e = coreError(r);
                        if (e != null) return e;
                        java.util.UUID id = java.util.UUID.fromString(uuid);
                        ctx.server().execute(() -> {
                            ChatGuard.unmute(id);
                            ServerPlayer t = ctx.targetOnline();
                            if (t != null)
                                t.sendSystemMessage(Component.translatable("pwp_core.staff.notice.unmute")
                                        .withStyle(ChatFormatting.GREEN));
                        });
                        return null;
                    });
                })));

        StaffActions.register(StaffAction.builder("voice_mute", StaffPerm.VOICE_MUTE)
                .player()
                .field(StaffField.number("minutes", 1, com.pwp.api.security.ModerationInput.MUTE_MINUTES_MAX))
                .reason(false)
                .handle(ctx -> command(
                        ctx,
                        "pwpwarfare voicemute " + ctx.target() + " " + ctx.number("minutes") + " "
                                + ctx.text("reason", "-"))));

        StaffActions.register(StaffAction.builder("voice_unmute", StaffPerm.VOICE_MUTE)
                .player()
                .handle(ctx -> command(ctx, "pwpwarfare voiceunmute " + ctx.target())));

        // мультиаккаунт: исключение «один компьютер на двоих» на пару аккаунт–устройство (журнал действий — сам
        // execute)
        StaffActions.register(StaffAction.builder("multi_exempt", StaffPerm.ANTICHEAT_MANAGE)
                .player()
                .reason(false)
                .handle(ctx -> ctx.uuidOf(ctx.target()).thenCompose(uuid -> {
                    if (uuid == null) return err(ERR_PLAYER);
                    return CoreApi.multiExemption(uuid, ctx.text("reason", "")).thenApply(r -> {
                        String e = coreError(r);
                        if ("device unknown".equals(e)) return ERR_DEVICE_UNKNOWN;
                        return e;
                    });
                })));

        StaffActions.register(StaffAction.builder("kick", StaffPerm.PUNISH_KICK)
                .player()
                .online()
                .field(StaffField.template("template"))
                .reason(false)
                .dangerous()
                .handle(ctx -> {
                    ServerPlayer t = ctx.targetOnline();
                    if (t == null) return err(ERR_OFFLINE);
                    String reason = ctx.text("reason", "-");
                    return punish(
                            ctx,
                            "KICK",
                            null,
                            () -> {
                                ServerPlayer v = ctx.targetOnline();
                                if (v != null)
                                    v.connection.disconnect(
                                            Component.translatable("pwp_core.staff.notice.kick", reason));
                            },
                            null);
                }));

        StaffActions.register(StaffAction.builder("ban", StaffPerm.PUNISH_BAN_TEMP)
                .player()
                .field(StaffField.duration("duration"))
                .field(StaffField.template("template"))
                .reason(false)
                .dangerous()
                .permFor(a -> StaffPerm.forBan(StaffPerm.durationMinutes(a.get("duration"))))
                .handle(ctx -> {
                    String reason = ctx.text("reason", "-");
                    String duration = ctx.str("duration").toLowerCase(Locale.ROOT);
                    // уровень исполнителя — как его видит мод (op + роль); core учтёт его только от сервера по ключу
                    String actorLevel =
                            ctx.actor() == null ? null : ctx.actorLevel().name();
                    return withTarget(ctx, uuid -> CoreApi.banPlayer(
                                    ctx.target(), reason, duration, ctx.actorUuid(), actorLevel, ctx.str("template"))
                            .thenApply(r -> {
                                String e = coreError(r);
                                if (e == null) {
                                    ctx.server().execute(() -> {
                                        ServerPlayer v = ctx.targetOnline();
                                        if (v != null) {
                                            v.connection.disconnect(Component.translatable(
                                                    "pwp_core.staff.notice.ban", reason, duration));
                                        }
                                    });
                                }
                                return e;
                            }));
                }));

        StaffActions.register(StaffAction.builder("unban", StaffPerm.PUNISH_REVOKE)
                .player()
                .reason(true)
                .handle(ctx ->
                        CoreApi.unbanPlayer(ctx.target(), ctx.actorUuid()).thenApply(CoreStaffActions::coreError)));

        StaffActions.register(StaffAction.builder("note", StaffPerm.PLAYER_NOTE)
                .player()
                .field(StaffField.text("text", false))
                .handle(ctx -> ctx.uuidOf(ctx.target())
                        .thenCompose(uuid -> uuid == null
                                ? err(ERR_PLAYER)
                                : CoreApi.addStaffNote(uuid, ctx.text("text", ""), ctx.actorName())
                                        .thenApply(CoreStaffActions::coreError))));

        StaffActions.register(StaffAction.builder("teleport", StaffPerm.OBSERVE)
                .player()
                .online()
                .handle(ctx -> {
                    ServerPlayer me = ctx.actor();
                    if (me == null) return err(ERR_CONSOLE);
                    ServerPlayer t = ctx.targetOnline();
                    if (t == null) return err(ERR_OFFLINE);
                    if (t == me) return err(ERR_SELF);
                    me.teleportTo(t.serverLevel(), t.getX(), t.getY(), t.getZ(), t.getYRot(), t.getXRot());
                    return ok();
                }));

        StaffActions.register(StaffAction.builder("spectate", StaffPerm.OBSERVE)
                .player()
                .online()
                .handle(ctx -> {
                    ServerPlayer me = ctx.actor();
                    if (me == null) return err(ERR_CONSOLE);
                    return CompletableFuture.completedFuture(
                            com.pwp.coreclient.network.data.ModerationAction.watch(me, ctx.target()));
                }));

        StaffActions.register(StaffAction.builder("broadcast", StaffPerm.CHAT_BROADCAST)
                .field(StaffField.text("text", false))
                .handle(ctx -> {
                    Component msg = Component.translatable(
                                    "pwp_core.staff.notice.broadcast", ctx.actorName(), ctx.text("text", ""))
                            .withStyle(ChatFormatting.YELLOW);
                    for (ServerPlayer p :
                            new ArrayList<>(ctx.server().getPlayerList().getPlayers())) {
                        p.sendSystemMessage(msg);
                    }
                    return ok();
                }));

        StaffActions.register(StaffAction.builder("set_role", StaffPerm.STAFF_ROLES_JUNIOR)
                .player()
                .field(StaffField.choice("role", ROLES))
                .reason(false)
                .dangerous()
                .permFor(a -> rolePerm(a.get("role")))
                .handle(CoreStaffActions::setRole));

        StaffActions.register(StaffAction.builder("grant", StaffPerm.GRANT_COSMETIC)
                .player()
                .field(StaffField.choice("kind", GRANT_KINDS))
                .field(StaffField.catalog("item", true))
                .field(new StaffField("amount", StaffField.Type.NUMBER, -1_000_000, 1_000_000, null, true))
                .reason(false)
                .dangerous()
                .permFor(a -> grantPerm(a.get("kind")))
                .handle(ctx -> grant(ctx, false)));

        StaffActions.register(StaffAction.builder("revoke", StaffPerm.GRANT_COSMETIC)
                .player()
                .field(StaffField.choice("kind", List.of("cosmetic", "support")))
                .field(StaffField.catalog("item", true))
                .reason(false)
                .dangerous()
                .permFor(a -> grantPerm(a.get("kind")))
                .handle(ctx -> grant(ctx, true)));

        // «Передать выше» (номер — из очереди «Обращения»): на ступень выше исполнителя, с причиной; тот же путь core,
        // что у кнопки сайта (TicketClaim); «force» — дело ведёт другой: передать всё равно (F6 спрашивает
        // подтверждение, как сайт), в команде флажок можно не писать
        StaffActions.register(StaffAction.builder("ticket_escalate", StaffPerm.TICKETS_ESCALATE)
                .field(StaffField.number("ticket", 1, Long.MAX_VALUE / 2))
                .field(StaffField.flag("force"))
                .reason(false)
                .handle(ctx -> CoreApi.escalateReport(
                                ctx.number("ticket"),
                                ctx.actorName(),
                                ctx.actorLevel(),
                                ctx.text("reason", ""),
                                StaffField.on(ctx.str("force")))
                        .thenApply(r -> {
                            String rule = CoreApi.ticketError(r);
                            return rule != null ? rule : coreError(r);
                        })));

        // «Создать»: титул или нашивка без кода — имена на языках идут в каталог, выдача видит предмет сразу
        List<String> rarities = new ArrayList<>();
        for (com.pwp.api.cosmetics.CosmeticRules.Rarity r : com.pwp.api.cosmetics.CosmeticRules.Rarity.values()) {
            rarities.add(r.name());
        }
        StaffActions.register(StaffAction.builder("catalog_create", StaffPerm.CATALOG_EDIT)
                .field(StaffField.catalog("item", false))
                .field(StaffField.choice(
                        "slot",
                        List.of(com.pwp.api.cosmetics.CosmeticRules.TITLE, com.pwp.api.cosmetics.CosmeticRules.PATCH)))
                .field(StaffField.choice("rarity", rarities))
                .field(StaffField.line("name_ru", com.pwp.api.cosmetics.CatalogNames.TEXT_MAX, false))
                .field(StaffField.line("name_en", com.pwp.api.cosmetics.CatalogNames.TEXT_MAX, true))
                .field(StaffField.line("name_uk", com.pwp.api.cosmetics.CatalogNames.TEXT_MAX, true))
                .field(StaffField.catalog("icon", true))
                .field(StaffField.text("desc", true))
                .handle(CoreStaffActions::createItem));

        List<String> perms = new ArrayList<>();
        for (StaffPerm p : StaffPerm.values()) perms.add(p.id);
        StaffActions.register(StaffAction.builder("perm_set", StaffPerm.STAFF_PERMS)
                .field(StaffField.choice("perm", perms))
                .field(StaffField.choice("level", List.of("default", "HELPER", "MODERATOR", "ADMIN", "OWNER")))
                .dangerous()
                .handle(ctx -> {
                    String level = ctx.str("level");
                    return CoreApi.setStaffPermission(
                                    ctx.str("perm"), level.equals("default") ? "" : level, ctx.actorName())
                            .thenApply(r -> {
                                String e = coreError(r);
                                if (e == null) StaffPermsSync.refresh();
                                return e;
                            });
                }));
    }

    private static CompletableFuture<String> createItem(StaffContext ctx) {
        JsonObject names = new JsonObject();
        JsonObject name = new JsonObject();
        for (String l : List.of("ru", "en", "uk")) {
            String v = ctx.str("name_" + l).trim();
            if (!v.isEmpty()) name.addProperty(l, v);
        }
        names.add(com.pwp.api.cosmetics.CatalogNames.NAME, name);
        String desc = ctx.text("desc", "");
        if (!desc.isEmpty()) {
            JsonObject d = new JsonObject();
            d.addProperty("ru", desc);
            names.add(com.pwp.api.cosmetics.CatalogNames.DESC, d);
        }
        JsonObject b = new JsonObject();
        b.addProperty("skinId", ctx.str("item"));
        b.addProperty("slotType", ctx.str("slot"));
        b.addProperty("rarity", ctx.str("rarity"));
        b.addProperty("modelPath", ctx.str("icon"));
        b.addProperty("priceCoins", 0);
        b.add("names", names);
        return CoreApi.staffCreateItem(b).thenApply(r -> {
            String e = coreError(r);
            if (e == null) com.pwp.cosmetics.SkinCatalog.invalidate();
            return e;
        });
    }

    private static int parse(String s) {
        try {
            return Integer.parseInt(s == null ? "" : s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Существующая команда мода от имени исполнителя (её нет на этом сервере — «недоступно»). */
    private static CompletableFuture<String> command(StaffContext ctx, String command) {
        String root = command.substring(0, command.indexOf(' '));
        var dispatcher = ctx.server().getCommands().getDispatcher();
        if (dispatcher.getRoot().getChild(root) == null) return err(ERR_UNAVAILABLE);
        return withTarget(ctx, uuid -> {
            // журнал — запись staff.<id> из StaffActions; аудит прямых команд (CommandEvent) её не дублирует
            int r = com.pwp.coreclient.network.data.AdminAudit.withoutCommandAudit(() -> ctx.server()
                    .getCommands()
                    .performPrefixedCommand(ctx.source().withPermission(4), command));
            return r > 0 ? ok() : err("pwp_core.admin.mod.error.failed");
        });
    }

    /** Роль персонала: снять или выдать старшего — staff.roles; цель-старший тоже защищён правом. */
    private static CompletableFuture<String> setRole(StaffContext ctx) {
        String role = ctx.str("role");
        // право — на серверном потоке, до запросов (колбэки ниже идут на потоке HTTP)
        boolean senior = PwpPermissions.has(ctx.source(), StaffPerm.STAFF_ROLES);
        return ctx.uuidOf(ctx.target()).thenCompose(uuid -> {
            if (uuid == null) return err(ERR_PLAYER);
            return CoreApi.staffPlayerCard(uuid).thenCompose(card -> {
                String current = card != null
                                && card.has("data")
                                && card.getAsJsonObject("data").has("role")
                        ? card.getAsJsonObject("data").get("role").getAsString()
                        : "user";
                if (AccessLevel.fromRole(current).atLeast(AccessLevel.ADMIN) && !senior) {
                    return err(ERR_RANK);
                }
                return CoreApi.setRole(uuid, role).thenApply(r -> {
                    String e = coreError(r);
                    if (e == null) {
                        ctx.server().execute(() -> {
                            PwpPermissions.setDbRole(UUID.fromString(uuid), AccessLevel.fromRole(role));
                            ServerPlayer p = ctx.server().getPlayerList().getPlayer(UUID.fromString(uuid));
                            if (p != null) com.pwp.coreclient.network.AccessSync.pushIfChanged(p);
                        });
                    }
                    // роль персонала — только проверенному аккаунту (AccountTrust): понятная причина вместо кода core
                    if (com.pwp.api.security.AccountTrust.NOT_VERIFIED.equals(e)) return ERR_NOT_VERIFIED;
                    return e;
                });
            });
        });
    }

    /** Выдача/отзыв через core: причина обязательна, повтор в ту же минуту не начисляет второй раз. */
    private static CompletableFuture<String> grant(StaffContext ctx, boolean revoke) {
        String kind = ctx.str("kind");
        String item = ctx.str("item");
        long amount = ctx.number("amount");
        if (kind.equals("cosmetic") && item.isEmpty()) return err("pwp_core.staff.error.item");
        if ((kind.equals("coins") || kind.equals("xp")) && amount == 0) return err("pwp_core.staff.error.amount");
        // «Поддержка PWP»: item — ступень 1…3, amount — месяцы (docs/SUPPORT.md)
        if (kind.equals("support")
                && !com.pwp.api.support.SupportRules.validTier((int) com.pwp.api.util.Parse.intOr(item, 0)))
            return err("pwp_core.staff.error.support_tier");
        if (kind.equals("support")
                && !com.pwp.api.support.SupportRules.validMonths((int) Math.max(-1, Math.min(99, amount))))
            return err("pwp_core.staff.error.support_months");
        return ctx.uuidOf(ctx.target()).thenCompose(uuid -> {
            if (uuid == null) return err(ERR_PLAYER);
            JsonObject b = new JsonObject();
            b.addProperty("kind", kind);
            b.addProperty("target", uuid);
            if (!item.isEmpty()) b.addProperty("item", item);
            if (amount != 0) b.addProperty("amount", amount);
            b.addProperty("reason", ctx.text("reason", "-"));
            b.addProperty("by", ctx.actorName());
            CompletableFuture<String> done;
            if (revoke) {
                done = CoreApi.staffRevoke(b).thenApply(CoreStaffActions::coreError);
            } else {
                String key = "staff-grant:" + ctx.actorName() + ":" + uuid + ":" + kind + ":" + item + ":" + amount
                        + ":" + (System.currentTimeMillis() / 60_000L);
                done = CoreApi.staffGrant(b, key).thenApply(CoreStaffActions::coreError);
            }
            // игрок в сети: титул/нашивку и скины перечитать сразу, иначе отозванный титул видят до перезахода
            return done.thenApply(error -> {
                if (error == null && kind.equals("cosmetic")) reloadLook(ctx, uuid);
                if (error == null && kind.equals("support")) reloadSupport(ctx, uuid);
                return error;
            });
        });
    }

    /** Игрок в сети: ступень поддержки перечитать сразу (значок, очередь, эффекты лобби), не ждать 2 мин. */
    private static void reloadSupport(StaffContext ctx, String uuid) {
        ctx.server().execute(() -> {
            try {
                ServerPlayer p = ctx.server().getPlayerList().getPlayer(java.util.UUID.fromString(uuid));
                if (p != null) com.pwp.coreclient.network.AccessSync.refresh(p);
            } catch (IllegalArgumentException e) {
                LOG.warn("Персонал: битый uuid {} после выдачи поддержки", uuid, e);
            }
        });
    }

    private static void reloadLook(StaffContext ctx, String uuid) {
        ctx.server().execute(() -> {
            ServerPlayer p;
            try {
                p = ctx.server().getPlayerList().getPlayer(java.util.UUID.fromString(uuid));
            } catch (IllegalArgumentException e) {
                LOG.warn("Персонал: битый uuid {} после выдачи", uuid, e);
                return;
            }
            if (p != null) com.pwp.cosmetics.CosmeticService.loadForPlayer(p);
        });
    }
}
