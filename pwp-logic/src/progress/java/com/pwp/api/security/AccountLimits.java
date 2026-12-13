package com.pwp.api.security;

/**
 * Открытая регистрация без внешних капч (docs/LAUNCH_PROGRAM.md, волна 2; от ботов — {@link RegistrationPow}): лимит новых аккаунтов с одного IP за час и
 * за сутки и лимит аккаунтов на одно устройство (HWID). Устройство проверяется там, где HWID есть на деле: при
 * регистрации из лаунчера и при входе в игру ({@code anticheat/init}) — устройство, на котором уже {@code perDevice}
 * аккаунтов, новым аккаунтом в игру не входит. Числа — настройки core ({@code account.*}); 0 — без лимита.
 */
public final class AccountLimits {
    private AccountLimits() {}

    public static final int DEFAULT_PER_IP_HOUR = 3;
    public static final int DEFAULT_PER_IP_DAY = 10;
    /** Один игрок — один аккаунт (решение 13.12.2026): на устройстве — один аккаунт, исключения выдаёт персонал. */
    public static final int DEFAULT_PER_DEVICE = 1;

    /** Коды отказа (core переводит их игроку): лимит IP за час / за сутки, лимит устройства. */
    public static final String IP_HOUR = "too_many_from_ip_hour";

    public static final String IP_DAY = "too_many_from_ip_day";
    public static final String DEVICE = "too_many_on_device";

    public record Limits(int perIpHour, int perIpDay, int perDevice) {
        public static Limits defaults() {
            return new Limits(DEFAULT_PER_IP_HOUR, DEFAULT_PER_IP_DAY, DEFAULT_PER_DEVICE);
        }
    }

    /**
     * Можно ли завести ещё один аккаунт.
     *
     * @param ipHour аккаунтов с этого IP за последний час
     * @param ipDay за последние сутки
     * @param onDevice аккаунтов на этом устройстве (0 — HWID не прислан)
     * @return null — можно, иначе код отказа
     */
    public static String registerDeny(int ipHour, int ipDay, int onDevice, Limits l) {
        if (l.perIpHour() > 0 && ipHour >= l.perIpHour()) return IP_HOUR;
        if (l.perIpDay() > 0 && ipDay >= l.perIpDay()) return IP_DAY;
        if (l.perDevice() > 0 && onDevice >= l.perDevice()) return DEVICE;
        return null;
    }

    /**
     * Пустить ли аккаунт в игру с этого устройства.
     *
     * @param otherAccounts сколько других аккаунтов уже входили с этого устройства (или на нём заведены)
     * @param known этот аккаунт уже входил с этого устройства — свой, пускаем всегда
     */
    public static boolean deviceAllows(int otherAccounts, boolean known, int perDevice) {
        if (known || perDevice <= 0) return true;
        return otherAccounts < perDevice;
    }
}
