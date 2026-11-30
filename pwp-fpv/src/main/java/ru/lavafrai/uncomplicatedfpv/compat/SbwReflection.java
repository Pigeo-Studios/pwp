package ru.lavafrai.uncomplicatedfpv.compat;

import java.lang.reflect.Field;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public final class SbwReflection {
    @NotNull
    public static final SbwReflection INSTANCE = new SbwReflection();

    private SbwReflection() {}

    @Nullable
    public final Field findFieldInHierarchy(@NotNull Class<?> startClass, @NotNull String fieldName) {
        for (Class currentClass = startClass; currentClass != null; currentClass = currentClass.getSuperclass()) {
            try {
                Field var4 = currentClass.getDeclaredField(fieldName);
                var4.setAccessible(true);
                return var4;
            } catch (NoSuchFieldException var7) {
            }
        }

        return null;
    }
}
