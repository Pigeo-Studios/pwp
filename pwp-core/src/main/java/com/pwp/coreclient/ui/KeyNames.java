package com.pwp.coreclient.ui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Единственный способ показать клавишу в подсказке PWP (HUD, меню, тосты): буквы латиницей независимо от раскладки
 * ({@link KeyLabels}), мышь — коротко «ЛКМ/ПКМ/СКМ», модификатор Forge — как у {@code getTranslatedKeyMessage}.
 * {@code KeyMapping.getTranslatedKeyMessage} в подсказках не использовать.
 */
@OnlyIn(Dist.CLIENT)
public final class KeyNames {
    private KeyNames() {}

    public static Component of(KeyMapping k) {
        if (k == null || k.isUnbound()) return Component.translatable("pwp_core.key.unbound");
        return k.getKeyModifier().getCombinedName(k.getKey(), () -> of(k.getKey()));
    }

    public static Component of(InputConstants.Key key) {
        if (key.getType() == InputConstants.Type.KEYSYM) {
            String latin = KeyLabels.latin(key.getValue());
            if (latin != null) return Component.literal(latin);
        } else if (key.getType() == InputConstants.Type.MOUSE) {
            String m = KeyLabels.mouse(key.getValue());
            if (m != null) return Component.translatable("pwp_core.key.mouse." + m);
        }
        return key.getDisplayName();
    }
}
