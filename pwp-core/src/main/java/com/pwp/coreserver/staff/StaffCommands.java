package com.pwp.coreserver.staff;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.pwp.api.moderation.PunishTemplates;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.staff.StaffAction;
import com.pwp.api.staff.StaffActions;
import com.pwp.api.staff.StaffField;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Команды-фолбэк из реестра действий персонала: {@code /pwp staff <действие> <поля…>} (подсказки по полям: ники,
 * варианты, шаблоны, сроки) и {@code /pwp help} — действия, доступные роли, с порядком полей. Основной путь —
 * панель F6 «Персонал»; исполнение у обоих одно ({@link StaffActions#execute}).
 */
public final class StaffCommands {
    private StaffCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        // на корень /pwp требований не вешать: его же регистрируют лобби и warfare, первое requires закрыло бы всё
        dispatcher.register(Commands.literal("pwp")
                .then(Commands.literal("help").executes(ctx -> help(ctx.getSource())))
                .then(Commands.literal("staff")
                        .requires(s -> PwpPermissions.level(s).isStaff())
                        .executes(ctx -> help(ctx.getSource()))
                        .then(Commands.argument("action", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(visibleIds(c.getSource()), b))
                                .executes(ctx -> run(ctx.getSource(), StringArgumentType.getString(ctx, "action"), ""))
                                .then(Commands.argument("args", StringArgumentType.greedyString())
                                        .suggests((c, b) -> suggestArgs(
                                                c.getSource(), StringArgumentType.getString(c, "action"), b))
                                        .executes(ctx -> run(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "action"),
                                                StringArgumentType.getString(ctx, "args")))))));
    }

    private static List<String> visibleIds(CommandSourceStack s) {
        return StaffActions.visibleTo(PwpPermissions.level(s)).stream()
                .map(a -> a.id)
                .toList();
    }

    /** Разбор аргументов по порядку полей: последнее текстовое поле забирает хвост с пробелами. */
    static Map<String, String> parse(StaffAction a, String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        String rest = raw == null ? "" : raw.trim();
        for (StaffField f : a.fields) {
            if (rest.isEmpty()) break;
            if (f.greedy()) {
                out.put(f.name(), rest);
                rest = "";
                break;
            }
            int sp = rest.indexOf(' ');
            String tok = sp < 0 ? rest : rest.substring(0, sp);
            // необязательный флажок можно не писать: слово не из его вариантов — следующему полю
            if (f.skips(tok)) continue;
            rest = sp < 0 ? "" : rest.substring(sp + 1).trim();
            // «-» — пропустить необязательное поле (шаблон, предмет)
            if (!tok.equals("-")) out.put(f.name(), f.type() == StaffField.Type.LINE ? tok.replace('_', ' ') : tok);
        }
        return out;
    }

    private static int run(CommandSourceStack src, String id, String raw) {
        StaffAction a = StaffActions.get(id);
        if (a == null) {
            src.sendFailure(Component.translatable(StaffActions.ERR_UNKNOWN));
            return 0;
        }
        java.util.Map<String, String> parsed = parse(a, raw);
        String target = parsed.getOrDefault("target", "");
        StaffActions.execute(src, id, parsed, (error, details) -> {
            if (error == null) {
                // «Готово: Мут чата BOT_03» — без сырых «minutes=10 reason=…»: они в журнале
                src.sendSuccess(
                        () -> Component.translatable("pwp_core.staff.done", Component.translatable(a.langKey()), target)
                                .withStyle(ChatFormatting.GREEN),
                        true);
            } else {
                Object[] args = StaffActions.errorArgs(error, details).stream()
                        .map(k -> (Object) Component.translatableWithFallback(k, k.substring(k.lastIndexOf('.') + 1)))
                        .toArray();
                src.sendFailure(Component.translatable(error, args));
            }
        });
        return 1;
    }

    private static int help(CommandSourceStack src) {
        List<StaffAction> list = StaffActions.visibleTo(PwpPermissions.level(src));
        src.sendSuccess(
                () -> Component.translatable(
                                "pwp_core.staff.help.header",
                                Component.translatable("pwp_core.staff.role."
                                        + PwpPermissions.level(src).dbRole()))
                        .withStyle(ChatFormatting.GOLD),
                false);
        if (list.isEmpty()) {
            src.sendSuccess(() -> Component.translatable("pwp_core.staff.help.none"), false);
            return 1;
        }
        for (StaffAction a : list) {
            MutableComponent line = Component.literal("/pwp staff " + a.id).withStyle(ChatFormatting.YELLOW);
            for (StaffField f : a.fields) {
                line.append(Component.literal(" " + (f.optional() ? "[" : "<")))
                        .append(Component.translatable(f.langKey()))
                        .append(Component.literal(f.optional() ? "]" : ">"));
            }
            line.append(Component.literal(" — ").withStyle(ChatFormatting.GRAY))
                    .append(Component.translatable(a.langKey()).withStyle(ChatFormatting.GRAY));
            src.sendSuccess(() -> line, false);
        }
        return 1;
    }

    /** Подсказка следующего поля по уже набранным словам. */
    private static CompletableFuture<Suggestions> suggestArgs(CommandSourceStack src, String id, SuggestionsBuilder b) {
        StaffAction a = StaffActions.get(id);
        if (a == null) return b.buildFuture();
        String typed = b.getRemaining();
        int lastSpace = typed.lastIndexOf(' ');
        int index = typed.isBlank() ? 0 : typed.trim().split(" +").length - (typed.endsWith(" ") ? 0 : 1);
        if (index >= a.fields.size()) return b.buildFuture();
        StaffField f = a.fields.get(index);
        SuggestionsBuilder at = b.createOffset(b.getStart() + lastSpace + 1);
        List<String> options = new ArrayList<>();
        switch (f.type()) {
            case PLAYER -> options.addAll(List.of(src.getServer().getPlayerNames()));
            case CHOICE, DURATION -> options.addAll(f.options());
            case TEMPLATE -> {
                options.add("-");
                for (PunishTemplates.Template t : PunishTemplates.ALL) options.add(t.id());
            }
            case CATALOG -> options.add("-");
            default -> {}
        }
        String prefix = at.getRemaining().toLowerCase(Locale.ROOT);
        for (String o : options) if (o.toLowerCase(Locale.ROOT).startsWith(prefix)) at.suggest(o);
        return at.buildFuture();
    }
}
