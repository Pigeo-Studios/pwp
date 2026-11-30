package com.pwp.coreclient.admin;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Число с явными шагами «−10 −1 [значение] +1 +10» вместо стрелок со скрытым Shift. Шаги — по убыванию; не влезают
 * в ширину — крупные отбрасываются (остаётся ±наименьший). Границы держит владелец в {@code change}.
 */
@OnlyIn(Dist.CLIENT)
final class AdminStepper extends UIWidget {
    private final IntSupplier value;
    private final IntConsumer change;
    private final int[] steps;

    private record Seg(Rect r, int delta) {}

    AdminStepper(IntSupplier value, IntConsumer change, int... steps) {
        super(0, 0, 0, 0);
        this.value = value;
        this.change = change;
        this.steps = steps.length == 0 ? new int[] {1} : steps;
    }

    private static Component label(int delta) {
        return Component.literal((delta < 0 ? "−" : "+") + Math.abs(delta));
    }

    /** Кнопки шагов слева (минусы) и справа (плюсы); посередине — значение. */
    private List<Seg> segments() {
        Font font = font();
        int valueW = Math.max(font.width("000") + 2 * Spacing.XS, 24);
        int from = 0;
        while (true) {
            int need = valueW;
            for (int i = from; i < steps.length; i++) need += 2 * (font.width(label(-steps[i])) + Spacing.SM) + 2;
            if (need <= width || from >= steps.length - 1) break;
            from++;
        }
        List<Seg> out = new ArrayList<>();
        int lx = x;
        for (int i = from; i < steps.length; i++) {
            int w = font.width(label(-steps[i])) + Spacing.SM;
            out.add(new Seg(Rect.of(lx, y, w, height), -steps[i]));
            lx += w + 1;
        }
        int rx = x + width;
        for (int i = from; i < steps.length; i++) {
            int w = font.width(label(steps[i])) + Spacing.SM;
            rx -= w;
            out.add(new Seg(Rect.of(rx, y, w, height), steps[i]));
            rx -= 1;
        }
        return out;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Font font = font();
        List<Seg> segs = segments();
        int left = x;
        int right = x + width;
        for (Seg s : segs) {
            boolean over = enabled && s.r().contains(mouseX, mouseY);
            UIDraw.rect(g, s.r(), over ? Styles.Control.BG_HOVER : Styles.Control.BG);
            UIDraw.outline(g, s.r(), over ? Styles.Control.BORDER_HOVER : Styles.Control.BORDER);
            Component t = label(s.delta());
            UIDraw.text(
                    g,
                    font,
                    t,
                    s.r().x() + (s.r().w() - font.width(t)) / 2,
                    y + (height - font.lineHeight) / 2 + 1,
                    enabled ? (over ? Styles.Control.TEXT_HOVER : Styles.Control.TEXT) : Styles.Control.TEXT_DISABLED,
                    false);
            if (s.delta() < 0) left = Math.max(left, s.r().right() + 1);
            else right = Math.min(right, s.r().x() - 1);
        }
        Rect mid = Rect.of(left, y, Math.max(0, right - left), height);
        UIDraw.rect(g, mid, Styles.Input.BG);
        UIDraw.outline(g, mid, Styles.Input.BORDER);
        Component v = Component.literal(String.valueOf(value.getAsInt()));
        UIDraw.text(
                g,
                font,
                v,
                mid.x() + (mid.w() - font.width(v)) / 2,
                y + (height - font.lineHeight) / 2 + 1,
                PWPTheme.Text.BODY,
                false);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (!enabled || button != 0 || !isMouseOver(mx, my)) return false;
        for (Seg s : segments()) {
            if (s.r().contains((int) mx, (int) my)) {
                Minecraft.getInstance()
                        .getSoundManager()
                        .play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                change.accept(s.delta());
                return true;
            }
        }
        return true;
    }
}
