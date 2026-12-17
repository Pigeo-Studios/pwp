package com.pwp.coreserver.community;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.util.PlayerFeedback;
import java.lang.reflect.Field;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.CommandEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Ванильные {@code /msg /tell /w /me /teammsg /tm} идут мимо {@link ChatGuard} (мут, мат, антиспам) — игрокам они
 * закрыты, как на серверах Squad: личные сообщения — только «Друзья» ({@code FriendService.dm}), чат — каналы PWP.
 * Персонал с правом {@link StaffPerm#CHAT_STAFF}, консоль, командные блоки и функции — как прежде.
 *
 * <p>Как закрыто: к требованию узла команды ({@code requires}) дописано право — узел пропадает из дерева команд игрока
 * (нет ни в подсказках, ни в разборе). Brigadier не даёт ни удалить узел, ни сменить требование — поле меняется
 * рефлексией (Brigadier не обфусцирован). Не вышло — запасной путь {@link #onCommand}: команда отменяется с причиной.
 * Лобби и матч — обе роли грузят pwp-core.
 */
public final class VanillaChatCommands {
    private static final Logger LOG = LoggerFactory.getLogger(VanillaChatCommands.class);
    static final Set<String> NAMES = Set.of("msg", "tell", "w", "me", "teammsg", "tm");
    /** Отказ запасного пути: ЛС — через «Друзей», чат — T. */
    static final String DENY_KEY = "pwp_core.chat.vanilla_closed";

    private VanillaChatCommands() {}

    /** Закрыть команды в только что собранном дереве (RegisterCommandsEvent: на старте и после /reload). */
    public static void lock(CommandDispatcher<CommandSourceStack> d) {
        Field req = requirementField();
        int locked = 0;
        for (String name : NAMES) {
            CommandNode<CommandSourceStack> node = d.getRoot().getChild(name);
            if (node == null || req == null) continue;
            Predicate<CommandSourceStack> was = node.getRequirement();
            Predicate<CommandSourceStack> now = s -> was.test(s) && allowed(s);
            try {
                req.set(node, now);
                locked++;
            } catch (IllegalAccessException | RuntimeException e) {
                LOG.warn("Не закрыта ванильная команда /{} — остаётся запасной отказ при вызове", name, e);
            }
        }
        LOG.info("Ванильные команды чата закрыты игрокам: {} из {}", locked, NAMES.size());
    }

    /** Запасной путь: дерево не закрылось — игрок всё равно не пишет мимо ChatGuard. */
    public static void onCommand(CommandEvent e) {
        CommandContextBuilder<CommandSourceStack> ctx = e.getParseResults().getContext();
        CommandSourceStack src = ctx.getSource();
        if (allowed(src) || ctx.getNodes().isEmpty()) return;
        String root = ctx.getNodes().get(0).getNode().getName();
        if (!NAMES.contains(root)) return;
        e.setCanceled(true);
        if (src.getEntity() instanceof ServerPlayer p) PlayerFeedback.deny(p, DENY_KEY);
    }

    /** Не игрок (консоль, командный блок, функция) — как в ванили; игрок — только персонал. */
    static boolean allowed(CommandSourceStack s) {
        return !(s.getEntity() instanceof ServerPlayer) || PwpPermissions.has(s, StaffPerm.CHAT_STAFF);
    }

    private static Field requirementField() {
        try {
            Field f = CommandNode.class.getDeclaredField("requirement");
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn("Brigadier: нет поля requirement — ванильные команды чата закрывает только отказ при вызове", e);
            return null;
        }
    }
}
