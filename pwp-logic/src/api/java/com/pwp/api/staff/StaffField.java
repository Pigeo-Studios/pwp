package com.pwp.api.staff;

import com.pwp.api.security.ModerationInput;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Поле формы действия персонала ({@code StaffAction}): из одного описания строятся форма панели F6, аргумент команды
 * {@code /pwp staff} (с подсказками) и проверка на сервере ({@link #check}). Подпись поля — {@code
 * pwp_core.staff.field.<name>}, вариант выбора — {@code pwp_core.staff.opt.<name>.<значение>} (кроме {@link
 * Type#CATALOG} и {@link Type#TEMPLATE}: их подписи даёт сервер/шаблон).
 */
public record StaffField(String name, Type type, long min, long max, List<String> options, boolean optional) {
    public enum Type {
        /** Ник игрока (онлайн или известный серверу). */
        PLAYER,
        /** Короткий текст (причина, заметка): без § и управляющих, ≤ {@link ModerationInput#TEXT_MAX}. */
        TEXT,
        /**
         * Строка до {@link #max} (имя предмета): в панели — с пробелами, в команде — одно слово, «_» значит пробел.
         * Может стоять не последним.
         */
        LINE,
        /** Целое в [min, max] (минуты мута, сумма Coins). */
        NUMBER,
        /** Срок бана: {@code 30m}, {@code 12h}, {@code 7d}, {@code perm}. */
        DURATION,
        /** Один из {@link #options}. */
        CHOICE,
        /** Шаблон наказания ({@code PunishTemplates}); пусто — без шаблона. */
        TEMPLATE,
        /** Предмет каталога выдачи (id из core). */
        CATALOG
    }

    private static final Pattern ID = Pattern.compile("[a-z0-9_.:/-]{1,64}");

    public StaffField {
        options = options == null ? List.of() : List.copyOf(options);
    }

    public static StaffField player(String name) {
        return new StaffField(name, Type.PLAYER, 0, 0, null, false);
    }

    public static StaffField text(String name, boolean optional) {
        return new StaffField(name, Type.TEXT, 0, ModerationInput.TEXT_MAX, null, optional);
    }

    public static StaffField line(String name, int max, boolean optional) {
        return new StaffField(name, Type.LINE, 0, max, null, optional);
    }

    public static StaffField number(String name, long min, long max) {
        return new StaffField(name, Type.NUMBER, min, max, null, false);
    }

    public static StaffField duration(String name) {
        return new StaffField(
                name, Type.DURATION, 0, 0, List.of("30m", "1h", "12h", "1d", "3d", "7d", "30d", "perm"), false);
    }

    public static StaffField choice(String name, List<String> options) {
        return new StaffField(name, Type.CHOICE, 0, 0, options, false);
    }

    /**
     * Флажок «да/нет» (необязательный выбор {@code no|yes}): в форме — переключатель (по умолчанию «нет»), в команде
     * его можно пропустить — слово не из вариантов уходит следующему полю ({@code StaffCommands.parse}).
     */
    public static StaffField flag(String name) {
        return new StaffField(name, Type.CHOICE, 0, 0, List.of("no", "yes"), true);
    }

    /**
     * В команде слово {@code token} не для этого поля — поле пропускается, слово уходит следующему: только у
     * необязательного выбора (флажок), иначе порядок полей строгий.
     */
    public boolean skips(String token) {
        return optional && type == Type.CHOICE && !options.contains(token == null ? "" : token);
    }

    /** Флажок включён (значение поля {@link #flag}). */
    public static boolean on(String raw) {
        return "yes".equals(raw == null ? "" : raw.trim());
    }

    public static StaffField template(String name) {
        return new StaffField(name, Type.TEMPLATE, 0, 0, null, true);
    }

    public static StaffField catalog(String name, boolean optional) {
        return new StaffField(name, Type.CATALOG, 0, 0, null, optional);
    }

    public String langKey() {
        return "pwp_core.staff.field." + name;
    }

    public String optionKey(String option) {
        return "pwp_core.staff.opt." + name + "." + option;
    }

    /** Поле — последнее «хвостом» в команде (текст можно с пробелами). */
    public boolean greedy() {
        return type == Type.TEXT;
    }

    /**
     * Ошибка значения (короткий код для ответа: {@code empty}, {@code name}, {@code range}, {@code duration},
     * {@code option}, {@code id}, {@code text}) или null. Пустое необязательное — можно.
     */
    public String check(String raw) {
        String v = raw == null ? "" : raw.trim();
        if (v.isEmpty()) return optional ? null : "empty";
        return switch (type) {
            case PLAYER -> ModerationInput.validName(v) ? null : "name";
            case TEXT, LINE -> v.length() > max
                            || v.indexOf('\u00A7') >= 0
                            || v.chars().anyMatch(Character::isISOControl)
                    ? "text"
                    : null;
            case NUMBER -> {
                try {
                    long n = Long.parseLong(v);
                    yield n < min || n > max ? "range" : null;
                } catch (NumberFormatException e) {
                    yield "range";
                }
            }
            case DURATION -> ModerationInput.validDuration(v.toLowerCase(Locale.ROOT)) ? null : "duration";
            case CHOICE -> options.contains(v) ? null : "option";
            case TEMPLATE, CATALOG -> ID.matcher(v).matches() ? null : "id";
        };
    }
}
