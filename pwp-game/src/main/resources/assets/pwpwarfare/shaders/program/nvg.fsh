#version 150

// ПНВ PWP (ClientLayerSky → NvgPostEffect, профиль прибора — NvgDevice): усиление имеющегося света, фосфор (зелёный
// или белый), зерно, 1/2/4 трубы, шторка при опускании, автозатемнение от яркого света, дальность прибора по глубине
// мира, ореол засветки у фонарей, вспышек и взрывов; ослепление с «отходом» и молочная пелена в освещённых
// помещениях — с ПНВ там хуже, чем без него.

uniform sampler2D DiffuseSampler;
uniform sampler2D DepthSampler;
uniform sampler2D ExposureSampler;   // nvg_exposure: r — средняя яркость с памятью, g — ослепление (sqrt)
uniform vec2 InSize;
uniform float Time;
uniform float Gain;         // усиление яркости (лунный свет ~0,05 → ~0,4)
uniform float Power;        // 0..1 — прогрев трубки
uniform float Range;        // дальность прибора в блоках
uniform float Near;
uniform float Far;
uniform float DepthOk;      // 1 — глубина мира снята до рук
uniform float TubeRadius;   // радиус трубы в долях высоты экрана
uniform float TubeSoftness;
uniform float Tubes;        // 1 — монокуляр, 2 — бинокуляр, 4 — панорама
uniform float Phosphor;     // 0 — зелёный, 1 — белый
uniform float Noise;        // множитель зерна
uniform float Slide;        // 1 — очки опущены, 0 — подняты (уехали вверх)
uniform float Cover;        // насколько корпус закрывает обзор вокруг труб

in vec2 texCoord;
out vec4 fragColor;

float lum(vec3 c) {
    return dot(c, vec3(0.299, 0.587, 0.114));
}

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
}

float linearDepth(float d) {
    float z = d * 2.0 - 1.0;
    return 2.0 * Near * Far / (Far + Near - z * (Far - Near));
}

// труба: x — маска (1 внутри, мягкий край), y — яркость с тёмным краем
vec2 tube(vec2 p, vec2 c, float rad) {
    float d = length(p - c);
    float m = 1.0 - smoothstep(rad - TubeSoftness, rad, d);
    return vec2(m, m * (1.0 - 0.38 * smoothstep(rad * 0.5, rad, d)));
}

vec2 maxTube(vec2 a, vec2 b) {
    return vec2(max(a.x, b.x), max(a.y, b.y));
}

void main() {
    float aspect = InSize.x / InSize.y;
    vec2 p = (texCoord - 0.5) * vec2(aspect, 1.0);
    float yOff = (1.0 - Slide) * 1.05;   // очки едут сверху

    // трубы прибора
    vec2 t;
    if (Tubes < 1.5) {
        t = tube(p, vec2(0.0, yOff), TubeRadius);
    } else {
        float s = TubeRadius * 0.36;
        t = maxTube(tube(p, vec2(-s, yOff), TubeRadius), tube(p, vec2(s, yOff), TubeRadius));
        if (Tubes > 3.0) {
            // GPNVG: боковые трубы меньше и тусклее
            float o = TubeRadius * 1.15;
            vec2 side = maxTube(tube(p, vec2(-o, yOff), TubeRadius * 0.78), tube(p, vec2(o, yOff), TubeRadius * 0.78));
            t = maxTube(t, vec2(side.x, side.y * 0.85));
        }
    }

    vec3 raw = texture(DiffuseSampler, texCoord).rgb;
    if (t.x <= 0.0) {
        // вне труб — обычная ночь, корпус прибора закрывает её по мере опускания
        fragColor = vec4(raw * (1.0 - Slide * Cover), 1.0);
        return;
    }

    // линза: к краю картинка чуть растянута (по центру кадра — проще и без швов между трубами)
    vec2 q = (texCoord - 0.5) * vec2(aspect, 1.0);
    float r = length(q);
    vec2 uv = clamp(0.5 + q * (1.0 + 0.10 * r * r) / vec2(aspect, 1.0), 0.0, 1.0);

    vec3 src = texture(DiffuseSampler, uv).rgb;
    float L = lum(src);

    // автозатемнение (ABC) с памятью: после вспышки усиление ещё ~1,5 с ниже — темнота проваливается
    vec2 ex = texture(ExposureSampler, vec2(0.5)).rg;
    float avg = ex.x * ex.x;
    float blind = ex.y * ex.y;
    float gain = Gain / (1.0 + 1.5 * max(0.0, avg * Gain - 1.0));

    // дальность прибора: усиленная картинка тает с расстоянием (небо — без глубины, остаётся светлым)
    float vis = 1.0;
    if (DepthOk > 0.5) {
        float d = texture(DepthSampler, uv).r;
        if (d < 1.0) {
            float dist = linearDepth(d);
            vis = exp(-max(0.0, dist - Range * 0.3) / Range);
        }
    }

    float x = L * gain * vis;
    x = x / (1.0 + x);

    // засветка: яркие источники «пухнут» ореолом — четыре кольца до ~0,15 высоты кадра (одинаково на любом экране).
    // Порог по усиленной яркости: что трубка разгоняет за потолок, то и пухнет — в полной темноте даже факел слепит
    vec2 unit = vec2(1.0 / aspect, 1.0);
    float glow = 0.0;
    float g0 = gain * 0.25;
    for (int k = 0; k < 4; k++) {
        float ring = k == 0 ? 0.010 : (k == 1 ? 0.030 : (k == 2 ? 0.070 : 0.140));
        float w = k == 0 ? 1.0 : (k == 1 ? 0.9 : (k == 2 ? 0.7 : 0.5));
        for (int i = 0; i < 12; i++) {
            float a = 6.2831853 * float(i) / 12.0 + ring * 40.0;
            vec2 o = vec2(cos(a), sin(a)) * ring * unit;
            glow += w * smoothstep(0.6, 3.0, lum(texture(DiffuseSampler, uv + o).rgb) * g0);
        }
    }
    glow /= 12.0 * 3.1;
    float hot = smoothstep(0.6, 3.0, L * g0);
    x = x + glow * (3.5 + 4.0 * blind) + hot * 1.2;

    // пелена: освещённое помещение или ослепление — картинка уходит в молочно-белое, контраст падает
    float veil = clamp(smoothstep(0.08, 0.25, avg) * 0.9 + blind, 0.0, 1.0);
    x = mix(x, 0.95 + 0.25 * x, veil * 0.8);

    // зерно трубки: 24 кадра/с, в темноте заметнее; редкие яркие искры
    float tf = floor(Time * 24.0);
    vec2 cell = floor(texCoord * InSize / 1.5);
    float n = hash(cell + tf) - 0.5;
    float spark = step(1.0 - 0.0012 * Noise, hash(cell * 1.37 + tf * 1.7));
    x += Noise * n * mix(0.18, 0.05, clamp(x, 0.0, 1.0)) + spark * 0.45;
    x = clamp(x, 0.0, 1.25) * Power;

    // фосфор: зелёный (тёмное — зелёное, яркое — к бело-зелёному) или белый (серо-голубоватый)
    float xc = clamp(x, 0.0, 1.0);
    vec3 green = vec3(0.10, 0.95, 0.32) * x + vec3(0.75, 0.30, 0.60) * xc * xc * xc * xc;
    vec3 white = vec3(0.80, 0.90, 1.00) * x + vec3(0.15, 0.10, 0.05) * xc * xc * xc;
    vec3 col = mix(green, white, Phosphor) * t.y;

    // край трубы мягко переходит в закрытый корпусом обзор
    vec3 outside = raw * (1.0 - Slide * Cover);
    fragColor = vec4(mix(outside, col, t.x), 1.0);
}
