package com.pwp.coreserver.chat;

import com.pwp.api.chat.ChatChannel;
import com.pwp.api.chat.ChatRelation;
import com.pwp.api.social.Avatar;
import com.pwp.api.social.TagStyle;
import com.pwp.coreclient.chat.ChatNet;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreserver.social.ClanService;
import com.pwp.cosmetics.CosmeticLooks;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Function;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;

/**
 * Единственный путь строки игрока в чат (волна 3, docs/LAUNCH_PROGRAM.md): все / команда / отряд
 * ({@code PacketSquadChat.processChat}), клан ({@code ClanService}), ЛС ({@code FriendService}), персонал ({@code /a}).
 * Кому слать, решает вызывающий (как раньше); здесь — только что этому читателю можно знать: сторону — да,
 * роль и нашивку врага в бою — нет ({@link Avatar#choose}). Системные строки игры — ванильные, не сюда.
 */
public final class ChatLines {
    private ChatLines() {}

    /** Маршрут «все/команда/отряд» — матч (pwp-game ставит {@code PacketSquadChat::route}). */
    public interface MatchChat {
        void say(ServerPlayer sender, String text, ChatChannel channel);
    }

    public static volatile MatchChat matchChat = null;
    /** Канал пати (лобби: {@code PartyService.chat}); null — пати на этом сервере нет. */
    public static volatile java.util.function.BiConsumer<ServerPlayer, String> partyChat = null;
    /** Один отряд (pwp-game); по умолчанию — нет. */
    public static volatile BiPredicate<ServerPlayer, ServerPlayer> sameSquad = (a, b) -> false;
    /** Роль кита в бою (pwp-game, {@code CURRENT_KIT}); пусто — без роли. */
    public static volatile Function<ServerPlayer, String> role = p -> "";

    /** Строка ввода: канал выбран Tab, проверки — у владельца канала. */
    public static void say(ServerPlayer sender, ChatChannel channel, String text) {
        switch (channel) {
            case CLAN -> ClanService.chat(sender, text);
            case PARTY -> {
                var party = partyChat;
                if (party != null) party.accept(sender, text);
                else com.pwp.api.util.PlayerFeedback.deny(sender, "pwp_core.party.deny.no_party");
            }
            case ALL, TEAM, SQUAD -> {
                MatchChat m = matchChat;
                if (m != null) m.say(sender, text, channel);
            }
            default -> {}
        }
    }

    /** Строка автора, который онлайн на этом сервере. */
    public static void send(ServerPlayer to, ChatChannel channel, ServerPlayer from, String text) {
        ChatRelation rel = ChatRelation.of(team(from), team(to), from != to && sameSquad.test(from, to));
        if (from == to && rel == ChatRelation.FRIENDLY) rel = ChatRelation.SQUAD; // своя строка — как отряд
        String patch = CosmeticLooks.of(from.getUUID()).patch();
        Avatar avatar = Avatar.choose(patch, role.apply(from), rel.inMatch(), rel == ChatRelation.ENEMY);
        ClanService.Info clan = ClanService.infoOf(from.getUUID());
        send(to, channel, from.getUUID(), from.getGameProfile().getName(), text, clan, rel, avatar, 0);
    }

    /** Строка автора с другого сервера или из Discord ({@code uuid} может быть null): вне матча, нашивки не знаем. */
    public static void sendRemote(
            ServerPlayer to,
            ChatChannel channel,
            UUID uuid,
            String nick,
            String text,
            ClanService.Info clan,
            int flags) {
        send(to, channel, uuid, nick, text, clan, ChatRelation.NONE, Avatar.NEUTRAL, flags);
    }

    private static void send(
            ServerPlayer to,
            ChatChannel channel,
            UUID uuid,
            String nick,
            String text,
            ClanService.Info clan,
            ChatRelation rel,
            Avatar avatar,
            int flags) {
        String tag = clan == null || clan.tag() == null ? "" : clip(clan.tag(), 16);
        TagStyle style = clan == null || clan.style() == null ? TagStyle.DEFAULT : clan.style();
        String encoded = tag.isEmpty() ? "" : clip(style.encode(), 64);
        ChatNet.Line line = new ChatNet.Line(
                channel.ordinal(),
                uuid == null ? "" : uuid.toString(),
                clip(nick, ChatNet.MAX_NICK),
                clip(text, ChatNet.MAX_TEXT),
                tag,
                encoded,
                rel.ordinal(),
                clip(avatar.encode(), 80),
                flags);
        PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> to), line);
    }

    private static String team(ServerPlayer p) {
        return p.getTeam() == null ? null : p.getTeam().getName();
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }
}
