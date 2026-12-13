package com.pwp.api.security;

/**
 * Мультиаккаунт — одно правило (решение владельца 13.12.2026): сигналы → «пустить / пометить / отказать». Проверяется
 * одним кодом в трёх местах: регистрация, вход в игру через лаунчер ({@code anticheat/init}) и вход на сервер
 * ({@code ban-check}, адрес подключения) — на сервере только пометка. Автобана нет; игроку — простая причина без
 * чужих ников, модератору — что с чем связано.
 *
 * <ul>
 *   <li>то же устройство, что у другого аккаунта, — отказ (лимит {@code account.perDevice}, по умолчанию 1); аккаунт,
 *       который уже играл с этого устройства до правила, пускается с пометкой; исключение «один компьютер на двоих»
 *       выдаёт персонал на пару аккаунт–устройство;
 *   <li>общий адрес — не отказ, а пометка (общежития, семья, один провайдер);
 *   <li>связь с забаненным аккаунтом или устройством — отказ в регистрации и входе в игру и автообращение
 *       модераторам; через одно устройство — отказ даже с исключением; только через общий адрес — пометка и
 *       обращение, без отказа.
 * </ul>
 */
public final class MultiAccount {
    private MultiAccount() {}

    public enum Where {
        /** Регистрация (лаунчер присылает HWID, сайт — только адрес). */
        REGISTER,
        /** Вход в игру через лаунчер — {@code anticheat/init}. */
        GAME_LOGIN,
        /** Вход на игровой сервер — {@code ban-check}: только пометка. */
        SERVER_JOIN
    }

    public enum Verdict {
        ALLOW,
        FLAG,
        DENY
    }

    /**
     * Сигналы о связях аккаунта (без самого аккаунта).
     *
     * @param otherOnDevice других аккаунтов на этом устройстве (HWID из регистрации, входов, античита)
     * @param knownOnDevice этот аккаунт уже входил с этого устройства
     * @param exempt персонал выдал исключение на пару аккаунт–устройство
     * @param otherOnIp других аккаунтов с этого адреса (регистрации, входы, доверенные адреса)
     * @param bannedOnDevice устройство в бане или на нём есть забаненный аккаунт
     * @param bannedOnIp с этого адреса есть забаненный аккаунт
     */
    public record Signals(
            int otherOnDevice,
            boolean knownOnDevice,
            boolean exempt,
            int otherOnIp,
            boolean bannedOnDevice,
            boolean bannedOnIp) {}

    /**
     * Итог: вердикт, код причины игроку (при отказе), нужно ли автообращение модераторам и короткая пометка для
     * модератора (без ников — их показывает карточка).
     */
    public record Decision(Verdict verdict, String reason, boolean report, String note) {
        public boolean denied() {
            return verdict == Verdict.DENY;
        }
    }

    /** Коды причин игроку (core переводит: лаунчер и сайт, три языка). */
    public static final String DEVICE = AccountLimits.DEVICE;

    public static final String BANNED_LINK = "linked_to_banned";

    public static Decision decide(Signals s, Where where, int perDevice) {
        boolean deviceShared = s.otherOnDevice() > 0;
        boolean ipShared = s.otherOnIp() > 0;
        if (where == Where.SERVER_JOIN) {
            if (s.bannedOnDevice() || s.bannedOnIp()) return new Decision(Verdict.FLAG, null, true, note(s));
            if (deviceShared || ipShared) return new Decision(Verdict.FLAG, null, false, note(s));
            return new Decision(Verdict.ALLOW, null, false, "");
        }
        if (s.bannedOnDevice()) return new Decision(Verdict.DENY, BANNED_LINK, true, note(s));
        boolean overLimit = perDevice > 0 && s.otherOnDevice() >= perDevice;
        if (overLimit && !s.knownOnDevice() && !s.exempt()) return new Decision(Verdict.DENY, DEVICE, false, note(s));
        if (s.bannedOnIp()) return new Decision(Verdict.FLAG, null, true, note(s));
        if (deviceShared || ipShared) return new Decision(Verdict.FLAG, null, false, note(s));
        return new Decision(Verdict.ALLOW, null, false, "");
    }

    private static String note(Signals s) {
        StringBuilder b = new StringBuilder();
        if (s.bannedOnDevice()) b.append("устройство связано с баном; ");
        if (s.bannedOnIp()) b.append("адрес связан с баном; ");
        if (s.otherOnDevice() > 0) {
            b.append("устройство: ещё ").append(s.otherOnDevice());
            if (s.exempt()) b.append(" (исключение)");
            else if (s.knownOnDevice()) b.append(" (играл до правила)");
            b.append("; ");
        }
        if (s.otherOnIp() > 0) b.append("адрес: ещё ").append(s.otherOnIp()).append("; ");
        return b.toString().trim();
    }
}
