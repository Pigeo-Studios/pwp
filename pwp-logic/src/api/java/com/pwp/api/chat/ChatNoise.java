package com.pwp.api.chat;

import java.util.Set;

/**
 * Ванильные системные строки, которых в чате PWP нет (как в Squad: чат — для людей). Сервер не рассылает их
 * всем ({@code PlayerList.broadcastSystemMessage}): «зашёл / вышел из игры» (переброс лобби ↔ матч давал по строке
 * на каждого, в лобби — вдобавок к своей) и «получил достижение» (киты с бронёй и оружием сыпали достижениями).
 * Плашки над хотбаром (overlay) не трогаются.
 */
public final class ChatNoise {
    private ChatNoise() {}

    /** Ключи lang ванильных строк, которые не рассылаются. */
    public static final Set<String> DROPPED = Set.of(
            "multiplayer.player.joined",
            "multiplayer.player.joined.renamed",
            "multiplayer.player.left",
            "chat.type.advancement.task",
            "chat.type.advancement.goal",
            "chat.type.advancement.challenge");

    /** Не рассылать строку с этим ключом всем (overlay — плашка над хотбаром — не трогаем никогда). */
    public static boolean dropBroadcast(String translationKey, boolean overlay) {
        return !overlay && translationKey != null && DROPPED.contains(translationKey);
    }
}
