package com.pwp.core.api;

import com.pwp.core.model.ApiResponse;
import io.javalin.Javalin;

/**
 * Приём реальных денег отключён (бета 30.11.2026): прежний обработчик проверял подпись общим API-ключом серверов и не
 * держал уникальность номера платежа. Подключение платёжного сервиса — только по {@code docs/MONETIZATION.md}: вебхук с
 * отдельным секретом, уникальный номер платежа, возвраты. До этого маршрут отвечает 410 и ничего не выдаёт.
 */
public class DonationController {

    public DonationController(Javalin app) {
        app.post("/api/v1/donate/process", ctx -> ctx.status(410).json(ApiResponse.error("donations disabled")));
    }
}
