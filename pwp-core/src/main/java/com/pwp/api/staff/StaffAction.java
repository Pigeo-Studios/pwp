package com.pwp.api.staff;

import com.pwp.api.security.StaffPerm;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Действие персонала — одна регистрация ({@link StaffActions#register}) даёт кнопку и форму в панели F6 «Персонал»,
 * команду {@code /pwp staff <id> …} с подсказками, строку {@code /pwp help} и запись в журнал. Подпись — {@code
 * pwp_core.staff.action.<id>}, пояснение — {@code .desc}.
 *
 * <p>Право — {@link #perm}, а если право зависит от полей (срок мута, вид выдачи) — {@link Builder#permFor}: сервер
 * проверяет итоговое право до выполнения. Обработчик возвращает null (успех) или ключ lang/текст ошибки.
 */
public final class StaffAction {
    /** Обработчик: выполняется на главном потоке; долгую работу (HTTP) — в будущем ответе. */
    @FunctionalInterface
    public interface Handler {
        CompletableFuture<String> run(StaffContext ctx);
    }

    public final String id;
    public final StaffPerm perm;
    public final List<StaffField> fields;
    /** Опасное — клиент спрашивает подтверждение (бан, роль, выдача). */
    public final boolean dangerous;
    /** Нужен игрок онлайн (кик, телепорт): панель показывает кнопку только у игроков в сети. */
    public final boolean needsOnline;

    final Function<Map<String, String>, StaffPerm> permFor;
    final Handler handler;

    private StaffAction(Builder b) {
        this.id = b.id;
        this.perm = b.perm;
        this.fields = List.copyOf(b.fields);
        this.dangerous = b.dangerous;
        this.needsOnline = b.needsOnline;
        this.permFor = b.permFor;
        this.handler = b.handler;
    }

    public static Builder builder(String id, StaffPerm perm) {
        return new Builder(id, perm);
    }

    /** Итоговое право для значений полей. */
    public StaffPerm permFor(Map<String, String> args) {
        if (permFor == null) return perm;
        try {
            StaffPerm p = permFor.apply(args);
            return p == null ? perm : p;
        } catch (RuntimeException e) {
            return perm;
        }
    }

    /** Есть поле игрока — кнопка в карточке игрока. */
    public boolean targetsPlayer() {
        return !fields.isEmpty() && fields.get(0).type() == StaffField.Type.PLAYER;
    }

    public String langKey() {
        return "pwp_core.staff.action." + id;
    }

    public static final class Builder {
        private final String id;
        private final StaffPerm perm;
        private final List<StaffField> fields = new ArrayList<>();
        private boolean dangerous;
        private boolean needsOnline;
        private Function<Map<String, String>, StaffPerm> permFor;
        private Handler handler;

        private Builder(String id, StaffPerm perm) {
            if (!id.matches("[a-z_]{2,32}")) throw new IllegalArgumentException("id действия: " + id);
            this.id = id;
            this.perm = perm;
        }

        public Builder field(StaffField f) {
            fields.add(f);
            return this;
        }

        /** Цель — игрок (первое поле). */
        public Builder player() {
            return field(StaffField.player("target"));
        }

        /** Причина — последнее поле (текст «хвостом» в команде). */
        public Builder reason(boolean optional) {
            return field(StaffField.text("reason", optional));
        }

        public Builder dangerous() {
            dangerous = true;
            return this;
        }

        public Builder online() {
            needsOnline = true;
            return this;
        }

        public Builder permFor(Function<Map<String, String>, StaffPerm> f) {
            permFor = f;
            return this;
        }

        public StaffAction handle(Handler h) {
            handler = h;
            // текст — только последним: в команде он съедает остаток строки
            for (int i = 0; i < fields.size() - 1; i++) {
                if (fields.get(i).greedy()) throw new IllegalStateException(id + ": текст не последним полем");
            }
            return new StaffAction(this);
        }
    }
}
