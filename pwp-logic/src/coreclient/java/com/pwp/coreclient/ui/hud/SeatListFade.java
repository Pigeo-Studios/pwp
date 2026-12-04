package com.pwp.coreclient.ui.hud;

/**
 * Список мест в технике «по событию» (UI-33, этап 1.5; Squad {@code D_0358_driver_hud.jpg}, SQUAD_UI §21): виден
 * {@link #SHOW_MS} после события — сел в машину, пересел, кто-то сел или вышел — и гаснет за {@link #FADE_MS}. Блок
 * клавиш техники виден всё время, пока игрок в машине (его этот класс не касается). Чистая логика, без аллокаций.
 */
public final class SeatListFade {
    public static final long SHOW_MS = 5000L;
    public static final long FADE_MS = 600L;

    private int vehicle = Integer.MIN_VALUE;
    private int seat = Integer.MIN_VALUE;
    private int taken = Integer.MIN_VALUE;
    private long eventAt = Long.MIN_VALUE;

    /**
     * Кадр: состояние машины. Смена машины, своего места или числа занятых мест — событие.
     *
     * @param vehicleId id машины ({@code Integer.MIN_VALUE} — не в машине: состояние сбрасывается)
     * @param seatIndex своё место
     * @param takenSeats занято мест
     * @param nowMs настенное время
     */
    public void update(int vehicleId, int seatIndex, int takenSeats, long nowMs) {
        if (vehicleId == Integer.MIN_VALUE) {
            vehicle = Integer.MIN_VALUE;
            seat = Integer.MIN_VALUE;
            taken = Integer.MIN_VALUE;
            eventAt = Long.MIN_VALUE;
            return;
        }
        if (vehicleId != vehicle || seatIndex != seat || takenSeats != taken) {
            vehicle = vehicleId;
            seat = seatIndex;
            taken = takenSeats;
            eventAt = nowMs;
        }
    }

    /** Показать список снова (клавиша «места» / подсказка), как событие. */
    public void poke(long nowMs) {
        if (vehicle != Integer.MIN_VALUE) eventAt = nowMs;
    }

    /** Прозрачность списка 0..1. */
    public float alpha(long nowMs) {
        if (eventAt == Long.MIN_VALUE) return 0F;
        long dt = nowMs - eventAt;
        if (dt < 0) return 1F;
        if (dt <= SHOW_MS) return 1F;
        long f = dt - SHOW_MS;
        if (f >= FADE_MS) return 0F;
        return 1F - f / (float) FADE_MS;
    }
}
