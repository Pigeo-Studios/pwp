package com.pwp.coreclient.ui;

/**
 * Подпись клавиши в подсказках — всегда латиницей, по коду GLFW, а не по раскладке: на русской раскладке ванильное
 * имя J — «О», и подсказка «О действие» непонятна (плейтест 29.11). Буквы, цифры и знаки — как на US-клавиатуре;
 * остальное (F1, Alt, Tab, мышь) — null: имя даёт Minecraft (оно и так не зависит от раскладки).
 */
public final class KeyLabels {
    private KeyLabels() {}

    /** Латинская подпись печатной клавиши по коду GLFW или null. */
    public static String latin(int glfwKey) {
        if (glfwKey >= 65 && glfwKey <= 90) return String.valueOf((char) glfwKey); // GLFW_KEY_A..Z
        if (glfwKey >= 48 && glfwKey <= 57) return String.valueOf((char) glfwKey); // 0..9
        // цифровой блок: ванильное имя GLFW — голая цифра, её путают с цифрой хотбара
        if (glfwKey >= 320 && glfwKey <= 329) return "Num" + (glfwKey - 320); // GLFW_KEY_KP_0..9
        return switch (glfwKey) {
            case 39 -> "'";
            case 44 -> ",";
            case 45 -> "-";
            case 46 -> ".";
            case 47 -> "/";
            case 59 -> ";";
            case 61 -> "=";
            case 91 -> "[";
            case 92 -> "\\";
            case 93 -> "]";
            case 96 -> "`";
                // коротко: «Page Up: ПОДТВЕРДИТЬ | Pag…» не влезала в карточку запроса арты (UX-аудит 30.11)
            case 266 -> "PgUp";
            case 267 -> "PgDn";
            default -> null;
        };
    }

    /** Кнопка мыши (0 — левая, 1 — правая, 2 — средняя) → суффикс ключа lang, иначе null. */
    public static String mouse(int button) {
        return switch (button) {
            case 0 -> "left";
            case 1 -> "right";
            case 2 -> "middle";
            default -> null;
        };
    }
}
