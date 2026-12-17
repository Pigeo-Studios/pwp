package com.pigeostudios.pwp.warfare.client;

import com.mojang.logging.LogUtils;
import com.pwp.coreclient.settings.UiSettings;
import java.util.List;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.config.ConfigTracker;
import net.minecraftforge.fml.config.ModConfig;
import org.slf4j.Logger;

/**
 * Вкладка «Графика» настроек интерфейса PWP: параметры PiP-прицелов (клиентский мод {@code tacz_pip_scope},
 * модуль pwp-pip). Значения хранит {@link UiSettings} (файл настроек PWP) и при изменении пишет в Forge-конфиг
 * мода прицелов ({@code config/tacz_pip_scope-client.toml}) — без compile-зависимости, через {@link ConfigTracker}.
 * Мод прицелов читает конфиг каждый кадр, поэтому изменения применяются сразу. Нет мода — вкладки нет.
 */
@OnlyIn(Dist.CLIENT)
public final class PipScopeSettings {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String MOD = "tacz_pip_scope";
    private static final String KEY = "gui.pwpwarfare.ui_settings.graphics.";
    private static final String SCOPE = KEY + "section.scope";

    /** Частота обновления картинки в линзе: как игра или ограничение кадров в секунду. */
    private static final List<String> FPS_OPTIONS = List.of("game", "120", "60", "30");
    /** Частота линзы от бедра при выборе «как игра» (ключ {@code hipMaxFps} мода прицелов). */
    private static final int HIP_DEFAULT_FPS = 30;

    /** Группы эффектов стекла: одна настройка игроку — несколько ключей конфига мода. */
    private static final List<String> EDGE_KEYS =
            List.of("lensDistortion", "edgeRefraction", "chromaticAberration", "peripheralBlur", "lensVignette");

    private static final List<String> REFLECTION_KEYS =
            List.of("lensReflection", "lensGhost", "lensCoating", "lensHaze");
    private static final List<String> DIRT_KEYS = List.of("lensDirt", "lensScratches", "surfaceTexture");

    // раздел «Прицел»
    private static UiSettings.Toggle pip;
    private static UiSettings.Toggle gun;
    // раздел «От бедра»
    private static UiSettings.Toggle hip;
    private static UiSettings.Slider hipOpening;
    private static UiSettings.Toggle idleGlass;
    // раздел «Стекло линзы»
    private static UiSettings.Toggle effects;
    private static UiSettings.Toggle edges;
    private static UiSettings.Toggle reflections;
    private static UiSettings.Toggle dirt;
    private static UiSettings.Toggle softEdge;
    // раздел «Производительность»
    private static UiSettings.Slider quality;
    private static UiSettings.Choice<String> fps;

    private PipScopeSettings() {}

    public static void init() {
        if (!ModList.get().isLoaded(MOD) || pip != null) return;
        UiSettings.Category graphics = UiSettings.category("graphics", "gui.pwpwarfare.ui_settings.cat.graphics", 120);
        // всё — раздел «Прицел»; «От бедра», «Стекло линзы», «Производительность» — его подразделы
        String hipSection = KEY + "section.hip";
        String glass = KEY + "section.glass", perf = KEY + "section.perf";

        pip = toggle(graphics, "scope_pip", true, null);
        gun = toggle(graphics, "scope_gun", true, null);

        hip = toggle(graphics, "scope_hip", true, hipSection);
        hipOpening = UiSettings.slider(
                        "graphics.scope_hip_size", // новый id: старый (по умолчанию 45 %) мог остаться в файле
                        graphics,
                        KEY + "scope_hip_opening",
                        0.2F,
                        1F,
                        0.05F,
                        0.95F,
                        UiSettings.Format.PERCENT)
                .tooltip(KEY + "scope_hip_opening.tip")
                .section(SCOPE)
                .subsection(hipSection);
        idleGlass = toggle(graphics, "scope_idle_glass", true, hipSection);

        effects = toggle(graphics, "scope_effects", true, glass);
        edges = toggle(graphics, "scope_edges", true, glass);
        reflections = toggle(graphics, "scope_reflections", true, glass);
        dirt = toggle(graphics, "scope_dirt", true, glass);
        softEdge = toggle(graphics, "scope_soft_edge", true, glass);

        quality = UiSettings.slider(
                        "graphics.scope_quality",
                        graphics,
                        KEY + "scope_quality",
                        0.25F,
                        1F,
                        0.05F,
                        0.75F,
                        UiSettings.Format.PERCENT)
                .tooltip(KEY + "scope_quality.tip")
                .section(SCOPE)
                .subsection(perf);
        fps = UiSettings.choice(
                        "graphics.scope_fps", graphics, KEY + "scope_fps", FPS_OPTIONS, "game", KEY + "scope_fps.")
                .tooltip(KEY + "scope_fps.tip")
                .section(SCOPE)
                .subsection(perf);

        for (UiSettings.Setting s : UiSettings.settings(graphics)) {
            if (s.id().startsWith("graphics.scope_")) s.onChange(PipScopeSettings::apply);
        }
        apply();
        // запасной путь: конфиг мода прицелов мог загрузиться позже — применить при входе на сервер
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                (net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingIn e) -> apply());
    }

    /** Переключатель раздела «Прицел»; {@code subsection} — подраздел или null (прямо в разделе). */
    private static UiSettings.Toggle toggle(UiSettings.Category c, String name, boolean def, String subsection) {
        return UiSettings.toggle("graphics." + name, c, KEY + name, def)
                .tooltip(KEY + name + ".tip")
                .section(SCOPE)
                .subsection(subsection);
    }

    /** Записать значения PWP в конфиг мода прицелов (если он уже загружен Forge). */
    public static void apply() {
        if (fps == null) return; // ещё регистрируемся (onChange зовёт сразу)
        ForgeConfigSpec spec = spec();
        if (spec == null || !spec.isLoaded()) return;
        boolean on = pip.get();
        int maxFps = "game".equals(fps.get()) ? 0 : Integer.parseInt(fps.get());
        // PiP выключен — прицел как в TaCZ: зум всего экрана и родная линза
        set(spec, "enableLensComposite", on);
        set(spec, "enableWorldFovPrototype", on);
        set(spec, "showGunInsidePipLens", gun.get());
        set(spec, "hipLens", hip.get());
        set(spec, "hipOpening", (double) Math.round(hipOpening.get() * 100F) / 100D);
        set(spec, "idleGlass", idleGlass.get());
        set(spec, "lensEffects", effects.get());
        for (String key : EDGE_KEYS) set(spec, key, edges.get());
        for (String key : REFLECTION_KEYS) set(spec, key, reflections.get());
        for (String key : DIRT_KEYS) set(spec, key, dirt.get());
        set(spec, "eyeboxEffect", softEdge.get());
        set(spec, "performance.pipResolution", Math.round(quality.get() * 100F));
        set(spec, "performance.pipMaxFps", maxFps);
        // от бедра «как игра» — 30 к/с: линза маленькая, второй проход мира каждый кадр ради неё дорог; явный
        // предел игрока — как есть. Прицеливание (pipMaxFps) — каждый кадр (30 давало рваную картинку)
        set(spec, "performance.hipMaxFps", maxFps == 0 ? HIP_DEFAULT_FPS : maxFps);
    }

    private static ForgeConfigSpec spec() {
        var configs = ConfigTracker.INSTANCE.configSets().get(ModConfig.Type.CLIENT);
        if (configs == null) return null;
        for (ModConfig config : configs) {
            if (MOD.equals(config.getModId()) && config.getSpec() instanceof ForgeConfigSpec forge) return forge;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static void set(ForgeConfigSpec spec, String path, Object value) {
        Object entry = spec.getValues().get(path);
        if (!(entry instanceof ForgeConfigSpec.ConfigValue<?> configValue)) {
            LOG.warn("PiP-прицелы: в конфиге {} нет ключа {} — настройка PWP не применена", MOD, path);
            return;
        }
        var target = (ForgeConfigSpec.ConfigValue<Object>) configValue;
        if (value.equals(target.get())) return;
        target.set(value);
        target.save();
    }
}
