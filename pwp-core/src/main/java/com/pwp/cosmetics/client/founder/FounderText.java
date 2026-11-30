package com.pwp.cosmetics.client.founder;

import com.pwp.api.cosmetics.FounderFx;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Ник основателя переливом адского огня ({@link FounderFx#shimmer}) — для своих экранов (табло матча). */
@OnlyIn(Dist.CLIENT)
public final class FounderText {
    private FounderText() {}

    public static MutableComponent shimmer(String text, long timeMs) {
        MutableComponent out = Component.empty();
        for (int i = 0; i < text.length(); i++) {
            out.append(Component.literal(String.valueOf(text.charAt(i)))
                    .withStyle(Style.EMPTY.withColor(TextColor.fromRgb(FounderFx.shimmer(i, timeMs)))));
        }
        return out;
    }
}
