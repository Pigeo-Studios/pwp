package com.pwp.core.auth;

import com.pwp.api.security.AccountLimits;
import java.util.HashMap;
import java.util.Map;

/**
 * Бронь регистрации (проверка безопасности 13.12, п. 4): лимиты адреса и устройства считаются вместе с регистрациями,
 * которые ещё идут (bcrypt, запись), — пачка одновременных запросов с одного адреса не проходит целиком. Подсчёт из
 * базы и бронь — под одним замком; долгое (bcrypt, вставка) — вне его. Бронь снимается после записи в базу
 * (удачной или нет): к тому времени строка уже в {@code account_registrations} и считается базой.
 */
public final class RegistrationGate {
    /** Сколько регистраций уже записано в базе. */
    public interface Counts {
        int ipHour(String ipGroup) throws Exception;

        int ipDay(String ipGroup) throws Exception;

        int device(String hwid) throws Exception;
    }

    private final Counts counts;
    private final Map<String, Integer> pendingIp = new HashMap<>();
    private final Map<String, Integer> pendingDevice = new HashMap<>();

    public RegistrationGate(Counts counts) {
        this.counts = counts;
    }

    /** Выданная бронь; снять — {@link #release}. */
    public record Ticket(String ipGroup, String hwid) {}

    /** Забронировать: null и бронь в {@code out[0]} — можно, иначе код отказа {@link AccountLimits}. */
    public synchronized String reserve(String ipGroup, String hwid, AccountLimits.Limits limits, Ticket[] out)
            throws Exception {
        String ip = ipGroup == null ? "" : ipGroup;
        String dev = hwid == null ? "" : hwid;
        int pIp = ip.isEmpty() ? 0 : pendingIp.getOrDefault(ip, 0);
        int pDev = dev.isEmpty() ? 0 : pendingDevice.getOrDefault(dev, 0);
        String deny = AccountLimits.registerDeny(
                ip.isEmpty() ? 0 : counts.ipHour(ip) + pIp,
                ip.isEmpty() ? 0 : counts.ipDay(ip) + pIp,
                dev.isEmpty() ? 0 : counts.device(dev) + pDev,
                limits);
        if (deny != null) return deny;
        if (!ip.isEmpty()) pendingIp.merge(ip, 1, Integer::sum);
        if (!dev.isEmpty()) pendingDevice.merge(dev, 1, Integer::sum);
        out[0] = new Ticket(ip, dev);
        return null;
    }

    public synchronized void release(Ticket t) {
        if (t == null) return;
        if (!t.ipGroup().isEmpty()) pendingIp.computeIfPresent(t.ipGroup(), (k, v) -> v <= 1 ? null : v - 1);
        if (!t.hwid().isEmpty()) pendingDevice.computeIfPresent(t.hwid(), (k, v) -> v <= 1 ? null : v - 1);
    }
}
