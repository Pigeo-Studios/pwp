package com.pwp.api.lobby;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Номера матч-серверов лобби. Номер N задаёт папку {@code match_NN}, порт игры {@code basePort + N − 1} и порт
 * голосового чата {@code 24454 + N}, поэтому выдаётся наименьший не занятый живым матчем: порты остаются в узком
 * диапазоне, открытом в файрволе (раньше номер только рос, и с 11-го матча порт оказывался за файрволом).
 *
 * <p>Занят номер с {@link #acquire()} до {@link #release(int)} — лобби освобождает его, только когда процесс матча
 * действительно умер ({@code ServerManager.stopServer}). Методы потокобезопасны: два одновременных запуска не получат
 * один номер.
 */
public final class MatchNumbers {
    /** Порт голосового чата лобби; матчу с номером N достаётся {@code VOICE_BASE + N}. */
    public static final int VOICE_BASE = 24454;

    private final Set<Integer> taken = new HashSet<>();

    /** Наименьший свободный номер (с 1); сразу считается занятым. */
    public synchronized int acquire() {
        int n = 1;
        while (!taken.add(n)) n++;
        return n;
    }

    /** Матч снят и его процесс умер. Повторный вызов и чужой номер ничего не делают. */
    public synchronized void release(int number) {
        taken.remove(number);
    }

    public synchronized boolean isTaken(int number) {
        return taken.contains(number);
    }

    public static int gamePort(int basePort, int number) {
        return basePort + number - 1;
    }

    public static int voicePort(int number) {
        return VOICE_BASE + number;
    }

    /** Папка матча в каталоге лобби. */
    public static String folder(int number) {
        return "match_" + String.format(Locale.ROOT, "%02d", number);
    }

    /**
     * Имя каталога архива краш-отчётов {@code <папка>-<время>}. Номера переиспользуются, и два матча с одной папкой
     * могут упасть в одну секунду: занятое имя получает суффикс {@code -2}, {@code -3}…, чужой архив не затирается.
     */
    public static String archiveName(String folder, String stamp, Predicate<String> exists) {
        String base = folder + "-" + stamp;
        String name = base;
        for (int i = 2; exists.test(name); i++) name = base + "-" + i;
        return name;
    }
}
