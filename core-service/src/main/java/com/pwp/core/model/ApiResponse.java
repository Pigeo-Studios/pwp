package com.pwp.core.model;

public class ApiResponse {
    public boolean success;
    public String error;
    public Object data;

    public static ApiResponse ok(Object data) {
        ApiResponse r = new ApiResponse();
        r.success = true;
        r.data = data;
        return r;
    }

    /**
     * Внутренняя ошибка: подробности — в лог core, клиенту — только «internal error». Текст исключения наружу не
     * отдаётся (SQL, пути, имена таблиц — подсказка атакующему).
     */
    public static ApiResponse internal(String where, Throwable e) {
        org.slf4j.LoggerFactory.getLogger(ApiResponse.class).warn("{}: внутренняя ошибка", where, e);
        return error("internal error");
    }

    public static ApiResponse error(String message) {
        ApiResponse r = new ApiResponse();
        r.success = false;
        r.error = message;
        return r;
    }
}
