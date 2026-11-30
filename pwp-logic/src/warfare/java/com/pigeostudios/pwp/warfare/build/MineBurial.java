package com.pigeostudios.pwp.warfare.build;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Прикапывание мин, как в Squad: удерживать ПКМ лопатой по своей мине. Меняется только картинка (мина опущена в
 * грунт и присыпана клочками блока под ней), сама сущность стоит где стояла — срабатывает, снимается и
 * уничтожается как раньше. Claymore не прикапывается: направленная мина должна стоять над землёй.
 */
public final class MineBurial {
    /** Тиков удержания ПКМ до готовности. */
    public static final int TICKS = 40;

    private static final float PX = 1F / 16F;

    public enum Kind {
        /** Противотанковая: модель кончается на ~3 px — снаружи остаётся полпикселя. */
        TM_62("superbwarfare:tm_62", 2.5F * PX, 3F * PX - 2.5F * PX, 0.24F, 7),
        /** Противопехотная «лепесток»: сама в полпикселя, прячут в основном клочки сверху. */
        BLU_43("superbwarfare:blu_43", 0.25F * PX, 0.57F * PX - 0.25F * PX, 0.08F, 2);

        private final String entityId;
        private final float sink;
        private final float top;
        private final float radius;
        private final int patches;

        Kind(String entityId, float sink, float top, float radius, int patches) {
            this.entityId = entityId;
            this.sink = sink;
            this.top = top;
            this.radius = radius;
            this.patches = patches;
        }

        /** На сколько блоков опустить картинку. */
        public float sink() {
            return sink;
        }

        /** Высота видимой части над грунтом, блоков. */
        public float top() {
            return top;
        }

        public float radius() {
            return radius;
        }

        /** null — эту сущность прикопать нельзя. */
        public static Kind of(String entityId) {
            for (Kind k : values()) {
                if (k.entityId.equals(entityId)) return k;
            }
            return null;
        }
    }

    /** Почему нельзя прикопать; {@code key} — суффикс ключа {@code pwpwarfare.mine.*}. */
    public enum Deny {
        ENEMY("enemy"),
        ALREADY("already"),
        NOT_SETTLED("not_settled"),
        HARD_GROUND("hard_ground");

        public final String key;

        Deny(String key) {
            this.key = key;
        }
    }

    /** Клочок грунта поверх мины: смещение центра от мины и половина стороны, блоков. */
    public record Patch(float x, float z, float half) {}

    private MineBurial() {}

    /** null — можно. */
    public static Deny check(boolean own, boolean buried, boolean settled, boolean softGround) {
        if (!own) return Deny.ENEMY;
        if (buried) return Deny.ALREADY;
        if (!settled) return Deny.NOT_SETTLED;
        return softGround ? null : Deny.HARD_GROUND;
    }

    /**
     * Клочки по кругу с разбросом; от {@code seed} (UUID мины) — у всех игроков одинаковые. Середина диска остаётся
     * открытой: внимательный взгляд мину находит.
     */
    public static List<Patch> patches(Kind kind, long seed) {
        Random random = new Random(seed);
        List<Patch> out = new ArrayList<>(kind.patches);
        float r = kind.radius;
        for (int i = 0; i < kind.patches; i++) {
            double angle = (i + random.nextDouble() * 0.6) / kind.patches * Math.PI * 2;
            float dist = r * (0.55F + random.nextFloat() * 0.35F);
            float half = r * (0.22F + random.nextFloat() * 0.14F);
            out.add(new Patch((float) Math.cos(angle) * dist, (float) Math.sin(angle) * dist, half));
        }
        return out;
    }
}
