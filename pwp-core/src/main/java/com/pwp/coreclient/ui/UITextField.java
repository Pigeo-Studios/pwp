package com.pwp.coreclient.ui;

import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;

/**
 * Однострочное поле ввода UI-кита (обёртка над ванильным {@link EditBox} в оформлении {@code Styles.Input}) — ставится
 * в {@link UIScrollArea}/{@link UILayer} и в ряды {@code AdminForm} как любой виджет. Фокус — один на экран
 * ({@link #focused}); клавиатуру экран передаёт сам: {@link #keyPressedFocused}/{@link #charTypedFocused} в своих
 * {@code keyPressed}/{@code charTyped}. Esc экран обрабатывает ДО поля ({@link #clearFocus}) — иначе поле съест
 * клавишу и экран не закроется (правило AGENTS.md).
 */
@OnlyIn(Dist.CLIENT)
public class UITextField extends UIWidget {
    private static UITextField focused;

    private final EditBox box;
    private final Component placeholder;

    public UITextField(Component placeholder, int maxLength) {
        super(0, 0, 0, 0);
        this.placeholder = placeholder;
        this.box = new EditBox(font(), 0, 0, 0, font().lineHeight + 1, placeholder);
        box.setBordered(false);
        box.setMaxLength(maxLength);
        box.setTextColor(Styles.Input.TEXT);
    }

    public String value() {
        return box.getValue();
    }

    public UITextField value(String v) {
        box.setValue(v == null ? "" : v);
        return this;
    }

    /** Колбэк на каждое изменение текста. */
    public UITextField responder(Consumer<String> onChange) {
        box.setResponder(onChange);
        return this;
    }

    private Runnable onEnter;

    /** Что делать по Enter, пока поле в фокусе (чат: отправить реплику). */
    public UITextField onEnter(Runnable action) {
        this.onEnter = action;
        return this;
    }

    public boolean isFocused() {
        return focused == this;
    }

    public void focus() {
        if (focused != null && focused != this) focused.box.setFocused(false);
        focused = this;
        box.setFocused(true);
    }

    /** Снять фокус с любого поля (Esc, закрытие экрана). */
    public static void clearFocus() {
        if (focused != null) focused.box.setFocused(false);
        focused = null;
    }

    public static boolean hasFocus() {
        return focused != null;
    }

    /** Клавиша для поля в фокусе; true — съедена (в т.ч. обычная буква, чтобы не сработали хоткеи экрана). */
    public static boolean keyPressedFocused(int keyCode, int scanCode, int modifiers) {
        UITextField f = focused;
        if (f == null || !f.isVisible() || !f.isEnabled()) return false;
        if (f.onEnter != null && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) {
            f.onEnter.run();
            return true;
        }
        return f.box.keyPressed(keyCode, scanCode, modifiers) || f.box.canConsumeInput();
    }

    public static boolean charTypedFocused(char c, int modifiers) {
        UITextField f = focused;
        return f != null && f.isVisible() && f.isEnabled() && f.box.charTyped(c, modifiers);
    }

    /** Мигание курсора: звать из {@code Screen.tick()}. */
    public static void tickFocused() {
        if (focused != null) focused.box.tick();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Font font = font();
        boolean on = isFocused();
        com.pwp.coreclient.ui.layout.Rect r = bounds();
        UIDraw.rect(g, r, UIDraw.fade(on ? Styles.Input.BG_FOCUS : Styles.Input.BG, opacity));
        UIDraw.outline(g, r, UIDraw.fade(on ? Styles.Input.BORDER_FOCUS : Styles.Input.BORDER, opacity));
        int tx = x + Spacing.XS;
        int ty = y + (height - font.lineHeight) / 2 + 1;
        box.setX(tx);
        box.setY(ty);
        int inner = Math.max(1, width - 2 * Spacing.XS);
        if (box.getWidth() != inner) {
            box.setWidth(inner);
            // значение задано до раскладки (ширина 0) — ванильное поле прокручено за свой конец и выглядит пустым
            box.moveCursorToStart();
            box.moveCursorToEnd();
        }
        box.setEditable(enabled);
        if (box.getValue().isEmpty() && !on) {
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, placeholder, width - 2 * Spacing.XS),
                    tx,
                    ty,
                    UIDraw.fade(Styles.Input.PLACEHOLDER, opacity),
                    false);
        }
        box.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (!enabled || !isMouseOver(mx, my)) {
            if (isFocused()) clearFocus();
            return false;
        }
        focus();
        box.mouseClicked(mx, my, button);
        return true;
    }
}
