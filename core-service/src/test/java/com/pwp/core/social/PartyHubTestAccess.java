package com.pwp.core.social;

/** Доступ тестов из других пакетов к сбросу {@link PartyHub}. */
public final class PartyHubTestAccess {
    private PartyHubTestAccess() {}

    public static void reset() {
        PartyHub.reset();
        Presence.clear();
    }
}
