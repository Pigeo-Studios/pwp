package com.pigeostudios.pwp.warfare.build;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.DoubleSupplier;

/**
 * Износ блоков мира под огнём (одна книга на измерение): сколько урона накопил блок и какова его прочность
 * ({@link BlastRules#toughness}, выбрана при первом попадании). Блок вылетает, когда износ дошёл до прочности;
 * нетронутый {@link #TTL_TICKS} — забывается (трещины на клиенте и так гаснут за 20 с). Ключ блока — {@code BlockPos.asLong}.
 */
public final class BlockWearBook {
    /** Сколько тиков сервера блок помнит износ без новых попаданий (5 минут). */
    public static final long TTL_TICKS = 5 * 60 * 20;

    /** Больше стольких записей — чистка устаревших, но не чаще раза в {@link #CLEANUP_PERIOD_TICKS}. */
    public static final int CLEANUP_SIZE = 4096;

    /** Чистка не чаще раза в секунду: в долгом бою записей больше {@link #CLEANUP_SIZE}, и проход по всем на каждое попадание стоил бы дорого. */
    public static final long CLEANUP_PERIOD_TICKS = 20;

    /** Потолок памяти (~3 МБ): дошли — книга забывается целиком (износ — только картинка и счёт до вылета). */
    public static final int MAX_ENTRIES = 32768;

    /** Итог попадания: вылетел ли блок и какая у него теперь стадия трещин (0..9). */
    public record Hit(boolean broken, int crackStage) {
        static final Hit NONE = new Hit(false, 0);
    }

    private static final class Entry {
        double wear;
        final double toughness;
        long lastTick;

        Entry(double toughness) {
            this.toughness = toughness;
        }
    }

    private final Map<Long, Entry> blocks = new HashMap<>();
    private long nextCleanup = Long.MIN_VALUE;

    /**
     * Попадание по блоку.
     *
     * @param key позиция блока
     * @param damage урон ({@link BlastRules#blockDamage})
     * @param hardness твёрдость блока Minecraft
     * @param now тик сервера
     * @param roll источник случайного числа [0, 1) — для прочности нового блока
     */
    public Hit hit(long key, double damage, float hardness, long now, DoubleSupplier roll) {
        if (damage <= 0) return Hit.NONE;
        if (blocks.size() > CLEANUP_SIZE && now >= nextCleanup) {
            forgetOld(now);
            nextCleanup = now + CLEANUP_PERIOD_TICKS;
        }
        if (blocks.size() >= MAX_ENTRIES) blocks.clear();
        Entry e = blocks.get(key);
        if (e != null && now - e.lastTick > TTL_TICKS) e = null;
        if (e == null) {
            double toughness = BlastRules.toughness(hardness, roll.getAsDouble());
            if (Double.isInfinite(toughness)) return Hit.NONE;
            e = new Entry(toughness);
            blocks.put(key, e);
        }
        e.wear += damage;
        e.lastTick = now;
        if (e.wear >= e.toughness - 1e-9) {
            blocks.remove(key);
            return new Hit(true, 0);
        }
        return new Hit(false, BlastRules.crackStage(e.wear, e.toughness));
    }

    /** Блок сменился (сломан, заменён): забыть износ. */
    public void forget(long key) {
        blocks.remove(key);
    }

    public int size() {
        return blocks.size();
    }

    private void forgetOld(long now) {
        Iterator<Entry> it = blocks.values().iterator();
        while (it.hasNext()) if (now - it.next().lastTick > TTL_TICKS) it.remove();
    }
}
