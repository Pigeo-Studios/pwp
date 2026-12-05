package com.pwp.coreclient.lobby;

import com.pwp.api.match.layer.LayerTime;
import com.pwp.api.match.layer.LayerWeather;
import com.pwp.coreclient.ui.UIIcon;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Подписи слоя игроку — из частей, без ключа lang на каждый слой: «Такмачка · RAAS · Рассвет, туман» и строка условий
 * «Ночь · Туман · видимость 80 м · ПНВ у всех». Значки — {@link UIIcon#SUN}/{@link UIIcon#SUNSET}/{@link UIIcon#MOON} и
 * {@link UIIcon#RAIN}/{@link UIIcon#STORM}/{@link UIIcon#FOG}. Общий для лобби (голосование, F6) и матча (заставка).
 */
@OnlyIn(Dist.CLIENT)
public final class LayerText {
    private LayerText() {}

    public static Component time(String timeId) {
        return Component.translatable(
                "pwp_core.layer.time." + LayerTime.of(timeId).id());
    }

    public static Component weather(String weatherId) {
        return Component.translatable(
                "pwp_core.layer.weather." + LayerWeather.of(weatherId).id());
    }

    /** «Ночь, туман» / «Закат» / «День, дождь»; день и ясно — пусто (null). */
    public static Component sky(String timeId, String weatherId) {
        LayerTime t = LayerTime.of(timeId);
        LayerWeather w = LayerWeather.of(weatherId);
        if (t == LayerTime.DAY && w == LayerWeather.CLEAR) return null;
        MutableComponent out = Component.empty().append(time(t.id()));
        if (w != LayerWeather.CLEAR) {
            out.append(", ").append(Component.translatable("pwp_core.layer.weather." + w.id() + ".lc"));
        }
        return out;
    }

    /** «Такмачка · RAAS» + « · Ночь, туман», если не день и ясно. */
    public static Component name(Component map, String mode, String timeId, String weatherId) {
        MutableComponent out = Component.empty()
                .append(map)
                .append(" · ")
                .append(Component.translatableWithFallback(
                        "pwp_core.mode." + mode.toLowerCase(Locale.ROOT), mode.toUpperCase(Locale.ROOT)));
        Component sky = sky(timeId, weatherId);
        if (sky != null) out.append(" · ").append(sky);
        return out;
    }

    /**
     * Строка условий: «Ночь · Туман · видимость 80 м · ПНВ у лидеров». {@code fog} — дальность в блоках (0 — без),
     * {@code nvg} — {@code none|leaders|all}.
     */
    public static Component conditions(String timeId, String weatherId, int fog, String nvg) {
        MutableComponent out = Component.empty().append(time(timeId));
        out.append(" · ").append(weather(weatherId));
        if (fog > 0) out.append(" · ").append(Component.translatable("pwp_core.layer.fog", fog));
        if ("all".equals(nvg) || "leaders".equals(nvg)) {
            out.append(" · ").append(Component.translatable("pwp_core.layer.nvg." + nvg));
        }
        return out;
    }

    /** Значок времени суток. */
    public static UIIcon timeIcon(String timeId) {
        return switch (LayerTime.of(timeId)) {
            case DAWN, DUSK -> UIIcon.SUNSET;
            case NIGHT -> UIIcon.MOON;
            case DAY -> UIIcon.SUN;
        };
    }

    /** Значок погоды; ясно — null (рисуется только время). */
    public static UIIcon weatherIcon(String weatherId) {
        return switch (LayerWeather.of(weatherId)) {
            case RAIN, SNOW -> UIIcon.RAIN;
            case STORM -> UIIcon.STORM;
            case FOG -> UIIcon.FOG;
            case CLEAR -> null;
        };
    }

    /** Цвет значка времени: солнце — тёплый, закат — оранжевый, ночь — холодный голубой. */
    public static int timeColor(String timeId) {
        return switch (LayerTime.of(timeId)) {
            case DAY -> 0xFFF2C94C;
            case DAWN -> 0xFFF2A65A;
            case DUSK -> 0xFFE07A3F;
            case NIGHT -> 0xFF9DB8E8;
        };
    }
}
