package com.pwp.core.api;

import com.pwp.core.model.ApiResponse;
import io.javalin.Javalin;

/**
 * Приём реальных денег отключён (бета 30.11.2026): прежний обработчик проверял подпись общим API-ключом серверов и не
 * держал уникальность номера платежа. Поддержку сейчас выдаёт владелец руками («Выдать → Поддержка»,
 * {@code docs/SUPPORT.md}); вебхук платёжного сервиса — с отдельным секретом, уникальным номером платежа и возвратами,
 * выдаёт через {@code SupportService.grant}. До этого маршрут отвечает 410 и ничего не выдаёт.
 */
public class DonationController {

    public DonationController(Javalin app) {
        app.post("/api/v1/donate/process", ctx -> ctx.status(410).json(ApiResponse.error("donations disabled")));
    }
}
