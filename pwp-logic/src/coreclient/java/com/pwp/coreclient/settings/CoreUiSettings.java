package com.pwp.coreclient.settings;

import com.pwp.coreclient.ui.UIAnim;
import com.pwp.coreclient.ui.color.ColorVision;
import com.pwp.coreclient.ui.color.TeamHue;
import com.pwp.coreclient.ui.color.TeamPalette;
import com.pwp.coreclient.ui.color.TeamShape;

/**
 * Настройки интерфейса core-client (категория «Интерфейс»). Где применяются:
 * <ul>
 *   <li>{@link #BACKDROP_DIM} — {@code UIBackdrop.overlay} (затемнение мира/фона меню);
 *   <li>{@link #ANIMATIONS} — {@link UIAnim} и {@code UIMath.stagger} (выкл — мгновенно);
 *   <li>{@link #TOOLTIP_DELAY_MS} — {@code UILayer} (задержка тултипов);
 *   <li>{@link #BACKDROP_FX} — {@code UIDraw.noise/scanlines} (шум и скан-лайны);
 *   <li>{@link #HUD_SCALE} — {@code Hud.zones()} → {@code HudZones} (размер всего HUD матча:
 *       хотбар, HP, плашки, лента, фидбек, контекстный ярус);
 *   <li>{@link #HUD_PLATE_OPACITY} — {@code HudDraw.plateBg/slot} (подложки HUD-плашек и слотов).
 * </ul>
 */
public final class CoreUiSettings {
    private CoreUiSettings() {}

    public static final UiSettings.Category INTERFACE =
            UiSettings.category("interface", "pwp_core.ui_settings.cat.interface", 0);

    public static final UiSettings.Slider BACKDROP_DIM = UiSettings.slider(
                    "core.backdrop_dim",
                    INTERFACE,
                    "pwp_core.ui_settings.backdrop_dim",
                    0F,
                    1F,
                    0.05F,
                    1F,
                    UiSettings.Format.PERCENT)
            .tooltip("pwp_core.ui_settings.backdrop_dim.tip");

    public static final UiSettings.Toggle ANIMATIONS = UiSettings.toggle(
                    "core.animations", INTERFACE, "pwp_core.ui_settings.animations", true)
            .tooltip("pwp_core.ui_settings.animations.tip");

    public static final UiSettings.Slider TOOLTIP_DELAY_MS = UiSettings.slider(
                    "core.tooltip_delay",
                    INTERFACE,
                    "pwp_core.ui_settings.tooltip_delay",
                    0F,
                    1500F,
                    50F,
                    350F,
                    UiSettings.Format.MILLIS)
            .tooltip("pwp_core.ui_settings.tooltip_delay.tip");

    public static final UiSettings.Toggle BACKDROP_FX = UiSettings.toggle(
                    "core.backdrop_fx", INTERFACE, "pwp_core.ui_settings.backdrop_fx", true)
            .tooltip("pwp_core.ui_settings.backdrop_fx.tip");

    /**
     * Эффекты «Поддержки PWP» в лобби (след, шлейф, крылья — {@code SupportPerks}): у всех, только свои, ничьи. В
     * людном лобби чужие эффекты — шум и кадры; выключатель — с первого дня.
     */
    public static final UiSettings.Choice<com.pwp.api.cosmetics.SupportPerks.Show> SUPPORT_FX = UiSettings.choice(
                    "core.support_fx",
                    INTERFACE,
                    "pwp_core.ui_settings.support_fx",
                    com.pwp.api.cosmetics.SupportPerks.Show.class,
                    com.pwp.api.cosmetics.SupportPerks.Show.ALL,
                    "pwp_core.ui_settings.support_fx.")
            .tooltip("pwp_core.ui_settings.support_fx.tip");

    /** Тихий щелчок при наведении мыши на кнопки PWP ({@code UISound.hover}); клик по кнопке звучит всегда. */
    public static final UiSettings.Toggle HOVER_SOUND = UiSettings.toggle(
                    "core.hover_sound", INTERFACE, "pwp_core.ui_settings.hover_sound", true)
            .tooltip("pwp_core.ui_settings.hover_sound.tip");

    /**
     * Размер экранов PWP (меню, лобби, карта, админка) отдельно от «Масштаба интерфейса» Minecraft: меньше — экран
     * рисуется мельче и подписи влезают ({@code ScreenScale}).
     */
    public static final UiSettings.Slider SCREEN_SCALE = UiSettings.slider(
                    "core.screen_scale",
                    INTERFACE,
                    "pwp_core.ui_settings.screen_scale",
                    0.5F,
                    1F,
                    0.05F,
                    1F,
                    UiSettings.Format.PERCENT)
            .tooltip("pwp_core.ui_settings.screen_scale.tip");

    /** Категория HUD (warfare добавляет в неё свои настройки — тот же id «hud»). */
    public static final UiSettings.Category HUD = UiSettings.category("hud", "pwp_core.ui_settings.cat.hud", 110);

    public static final UiSettings.Slider HUD_SCALE = UiSettings.slider(
                    "hud.scale",
                    HUD,
                    "pwp_core.ui_settings.hud.scale",
                    0.75F,
                    1.5F,
                    0.05F,
                    1F,
                    UiSettings.Format.MULTIPLIER)
            .tooltip("pwp_core.ui_settings.hud.scale.tip");

    public static final UiSettings.Slider HUD_PLATE_OPACITY = UiSettings.slider(
                    "hud.plate_opacity",
                    HUD,
                    "pwp_core.ui_settings.hud.plate_opacity",
                    0F,
                    1F,
                    0.05F,
                    1F,
                    UiSettings.Format.PERCENT)
            .tooltip("pwp_core.ui_settings.hud.plate_opacity.tip");

    /**
     * PWP-стиль ванильного инвентаря и сундуков (этап 6 HUD). Фолбэк при несовместимости с модами:
     * выкл — ванильная текстура. По умолчанию ВЫКЛ до проверки в игре.
     */
    public static final UiSettings.Toggle HUD_INVENTORY_STYLE = UiSettings.toggle(
                    "hud.inventory_style", HUD, "pwp_core.ui_settings.hud.inventory_style", false)
            .tooltip("pwp_core.ui_settings.hud.inventory_style.tip");

    /**
     * Категория «Доступность»: цвета для дальтоников и формы своих/врагов (docs/COLORBLIND.md). Применяет
     * {@code TeamColors} (палитра — {@link TeamPalette}), спрашивает один раз при первом запуске
     * {@code ColorVisionScreen}.
     */
    public static final UiSettings.Category ACCESS =
            UiSettings.category("access", "pwp_core.ui_settings.cat.access", 10);

    public static final UiSettings.Choice<ColorVision> COLOR_VISION = UiSettings.choice(
                    "access.color_vision",
                    ACCESS,
                    "pwp_core.ui_settings.color_vision",
                    ColorVision.class,
                    ColorVision.NORMAL,
                    "pwp_core.ui_settings.color_vision.")
            .tooltip("pwp_core.ui_settings.color_vision.tip");

    public static final UiSettings.Choice<TeamShape.Mode> TEAM_SHAPES = UiSettings.choice(
                    "access.team_shapes",
                    ACCESS,
                    "pwp_core.ui_settings.team_shapes",
                    TeamShape.Mode.class,
                    TeamShape.Mode.AUTO,
                    "pwp_core.ui_settings.team_shapes.")
            .tooltip("pwp_core.ui_settings.team_shapes.tip");

    /** Цвет своих в режиме «Свой цвет» ({@link ColorVision#CUSTOM}); в остальных режимах не действует. */
    public static final UiSettings.Choice<TeamHue> COLOR_FRIENDLY = UiSettings.choice(
                    "access.color_friendly",
                    ACCESS,
                    "pwp_core.ui_settings.color_friendly",
                    TeamHue.class,
                    TeamHue.BLUE,
                    "pwp_core.ui_settings.hue.")
            .tooltip("pwp_core.ui_settings.color_friendly.tip");

    public static final UiSettings.Choice<TeamHue> COLOR_ENEMY = UiSettings.choice(
                    "access.color_enemy",
                    ACCESS,
                    "pwp_core.ui_settings.color_enemy",
                    TeamHue.class,
                    TeamHue.ORANGE,
                    "pwp_core.ui_settings.hue.")
            .tooltip("pwp_core.ui_settings.color_enemy.tip");

    /** Палитра по текущим настройкам «Доступности». */
    public static TeamPalette teamPalette() {
        return TeamPalette.of(COLOR_VISION.get(), COLOR_FRIENDLY.get(), COLOR_ENEMY.get());
    }

    /** Рисовать ли формы своих/врагов. */
    public static boolean teamShapes() {
        return TeamShape.enabled(TEAM_SHAPES.get(), COLOR_VISION.get());
    }

    static {
        ANIMATIONS.onChange(() -> UIAnim.setAnimationsEnabled(ANIMATIONS.get()));
    }

    /** Гарантировать регистрацию (вызов из инициализации мода). */
    public static void init() {}
}
