#version 150

// ПНВ PWP (ClientLayerSky → NvgPostEffect): усиление имеющегося света, зелёный фосфор, зерно, круглая труба,
// дальность прибора по глубине и засветка от ярких источников (фонарь, вспышка выстрела, взрыв).

uniform sampler2D DiffuseSampler;
uniform sampler2D DepthSampler;
uniform vec2 InSize;
uniform float Time;
uniform float Gain;         // усиление яркости (лунный свет ~0,1 → ~0,45)
uniform float Power;        // 0..1 — прогрев трубки после включения
uniform float Range;        // дальность прибора в блоках: дальше картинка гаснет в шум
uniform float Near;
uniform float Far;
uniform float DepthOk;      // 1 — глубина мира снята до рук (иначе без дальности)
uniform float TubeRadius;   // радиус трубы в долях высоты экрана
uniform float TubeSoftness;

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

void main() {
    float aspect = InSize.x / InSize.y;
    vec2 p = (texCoord - 0.5) * vec2(aspect, 1.0);
    float r = length(p);
    // линза: к краю трубы картинка чуть растянута
    vec2 uv = clamp(0.5 + p * (1.0 + 0.10 * r * r) / vec2(aspect, 1.0), 0.0, 1.0);

    vec3 src = texture(DiffuseSampler, uv).rgb;
    float L = lum(src);

    // дальность прибора: усиленная картинка тает с расстоянием (небо — без глубины, остаётся светлым)
    float vis = 1.0;
    if (DepthOk > 0.5) {
        float d = texture(DepthSampler, uv).r;
        if (d < 1.0) {
            float dist = linearDepth(d);
            vis = exp(-max(0.0, dist - Range * 0.3) / Range);
        }
    }

    float x = L * Gain * vis;
    x = x / (1.0 + x);

    // засветка: ореол вокруг ярких точек (до усиления они уже почти белые)
    vec2 px = 1.0 / InSize;
    float glow = 0.0;
    for (int i = 0; i < 8; i++) {
        float a = 6.2831853 * float(i) / 8.0 + 0.39;
        vec2 o = vec2(cos(a), sin(a));
        glow += smoothstep(0.55, 1.0, lum(texture(DiffuseSampler, uv + o * px * 7.0).rgb));
        glow += 0.6 * smoothstep(0.55, 1.0, lum(texture(DiffuseSampler, uv + o * px * 20.0).rgb));
    }
    glow /= 12.8;
    float hot = smoothstep(0.5, 0.95, L);
    x = x + glow * 0.6 + hot * 0.35;

    // зерно трубки: меняется 24 раза в секунду, в темноте заметнее; редкие яркие искры
    float t = floor(Time * 24.0);
    vec2 cell = floor(texCoord * InSize / 1.5);
    float n = hash(cell + t) - 0.5;
    float spark = step(0.9988, hash(cell * 1.37 + t * 1.7));
    x += n * mix(0.18, 0.05, clamp(x, 0.0, 1.0)) + spark * 0.45;
    x = clamp(x, 0.0, 1.25) * Power;

    // зелёный фосфор: тёмное — зелёное, яркое уходит в бело-зелёное
    float xc = clamp(x, 0.0, 1.0);
    vec3 col = vec3(0.10, 0.95, 0.32) * x + vec3(0.55, 0.22, 0.45) * xc * xc * xc;

    // труба: круг с мягким краем, к краю темнее; вне — чёрное
    float tube = 1.0 - smoothstep(TubeRadius - TubeSoftness, TubeRadius, r);
    col *= tube * (1.0 - 0.38 * smoothstep(TubeRadius * 0.5, TubeRadius, r));
    fragColor = vec4(col, 1.0);
}
