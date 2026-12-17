package com.pwp.coreclient.ui;

import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Единый возврат в цепочках экранов («Меню PWP» → сетка → список → редактор): Esc и кнопка возврата ведут к
 * экрану-родителю, а не в игру. Родителя экран получает в конструкторе и отдаёт через {@link Child}; родитель —
 * тот же объект, что был открыт, поэтому его поиск, прокрутка и загруженные данные сохраняются.
 *
 * <p>Звук: {@link #back} звука не играет — кнопка {@link UIButton} уже щёлкает сама ({@link UISound#click()} в
 * {@code mouseClicked}), второй звук дал бы двойной щелчок.
 */
@OnlyIn(Dist.CLIENT)
public final class UINav {
    private UINav() {}

    /** Экран, у которого есть куда вернуться. {@code null} — открыт сам по себе (командой): возврат = в игру. */
    public interface Child {
        @Nullable
        Screen navParent();
    }

    /** Вернуться к родителю экрана {@code self} или закрыть всё, если родителя нет. */
    public static void back(Screen self) {
        Screen parent = self instanceof Child c ? c.navParent() : null;
        Minecraft.getInstance().setScreen(parent);
    }

    /** Подпись кнопки возврата: «Назад», если есть родитель, иначе «Закрыть». */
    public static Component backLabel(@Nullable Screen parent) {
        return Component.translatable(parent != null ? "pwp_core.ui.back" : "pwp_core.ui.close");
    }

    /** Ставить ли мир на паузу: как у родителя; без родителя — как у обычного экрана. */
    public static boolean pauses(@Nullable Screen parent) {
        return parent == null || parent.isPauseScreen();
    }
}
