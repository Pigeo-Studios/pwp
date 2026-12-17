package com.pigeostudios.pwp.warfare.command;

import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.pwp.api.admin.AuditTrail;
import com.pwp.api.bot.Bots;
import com.pwp.coreclient.network.data.AdminAudit;
import java.util.List;
import java.util.Set;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Аудит прямых команд {@code /pwpwarfare *} от персонала (набранных в чате): одна точка вместо записи в каждой
 * подкоманде. Пишется команда, которая разобрана целиком и сейчас выполнится (право прошло — иначе узла нет в дереве
 * игрока); итог выполнения событию неизвестен — в журнале «запущена» ({@code OK}). Консоль и боты — мимо (консоль
 * пишет свой лог сервера). Не пишется то, что журнал уже получил своим действием: вызов из панели F6 и {@code /pwp
 * staff} ({@link AdminAudit#withoutCommandAudit}) и подкоманды из {@link #SELF_AUDITED}.
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class CommandAudit {
    static final String ROOT = "pwpwarfare";
    /** Подкоманды, которые пишут аудит сами (с итогом): {@code strike} — {@code ModCommands.adminStrike}. */
    static final Set<String> SELF_AUDITED = Set.of("strike");
    /** Детали в журнале не длиннее. */
    static final int DETAILS_MAX = 200;

    private CommandAudit() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onCommand(CommandEvent e) {
        if (AdminAudit.commandAuditMuted()) return;
        ParseResults<CommandSourceStack> parse = e.getParseResults();
        CommandContextBuilder<CommandSourceStack> ctx = parse.getContext();
        if (!(ctx.getSource().getEntity() instanceof ServerPlayer p) || Bots.isBot(p)) return;
        List<ParsedCommandNode<CommandSourceStack>> nodes = ctx.getNodes();
        if (nodes.size() < 2 || !ROOT.equals(nodes.get(0).getNode().getName())) return;
        // выполнится только разобранная целиком команда с исполнителем
        if (!parse.getExceptions().isEmpty() || parse.getReader().canRead() || lastCommandMissing(ctx)) return;
        String sub = nodes.get(1).getNode().getName();
        if (SELF_AUDITED.contains(sub)) return;
        String input = parse.getReader().getString();
        String details = input.startsWith("/") ? input.substring(1) : input;
        if (details.length() > DETAILS_MAX) details = details.substring(0, DETAILS_MAX);
        // первое слово деталей — цель для фильтра журнала; у команды это корень — убираем его
        int space = details.indexOf(' ');
        String afterRoot = space < 0 ? "" : details.substring(space + 1);
        int subEnd = afterRoot.indexOf(' ');
        String args = subEnd < 0 ? "" : afterRoot.substring(subEnd + 1);
        AdminAudit.recordSource(ctx.getSource(), "cmd." + ROOT + "." + sub, args, AuditTrail.Result.OK, null);
    }

    /** Нет исполнителя у последнего узла: команда не выполнится («неполная команда»). */
    private static boolean lastCommandMissing(CommandContextBuilder<CommandSourceStack> ctx) {
        CommandContextBuilder<CommandSourceStack> last = ctx.getLastChild();
        return last.getCommand() == null;
    }
}
