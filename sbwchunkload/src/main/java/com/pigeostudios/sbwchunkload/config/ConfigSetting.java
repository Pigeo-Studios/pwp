package com.pigeostudios.sbwchunkload.config;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * One editable server setting. The command layer uses this class instead of a
 * huge switch statement, so every key has a description, validation rules and
 * a safe reset-to-default implementation in one place.
 */
public final class ConfigSetting {

    public enum Type {
        BOOLEAN,
        INTEGER,
        DOUBLE,
        STRING_LIST
    }

    private final String key;
    private final Type type;
    private final ForgeConfigSpec.ConfigValue<?> value;
    private final Object defaultValue;
    private final Number min;
    private final Number max;
    private final String descriptionRu;
    private final String descriptionEn;

    ConfigSetting(
            String key,
            Type type,
            ForgeConfigSpec.ConfigValue<?> value,
            Object defaultValue,
            Number min,
            Number max,
            String descriptionRu,
            String descriptionEn) {
        this.key = key;
        this.type = type;
        this.value = value;
        this.defaultValue = defaultValue;
        this.min = min;
        this.max = max;
        this.descriptionRu = descriptionRu;
        this.descriptionEn = descriptionEn;
    }

    public String key() {
        return key;
    }

    public Type type() {
        return type;
    }

    public String current() {
        Object raw;
        try {
            raw = value.get();
        } catch (RuntimeException ex) {
            return "?";
        }
        if (raw instanceof Collection<?> collection) {
            if (collection.isEmpty()) return "[]";
            List<String> parts = new ArrayList<>();
            for (Object element : collection) {
                parts.add(String.valueOf(element));
            }
            return String.join(", ", parts);
        }
        return raw == null ? "?" : String.valueOf(raw);
    }

    public String describe() {
        StringBuilder sb = new StringBuilder();
        sb.append("§e").append(key).append(" §7= §f").append(current()).append('\n');
        sb.append("  §7RU: §f").append(descriptionRu).append('\n');
        sb.append("  §7EN: §f").append(descriptionEn).append('\n');
        sb.append("  §7type/тип: §f")
                .append(typeLabel())
                .append(" §7| default: §f")
                .append(defaultLabel());
        if (min != null && max != null) {
            sb.append(" §7| range/диапазон: §f").append(min).append("–").append(max);
        }
        return sb.toString();
    }

    public String shortLine() {
        return "§e" + key + " §7= §f" + current();
    }

    public List<String> suggestions() {
        if (type == Type.BOOLEAN) {
            return List.of("true", "false");
        }
        if (type == Type.STRING_LIST) {
            return List.of();
        }
        LinkedHashSet<String> values = new LinkedHashSet<>();
        values.add(String.valueOf(defaultValue));
        if (min != null) values.add(String.valueOf(min));
        if (max != null) values.add(String.valueOf(max));
        values.add(current());
        return new ArrayList<>(values);
    }

    public void apply(String raw) {
        String text = raw == null ? "" : raw.trim();
        switch (type) {
            case BOOLEAN -> {
                if (!"true".equalsIgnoreCase(text) && !"false".equalsIgnoreCase(text)) {
                    throw new IllegalArgumentException(
                            "§c" + key + "§7: ожидается §ftrue§7 или §ffalse§7 (expected true/false)");
                }
                ((ForgeConfigSpec.BooleanValue) value).set(Boolean.parseBoolean(text));
            }
            case INTEGER -> {
                int parsed = parseInt(text);
                checkRange(parsed);
                ((ForgeConfigSpec.IntValue) value).set(parsed);
            }
            case DOUBLE -> {
                double parsed;
                try {
                    parsed = Double.parseDouble(text);
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("§c" + key + "§7: ожидается число §7(expected a number)");
                }
                if (!Double.isFinite(parsed)) {
                    throw new IllegalArgumentException(
                            "§c" + key + "§7: число должно быть конечным §7(must be finite)");
                }
                checkRange(parsed);
                ((ForgeConfigSpec.DoubleValue) value).set(parsed);
            }
            case STRING_LIST -> {
                List<String> parsed = new ArrayList<>();
                // "[]" (what /list displays for an empty list) clears the list
                // instead of adding a literal "[]" entry.
                if (!text.isEmpty() && !"[]".equals(text)) {
                    String body = text;
                    if (body.startsWith("[") && body.endsWith("]") && body.length() >= 2) {
                        body = body.substring(1, body.length() - 1);
                    }
                    for (String part : body.split(",")) {
                        String item = part.trim();
                        if (!item.isEmpty()) {
                            parsed.add(item);
                        }
                    }
                }
                @SuppressWarnings("unchecked")
                ForgeConfigSpec.ConfigValue<List<? extends String>> listValue =
                        (ForgeConfigSpec.ConfigValue<List<? extends String>>) value;
                listValue.set(List.copyOf(parsed));
            }
        }
        value.save();
    }

    /**
     * Restores the exact default value. This intentionally writes the typed
     * default instead of re-parsing its display string: an empty list displays
     * as "[]" and must not be parsed back into a one-element list.
     */
    public void reset() {
        if (defaultValue instanceof Collection<?> collection) {
            @SuppressWarnings("unchecked")
            ForgeConfigSpec.ConfigValue<List<? extends String>> listValue =
                    (ForgeConfigSpec.ConfigValue<List<? extends String>>) value;
            List<String> restored = new ArrayList<>();
            for (Object element : collection) {
                restored.add(String.valueOf(element));
            }
            listValue.set(List.copyOf(restored));
        } else if (type == Type.BOOLEAN) {
            ((ForgeConfigSpec.BooleanValue) value).set((Boolean) defaultValue);
        } else if (type == Type.INTEGER) {
            ((ForgeConfigSpec.IntValue) value).set(((Number) defaultValue).intValue());
        } else if (type == Type.DOUBLE) {
            ((ForgeConfigSpec.DoubleValue) value).set(((Number) defaultValue).doubleValue());
        }
        value.save();
    }

    private int parseInt(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("§c" + key + "§7: ожидается целое число §7(expected an integer)");
        }
    }

    private void checkRange(double parsed) {
        if (min != null && parsed < min.doubleValue()) {
            throw new IllegalArgumentException("§c" + key + "§7: минимум §f" + min + "§7 (minimum " + min + ")");
        }
        if (max != null && parsed > max.doubleValue()) {
            throw new IllegalArgumentException("§c" + key + "§7: максимум §f" + max + "§7 (maximum " + max + ")");
        }
    }

    private String typeLabel() {
        return switch (type) {
            case BOOLEAN -> "true/false";
            case INTEGER -> "integer";
            case DOUBLE -> "number";
            case STRING_LIST -> "comma-separated list";
        };
    }

    private String defaultLabel() {
        if (defaultValue instanceof Collection<?> collection) {
            if (collection.isEmpty()) return "[]";
            List<String> parts = new ArrayList<>();
            for (Object element : collection) {
                parts.add(String.valueOf(element));
            }
            return String.join(", ", parts);
        }
        return String.valueOf(defaultValue);
    }

    public String normalizedKey() {
        return key.toLowerCase(Locale.ROOT);
    }
}
