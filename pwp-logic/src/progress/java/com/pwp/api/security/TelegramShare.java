package com.pwp.api.security;

import java.util.List;

/**
 * Несколько аккаунтов на одном Telegram — исключение из правила «Telegram 1 к 1» ({@link AccountTrust}), решение
 * владельца 13.12.2026: владелец и администраторы держат на своём Telegram и второй аккаунт (тестовый, альт для
 * проверки). Игрокам правило 1 к 1 остаётся: общий Telegram допустим, только если среди аккаунтов на нём (вместе с
 * привязываемым) есть роль {@code admin}/{@code owner}. Роль раздаёт только владелец, так что игрок сам себе
 * исключение не сделает.
 *
 * <p>Кто «главный» на общем Telegram — {@link #pick}: его видит бот без выбора, ему уходят вход и пароль.
 */
public final class TelegramShare {
    private TelegramShare() {}

    /** Аккаунт на Telegram: uuid и роль из {@code players.role}. */
    public record Account(String uuid, String role) {}

    /**
     * Можно ли привязать Telegram к аккаунту с ролью {@code newRole}, если на нём уже {@code others} (без самого
     * привязываемого аккаунта).
     */
    public static boolean canLink(List<Account> others, String newRole) {
        if (others == null || others.isEmpty()) return true;
        if (privileged(newRole)) return true;
        for (Account a : others) {
            if (privileged(a.role())) return true;
        }
        return false;
    }

    /**
     * Какой аккаунт взять: {@code wantedUuid}, если он на этом Telegram, иначе главный — с высшей ролью, при равных
     * первый в списке (core отдаёт по дате регистрации). Пустой список — null.
     */
    public static Account pick(List<Account> accounts, String wantedUuid) {
        if (accounts == null || accounts.isEmpty()) return null;
        if (wantedUuid != null && !wantedUuid.isBlank()) {
            for (Account a : accounts) {
                if (wantedUuid.equals(a.uuid())) return a;
            }
        }
        Account best = accounts.get(0);
        for (Account a : accounts) {
            if (AccessLevel.fromRole(a.role()).ordinal()
                    > AccessLevel.fromRole(best.role()).ordinal()) best = a;
        }
        return best;
    }

    static boolean privileged(String role) {
        return AccessLevel.fromRole(role).ordinal() >= AccessLevel.ADMIN.ordinal();
    }
}
