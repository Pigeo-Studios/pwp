package com.pwp.api.cosmetics;

import java.util.Locale;

/**
 * Ступень редкости предмета кейса (как в CS): от «Ширпотреба» до редкого ножа «★». Одна таблица для core (выпадение,
 * распыление, контракт) и мода (цвет, проценты на экране): пакет компилируется в pwp-core и core-service.
 *
 * <p>Ступень хранится в {@code skin_definitions.rarity} именем константы ({@code CONSUMER} … {@code EXTRAORDINARY});
 * старые редкости косметики (COMMON/RARE/EPIC/LEGENDARY) — это {@link CosmeticRules.Rarity}, для них {@link #of}
 * возвращает null.
 *
 * <p>{@link #weight} — доля ступени в кейсе на 10 000 (сумма всех = 10 000): 50 / 25 / 15 / 6,5 / 2,5 / 0,75 / 0,25 %.
 * {@link #salvage} — сколько Coins даёт «Распылить» (ожидаемое распыление кейса ≈ 20 % цены, см. {@link CaseOdds}).
 */
public enum CaseGrade {
    CONSUMER(5000, 20, 0xFFB0C3D9),
    INDUSTRIAL(2500, 40, 0xFF5E98D9),
    MILSPEC(1500, 80, 0xFF4B69FF),
    RESTRICTED(650, 200, 0xFF8847FF),
    CLASSIFIED(250, 500, 0xFFD32CE6),
    COVERT(75, 1500, 0xFFEB4B4B),
    EXTRAORDINARY(25, 5000, 0xFFE4AE39);

    /** Сумма {@link #weight} всех ступеней. */
    public static final int TOTAL_WEIGHT = 10_000;
    /** Сколько предметов одной ступени нужно на контракт. */
    public static final int TRADE_UP_COUNT = 10;

    public final int weight;
    public final int salvage;
    /** ARGB цвета ступени (рамка плитки, полоса ленты). */
    public final int color;

    CaseGrade(int weight, int salvage, int color) {
        this.weight = weight;
        this.salvage = salvage;
        this.color = color;
    }

    /** Ступень из строки каталога; не ступень кейса (старая редкость, пусто) — null. */
    public static CaseGrade of(String s) {
        if (s == null) return null;
        String v = s.trim().toUpperCase(Locale.ROOT);
        for (CaseGrade g : values()) if (g.name().equals(v)) return g;
        return null;
    }

    /** Ключ lang названия ступени: {@code pwp_cosmetics.grade.consumer}. */
    public String langKey() {
        return "pwp_cosmetics.grade." + name().toLowerCase(Locale.ROOT);
    }

    /** Короткое название для узких мест (строки админ-формы): {@code pwp_cosmetics.grade.short.consumer}. */
    public String shortKey() {
        return "pwp_cosmetics.grade.short." + name().toLowerCase(Locale.ROOT);
    }

    /** Во что превращает контракт из {@link #TRADE_UP_COUNT} предметов этой ступени; null — контракт недоступен. */
    public CaseGrade tradeUpTarget() {
        // ★ — только из кейса (как в CS): «Тайное» в контракт не идёт
        return ordinal() < COVERT.ordinal() ? values()[ordinal() + 1] : null;
    }

    /** Дроп, о котором слышат другие (строка в чате): «Засекреченное» и выше. */
    public boolean announced() {
        return ordinal() >= CLASSIFIED.ordinal();
    }

    /** Редкий нож «★» — к названию предмета добавляется звезда. */
    public boolean star() {
        return this == EXTRAORDINARY;
    }
}
