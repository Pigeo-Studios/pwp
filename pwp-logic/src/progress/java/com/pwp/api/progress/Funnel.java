package com.pwp.api.progress;

import java.util.Collection;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Воронка новичка (этап 7): лобби → голосование → команда → отряд → кит → деплой. Событие шага пишет СЕРВЕР
 * (лобби и матч) — первое за сессию лобби / за матч; core считает уникальных игроков по шагам за период.
 *
 * <p>Два числа на шаг: {@code reached} — сколько игроков сделали этот шаг хоть раз; {@code funnel} — сколько
 * сделали его И все предыдущие обязательные (настоящая воронка: где отваливаются; голосование — необязательный
 * шаг, {@link Step#optional}).
 */
public final class Funnel {
    private Funnel() {}

    public enum Step {
        LOBBY,
        VOTE,
        TEAM,
        SQUAD,
        KIT,
        DEPLOY;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        /**
         * Шаг может не случиться не по вине игрока: голосования нет, когда вариант один (разминка, одна карта). Для
         * воронки следующих шагов его не требуем.
         */
        public boolean optional() {
            return this == VOTE;
        }

        public static Step byId(String id) {
            for (Step s : values()) if (s.id().equalsIgnoreCase(id == null ? "" : id.trim())) return s;
            return null;
        }
    }

    /** Итог по шагу. */
    public record Row(Step step, int reached, int funnel) {}

    /** Подсчёт по шагам игроков: {@code stepsByPlayer} — какие шаги игрок сделал за период. */
    public static Map<Step, Row> count(Collection<Set<Step>> stepsByPlayer) {
        Map<Step, Row> out = new EnumMap<>(Step.class);
        for (Step s : Step.values()) {
            int reached = 0, funnel = 0;
            for (Set<Step> steps : stepsByPlayer) {
                if (!steps.contains(s)) continue;
                reached++;
                boolean all = true;
                for (Step prev : Step.values()) {
                    if (prev.ordinal() >= s.ordinal()) break;
                    if (!prev.optional() && !steps.contains(prev)) {
                        all = false;
                        break;
                    }
                }
                if (all) funnel++;
            }
            out.put(s, new Row(s, reached, funnel));
        }
        return out;
    }
}
